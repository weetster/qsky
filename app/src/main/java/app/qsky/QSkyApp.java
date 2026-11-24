package app.qsky;

import android.app.Application;

import app.qsky.atproto.BskyClient;
import app.qsky.atproto.SessionStore;
import app.qsky.atproto.XrpcClient;
import app.qsky.net.HttpClients;
import app.qsky.util.ImageLoader;

/** Holds the one Bluesky client for the whole app. */
public class QSkyApp extends Application {

    private BskyClient client;

    /**
     * The app's Bluesky client. The first call loads Conscrypt and the root
     * certificates, so call it off the UI thread.
     */
    public synchronized BskyClient client() throws Exception {
        if (client == null) {
            client = new BskyClient(new XrpcClient(HttpClients.shared(this)), new SessionStore(this));
        }
        return client;
    }

    /** Whether a session is stored, without touching the network stack. */
    public boolean hasStoredSession() {
        return new SessionStore(this).load() != null;
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.get(this).trim(true);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE) {
            ImageLoader.get(this).trim(true);
        } else if (level >= TRIM_MEMORY_RUNNING_LOW) {
            ImageLoader.get(this).trim(false);
        }
    }

    public static QSkyApp get(android.content.Context context) {
        return (QSkyApp) context.getApplicationContext();
    }
}
