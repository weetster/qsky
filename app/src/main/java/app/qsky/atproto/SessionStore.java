package app.qsky.atproto;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Keeps the session in the app's private SharedPreferences (only this app
 * can read it). The password itself is never stored.
 */
public final class SessionStore {

    private static final String PREFS = "session";
    private static final String KEY_SESSION = "session";
    private static final String KEY_LAST_ID = "last_identifier";
    private static final String KEY_LAST_SERVER = "last_server";

    private final SharedPreferences prefs;

    public SessionStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public Session load() {
        String s = prefs.getString(KEY_SESSION, null);
        if (s == null) {
            return null;
        }
        try {
            return Session.fromJson(new JSONObject(s));
        } catch (JSONException e) {
            clear();
            return null;
        }
    }

    public void save(Session session) {
        try {
            prefs.edit().putString(KEY_SESSION, session.toJson().toString()).commit();
        } catch (JSONException e) {
            throw new IllegalStateException("Can't save session", e);
        }
    }

    public void clear() {
        prefs.edit().remove(KEY_SESSION).commit();
    }

    /** The identifier and server last used to log in, to prefill the form. */
    public String lastIdentifier() {
        return prefs.getString(KEY_LAST_ID, "");
    }

    public String lastServer() {
        return prefs.getString(KEY_LAST_SERVER, null);
    }

    public void saveLastLogin(String identifier, String server) {
        prefs.edit().putString(KEY_LAST_ID, identifier).putString(KEY_LAST_SERVER, server).commit();
    }
}
