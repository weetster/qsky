package app.qsky.net;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Builds a trust manager that accepts the device's own root certificates
 * plus current roots bundled in {@code assets/certs/}.
 *
 * A BlackBerry 10.2.1 device's trust store dates from about 2014 and lacks
 * roots that Bluesky's certificates chain to today (ISRG Root X1, Amazon
 * Root CA 1, and others). Certificate checks stay fully on.
 */
public final class TrustRoots {

    static final String CERT_DIR = "certs";

    private TrustRoots() {
    }

    /** Names of the bundled root certificate files. */
    public static String[] bundledNames(Context context) throws IOException {
        return context.getAssets().list(CERT_DIR);
    }

    /** System roots plus bundled roots. */
    public static X509TrustManager systemPlusBundled(Context context)
            throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        int n = copySystemRoots(store);
        for (Certificate cert : loadBundled(context)) {
            store.setCertificateEntry("qsky-" + (n++), cert);
        }
        return fromKeyStore(store);
    }

    /** Only the device's own roots, as an unmodified app would see them. */
    public static X509TrustManager systemOnly() throws GeneralSecurityException {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);
        return firstX509(tmf.getTrustManagers());
    }

    static List<Certificate> loadBundled(Context context) throws IOException, GeneralSecurityException {
        AssetManager assets = context.getAssets();
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<Certificate> certs = new ArrayList<Certificate>();
        for (String name : assets.list(CERT_DIR)) {
            InputStream in = assets.open(CERT_DIR + "/" + name);
            try {
                certs.add(cf.generateCertificate(in));
            } finally {
                in.close();
            }
        }
        return certs;
    }

    private static int copySystemRoots(KeyStore into) throws GeneralSecurityException {
        int n = 0;
        try {
            KeyStore system = KeyStore.getInstance("AndroidCAStore");
            system.load(null, null);
            Enumeration<String> aliases = system.aliases();
            while (aliases.hasMoreElements()) {
                Certificate cert = system.getCertificate(aliases.nextElement());
                if (cert != null) {
                    into.setCertificateEntry("system-" + (n++), cert);
                }
            }
        } catch (IOException e) {
            // No readable system store: carry on with bundled roots only.
        }
        return n;
    }

    private static X509TrustManager fromKeyStore(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(store);
        return firstX509(tmf.getTrustManagers());
    }

    private static X509TrustManager firstX509(TrustManager[] managers) throws GeneralSecurityException {
        for (TrustManager tm : managers) {
            if (tm instanceof X509TrustManager) {
                return (X509TrustManager) tm;
            }
        }
        throw new GeneralSecurityException("No X509TrustManager available");
    }
}
