package com.flipperai.satellite;
import java.nio.charset.StandardCharsets;
public final class HardwareBridgeRequestTest {
  private static void check(boolean ok){if(!ok)throw new AssertionError();}
  private static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException ok){return;}throw new AssertionError("accepted invalid request");}
  public static void main(String[] args){
    for(HardwareBridgeRequest.Target t:HardwareBridgeRequest.Target.values()){
      for(HardwareBridgeRequest.Action a:HardwareBridgeRequest.Action.values()){
        if(a==HardwareBridgeRequest.Action.AUDIO_STATUS && t!=HardwareBridgeRequest.Target.P4){
          reject(()->HardwareBridgeRequest.create(t,a,"test-1")); continue;
        }
        String json=HardwareBridgeRequest.create(t,a,"test-1");
        check(json.contains("\"source\":\"android\"")&&json.endsWith("\"args\":{}}"));
        byte[] frame=HardwareBridgeRequest.frame(t,a,"test-1");
        check(((frame[0]&255)*256+(frame[1]&255))==frame.length-2);
        check(new String(frame,2,frame.length-2,StandardCharsets.UTF_8).equals(json));
      }
    }
    reject(()->HardwareBridgeRequest.create(null,HardwareBridgeRequest.Action.PING,"test-1"));
    reject(()->HardwareBridgeRequest.create(HardwareBridgeRequest.Target.P4,null,"test-1"));
    reject(()->HardwareBridgeRequest.create(HardwareBridgeRequest.Target.P4,HardwareBridgeRequest.Action.PING,"bad\"id"));
    reject(()->HardwareBridgeRequest.create(HardwareBridgeRequest.Target.P4,HardwareBridgeRequest.Action.PING,null));
    System.out.println("Hardware bridge request tests passed");
  }
}
