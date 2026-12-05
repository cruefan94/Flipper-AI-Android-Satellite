package com.flipperai.satellite;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Request-only subset of the shared v1 bridge draft. No transport or authorization. */
public final class HardwareBridgeRequest {
  private HardwareBridgeRequest() {}
  public enum Target {
    P4("p4"), PI("pi"), FLIPPER("flipper"), WROOM32("wroom32"), UNO("uno"), TERMUX("termux");
    final String wire;
    Target(String wire){this.wire=wire;}
  }
  public enum Action {
    PING("device.ping"), STATUS("device.status"), CAPABILITIES("device.capabilities"),
    TELEMETRY("telemetry.read"), AUDIO_STATUS("audio.status");
    final String wire;
    Action(String wire){this.wire=wire;}
  }
  public static String create(Target target, Action action) {
    return create(target, action, UUID.randomUUID().toString());
  }
  public static String create(Target target, Action action, String requestId) {
    if(target==null || action==null || requestId==null ||
       !requestId.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}"))
      throw new IllegalArgumentException("Invalid hardware request");
    if(action==Action.AUDIO_STATUS && target!=Target.P4)
      throw new IllegalArgumentException("Audio status requires P4");
    return "{\"version\":1,\"kind\":\"request\",\"request_id\":\""+requestId+
      "\",\"source\":\"android\",\"target\":\""+target.wire+
      "\",\"action\":\""+action.wire+"\",\"args\":{}}";
  }
  /** Two-byte big-endian framing for future authorized bridge adapters; NOT AI1 BLE. */
  public static byte[] frame(Target target, Action action, String requestId) {
    byte[] bytes=create(target,action,requestId).getBytes(StandardCharsets.UTF_8);
    if(bytes.length==0 || bytes.length>4096) throw new IllegalArgumentException("Invalid frame length");
    byte[] out=new byte[bytes.length+2];
    out[0]=(byte)(bytes.length>>>8); out[1]=(byte)bytes.length;
    System.arraycopy(bytes,0,out,2,bytes.length);
    return out;
  }
}
