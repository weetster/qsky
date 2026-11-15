package app.qsky.net;

import android.content.Context;

import java.security.Provider;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;

import org.conscrypt.Conscrypt;

/**
 * Builds OkHttp clients for each TLS setup QSky might use.
 *
 * The app itself uses only {@link #shared(Context)}: one Conscrypt client for
 * every request, API calls and images alike, so they all share TLS settings
 * and a connection pool.
 */
public final class HttpClients {

    /** The TLS setups the test app compares. */
    public enum Mode {
        /** Bundled Conscrypt TLS stack, with system and bundled roots. Expected to work. */
        CONSCRYPT("Conscrypt + bundled roots"),
        /** The device's own TLS stack with TLS 1.2 turned on, system and bundled roots. */
        STOCK_TLS12("Stock TLS 1.2 + bundled roots"),
        /** An unmodified OkHttp client: what a naive app gets. */
        STOCK_DEFAULT("Stock defaults");

        public final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    private static Provider conscrypt;
    private static OkHttpClient shared;
    private static Throwable conscryptError;

    private HttpClients() {
    }

    /**
     * Loads Conscrypt's native library once. Returns null if it can't load
     * on this device; see {@link #conscryptError()}.
     */
    public static synchronized Provider conscrypt() {
        if (conscrypt == null && conscryptError == null) {
            try {
                if (Conscrypt.isAvailable()) {
                    conscrypt = Conscrypt.newProvider();
                } else {
                    conscryptError = new IllegalStateException("Conscrypt.isAvailable() returned false");
                }
            } catch (Throwable t) {
                conscryptError = t;
            }
        }
        return conscrypt;
    }

    public static synchronized Throwable conscryptError() {
        return conscryptError;
    }

    /**
     * The app-wide client: Conscrypt + bundled roots. Built on first use,
     * which loads Conscrypt's native code, so call it off the UI thread.
     */
    public static synchronized OkHttpClient shared(Context context) throws Exception {
        if (shared == null) {
            shared = build(context.getApplicationContext(), Mode.CONSCRYPT).newBuilder()
                    // A dropped connection on an idle keep-alive is common on
                    // mobile networks; retry those once.
                    .retryOnConnectionFailure(true)
                    .build();
        }
        return shared;
    }

    public static OkHttpClient build(Context context, Mode mode) throws Exception {
        OkHttpClient.Builder b = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false);

        if (mode == Mode.STOCK_DEFAULT) {
            return b.build();
        }

        X509TrustManager tm = TrustRoots.systemPlusBundled(context);
        SSLContext ctx;
        if (mode == Mode.CONSCRYPT) {
            Provider p = conscrypt();
            if (p == null) {
                throw new IllegalStateException("Conscrypt unavailable", conscryptError());
            }
            ctx = SSLContext.getInstance("TLS", p);
        } else {
            ctx = SSLContext.getInstance("TLS");
        }
        ctx.init(null, new TrustManager[] {tm}, null);

        return b.sslSocketFactory(new Tls12SocketFactory(ctx.getSocketFactory()), tm)
                .connectionSpecs(Arrays.asList(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
                .build();
    }
}
