package com.flipperai.satellite;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** Dedicated TLS-pinned, authenticated, local-only audio interface. No automatic mutation retry. */
final class P4AudioClient {
    enum Action { STATUS, VOLUME, MUTE }
    private HttpsURLConnection active;
    private boolean cancelled;
    static URI endpoint(String address,Action action) {
        URI source=P4StatusClient.validateAddress(address);
        String path=action==Action.STATUS?"status":action==Action.VOLUME?"volume":"mute";
        return URI.create("https://"+source.getHost()+":8443/api/v1/audio/"+path);
    }
    static String token(String input) {
        if(input==null||!input.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Enter the 64-character pairing token from your P4.");
        return input;
    }
    static String payload(Action action,int volume,boolean muted) {
        if(action==Action.STATUS)return null;
        if(action==Action.MUTE)return "{\"muted\":"+muted+"}";
        if(volume<0||volume>100)throw new IllegalArgumentException("Volume must be 0–100.");
        return "{\"volume\":"+volume+"}";
    }
    void cancel() {
        HttpsURLConnection c;
        synchronized(this){cancelled=true;c=active;}
        if(c!=null)c.disconnect();
    }
    String request(String address,String fingerprint,String pairing,Action action,int volume,boolean muted)throws Exception{
        URI uri=endpoint(address,action);
        String pin=HardwareTls.normalize(fingerprint);
        String auth=token(pairing);
        String body=payload(action,volume,muted);
        ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
        HttpsURLConnection c=null;
        try{
            timer.schedule(this::cancel,8,TimeUnit.SECONDS);
            c=(HttpsURLConnection)uri.toURL().openConnection(java.net.Proxy.NO_PROXY);
            synchronized(this){
                if(cancelled)throw new IOException("Cancelled");
                active=c;
            }
            c.setSSLSocketFactory(HardwareTls.pinned(pin)); // default hostname verification stays enabled
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(4000);c.setReadTimeout(4000);c.setUseCaches(false);
            c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Authorization","Bearer "+auth);
            c.setRequestProperty("Connection","close");
            if(body!=null){
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type","application/json");
                c.setFixedLengthStreamingMode(bytes.length);
                try(java.io.OutputStream out=c.getOutputStream()){out.write(bytes);}
            }else c.setRequestMethod("GET");
            if(c.getResponseCode()!=200)throw new IOException("Audio endpoint unavailable or authorization rejected");
            String type=c.getContentType();
            if(type==null||!type.toLowerCase(Locale.ROOT).matches("application/json(?:\\s*;.*)?"))throw new IOException("Unexpected response");
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){
                byte[] buf=new byte[512];int n;
                while((n=in.read(buf))!=-1){
                    if(data.size()+n>2048)throw new IOException("Oversized response");
                    data.write(buf,0,n);
                }
            }
            synchronized(this){if(cancelled)throw new IOException("Cancelled");}
            return new String(data.toByteArray(),StandardCharsets.UTF_8);
        }finally{
            timer.shutdownNow();
            synchronized(this){active=null;}
            if(c!=null)c.disconnect();
        }
    }
}
