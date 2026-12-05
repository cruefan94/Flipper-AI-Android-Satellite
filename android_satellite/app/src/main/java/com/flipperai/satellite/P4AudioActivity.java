package com.flipperai.satellite;

import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import org.json.JSONObject;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** User-initiated audio commands only, after authenticated readback. */
public final class P4AudioActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private EditText pin,token;
    private SeekBar volume;
    private TextView status,value,apply,mute,connect;
    private P4AudioClient pending;
    private String address,verifiedPin,verifiedToken;
    private boolean verified,muted,visible;
    private int generation;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        address=getSharedPreferences("hardware_local_v1",MODE_PRIVATE).getString("p4","");
        LinearLayout page=SatelliteUi.scrollPage(this,"P4 SPEAKER","Authenticated local volume and mute");
        SatelliteUi.action(this,page,"‹  P4 STATUS",()->finish());
        page.addView(SatelliteUi.text(this,"Board: "+address+" • HTTPS port 8443",14,SatelliteUi.WHITE,false));
        page.addView(SatelliteUi.text(this,"Requires the updated P4 audio firmware. Use the pairing details generated locally on your Acer. Token is not saved.",14,SatelliteUi.AMBER,false));
        pin=entry(page,"P4 certificate SHA-256 fingerprint",false);
        token=entry(page,"P4 pairing token",true);
        connect=SatelliteUi.primaryAction(this,page,"CONNECT / READ SPEAKER STATUS",()->send(P4AudioClient.Action.STATUS));
        status=SatelliteUi.text(this,"Not authenticated. Controls disabled.",15,SatelliteUi.MUTED,true);page.addView(status);
        value=SatelliteUi.text(this,"Volume —",20,SatelliteUi.WHITE,true);page.addView(value);
        volume=new SeekBar(this);volume.setMax(100);page.addView(volume);
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int p,boolean fromUser){if(fromUser)value.setText("Requested volume: "+p+"% (not applied)");}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        apply=SatelliteUi.action(this,page,"APPLY VOLUME",()->send(P4AudioClient.Action.VOLUME));
        mute=SatelliteUi.action(this,page,"MUTE / UNMUTE",()->send(P4AudioClient.Action.MUTE));
        page.addView(SatelliteUi.text(this,"Adjusting the slider does not send a command. Apply explicitly. Changes are confirmed by board readback; no automatic retries. Start at a low volume.",14,SatelliteUi.MUTED,false));
        controls(false);
    }
    private EditText entry(LinearLayout page,String hint,boolean secret){
        EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setSaveEnabled(false);
        e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setTextColor(SatelliteUi.WHITE);e.setHintTextColor(SatelliteUi.MUTED);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(secret?android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD:android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));page.addView(e);return e;
    }
    private void controls(boolean allowed){
        volume.setEnabled(allowed);apply.setEnabled(allowed);mute.setEnabled(allowed);
        apply.setAlpha(allowed?1f:.5f);mute.setAlpha(allowed?1f:.5f);
    }
    private void send(P4AudioClient.Action action){
        if(!visible||pending!=null)return;
        final String p,k;
        try{
            P4AudioClient.endpoint(address,action);
            p=HardwareTls.normalize(pin.getText().toString());k=P4AudioClient.token(token.getText().toString().trim());
        }catch(IllegalArgumentException e){verified=false;controls(false);status.setText(e.getMessage());return;}
        if(action!=P4AudioClient.Action.STATUS&&(!verified||!p.equals(verifiedPin)||!k.equals(verifiedToken))){
            verified=false;controls(false);status.setText("Read authenticated speaker status before changing volume.");return;
        }
        final int desired=volume.getProgress();final boolean desiredMute=!muted;
        final int epoch=++generation;final P4AudioClient client=new P4AudioClient();pending=client;controls(false);
        connect.setEnabled(false);pin.setEnabled(false);token.setEnabled(false);
        status.setText("Waiting for board readback…");
        worker.execute(()->{
            int actual=-1;boolean actualMute=false;boolean success=false;
            try{
                JSONObject j=new JSONObject(client.request(address,p,k,action,desired,desiredMute));
                Object raw=j.get("volume");
                if(!(raw instanceof Number))throw new IllegalArgumentException();
                double n=((Number)raw).doubleValue();
                if(!Boolean.TRUE.equals(j.get("ok"))||!Boolean.TRUE.equals(j.get("initialized"))||!(j.get("muted") instanceof Boolean)||n<0||n>100||n!=(int)n)throw new IllegalArgumentException();
                actual=(int)n;actualMute=j.getBoolean("muted");
                success=(action!=P4AudioClient.Action.VOLUME||actual==desired)&&(action!=P4AudioClient.Action.MUTE||actualMute==desiredMute);
            }catch(Exception ignored){}
            final int v=actual;final boolean b=actualMute,ok=success;
            runOnUiThread(()->{
                if(!visible||epoch!=generation||isDestroyed()||isFinishing())return;
                pending=null;connect.setEnabled(true);pin.setEnabled(true);token.setEnabled(true);
                verified=ok;verifiedPin=ok?p:null;verifiedToken=ok?k:null;controls(ok);
                if(ok){
                    muted=b;volume.setProgress(v);value.setText("Confirmed volume: "+v+"%");
                    mute.setText(muted?"UNMUTE":"MUTE");status.setText(muted?"Connected • muted":"Connected • speaker ready");
                }else{
                    value.setText("Volume —");mute.setText("MUTE / UNMUTE");
                    status.setText("Not confirmed. Check audio firmware and pairing, then read status again. Command may have reached board.");
                }
            });
        });
    }
    @Override protected void onStart(){super.onStart();visible=true;}
    @Override protected void onStop(){
        visible=false;generation++;if(pending!=null){pending.cancel();pending=null;}
        verified=false;verifiedPin=null;verifiedToken=null;token.setText("");controls(false);
        connect.setEnabled(true);pin.setEnabled(true);token.setEnabled(true);
        status.setText("Session cleared. Enter token and connect again.");value.setText("Volume —");super.onStop();
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
