package com.flipperai.satellite;
public final class HardwareAddressTest {
  public static void main(String[] args) {
    String[] valid={"192.168.1.5","10.0.0.1:8443","172.16.0.5","172.31.255.254:65535"};
    for(String s:valid) if(!HardwareAddress.statusPage(s,true).getPath().equals("/status"))throw new AssertionError(s);
    String[] invalid={"","8.8.8.8","127.0.0.1","169.254.1.1","172.32.0.1","192.168.01.1","192.168.1.256","192.168.1.1:0","192.168.1.1:65536","192.168.1.1/path","http://192.168.1.1","192.168.1.1@evil.com","192.168.1.1?x","192.168.1.1:80:81","::1","example.com"};
    for(String s:invalid) {try{HardwareAddress.statusPage(s,false);throw new AssertionError(s);}catch(IllegalArgumentException expected){}}
    if(!HardwareAddress.statusPage("192.168.1.4",false).toString().equals("http://192.168.1.4:80/"))throw new AssertionError();
    System.out.println("PASS: 21 address/URL cases");
  }
}
