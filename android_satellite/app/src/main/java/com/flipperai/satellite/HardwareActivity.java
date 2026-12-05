package com.flipperai.satellite;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Read-only hardware access. Does not change existing BLE, model or cloud settings. */
public final class HardwareActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private SharedPreferences settings;
    private EditText p4,pi,pin;
    private TextView status;
    private boolean busy;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings=getSharedPreferences("hardware_local_v1", MODE_PRIVATE);
        LinearLayout page=SatelliteUi.scrollPage(this,"HARDWARE CONNECTIONS","Local network • read-only status");
        SatelliteUi.backHome(this,page);
        SatelliteUi.sectionTitle(this,page,"WAVESHARE ESP32-P4");
        p4=address(page,"P4 IP address",settings.getString("p4",""));
        page.addView(SatelliteUi.text(this,"Open the board's existing HTTP status page in your browser. No commands or credentials are sent.",14,SatelliteUi.MUTED,false));
        SatelliteUi.action(this,page,"OPEN P4 STATUS",()->openP4());
        SatelliteUi.sectionTitle(this,page,"RASPBERRY PI 4B");
        pi=address(page,"Pi IP address : HTTPS port",settings.getString("pi",""));
        page.addView(SatelliteUi.text(this,"Requires the read-only Pi gateway. Enter its certificate fingerprint printed on the Pi, not a fingerprint received over the network.",14,SatelliteUi.MUTED,false));
        pin=address(page,"Pi certificate SHA-256 fingerprint",settings.getString("pin",""));
        SatelliteUi.action(this,page,"REFRESH PI TELEMETRY",()->refreshPi());
        status=SatelliteUi.text(this,"Not checked in this session.",15,SatelliteUi.WHITE,false);
        status.setTextIsSelectable(true);page.addView(status);
        page.addView(SatelliteUi.text(this,"Speaker control, AI gateway and Pironman-specific sensors are not enabled in this version.",14,SatelliteUi.MUTED,false));
    }
    private EditText address(LinearLayout page,String hint,String value) {
        EditText e=new EditText(this); e.setSingleLine(true);e.setHint(hint);e.setText(value);
        e.setTextColor(SatelliteUi.WHITE);e.setHintTextColor(SatelliteUi.MUTED);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        page.addView(e); return e;
    }
    private void openP4() {
        try {
            String value=p4.getText().toString().trim(); URI u=HardwareAddress.statusPage(value,false);
            settings.edit().putString("p4",value).apply();
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u.toString())));
            status.setText("P4 page opened in browser. Connection not independently verified.");
        }catch(IllegalArgumentException e){status.setText(e.getMessage());}
        catch(android.content.ActivityNotFoundException e){status.setText("No browser available.");}
    }
    private void refreshPi() {
        if(busy)return;
        final URI u;
        final String fingerprint;
        String value=pi.getText().toString().trim();
        try{u=HardwareAddress.statusPage(value,true);fingerprint=HardwareTls.normalize(pin.getText().toString());}catch(IllegalArgumentException e){status.setText(e.getMessage());return;}
        settings.edit().putString("pi",value).putString("pin",fingerprint).apply();busy=true;status.setText("Checking Pi…");
        worker.execute(()->{
            String result; HttpsURLConnection c=null;
            try {
                c=(HttpsURLConnection)u.toURL().openConnection(java.net.Proxy.NO_PROXY);
                c.setSSLSocketFactory(HardwareTls.pinned(fingerprint));
                c.setInstanceFollowRedirects(false); c.setConnectTimeout(4000);c.setReadTimeout(4000);
                c.setUseCaches(false);c.setRequestProperty("Accept","application/json");
                if(c.getResponseCode()!=200)throw new java.io.IOException("Unexpected status");
                String type=c.getContentType();if(type==null||!type.toLowerCase(java.util.Locale.ROOT).startsWith("application/json"))throw new java.io.IOException("Unexpected content");
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()) {byte[] buf=new byte[1024];int n;while((n=in.read(buf))!=-1){if(data.size()+n>8192)throw new java.io.IOException("Too large");data.write(buf,0,n);}}
                JSONObject j=new JSONObject(new String(data.toByteArray(),StandardCharsets.UTF_8));
                if(!"ncs-pi-status-v1".equals(j.getString("protocol")))throw new java.io.IOException("Wrong protocol");
                long uptime=j.getLong("uptime_seconds"), memory=j.getLong("memory_available_kib");
                if(uptime<0||memory<0)throw new java.io.IOException("Invalid telemetry");
                result="Pi gateway reachable (TLS verified)\nUptime: "+uptime+" s\nAvailable memory: "+memory+" KiB";
                if(j.has("cpu_temp_c"))result+="\nCPU temperature: "+j.getDouble("cpu_temp_c")+" °C";
                JSONObject board=j.optJSONObject("p4");
                if(board!=null && "reachable".equals(board.optString("state"))) {
                    result+="\n\nP4 via Pi (LAN HTTP, not authenticated)";
                    for(String key:new String[]{"wifi","uptime","heap","psram","chip","flash"}) {
                        String field=board.getString(key);
                        if(field.length()>64 || field.matches("(?s).*[^ -~].*"))throw new java.io.IOException("Invalid P4 field");
                        result+="\n"+key+": "+field;
                    }
                } else result+="\n\nP4: "+(board!=null && "unavailable".equals(board.optString("state"))?"Unavailable":"Not configured on Pi");
            }catch(Exception e){result="Pi status unavailable. Check address, gateway and certificate fingerprint and IP certificate match.";}
            finally{if(c!=null)c.disconnect();}
            final String message=result;runOnUiThread(()->{busy=false;if(!isDestroyed()&&!isFinishing())status.setText(message);});
        });
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
