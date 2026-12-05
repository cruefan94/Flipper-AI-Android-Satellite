package com.flipperai.satellite;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
/** Exact user-verified certificate pin for this gateway connection only. */
final class HardwareTls {
    static String normalize(String input) {
        String s=input.trim().replace(":","").toLowerCase(java.util.Locale.ROOT);
        if(!s.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Enter the Pi certificate SHA-256 fingerprint (64 hex digits).");
        return s;
    }
    static SSLSocketFactory pinned(String fingerprint) throws Exception {
        String pin=normalize(fingerprint);
        byte[] expected=new byte[32];
        for(int i=0;i<32;i++)expected[i]=(byte)Integer.parseInt(pin.substring(i*2,i*2+2),16);
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String auth) throws CertificateException {throw new CertificateException("Client certificates not supported");}
            public void checkServerTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                if(chain==null||chain.length==0)throw new CertificateException("Missing certificate");
                chain[0].checkValidity();
                try {
                    byte[] actual=MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    if(!MessageDigest.isEqual(expected,actual))throw new CertificateException("Certificate pin mismatch");
                }catch(java.security.NoSuchAlgorithmException e){throw new CertificateException(e);}
            }
        };
        SSLContext context=SSLContext.getInstance("TLS");
        context.init(null,new TrustManager[]{trust},new SecureRandom());
        return context.getSocketFactory();
    }
}
