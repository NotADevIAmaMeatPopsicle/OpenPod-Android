package org.openpod.remote;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Android TV Remote Protocol v2 pairing server (Polo v2 over TLS, TCP 6467).
 */
final class PairingServer {
    static final int PORT = 6467;
    private static final String TAG = "OpenPodRemote";
    private static final int PROTO_VERSION = 2;
    private static final int STATUS_OK = 200;
    private static final int STATUS_ERROR = 400;
    private static final int STATUS_BAD_CONFIGURATION = 401;
    private static final int STATUS_BAD_SECRET = 402;
    private static final int ROLE_OUTPUT = 2;
    private static final int ENCODING_HEX = 3;

    interface OnPairedListener {
        void onClientPaired(X509Certificate clientCert);
    }

    private final Context context;
    private final SelfSignedCertUtil certUtil;
    private final String deviceName;
    private final OnPairedListener pairedListener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final SecureRandom random = new SecureRandom();
    private volatile boolean running;
    private SSLServerSocket serverSocket;

    PairingServer(Context context, SelfSignedCertUtil certUtil, String deviceName,
                  OnPairedListener pairedListener) {
        this.context = context;
        this.certUtil = certUtil;
        this.deviceName = deviceName;
        this.pairedListener = pairedListener;
    }

    void start() {
        if (running) return;
        running = true;
        executor.execute(this::acceptLoop);
    }

    void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        executor.shutdownNow();
    }

    private void acceptLoop() {
        try {
            SSLContext sslCtx = SSLContext.getInstance("TLS");
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(certUtil.getServerKeyStore(), certUtil.getStorePassword());
            // Pairing accepts any client certificate; authenticity is verified via PIN hash.
            TrustManager[] trustAll = new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                    if (chain == null || chain.length == 0) {
                        throw new CertificateException("Empty client certificate chain");
                    }
                }
                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                @Override
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            sslCtx.init(kmf.getKeyManagers(), trustAll, random);

            serverSocket = (SSLServerSocket) sslCtx.getServerSocketFactory().createServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress((InetAddress) null, PORT));
            serverSocket.setNeedClientAuth(true);
            Log.i(TAG, "PairingServer listening on TCP :" + PORT);

            while (running) {
                final SSLSocket sock = (SSLSocket) serverSocket.accept();
                executor.execute(() -> handleClient(sock));
            }
        } catch (Exception e) {
            if (running) {
                Log.e(TAG, "PairingServer error", e);
            }
        }
    }

    private void handleClient(SSLSocket sock) {
        boolean pinShown = false;
        String clientName = "Remote Client";
        byte[] expectedAlpha = null;
        try (SSLSocket s = sock) {
            s.setSoTimeout(95_000);
            s.startHandshake();
            Certificate[] peerCerts = s.getSession().getPeerCertificates();
            if (peerCerts.length == 0 || !(peerCerts[0] instanceof X509Certificate)) {
                Log.w(TAG, "Pairing client did not present X.509 certificate");
                return;
            }
            X509Certificate clientCert = (X509Certificate) peerCerts[0];
            X509Certificate serverCert = certUtil.getServerCert();
            String peerIp = s.getInetAddress().getHostAddress();
            Log.i(TAG, "Pairing session started from " + peerIp);

            PairingPinActivity.setCancelListener(() -> {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
            });

            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();

            while (running) {
                byte[] frame = ProtoWire.readDelimited(in);
                if (frame == null) break;
                List<ProtoWire.Field> fields = ProtoWire.parse(frame);

                if (ProtoWire.findFirst(fields, 10) != null) {
                    // pairing_request
                    List<ProtoWire.Field> req = ProtoWire.parse(ProtoWire.findFirst(fields, 10).bytes);
                    ProtoWire.Field cn = ProtoWire.findFirst(req, 2);
                    if (cn != null && !cn.asString().isEmpty()) {
                        clientName = cn.asString();
                    }
                    Log.i(TAG, "PairingRequest from client_name=\"" + clientName + "\" (" + peerIp + ")");
                    ProtoWire.Writer ack = new ProtoWire.Writer().writeString(1, deviceName);
                    sendOuter(out, STATUS_OK, 11, ack);

                } else if (ProtoWire.findFirst(fields, 20) != null) {
                    // options -> advertise HEX length 6, preferred OUTPUT role
                    ProtoWire.Writer enc = new ProtoWire.Writer()
                            .writeVarint(1, ENCODING_HEX)
                            .writeVarint(2, 6);
                    ProtoWire.Writer opts = new ProtoWire.Writer()
                            .writeMessage(2, enc)
                            .writeVarint(3, ROLE_OUTPUT);
                    sendOuter(out, STATUS_OK, 20, opts);

                } else if (ProtoWire.findFirst(fields, 30) != null) {
                    // configuration
                    List<ProtoWire.Field> cfg = ProtoWire.parse(ProtoWire.findFirst(fields, 30).bytes);
                    ProtoWire.Field encF = ProtoWire.findFirst(cfg, 1);
                    if (encF == null) {
                        sendOuter(out, STATUS_BAD_CONFIGURATION, 0, null);
                        return;
                    }
                    List<ProtoWire.Field> enc = ProtoWire.parse(encF.bytes);
                    ProtoWire.Field typeF = ProtoWire.findFirst(enc, 1);
                    ProtoWire.Field lenF = ProtoWire.findFirst(enc, 2);
                    if (typeF == null || lenF == null || typeF.varint != ENCODING_HEX || lenF.varint != 6) {
                        Log.w(TAG, "Unsupported pairing encoding requested");
                        sendOuter(out, STATUS_BAD_CONFIGURATION, 0, null);
                        return;
                    }

                    byte[] nonce = new byte[2];
                    random.nextBytes(nonce);
                    expectedAlpha = SelfSignedCertUtil.computePairingHash(clientCert, serverCert, nonce);
                    String pin = SelfSignedCertUtil.toHexUpper(new byte[]{expectedAlpha[0], nonce[0], nonce[1]});
                    Log.i(TAG, "Pairing PIN for \"" + clientName + "\": " + pin);

                    showPinDialog(clientName, pin);
                    pinShown = true;
                    sendOuter(out, STATUS_OK, 31, new ProtoWire.Writer());

                } else if (ProtoWire.findFirst(fields, 40) != null) {
                    // secret
                    if (expectedAlpha == null) {
                        sendOuter(out, STATUS_ERROR, 0, null);
                        return;
                    }
                    List<ProtoWire.Field> sec = ProtoWire.parse(ProtoWire.findFirst(fields, 40).bytes);
                    ProtoWire.Field secretF = ProtoWire.findFirst(sec, 1);
                    byte[] received = secretF != null ? secretF.bytes : null;
                    if (received != null && MessageDigest.isEqual(received, expectedAlpha)) {
                        certUtil.savePairedClient(clientCert);
                        pairedListener.onClientPaired(clientCert);
                        ProtoWire.Writer ack = new ProtoWire.Writer().writeBytes(1, expectedAlpha);
                        sendOuter(out, STATUS_OK, 41, ack);
                        final String pairedName = clientName;
                        mainHandler.post(() -> {
                            PairingPinActivity.dismissActive();
                            Toast.makeText(context, "Paired remote: " + pairedName, Toast.LENGTH_SHORT).show();
                        });
                        pinShown = false;
                        Log.i(TAG, "Pairing SUCCEEDED for \"" + clientName + "\"");
                        return;
                    } else {
                        Log.w(TAG, "Pairing secret mismatch for \"" + clientName + "\"");
                        sendOuter(out, STATUS_BAD_SECRET, 0, null);
                        return;
                    }
                } else {
                    Log.w(TAG, "Unknown pairing message received");
                    sendOuter(out, STATUS_ERROR, 0, null);
                    return;
                }
            }
        } catch (Exception e) {
            Log.i(TAG, "Pairing session ended: " + e.getMessage());
        } finally {
            PairingPinActivity.setCancelListener(null);
            if (pinShown) {
                mainHandler.post(PairingPinActivity::dismissActive);
            }
        }
    }

    private void showPinDialog(String clientName, String pin) {
        Intent intent = new Intent(context, PairingPinActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.putExtra(PairingPinActivity.EXTRA_CLIENT_NAME, clientName);
        intent.putExtra(PairingPinActivity.EXTRA_PIN, pin);
        context.startActivity(intent);
    }

    private static void sendOuter(OutputStream out, int status, int payloadField, ProtoWire.Writer payload)
            throws IOException {
        ProtoWire.Writer outer = new ProtoWire.Writer()
                .writeVarint(1, PROTO_VERSION)
                .writeVarint(2, status);
        if (payloadField > 0 && payload != null) {
            outer.writeMessage(payloadField, payload);
        }
        ProtoWire.writeDelimited(out, outer.toByteArray());
    }
}
