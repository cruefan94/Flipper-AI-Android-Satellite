package com.flipperai.satellite;

import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Offline hardware request preparation. Never claims device state without a verified transport. */
public final class HardwareCenterActivity extends Activity {
  private TextView selection, preview;
  private HardwareBridgeRequest.Target selected=HardwareBridgeRequest.Target.P4;
  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    LinearLayout page=SatelliteUi.scrollPage(this,"HARDWARE CONTROL CENTER",
      "A52 touchscreen interface • Local request preview only");
    SatelliteUi.backHome(this,page);
    SatelliteUi.primaryAction(this,page,"LIVE P4 / PI STATUS",()->SatelliteUi.open(this,HardwareActivity.class));
    page.addView(SatelliteUi.text(this,
      "Transport not configured. No hardware commands are sent. Live status is unknown.",
      16,SatelliteUi.AMBER,true));
    SatelliteUi.sectionTitle(this,page,"SELECT HARDWARE");
    selection=SatelliteUi.text(this,"",16,SatelliteUi.WHITE,true);
    page.addView(selection);
    select(HardwareBridgeRequest.Target.P4);
    device(page,"ESP32-P4 + C6 • Waveshare Basic Kit",HardwareBridgeRequest.Target.P4);
    device(page,"Raspberry Pi 4B / Pironman",HardwareBridgeRequest.Target.PI);
    device(page,"Flipper Zero",HardwareBridgeRequest.Target.FLIPPER);
    device(page,"ESP32-WROOM-32",HardwareBridgeRequest.Target.WROOM32);
    device(page,"Arduino Uno",HardwareBridgeRequest.Target.UNO);
    device(page,"Termux companion",HardwareBridgeRequest.Target.TERMUX);
    SatelliteUi.sectionTitle(this,page,"READ-ONLY REQUEST PREVIEW");
    request(page,"Prepare connection ping",HardwareBridgeRequest.Action.PING);
    request(page,"Prepare device status",HardwareBridgeRequest.Action.STATUS);
    request(page,"Prepare capabilities",HardwareBridgeRequest.Action.CAPABILITIES);
    request(page,"Prepare hardware telemetry",HardwareBridgeRequest.Action.TELEMETRY);
    request(page,"Prepare P4 audio status",HardwareBridgeRequest.Action.AUDIO_STATUS);
    preview=SatelliteUi.text(this,"No request prepared.",14,SatelliteUi.MUTED,false);
    preview.setTextIsSelectable(true);
    page.addView(preview);
    SatelliteUi.sectionTitle(this,page,"FEATURES AWAITING VERIFIED DEVICE SUPPORT");
    page.addView(SatelliteUi.text(this,
      "Wi-Fi / USB-C transport, live telemetry, GPIO and motor control, audio playback, microSD files, approved scripts, firmware management and fullscreen mode. No radio scanner or unrestricted shell.",
      14,SatelliteUi.MUTED,false));
  }
  private void device(LinearLayout page,String name,HardwareBridgeRequest.Target target){
    SatelliteUi.action(this,page,name,()->select(target));
  }
  private void select(HardwareBridgeRequest.Target target){
    selected=target;
    selection.setText("Selected target: "+target.name()+" • connectivity unknown");
    if(preview!=null) preview.setText("No request prepared for this target.");
  }
  private void request(LinearLayout page,String title,HardwareBridgeRequest.Action action){
    SatelliteUi.action(this,page,title,()->{
      try {
        preview.setText("Prepared locally — NOT SENT\n"+HardwareBridgeRequest.create(selected,action));
      } catch(IllegalArgumentException ex){
        preview.setText("Unavailable: "+ex.getMessage());
      }
    });
  }
}
