package org.openpod.remote;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Android TV Remote Protocol v2 control server (RemoteMessage protobuf over mTLS, TCP 6466).
 */
final class RemoteServer {
    static final int PORT = 6466;
    private static final String TAG = "OpenPodRemote";

    // Feature bitmask matching tronikos/androidtvremote2 RemoteProtocol.Feature:
    // PING(1) | KEY(2) | IME(4) | POWER(32) | VOLUME(64) | APP_LINK(512)
    private static final int SUPPORTED_FEATURES = 1 | 2 | 4 | 32 | 64 | 512;

    private static final int DIR_START_LONG = 1;
    private static final int DIR_END_LONG = 2;
    private static final int DIR_SHORT = 3;

    private static final long PING_INTERVAL_SEC = 5;
    private static final int MAX_MISSED_PINGS = 3;

    interface StateProvider {
        String getForegroundPackage();
        boolean isScreenOn();
        int getVolumeLevel();
        int getVolumeMax();
        boolean isVolumeMuted();
    }

    private final Context context;
    private final SelfSignedCertUtil certUtil;
    private final StateProvider stateProvider;
    private final InputManager inputManager;
    private final PowerManager powerManager;
    private final PackageManager packageManager;
    private final AudioManager audioManager;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final Set<ClientSession> sessions = new CopyOnWriteArraySet<>();
    private final AtomicInteger imeCounter = new AtomicInteger(1);

    private volatile boolean running;
    private volatile Set<String> pairedFingerprints;
    private SSLServerSocket serverSocket;

    RemoteServer(Context context, SelfSignedCertUtil certUtil, StateProvider stateProvider) {
        this.context = context;
        this.certUtil = certUtil;
        this.stateProvider = stateProvider;
        this.inputManager = context.getSystemService(InputManager.class);
        this.powerManager = context.getSystemService(PowerManager.class);
        this.packageManager = context.getPackageManager();
        this.audioManager = context.getSystemService(AudioManager.class);
        this.pairedFingerprints = certUtil.loadPairedFingerprints();
    }

    void reloadPairedClients() {
        this.pairedFingerprints = certUtil.loadPairedFingerprints();
        Log.i(TAG, "Reloaded paired client store (" + pairedFingerprints.size() + " client(s))");
    }

    void start() {
        if (running) return;
        running = true;
        executor.execute(this::acceptLoop);
    }

    void stop() {
        running = false;
        for (ClientSession s : sessions) {
            s.close();
        }
        sessions.clear();
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        scheduler.shutdownNow();
        executor.shutdownNow();
    }

    void notifyScreenState(boolean isOn) {
        byte[] msg = buildRemoteStart(isOn);
        broadcast(msg);
    }

    void notifyVolumeState(int level, int max, boolean muted) {
        byte[] msg = buildVolumeLevel(level, max, muted);
        broadcast(msg);
    }

    void notifyForegroundApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        byte[] msg = buildImeKeyInject(pkg, imeCounter.incrementAndGet());
        broadcast(msg);
    }

    private void broadcast(byte[] msg) {
        for (ClientSession s : sessions) {
            if (s.active) {
                s.sendSafe(msg);
            }
        }
    }

    private void acceptLoop() {
        try {
            SSLContext sslCtx = SSLContext.getInstance("TLS");
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(certUtil.getServerKeyStore(), certUtil.getStorePassword());
            TrustManager[] pinnedTrust = new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                    if (chain == null || chain.length == 0) {
                        throw new CertificateException("Missing client cert");
                    }
                    try {
                        String fp = SelfSignedCertUtil.sha256Hex(chain[0].getEncoded());
                        if (!pairedFingerprints.contains(fp)) {
                            throw new CertificateException("Unpaired client cert: " + fp.substring(0, 12));
                        }
                    } catch (CertificateException ce) {
                        throw ce;
                    } catch (Exception e) {
                        throw new CertificateException("Client cert verification failed", e);
                    }
                }
                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                @Override
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            sslCtx.init(kmf.getKeyManagers(), pinnedTrust, new SecureRandom());

            serverSocket = (SSLServerSocket) sslCtx.getServerSocketFactory().createServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress((InetAddress) null, PORT));
            serverSocket.setNeedClientAuth(true);
            Log.i(TAG, "RemoteServer listening on TCP :" + PORT + " (" + pairedFingerprints.size() + " paired)");

            while (running) {
                final SSLSocket sock = (SSLSocket) serverSocket.accept();
                executor.execute(() -> new ClientSession(sock).run());
            }
        } catch (Exception e) {
            if (running) {
                Log.e(TAG, "RemoteServer error", e);
            }
        }
    }

    private final class ClientSession {
        private final SSLSocket socket;
        private OutputStream out;
        private final AtomicInteger missedPings = new AtomicInteger(0);
        private final AtomicInteger pingSeq = new AtomicInteger(1);
        private final Map<Integer, Long> longPressDownTimes = new ConcurrentHashMap<>();
        private volatile boolean active;
        private ScheduledFuture<?> pingTask;

        ClientSession(SSLSocket socket) {
            this.socket = socket;
        }

        void run() {
            String peer = socket.getInetAddress().getHostAddress();
            int negotiatedFeatures = SUPPORTED_FEATURES;
            try (SSLSocket s = socket) {
                s.startHandshake();
                Certificate[] peerCerts = s.getSession().getPeerCertificates();
                if (peerCerts.length == 0) return;

                InputStream in = s.getInputStream();
                out = s.getOutputStream();
                sessions.add(this);
                Log.i(TAG, "Remote client connected from " + peer);

                // Step 1: advertise server capabilities
                send(buildConfigure(SUPPORTED_FEATURES));

                // Start 5s ping keepalive (androidtvremote2 disconnects after 16s of silence)
                pingTask = scheduler.scheduleAtFixedRate(() -> {
                    if (missedPings.incrementAndGet() > MAX_MISSED_PINGS) {
                        Log.i(TAG, "Closing stale remote client " + peer + " (missed pings)");
                        close();
                        return;
                    }
                    sendSafe(buildPingRequest(pingSeq.getAndIncrement()));
                }, PING_INTERVAL_SEC, PING_INTERVAL_SEC, TimeUnit.SECONDS);

                while (running && !s.isClosed()) {
                    byte[] frame = ProtoWire.readDelimited(in);
                    if (frame == null) break;
                    missedPings.set(0);
                    List<ProtoWire.Field> fields = ProtoWire.parse(frame);

                    ProtoWire.Field cfgF = ProtoWire.findFirst(fields, 1);
                    if (cfgF != null) {
                        List<ProtoWire.Field> cfg = ProtoWire.parse(cfgF.bytes);
                        ProtoWire.Field codeF = ProtoWire.findFirst(cfg, 1);
                        if (codeF != null && codeF.varint > 0) {
                            negotiatedFeatures = SUPPORTED_FEATURES & (int) codeF.varint;
                        }
                        send(buildSetActive(negotiatedFeatures));
                        continue;
                    }

                    if (ProtoWire.findFirst(fields, 2) != null) {
                        // Client confirmed remote_set_active -> push initial live state
                        active = true;
                        send(buildVolumeLevel(
                                stateProvider.getVolumeLevel(),
                                stateProvider.getVolumeMax(),
                                stateProvider.isVolumeMuted()));
                        String pkg = stateProvider.getForegroundPackage();
                        if (pkg != null && !pkg.isEmpty()) {
                            send(buildImeKeyInject(pkg, imeCounter.incrementAndGet()));
                        }
                        send(buildRemoteStart(stateProvider.isScreenOn()));
                        Log.i(TAG, "Remote session ACTIVE for " + peer + " (features=0x" + Integer.toHexString(negotiatedFeatures) + ")");
                        continue;
                    }

                    ProtoWire.Field pingReqF = ProtoWire.findFirst(fields, 8);
                    if (pingReqF != null) {
                        List<ProtoWire.Field> pr = ProtoWire.parse(pingReqF.bytes);
                        ProtoWire.Field v1 = ProtoWire.findFirst(pr, 1);
                        send(buildPingResponse(v1 != null ? (int) v1.varint : 0));
                        continue;
                    }

                    if (ProtoWire.findFirst(fields, 9) != null) {
                        // remote_ping_response: missedPings already reset above
                        continue;
                    }

                    ProtoWire.Field keyF = ProtoWire.findFirst(fields, 10);
                    if (keyF != null) {
                        handleKeyInject(keyF.bytes);
                        continue;
                    }

                    ProtoWire.Field batchEditF = ProtoWire.findFirst(fields, 21);
                    if (batchEditF != null) {
                        handleImeBatchEdit(batchEditF.bytes);
                        continue;
                    }

                    ProtoWire.Field appLinkF = ProtoWire.findFirst(fields, 90);
                    if (appLinkF != null) {
                        handleAppLink(appLinkF.bytes);
                    }
                }
            } catch (Exception e) {
                Log.i(TAG, "Remote client " + peer + " disconnected: " + e.getMessage());
            } finally {
                active = false;
                if (pingTask != null) pingTask.cancel(false);
                sessions.remove(this);
            }
        }

        private void handleKeyInject(byte[] data) throws IOException {
            List<ProtoWire.Field> fields = ProtoWire.parse(data);
            ProtoWire.Field kcF = ProtoWire.findFirst(fields, 1);
            ProtoWire.Field dirF = ProtoWire.findFirst(fields, 2);
            if (kcF == null) return;
            int keyCode = (int) kcF.varint;
            int direction = dirF != null ? (int) dirF.varint : DIR_SHORT;

            // Handle power/wake/sleep directly so suspended/asleep boxes wake reliably.
            if (keyCode == KeyEvent.KEYCODE_WAKEUP) {
                if (direction != DIR_END_LONG) wakeDevice();
                return;
            }
            if (keyCode == KeyEvent.KEYCODE_SLEEP) {
                if (direction != DIR_END_LONG) sleepDevice();
                return;
            }
            if (keyCode == KeyEvent.KEYCODE_POWER) {
                if (direction != DIR_END_LONG) {
                    if (powerManager != null && powerManager.isInteractive()) {
                        sleepDevice();
                    } else {
                        wakeDevice();
                    }
                }
                return;
            }

            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                    || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
                if (audioManager != null && direction != DIR_END_LONG) {
                    int adj = keyCode == KeyEvent.KEYCODE_VOLUME_UP ? AudioManager.ADJUST_RAISE
                            : (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ? AudioManager.ADJUST_LOWER
                            : AudioManager.ADJUST_TOGGLE_MUTE);
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, adj, AudioManager.FLAG_SHOW_UI);
                    return;
                }
            }

            long now = SystemClock.uptimeMillis();
            if (direction == DIR_START_LONG) {
                longPressDownTimes.put(keyCode, now);
                injectKey(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
            } else if (direction == DIR_END_LONG) {
                Long downTime = longPressDownTimes.remove(keyCode);
                long dt = downTime != null ? downTime : now;
                injectKey(dt, now, KeyEvent.ACTION_UP, keyCode, 0);
            } else {
                // SHORT tap
                injectKey(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
                injectKey(now, now, KeyEvent.ACTION_UP, keyCode, 0);
            }
        }

        private void handleImeBatchEdit(byte[] data) throws IOException {
            List<ProtoWire.Field> fields = ProtoWire.parse(data);
            for (ProtoWire.Field editF : ProtoWire.findAll(fields, 3)) {
                List<ProtoWire.Field> editFields = ProtoWire.parse(editF.bytes);
                ProtoWire.Field objF = ProtoWire.findFirst(editFields, 2);
                if (objF == null) continue;
                List<ProtoWire.Field> objFields = ProtoWire.parse(objF.bytes);
                ProtoWire.Field valF = ProtoWire.findFirst(objFields, 3);
                if (valF == null) continue;
                injectText(valF.asString());
            }
        }

        private void handleAppLink(byte[] data) throws IOException {
            List<ProtoWire.Field> fields = ProtoWire.parse(data);
            ProtoWire.Field linkF = ProtoWire.findFirst(fields, 1);
            if (linkF == null) return;
            String link = linkF.asString().trim();
            if (link.isEmpty()) return;
            Log.i(TAG, "Launching app link: " + link);
            try {
                Intent intent = null;
                if (link.startsWith("market://launch")) {
                    // androidtvremote2 / Home Assistant wrap package names as market://launch?id=<pkg>.
                    // On de-Googled TVs without Play Store (or with Aptoide TV claiming market://),
                    // launch the installed package directly instead of routing to an app store.
                    String pkg = Uri.parse(link).getQueryParameter("id");
                    if (pkg != null && !pkg.isEmpty()) {
                        intent = getLaunchIntent(pkg);
                        if (intent != null) {
                            Log.i(TAG, "Resolved market://launch to installed package: " + pkg);
                        }
                    }
                }
                if (intent == null) {
                    if (link.contains("://")) {
                        intent = new Intent(Intent.ACTION_VIEW, Uri.parse(link));
                    } else {
                        intent = getLaunchIntent(link);
                    }
                }
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(intent);
                } else {
                    Log.w(TAG, "No launch intent for: " + link);
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch " + link, e);
            }
        }

        private Intent getLaunchIntent(String pkg) {
            Intent intent = packageManager.getLeanbackLaunchIntentForPackage(pkg);
            if (intent == null) {
                intent = packageManager.getLaunchIntentForPackage(pkg);
            }
            return intent;
        }

        private void send(byte[] msg) throws IOException {
            if (out != null) {
                ProtoWire.writeDelimited(out, msg);
            }
        }

        void sendSafe(byte[] msg) {
            try {
                send(msg);
            } catch (IOException e) {
                close();
            }
        }

        void close() {
            active = false;
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void wakeDevice() {
        if (powerManager != null) {
            powerManager.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_WAKE_KEY,
                    "OpenPodRemote");
        }
    }

    private void sleepDevice() {
        if (powerManager != null) {
            powerManager.goToSleep(SystemClock.uptimeMillis(), PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
        }
    }

    private void injectKey(long downTime, long eventTime, int action, int keyCode, int metaState) {
        if (inputManager == null) return;
        KeyEvent ev = new KeyEvent(downTime, eventTime, action, keyCode, 0, metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_DPAD | InputDevice.SOURCE_KEYBOARD);
        inputManager.injectInputEvent(ev, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
    }

    private void injectText(String text) {
        if (inputManager == null || text == null || text.isEmpty()) return;
        KeyCharacterMap kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        KeyEvent[] events = kcm.getEvents(text.toCharArray());
        if (events == null) return;
        for (KeyEvent ev : events) {
            inputManager.injectInputEvent(ev, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
        }
    }

    // --- Protobuf message builders ---

    private static byte[] buildConfigure(int features) {
        ProtoWire.Writer info = new ProtoWire.Writer()
                .writeString(1, Build.MODEL)
                .writeString(2, Build.MANUFACTURER)
                .writeVarint(3, 1)
                .writeString(4, "1")
                .writeString(5, "org.openpod.remote")
                .writeString(6, "1.0.0");
        ProtoWire.Writer cfg = new ProtoWire.Writer()
                .writeVarint(1, features)
                .writeMessage(2, info);
        return new ProtoWire.Writer().writeMessage(1, cfg).toByteArray();
    }

    private static byte[] buildSetActive(int active) {
        ProtoWire.Writer sa = new ProtoWire.Writer().writeVarint(1, active);
        return new ProtoWire.Writer().writeMessage(2, sa).toByteArray();
    }

    private static byte[] buildPingRequest(int val1) {
        ProtoWire.Writer pr = new ProtoWire.Writer().writeVarint(1, val1);
        return new ProtoWire.Writer().writeMessage(8, pr).toByteArray();
    }

    private static byte[] buildPingResponse(int val1) {
        ProtoWire.Writer pr = new ProtoWire.Writer().writeVarint(1, val1);
        return new ProtoWire.Writer().writeMessage(9, pr).toByteArray();
    }

    private static byte[] buildRemoteStart(boolean started) {
        ProtoWire.Writer rs = new ProtoWire.Writer().writeBoolAlways(1, started);
        return new ProtoWire.Writer().writeMessage(40, rs).toByteArray();
    }

    private static byte[] buildVolumeLevel(int level, int max, boolean muted) {
        ProtoWire.Writer vl = new ProtoWire.Writer()
                .writeVarint(1, 1)
                .writeVarint(2, 2)
                .writeString(3, Build.MODEL)
                .writeVarint(4, 4)
                .writeVarint(5, 5)
                .writeVarint(6, max)
                .writeVarint(7, level)
                .writeBoolAlways(8, muted);
        return new ProtoWire.Writer().writeMessage(50, vl).toByteArray();
    }

    private static byte[] buildImeKeyInject(String pkg, int counter) {
        ProtoWire.Writer appInfo = new ProtoWire.Writer()
                .writeVarint(1, counter)
                .writeString(12, pkg);
        ProtoWire.Writer inject = new ProtoWire.Writer()
                .writeMessage(1, appInfo);
        return new ProtoWire.Writer().writeMessage(20, inject).toByteArray();
    }
}
