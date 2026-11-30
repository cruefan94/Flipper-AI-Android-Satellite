package com.flipperai.satellite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import java.util.Objects;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Single process-owned GATT owner. Started in the foreground only after an
 * explicit Connect action, so leaving a screen never destroys BluetoothGatt.
 * A live MainActivity may attach as the AI1 message consumer; while it is
 * absent, incoming AI frames are discarded, never replayed to a new session.
 */
public final class BleConnectionService extends Service implements BleSatellite.Events {
  public static final String ACTION_KEEP="com.flipperai.satellite.action.BLE_KEEP";
  public static final String ACTION_DISCONNECT="com.flipperai.satellite.action.BLE_DISCONNECT";
  private static final String CHANNEL="flipper_ble_link_v1";
  private static final int NOTICE_ID=1203;
  public final class LocalBinder extends Binder {
    public BleConnectionService service(){return BleConnectionService.this;}
  }
  private final IBinder binder=new LocalBinder();
  private BleSatellite transport;
  private volatile BleSatellite.Events currentListener;
  private volatile String lastStatus="Flipper Bluetooth not connected";
  private boolean foreground;
  private final BleLinkHealth linkHealth=new BleLinkHealth();
  // The Android Service—not MainActivity—owns the entire AI1 handshake and
  // request worker. This allows Flipper ASK while users view another screen.
  private final ThreadPoolExecutor inferenceWorker=new ThreadPoolExecutor(
    1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(8));
  private BleAiRequestProcessor aiRequests;
  private BleAiRequestProcessor rpcAiRequests; // Stock Momentum RPC Phase 2 path
  private EmbeddedLlmEngine embedded;
  private LocalModelEngine loopback;
  private LocalModelEngine llama;
  private OfflineProviderSelector offline;
  private WorkerCloudEngine cloud;
  private volatile String loadedModelRevision="";


  @Override public void onCreate(){
    super.onCreate();
    transport=new BleSatellite(this,this);
    embedded=new EmbeddedLlmEngine(getCacheDir().getAbsolutePath());
    loopback=new LocalModelEngine();
    llama=new LocalModelEngine();
    cloud=new WorkerCloudEngine();
    boolean useLlama=LlamaCppSettings.enabled(this);
    offline=new OfflineProviderSelector(
      new EmbeddedOrLocalEngine(embedded,loopback),llama,useLlama);
    InferenceRouter router=new InferenceRouter(
      new OfflineModelOrDiagnostics(offline,new OfflineDiagnosticEngine()),cloud);
    aiRequests=new BleAiRequestProcessor(
      inferenceWorker,new SatelliteRequestHandler(router),
      new BleAiRequestProcessor.Link(){
        @Override public boolean isReady(){return transport!=null && transport.isReady();}
        @Override public int maxFrameBytes(){
          return transport==null?0:transport.maxFrameBytes();
        }
        @Override public boolean sendFrame(String response){
          return transport!=null && transport.send(response);
        }
        @Override public void replyRejected(){
          status("Custom AI1 reply was not accepted for Bluetooth transmission. Reconnect before retrying.");
        }
      },
      ()->{
        if(cloud!=null)cloud.revokeActive();
        if(loopback!=null)loopback.revokeActive();
        if(llama!=null)llama.revokeActive();
      });
    // The existing Android inference router is shared by both transports.
    // This worker remains Service-owned when MainActivity is no longer visible.
    // Stock Momentum RPC only becomes eligible after explicit AppStart,
    // successful ACK, APP_STARTED and the AI1 HELLO handshake.
    rpcAiRequests=new BleAiRequestProcessor(
      inferenceWorker,new SatelliteRequestHandler(router),
      new BleAiRequestProcessor.Link(){
        @Override public boolean isReady(){
          return transport!=null && transport.isStockRpcAiReady();
        }
        @Override public int maxFrameBytes(){return SatelliteProtocol.MAX_BYTES;}
        @Override public boolean sendFrame(String response){
          return transport!=null && transport.sendStockRpcAiFrame(response);
        }
        @Override public void replyRejected(){
          status("Stock RPC AI1 reply was not accepted for Bluetooth transmission. Reconnect before retrying.");
        }
      },
      ()->{
        if(cloud!=null)cloud.revokeActive();
        if(loopback!=null)loopback.revokeActive();
        if(llama!=null)llama.revokeActive();
      });
    refreshOfflineModels();
    NotificationManager manager=getSystemService(NotificationManager.class);
    if(manager!=null && Build.VERSION.SDK_INT>=26)
      manager.createNotificationChannel(new NotificationChannel(
        CHANNEL,"Flipper AI Bluetooth",NotificationManager.IMPORTANCE_LOW));
  }
  /**
   * Refresh a newly imported model without reloading its native inference
   * engine on the UI thread. Model selection never turns cloud on.
   */
  public void refreshOfflineModels(){
    BleAiRequestProcessor processor=aiRequests;
    if(processor==null)return;
    processor.submitModelRefresh(()->{
      try{
        File file=EmbeddedModelStore.modelFile(this);
        String revision=file.isFile() && file.length()>0
          ?file.length()+":"+file.lastModified():"not-installed";
        if(!revision.equals(loadedModelRevision)){
          if(EmbeddedModelStore.installed(this))
            embedded.configure(file.getAbsolutePath());
          else embedded.clear();
          loadedModelRevision=revision;
        }
        boolean preferLlama=LlamaCppSettings.enabled(this);
        if(preferLlama)LlamaCppSettings.configure(llama);
        else llama.clear();
        offline.selectLlama(preferLlama);
      }catch(Exception invalid){
        status("Flipper offline model unavailable. Check MODELS; local diagnostics remain.");
      }
    });
  }

  /** The normal Bluetooth connection remains alive across screen changes;
   * cloud authorization does not. Offline stays the safe background default. */
  private void setBothAiPolicies(InferenceRouter.Mode mode,boolean consent){
    if(aiRequests!=null)aiRequests.setPolicy(mode,consent);
    if(rpcAiRequests!=null)rpcAiRequests.setPolicy(mode,consent);
  }

  public void leaveAiSettingsScreen(){
    setBothAiPolicies(InferenceRouter.Mode.OFFLINE,false);
    if(cloud!=null)cloud.clear();
  }

  /** Only call from a visible UI that collected explicit per-session consent. */
  public void setVisibleAiPolicy(InferenceRouter.Mode mode,boolean consent){
    if(aiRequests==null || rpcAiRequests==null || mode==null)return;
    if(!consent || mode==InferenceRouter.Mode.OFFLINE){
      setBothAiPolicies(mode,false);
      if(cloud!=null)cloud.clear();
      return;
    }
    try{
      CloudCredentialStore.Credentials credentials=CloudCredentialStore.load(this);
      if(credentials==null)throw new IllegalStateException("Worker settings missing");
      cloud.configure(credentials.endpoint,credentials.token);
      setBothAiPolicies(mode,true);
    }catch(Exception missingOrInvalid){
      setBothAiPolicies(InferenceRouter.Mode.OFFLINE,false);
      cloud.clear();
      status("Flipper cloud AI is disabled. Configure and authorize the Worker first.");
    }
  }

  /** Explicitly selected localhost alternative; never changes cloud consent. */
  public void configureLoopback(String endpoint,String modelName){
    if(aiRequests!=null)aiRequests.submitModelRefresh(()->{
      try{loopback.configure(endpoint,modelName);}
      catch(Exception invalid){status("Flipper localhost model configuration rejected.");}
    });
  }
  public void disableLoopback(){
    if(aiRequests!=null)aiRequests.submitModelRefresh(loopback::clear);
  }

  @Override public IBinder onBind(Intent intent){return binder;}
  public BleSatellite transport(){return transport;}
  /** A redacted report for user-led physical BLE stability testing. */
  public String linkHealthReport(){
    return linkHealth.snapshot(SystemClock.elapsedRealtime()).report();
  }
  /** Track intentional device switches separately from unplanned link drops. */
  public void connectFromUser(BluetoothDevice chosen) {
    if(chosen==null || transport==null)return;
    linkHealth.userDisconnect(SystemClock.elapsedRealtime());
    // Switching devices is a new AI1 security boundary. Do not allow a
    // previous device's pending inference or cloud consent to survive it.
    if(aiRequests!=null)aiRequests.disconnected();
    if(rpcAiRequests!=null)rpcAiRequests.disconnected();
    transport.connect(chosen);
  }
  public void attach(BleSatellite.Events listener){
    currentListener=Objects.requireNonNull(listener);
    listener.status(lastStatus);
  }
  public void detach(BleSatellite.Events listener){
    if(currentListener==listener)currentListener=null;
  }
  private Notification notice(){
    Intent back=new Intent(this,MainActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    PendingIntent open=PendingIntent.getActivity(this,101,back,
      PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    Intent stop=new Intent(this,BleConnectionService.class).setAction(ACTION_DISCONNECT);
    PendingIntent disconnect=PendingIntent.getService(this,102,stop,
      PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    return new Notification.Builder(this,CHANNEL)
      .setSmallIcon(android.R.drawable.ic_dialog_info)
      .setContentTitle("Flipper AI Bluetooth")
      .setContentText(lastStatus)
      .setContentIntent(open)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .addAction(new Notification.Action.Builder(
        android.R.drawable.ic_menu_close_clear_cancel,"Disconnect",disconnect).build())
      .build();
  }
  @Override public int onStartCommand(Intent intent,int flags,int startId){
    String action=intent==null?"":intent.getAction();
    if(ACTION_DISCONNECT.equals(action)){
      stopFromUser();
      return START_NOT_STICKY;
    }
    if(ACTION_KEEP.equals(action)){
      try{
        // Must be started by a foreground user gesture, not automatically on boot.
        startForeground(NOTICE_ID,notice());
        foreground=true;
      }catch(SecurityException | IllegalStateException denied){
        foreground=false;
        status("Android did not allow background BLE retention; keep the app open");
        stopSelf(startId);
      }
    }
    return START_NOT_STICKY; // Never resurrect a disconnected session after process death.
  }
  public void stopFromUser(){
    linkHealth.userDisconnect(SystemClock.elapsedRealtime());
    // Revoke AI1 requests and opt-in cloud consent before GATT teardown.
    // A missing or delayed transport status callback must not retain consent.
    if(aiRequests!=null)aiRequests.disconnected();
    if(rpcAiRequests!=null)rpcAiRequests.disconnected();
    if(transport!=null)transport.manualDisconnect();
    if(foreground){stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;}
    stopSelf();
  }
  @Override public void onDestroy(){
    linkHealth.userDisconnect(SystemClock.elapsedRealtime());
    foreground=false;
    currentListener=null;
    if(aiRequests!=null)aiRequests.close();
    if(rpcAiRequests!=null)rpcAiRequests.close();
    if(transport!=null)transport.close();
    // FutureTask cancellation does not immediately remove queued tasks.
    // Purge them before scheduling native model cleanup on the same worker.
    inferenceWorker.purge();
    // Close native LiteRT resources after any cancelled worker jobs return.
    try{
      inferenceWorker.execute(()->{
        if(embedded!=null)embedded.clear();
        if(cloud!=null)cloud.clear();
        if(loopback!=null)loopback.clear();
        if(llama!=null)llama.clear();
      });
    }catch(java.util.concurrent.RejectedExecutionException ignored){}
    inferenceWorker.shutdown();
    super.onDestroy();
  }
  @Override public void status(String message){
    lastStatus=message;
    // A GATT transition invalidates previous HELLO/request IDs and in-flight
    // inference even when no Activity has been attached for hours.
    if(aiRequests!=null){
      BleAiStatusPolicy.Transition transition=BleAiStatusPolicy.classify(message);
      if(transition==BleAiStatusPolicy.Transition.INVALIDATE){
        aiRequests.disconnected();
        if(rpcAiRequests!=null)rpcAiRequests.disconnected();
      }else if(transition==BleAiStatusPolicy.Transition.READY &&
               transport!=null && transport.isReady()){
        aiRequests.resetLink();
      }
    }
    long now=SystemClock.elapsedRealtime();
    if(BleAiStatusPolicy.isRecoveryAttempt(message))
      linkHealth.recoveryAttempt();
    if(BleAiStatusPolicy.isUnexpectedDisconnect(message))
      linkHealth.unexpectedDisconnect(now);
    // Never count lookalike status prefixes as a verified AI1/RPC channel.
    BleAiStatusPolicy.Channel verifiedChannel=BleAiStatusPolicy.verifiedChannel(message);
    if(verifiedChannel!=BleAiStatusPolicy.Channel.NONE && transport!=null){
      try {
        BluetoothDevice confirmed=transport.confirmedBondedDevice();
        if(confirmed!=null){
          linkHealth.verified(now,verifiedChannel==BleAiStatusPolicy.Channel.CUSTOM_AI1
            ?BleLinkHealth.Channel.CUSTOM_AI1:BleLinkHealth.Channel.STOCK_RPC);
          RecentFlipperStore.remember(this,confirmed);
        }
      }catch(SecurityException | IllegalStateException ignored){}
    }
    BleSatellite.Events listener=currentListener;
    if(listener!=null)listener.status(message);
    if(foreground){
      NotificationManager manager=getSystemService(NotificationManager.class);
      if(manager!=null && (verifiedChannel!=BleAiStatusPolicy.Channel.NONE
          || BleAiStatusPolicy.isUnexpectedDisconnect(message)
          || BleAiStatusPolicy.isRecoveryAttempt(message)
          || BleAiStatusPolicy.classify(message)==BleAiStatusPolicy.Transition.INVALIDATE))
        manager.notify(NOTICE_ID,notice());
    }
  }
  @Override public void device(BluetoothDevice device,String advertisedName){
    BleSatellite.Events listener=currentListener;
    if(listener!=null)listener.device(device,advertisedName);
  }
  @Override public void received(String frame){
    // Dedicated custom GATT channel, if present on an experimental firmware.
    if(aiRequests==null || transport==null || !transport.isReady())return;
    if(!aiRequests.receive(frame))
      status("Custom AI BLE request dropped: AI worker unavailable.");
  }

  @Override public void stockRpcAiStarted(){
    // Launch was explicitly requested from Android and confirmed by Momentum
    // AppStart ACK + APP_STARTED. The Flipper's own HELLO is processed next.
    if(rpcAiRequests!=null)rpcAiRequests.resetLink();
  }

  @Override public void stockRpcAiFrame(String frame){
    if(rpcAiRequests==null || transport==null ||
       !transport.isStockRpcAiReady())return;
    if(!rpcAiRequests.receive(frame))
      status("Stock RPC AI1 request dropped: Android worker unavailable.");
  }

  @Override public void stockRpcAiClosed(String reason){
    // Cancel stale work, revoke cloud consent and refuse cross-device answers.
    if(rpcAiRequests!=null)rpcAiRequests.disconnected();
  }
}
