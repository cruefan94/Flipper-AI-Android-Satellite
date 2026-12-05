package com.flipperai.satellite;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native read-only P4 telemetry. Polls only while this Activity is visible. */
public final class P4NativeStatusActivity extends Activity {
    private static final String[] LABELS={"Wi-Fi","Uptime","Free heap","Free PSRAM","Chip revision","Flash"};
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final TextView[] values=new TextView[LABELS.length];
    private TextView status;
    private String address;
    private P4StatusClient request;
    private boolean visible=false, enabled=true;
    private long generation;
    private final Runnable refresh=()->poll();

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        address=getSharedPreferences("hardware_local_v1",MODE_PRIVATE).getString("p4","");
        LinearLayout page=SatelliteUi.scrollPage(this,"NORTHERN CIRCUIT P4","Native device telemetry • read-only");
        SatelliteUi.action(this,page,"‹  HARDWARE CONNECTIONS",()->finish());
        page.addView(SatelliteUi.text(this,"Address: "+address,14,SatelliteUi.MUTED,false));
        page.addView(SatelliteUi.text(this,"Local HTTP • unauthenticated. No commands or credentials sent.",14,SatelliteUi.AMBER,false));
        status=SatelliteUi.text(this,"Not connected",16,SatelliteUi.MUTED,true);page.addView(status);
        SatelliteUi.gap(this,page,10);
        SatelliteUi.primaryAction(this,page,"REFRESH / CONNECT",()->{enabled=true;poll();});
        SatelliteUi.action(this,page,"STOP AUTO REFRESH",()->{enabled=false;stop("Auto refresh stopped");});
        SatelliteUi.action(this,page,"SPEAKER VOLUME / MUTE",()->SatelliteUi.open(this,P4AudioActivity.class));
        for(int i=0;i<LABELS.length;i++){
            LinearLayout card=SatelliteUi.column(this);
            int padding=SatelliteUi.dp(this,14);
            card.setPadding(padding,padding,padding,padding);
            card.setBackground(SatelliteUi.panel(this,false));
            card.addView(SatelliteUi.text(this,LABELS[i],14,SatelliteUi.MUTED,false));
            values[i]=SatelliteUi.text(this,"—",21,SatelliteUi.WHITE,true);
            card.addView(values[i]);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.bottomMargin=SatelliteUi.dp(this,10);page.addView(card,lp);
        }
        page.addView(SatelliteUi.text(this,"Refreshes every 10 seconds while open. A failed request clears the displayed values.",14,SatelliteUi.MUTED,false));
    }
    @Override protected void onStart(){super.onStart();visible=true;if(enabled)poll();}
    @Override protected void onStop(){visible=false;stop("Paused");super.onStop();}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
    private void clear(){for(TextView v:values)v.setText("—");}
    private void stop(String message){
        generation++;ui.removeCallbacks(refresh);
        if(request!=null){request.cancel();request=null;}
        clear();status.setText(message);
    }
    private void poll(){
        if(!visible||!enabled||request!=null)return;
        ui.removeCallbacks(refresh);
        try{P4StatusClient.validateAddress(address);}
        catch(IllegalArgumentException e){clear();status.setText(e.getMessage());return;}
        final long token=++generation;
        final P4StatusClient client=new P4StatusClient();request=client;
        status.setText("Checking P4…");
        worker.execute(()->{
            String[] data=null;
            try{data=client.fetch(address);}catch(Exception ignored){}
            final String[] result=data;
            ui.post(()->{
                if(!visible||token!=generation||isFinishing()||isDestroyed())return;
                request=null;
                if(result==null){clear();status.setText("P4 unavailable • retrying");}
                else{
                    for(int i=0;i<values.length;i++)values[i].setText(result[i]);
                    status.setText("Status received • unauthenticated LAN");
                }
                if(enabled)ui.postDelayed(refresh,10000);
            });
        });
    }
}
