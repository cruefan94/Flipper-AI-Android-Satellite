package com.flipperai.satellite;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class P4StatusClientTest {
    private static final String HTML="<h1>Northern Circuit P4</h1><dl><div><dt>Wi-Fi</dt><dd>Connected</dd></div><div><dt>Uptime</dt><dd>1 min 30 s</dd></div><div><dt>Free heap</dt><dd>32181 KiB</dd></div><div><dt>Free PSRAM</dt><dd>31932 KiB</dd></div><div><dt>Chip revision</dt><dd>ESP32-P4 v3.2</dd></div><div><dt>Flash</dt><dd>16 MiB</dd></div></dl>";
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static InputStream response(String status,String extra,String body,int length){
        return new ByteArrayInputStream(("HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+length+"\r\n"+extra+"\r\n"+body).getBytes(StandardCharsets.UTF_8));
    }
    private static void reject(InputStream in)throws Exception{
        try{P4StatusClient.readResponse(in);throw new AssertionError("accepted invalid response");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        String[] v=P4StatusClient.readResponse(response("200 OK","",HTML,HTML.length()));
        check(v.length==6&&v[4].equals("ESP32-P4 v3.2")&&v[5].equals("16 MiB"));
        reject(response("302 Found","Location: http://example.com/\r\n",HTML,HTML.length()));
        reject(response("200 OK","Transfer-Encoding: chunked\r\n",HTML,HTML.length()));
        reject(response("200 OK","Content-Length: 1\r\n",HTML,HTML.length()));
        reject(response("200 OK","",HTML,8193));
        reject(response("200 OK","",HTML,HTML.length()+1));
        for(String bad:new String[]{HTML.replace("Northern Circuit P4","Other"),HTML.replace("Connected","unknown"),HTML.replace("1 min 30 s","1 min 99 s"),HTML+"<dt>Flash</dt><dd>16 MiB</dd>",HTML.replace("32181 KiB","<script>bad</script>")}){
            reject(response("200 OK","",bad,bad.length()));
        }
        check(P4StatusClient.validateAddress("192.168.1.5").getPort()==80);
        for(String bad:new String[]{"192.168.1.5:81","example.com","8.8.8.8","127.0.0.1","192.168.1.5/other"}){
            try{P4StatusClient.validateAddress(bad);throw new AssertionError("accepted address");}catch(IllegalArgumentException expected){}
        }
        P4StatusClient cancelled=new P4StatusClient();cancelled.cancel();
        try{cancelled.fetch("192.168.1.5");throw new AssertionError("cancel failed");}catch(IOException expected){}
        System.out.println("PASS: native P4 status parser, local endpoint, and cancellation");
    }
}
