package org.openpod.remote;

import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.Service;
import android.app.TaskStackListener;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.util.List;

public class OpenPodRemoteService extends Service implements RemoteServer.StateProvider {
    private static final String TAG = "OpenPodRemote";
    private static final String NSD_TYPE = "_androidtvremote2._tcp.";

    private PairingServer pairingServer;
    private RemoteServer remoteServer;
    private NsdManager nsdManager;
    private NsdManager.RegistrationListener nsdListener;
    private AudioManager audioManager;
    private PowerManager powerManager;
    private volatile String lastForegroundPkg = "";
    private boolean receiversRegistered;
    private boolean taskListenerRegistered;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || remoteServer == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_ON.equals(action)) {
                remoteServer.notifyScreenState(true);
            } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                remoteServer.notifyScreenState(false);
            } else if (AudioManager.VOLUME_CHANGED_ACTION.equals(action)
                    || AudioManager.STREAM_MUTE_CHANGED_ACTION.equals(action)) {
                remoteServer.notifyVolumeState(getVolumeLevel(), getVolumeMax(), isVolumeMuted());
            }
        }
    };

    private final TaskStackListener taskStackListener = new TaskStackListener() {
        @Override
        public void onTaskStackChanged() {
            String pkg = queryForegroundPackage();
            if (!pkg.isEmpty() && !pkg.equals(lastForegroundPkg)) {
                lastForegroundPkg = pkg;
                if (remoteServer != null) {
                    remoteServer.notifyForegroundApp(pkg);
                }
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        audioManager = getSystemService(AudioManager.class);
        powerManager = getSystemService(PowerManager.class);
        nsdManager = getSystemService(NsdManager.class);

        String deviceName = resolveDeviceName();
        String deviceMac = SelfSignedCertUtil.resolveDeviceMac();
        String safeName = deviceName.replace('/', ' ');
        String certCn = "atvremote/" + Build.DEVICE + "/" + Build.DEVICE + "/" + safeName + "/" + deviceMac;
        File baseDir = new File(createDeviceProtectedStorageContext().getFilesDir(), "remote_v2");
        SelfSignedCertUtil certUtil = new SelfSignedCertUtil(baseDir, certCn);

        remoteServer = new RemoteServer(this, certUtil, this);
        pairingServer = new PairingServer(this, certUtil, deviceName, clientCert -> {
            remoteServer.reloadPairedClients();
        });

        remoteServer.start();
        pairingServer.start();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(AudioManager.VOLUME_CHANGED_ACTION);
        filter.addAction(AudioManager.STREAM_MUTE_CHANGED_ACTION);
        registerReceiver(stateReceiver, filter, Context.RECEIVER_EXPORTED);
        receiversRegistered = true;

        try {
            ActivityTaskManager.getInstance().registerTaskStackListener(taskStackListener);
            taskListenerRegistered = true;
            lastForegroundPkg = queryForegroundPackage();
        } catch (Exception e) {
            Log.w(TAG, "Failed to register TaskStackListener", e);
        }

        registerNsd(deviceName, deviceMac);
        Log.i(TAG, "OpenPodRemoteService started as \"" + deviceName + "\" (" + deviceMac + ")");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterNsd();
        if (receiversRegistered) {
            try {
                unregisterReceiver(stateReceiver);
            } catch (Exception ignored) {
            }
            receiversRegistered = false;
        }
        if (taskListenerRegistered) {
            try {
                ActivityTaskManager.getInstance().unregisterTaskStackListener(taskStackListener);
            } catch (Exception ignored) {
            }
            taskListenerRegistered = false;
        }
        if (pairingServer != null) pairingServer.stop();
        if (remoteServer != null) remoteServer.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public String getForegroundPackage() {
        String pkg = queryForegroundPackage();
        if (!pkg.isEmpty()) lastForegroundPkg = pkg;
        return lastForegroundPkg;
    }

    @Override
    public boolean isScreenOn() {
        return powerManager != null && powerManager.isInteractive();
    }

    @Override
    public int getVolumeLevel() {
        return audioManager != null ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
    }

    @Override
    public int getVolumeMax() {
        return audioManager != null ? audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 15;
    }

    @Override
    public boolean isVolumeMuted() {
        return audioManager != null && audioManager.isStreamMute(AudioManager.STREAM_MUSIC);
    }

    private String queryForegroundPackage() {
        try {
            List<ActivityManager.RunningTaskInfo> tasks = ActivityTaskManager.getInstance().getTasks(1);
            if (tasks != null && !tasks.isEmpty() && tasks.get(0).topActivity != null) {
                return tasks.get(0).topActivity.getPackageName();
            }
        } catch (Exception e) {
            Log.w(TAG, "queryForegroundPackage failed: " + e.getMessage());
        }
        return "";
    }

    private String resolveDeviceName() {
        String name = Settings.Global.getString(getContentResolver(), Settings.Global.DEVICE_NAME);
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        return Build.MODEL != null && !Build.MODEL.isEmpty() ? Build.MODEL : "OpenPod SP8096";
    }

    private void registerNsd(String serviceName, String mac) {
        if (nsdManager == null) return;
        try {
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName(serviceName);
            info.setServiceType(NSD_TYPE);
            info.setPort(RemoteServer.PORT);
            info.setAttribute("bt", mac);
            nsdListener = new NsdManager.RegistrationListener() {
                @Override
                public void onServiceRegistered(NsdServiceInfo nsdInfo) {
                    Log.i(TAG, "NSD registered: " + nsdInfo.getServiceName() + " " + NSD_TYPE + " :" + RemoteServer.PORT);
                }
                @Override
                public void onRegistrationFailed(NsdServiceInfo nsdInfo, int errorCode) {
                    Log.w(TAG, "NSD registration failed: " + errorCode);
                }
                @Override
                public void onServiceUnregistered(NsdServiceInfo nsdInfo) {}
                @Override
                public void onUnregistrationFailed(NsdServiceInfo nsdInfo, int errorCode) {}
            };
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, nsdListener);
        } catch (Exception e) {
            Log.w(TAG, "NSD registration error", e);
        }
    }

    private void unregisterNsd() {
        if (nsdManager != null && nsdListener != null) {
            try {
                nsdManager.unregisterService(nsdListener);
            } catch (Exception ignored) {
            }
            nsdListener = null;
        }
    }
}
