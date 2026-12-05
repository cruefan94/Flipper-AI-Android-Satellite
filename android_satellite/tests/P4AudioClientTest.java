package com.flipperai.satellite;
public final class P4AudioClientTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(P4AudioClient.endpoint("192.168.1.20",P4AudioClient.Action.STATUS).toString().equals("https://192.168.1.20:8443/api/v1/audio/status"));
        check(P4AudioClient.endpoint("10.0.0.1",P4AudioClient.Action.VOLUME).getPath().endsWith("/volume"));
        check(P4AudioClient.payload(P4AudioClient.Action.STATUS,0,false)==null);
        check(P4AudioClient.payload(P4AudioClient.Action.VOLUME,0,false).equals("{\"volume\":0}"));
        check(P4AudioClient.payload(P4AudioClient.Action.VOLUME,100,false).equals("{\"volume\":100}"));
        check(P4AudioClient.payload(P4AudioClient.Action.MUTE,0,true).equals("{\"muted\":true}"));
        check(P4AudioClient.payload(P4AudioClient.Action.MUTE,0,false).equals("{\"muted\":false}"));
        for(int i:new int[]{-1,101})try{P4AudioClient.payload(P4AudioClient.Action.VOLUME,i,false);throw new AssertionError();}catch(IllegalArgumentException expected){}
        for(String v:new String[]{"", "token", "a".repeat(63), "a".repeat(64)+"\n", "A".repeat(64)})try{P4AudioClient.token(v);throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(P4AudioClient.token("a".repeat(64)).length()==64);
        for(String v:new String[]{"8.8.8.8","localhost","192.168.1.20:81","192.168.1.20/path"})try{P4AudioClient.endpoint(v,P4AudioClient.Action.MUTE);throw new AssertionError();}catch(IllegalArgumentException expected){}
        System.out.println("PASS: P4 audio endpoint, payload and token validation");
    }
}
