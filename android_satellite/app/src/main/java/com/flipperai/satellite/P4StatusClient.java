package com.flipperai.satellite;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deliberately narrow local HTTP adapter for the existing P4 read-only status page.
 * Numeric RFC1918 IPv4, TCP 80 only, one fixed GET /, no DNS/proxy/redirect,
 * no credentials or command payloads. Does not alter app-wide cleartext policy.
 * Firmware telemetry is unauthenticated; it is never used to authorize actions.
 */
final class P4StatusClient {
    private static final int MAX_BODY=8192, MAX_HEADERS=4096, TIMEOUT_MS=5000;
    private static final String[] LABELS={"Wi-Fi","Uptime","Free heap","Free PSRAM","Chip revision","Flash"};
    private static final String[] PATTERNS={"Connected|Disconnected","[0-9]{1,15} min [0-5][0-9] s","[0-9]{1,10} KiB","[0-9]{1,10} KiB","ESP32-P4 v[0-9]{1,3}\\.[0-9]{1,3}","[0-9]{1,10} MiB"};
    private Socket active;
    private boolean cancelled;

    static URI validateAddress(String input) {
        URI uri=HardwareAddress.statusPage(input,false);
        if(uri.getPort()!=80)throw new IllegalArgumentException("P4 status requires HTTP port 80.");
        return uri;
    }
    synchronized void cancel() {
        cancelled=true;
        if(active!=null)try{active.close();}catch(IOException ignored){}
    }
    String[] fetch(String input) throws IOException {
        URI uri=validateAddress(input);
        String host=uri.getHost();
        String[] octets=host.split("\\.");
        byte[] ip=new byte[4];
        for(int i=0;i<4;i++)ip[i]=(byte)Integer.parseInt(octets[i]);
        long deadline=System.nanoTime()+TIMEOUT_MS*1000000L;
        try(Socket s=new Socket(java.net.Proxy.NO_PROXY)){
            synchronized(this){
                if(cancelled)throw new IOException("Cancelled");
                if(active!=null)throw new IOException("Already running");
                active=s;
            }
            s.connect(new InetSocketAddress(InetAddress.getByAddress(ip),80),remaining(deadline));
            s.setSoTimeout(remaining(deadline));
            String request="GET / HTTP/1.0\r\nHost: "+host+"\r\nAccept: text/html\r\nConnection: close\r\n\r\n";
            s.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            return readResponse(new InputStream(){
                final InputStream in=s.getInputStream();
                @Override public int read() throws IOException {s.setSoTimeout(remaining(deadline));return in.read();}
                @Override public int read(byte[] b,int off,int len)throws IOException{s.setSoTimeout(remaining(deadline));return in.read(b,off,len);}
            });
        }finally{synchronized(this){active=null;}}
    }
    private static int remaining(long deadline)throws IOException{
        long n=deadline-System.nanoTime();
        if(n<=0)throw new IOException("Status request timed out");
        return (int)Math.max(1,(n+999999)/1000000);
    }
    static String[] readResponse(InputStream in)throws IOException{
        ByteArrayOutputStream headers=new ByteArrayOutputStream();
        int state=0;
        while(state!=4){
            int b=in.read();
            if(b<0||headers.size()>=MAX_HEADERS)throw new IOException("Invalid HTTP headers");
            headers.write(b);
            if(state==0)state=b==13?1:0;
            else if(state==1)state=b==10?2:(b==13?1:0);
            else if(state==2)state=b==13?3:0;
            else if(state==3)state=b==10?4:(b==13?1:0);
        }
        String[] lines=new String(headers.toByteArray(),StandardCharsets.US_ASCII).split("\r\n");
        if(!lines[0].matches("HTTP/1\\.[01] 200(?: .*)?"))throw new IOException("Unexpected HTTP status");
        int length=-1; boolean html=false;
        for(int i=1;i<lines.length;i++){
            int colon=lines[i].indexOf(':');
            if(colon<1)throw new IOException("Malformed header");
            String key=lines[i].substring(0,colon).toLowerCase(Locale.ROOT);
            String value=lines[i].substring(colon+1).trim().toLowerCase(Locale.ROOT);
            if(key.equals("transfer-encoding")||key.equals("content-encoding"))throw new IOException("Unsupported encoding");
            if(key.equals("content-type")){
                if(html||!value.matches("text/html(?:\\s*;.*)?"))throw new IOException("Unexpected content type");
                html=true;
            }
            if(key.equals("content-length")){
                if(length!=-1||!value.matches("[0-9]{1,5}"))throw new IOException("Invalid length");
                length=Integer.parseInt(value);
            }
        }
        if(!html||length<1||length>MAX_BODY)throw new IOException("Missing or oversized status body");
        byte[] body=new byte[length];
        int offset=0;
        while(offset<length){
            int n=in.read(body,offset,length-offset);
            if(n<=0)throw new IOException("Truncated status body");
            offset+=n;
        }
        return parsePage(new String(body,StandardCharsets.UTF_8));
    }
    static String[] parsePage(String html)throws IOException{
        if(html.length()>MAX_BODY||!html.contains("<h1>Northern Circuit P4</h1>"))throw new IOException("Not the P4 status page");
        String[] values=new String[LABELS.length];
        for(int i=0;i<LABELS.length;i++){
            Matcher m=Pattern.compile("<dt>"+Pattern.quote(LABELS[i])+"</dt><dd>([^<]{1,64})</dd>").matcher(html);
            if(!m.find())throw new IOException("Missing telemetry field");
            String v=m.group(1);
            if(!v.matches(PATTERNS[i])||m.find())throw new IOException("Invalid or duplicate telemetry field");
            values[i]=v;
        }
        return values;
    }
}
