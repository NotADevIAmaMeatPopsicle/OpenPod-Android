package org.openpod.remote;

import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Generates/loads a persistent self-signed RSA-2048 X.509v3 certificate using
 * only standard JDK crypto + minimal DER encoding (zero external dependencies),
 * and manages pinned client DER certificates for mTLS authentication.
 */
final class SelfSignedCertUtil {
    private static final String TAG = "OpenPodRemote";
    private static final String ALIAS = "openpod_remote_server";
    private static final char[] STORE_PASS = "openpod".toCharArray();

    private final File storeFile;
    private final File clientsDir;
    private final String expectedCn;
    private KeyStore serverKeyStore;
    private X509Certificate serverCert;

    SelfSignedCertUtil(File baseDir, String expectedCn) {
        this.storeFile = new File(baseDir, "server.p12");
        this.clientsDir = new File(baseDir, "paired_clients");
        this.expectedCn = expectedCn;
        if (!baseDir.exists()) baseDir.mkdirs();
        if (!clientsDir.exists()) clientsDir.mkdirs();
    }

    synchronized KeyStore getServerKeyStore() throws Exception {
        if (serverKeyStore != null) return serverKeyStore;
        KeyStore ks = KeyStore.getInstance("PKCS12");
        if (storeFile.isFile()) {
            try (FileInputStream fis = new FileInputStream(storeFile)) {
                ks.load(fis, STORE_PASS);
                Certificate c = ks.getCertificate(ALIAS);
                if (c instanceof X509Certificate) {
                    X509Certificate existing = (X509Certificate) c;
                    String existingCn = extractCn(existing);
                    if (expectedCn.equals(existingCn)) {
                        serverCert = existing;
                        serverKeyStore = ks;
                        return ks;
                    }
                    Log.i(TAG, "Server cert CN changed (\"" + existingCn + "\" -> \"" + expectedCn + "\"), regenerating");
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to load existing server.p12, regenerating", e);
            }
        }
        Log.i(TAG, "Generating new RSA-2048 self-signed certificate (CN=" + expectedCn + ")");
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();
        X509Certificate cert = generateSelfSignedCert(kp, expectedCn);
        ks.load(null, STORE_PASS);
        ks.setKeyEntry(ALIAS, kp.getPrivate(), STORE_PASS, new Certificate[]{cert});
        try (FileOutputStream fos = new FileOutputStream(storeFile)) {
            ks.store(fos, STORE_PASS);
        }
        serverCert = cert;
        serverKeyStore = ks;
        return ks;
    }

    char[] getStorePassword() {
        return STORE_PASS;
    }

    synchronized X509Certificate getServerCert() throws Exception {
        if (serverCert == null) getServerKeyStore();
        return serverCert;
    }

    synchronized void savePairedClient(X509Certificate clientCert) throws Exception {
        byte[] der = clientCert.getEncoded();
        String fp = sha256Hex(der);
        File out = new File(clientsDir, fp + ".der");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(der);
        }
        Log.i(TAG, "Saved paired client cert: " + fp.substring(0, 12));
    }

    synchronized Set<String> loadPairedFingerprints() {
        Set<String> fps = new HashSet<>();
        File[] files = clientsDir.listFiles((dir, name) -> name.endsWith(".der"));
        if (files == null) return fps;
        CertificateFactory cf;
        try {
            cf = CertificateFactory.getInstance("X.509");
        } catch (Exception e) {
            Log.e(TAG, "Cannot create X.509 CertificateFactory", e);
            return fps;
        }
        for (File f : files) {
            try (FileInputStream fis = new FileInputStream(f)) {
                X509Certificate cert = (X509Certificate) cf.generateCertificate(fis);
                fps.add(sha256Hex(cert.getEncoded()));
            } catch (Exception e) {
                Log.w(TAG, "Ignoring unreadable paired cert: " + f.getName(), e);
            }
        }
        return fps;
    }

    static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return toHexLower(md.digest(data));
    }

    static String toHexLower(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    static String toHexUpper(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format(Locale.US, "%02X", b & 0xFF));
        }
        return sb.toString();
    }

    /**
     * Converts a positive BigInteger to unsigned big-endian bytes matching
     * Python's int.to_bytes((bit_length + 7) // 8, 'big').
     */
    static byte[] unsignedBigEndian(BigInteger val) {
        byte[] raw = val.toByteArray();
        if (raw.length > 1 && raw[0] == 0x00) {
            byte[] stripped = new byte[raw.length - 1];
            System.arraycopy(raw, 1, stripped, 0, stripped.length);
            return stripped;
        }
        return raw;
    }

    static byte[] computePairingHash(X509Certificate clientCert, X509Certificate serverCert, byte[] nonce)
            throws Exception {
        RSAPublicKey cPub = (RSAPublicKey) clientCert.getPublicKey();
        RSAPublicKey sPub = (RSAPublicKey) serverCert.getPublicKey();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(unsignedBigEndian(cPub.getModulus()));
        md.update(unsignedBigEndian(cPub.getPublicExponent()));
        md.update(unsignedBigEndian(sPub.getModulus()));
        md.update(unsignedBigEndian(sPub.getPublicExponent()));
        md.update(nonce);
        return md.digest();
    }

    static String resolveDeviceMac() {
        String[] paths = {
                "/sys/class/net/eth0/address",
                "/persist/eth.txt",
                "/sys/class/net/wlan0/address",
        };
        for (String path : paths) {
            String mac = readValidMac(path);
            if (mac != null) return mac;
        }
        return "02:00:00:00:00:00";
    }

    private static String readValidMac(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            if (line == null) return null;
            String mac = line.trim().toUpperCase(Locale.US);
            if (!mac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}")) return null;
            if ("00:00:00:00:00:00".equals(mac) || "FF:FF:FF:FF:FF:FF".equals(mac)) return null;
            return mac;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String extractCn(X509Certificate cert) {
        String dn = cert.getSubjectX500Principal().getName();
        for (String part : dn.split(",")) {
            String trimmed = part.trim();
            if (trimmed.startsWith("CN=")) {
                return trimmed.substring(3);
            }
        }
        return "";
    }

    // --- Minimal DER X.509v3 self-signed certificate builder ---

    private static X509Certificate generateSelfSignedCert(KeyPair kp, String commonName) throws Exception {
        // OID 1.2.840.113549.1.1.11 (sha256WithRSAEncryption)
        byte[] sha256RsaAlgId = derSeq(
                derOid(new byte[]{0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B}),
                new byte[]{0x05, 0x00}
        );

        // Version [0] EXPLICIT INTEGER v3 (2)
        byte[] version = derTag(0xA0, derInt(BigInteger.valueOf(2)));

        // Random positive 64-bit serial number
        byte[] serialBytes = new byte[8];
        new SecureRandom().nextBytes(serialBytes);
        serialBytes[0] &= 0x7F;
        if (serialBytes[0] == 0) serialBytes[0] = 1;
        byte[] serial = derInt(new BigInteger(1, serialBytes));

        // Subject / Issuer: CN=<commonName> (OID 2.5.4.3)
        byte[] cnAttr = derSeq(
                derOid(new byte[]{0x55, 0x04, 0x03}),
                derUtf8String(commonName)
        );
        byte[] name = derSeq(derSet(cnAttr));

        // Validity: 2020-01-01 to 2045-01-01 (UTCTime)
        SimpleDateFormat fmt = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        Date notBefore = fmt.parse("200101000000Z");
        Date notAfter = fmt.parse("450101000000Z");
        byte[] validity = derSeq(
                derTag(0x17, fmt.format(notBefore).getBytes(StandardCharsets.US_ASCII)),
                derTag(0x17, fmt.format(notAfter).getBytes(StandardCharsets.US_ASCII))
        );

        // SubjectPublicKeyInfo (already DER-encoded by JDK)
        byte[] spki = kp.getPublic().getEncoded();

        // Extensions [3] EXPLICIT SEQUENCE { basicConstraints (critical) }
        byte[] basicConstraints = derSeq(
                derOid(new byte[]{0x55, 0x1D, 0x13}), // 2.5.29.19
                new byte[]{0x01, 0x01, (byte) 0xFF},  // critical = TRUE
                derOctetString(derSeq())              // CA:FALSE
        );
        byte[] extensions = derTag(0xA3, derSeq(basicConstraints));

        byte[] tbs = derSeq(version, serial, sha256RsaAlgId, name, validity, name, spki, extensions);

        PrivateKey priv = kp.getPrivate();
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(priv);
        sig.update(tbs);
        byte[] sigBytes = sig.sign();

        byte[] certDer = derSeq(tbs, sha256RsaAlgId, derBitString(sigBytes));
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        return (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));
    }

    private static byte[] derSeq(byte[]... parts) {
        return derTag(0x30, concat(parts));
    }

    private static byte[] derSet(byte[]... parts) {
        return derTag(0x31, concat(parts));
    }

    private static byte[] derOid(byte[] oidBytes) {
        return derTag(0x06, oidBytes);
    }

    private static byte[] derOctetString(byte[] data) {
        return derTag(0x04, data);
    }

    private static byte[] derUtf8String(String s) {
        return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derInt(BigInteger v) {
        return derTag(0x02, v.toByteArray());
    }

    private static byte[] derBitString(byte[] data) {
        byte[] body = new byte[data.length + 1];
        body[0] = 0; // 0 unused bits
        System.arraycopy(data, 0, body, 1, data.length);
        return derTag(0x03, body);
    }

    private static byte[] derTag(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 0x80) {
            out.write(len);
        } else {
            byte[] lenBytes = BigInteger.valueOf(len).toByteArray();
            int start = (lenBytes.length > 1 && lenBytes[0] == 0) ? 1 : 0;
            int num = lenBytes.length - start;
            out.write(0x80 | num);
            out.write(lenBytes, start, num);
        }
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }
}
