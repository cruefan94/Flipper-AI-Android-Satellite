package com.flipperai.satellite;
import java.net.URI;
import java.net.URISyntaxException;
/** Explicit local hardware addresses only. No arbitrary URL, DNS or redirect. */
final class HardwareAddress {
    static URI statusPage(String input, boolean tls) {
        String s = input == null ? "" : input.trim();
        String[] parts = s.split(":", -1);
        if (parts.length > 2 || !isPrivateIpv4(parts[0]))
            throw new IllegalArgumentException("Enter a private IPv4 address, optionally followed by :port.");
        int port = tls ? 443 : 80;
        if (parts.length == 2) {
            if (!parts[1].matches("[0-9]{1,5}")) throw new IllegalArgumentException("Invalid port.");
            port = Integer.parseInt(parts[1]);
            if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid port.");
        }
        try { return new URI(tls ? "https" : "http", null, parts[0], port, tls ? "/status" : "/", null, null); }
        catch (URISyntaxException e) { throw new IllegalArgumentException("Invalid address."); }
    }
    static boolean isPrivateIpv4(String s) {
        String[] p=s.split("\\.",-1);
        if(p.length!=4)return false;
        int[] n=new int[4];
        for(int i=0;i<4;i++) {
            if(!p[i].matches("0|[1-9][0-9]{0,2}")) return false;
            n[i]=Integer.parseInt(p[i]); if(n[i]>255)return false;
        }
        return n[0]==10 || (n[0]==172 && n[1]>=16 && n[1]<=31) || (n[0]==192 && n[1]==168);
    }
}
