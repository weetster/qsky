package app.qsky.atproto;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Session-aware Bluesky client. Logs in with an app password, sends
 * authenticated calls to the account's PDS (from the didDoc), and refreshes
 * the access token when the server says it has expired.
 *
 * Blocking: call off the UI thread.
 */
public final class BskyClient {

    /** The entryway used to log in unless the user names another server. */
    public static final String DEFAULT_SERVER = "https://bsky.social";

    private static final Pattern APP_PASSWORD =
            Pattern.compile("[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}");

    private final XrpcClient xrpc;
    private final SessionStore store;
    private Session session;

    public BskyClient(XrpcClient xrpc, SessionStore store) {
        this.xrpc = xrpc;
        this.store = store;
        this.session = store.load();
    }

    public synchronized Session session() {
        return session;
    }

    public synchronized boolean loggedIn() {
        return session != null;
    }

    /**
     * {@code com.atproto.server.createSession}. On success the session is
     * stored and returned. {@code authFactorToken} is the emailed sign-in
     * code, if the server asked for one; otherwise null.
     */
    public Session login(String server, String identifier, String password, String authFactorToken)
            throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("identifier", identifier);
            body.put("password", password);
            if (authFactorToken != null && authFactorToken.length() > 0) {
                body.put("authFactorToken", authFactorToken);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        JSONObject resp = xrpc.procedure(server, "com.atproto.server.createSession", body, null);
        Session s;
        try {
            s = Session.fromResponse(resp, server);
        } catch (JSONException e) {
            throw new IOException("Unexpected login response from " + server);
        }
        synchronized (this) {
            session = s;
            store.save(s);
            store.saveLastLogin(identifier, server);
        }
        return s;
    }

    /** Ends the session on the server (best effort) and forgets it locally. */
    public void logout() {
        Session s;
        synchronized (this) {
            s = session;
            session = null;
            store.clear();
        }
        if (s != null) {
            try {
                xrpc.procedure(s.pdsUrl, "com.atproto.server.deleteSession", null, s.refreshJwt);
            } catch (IOException ignored) {
                // Tokens are gone locally; the server side will expire.
            }
        }
    }

    /** Authenticated query (GET) to the PDS. */
    public JSONObject get(String nsid, Map<String, String> params) throws IOException {
        return call(nsid, params, null, false);
    }

    /** Authenticated procedure (POST) to the PDS. */
    public JSONObject post(String nsid, JSONObject body) throws IOException {
        return call(nsid, null, body, true);
    }

    // ---- Records in the user's own repo ----

    /**
     * {@code com.atproto.repo.createRecord} in the logged-in account's repo.
     * Returns the response ({@code uri} and {@code cid} of the new record).
     */
    public JSONObject createRecord(String collection, JSONObject record) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("repo", requireSession().did);
            body.put("collection", collection);
            body.put("record", record);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return post("com.atproto.repo.createRecord", body);
    }

    /** {@code com.atproto.repo.deleteRecord} for a record at {@code at://<own did>/<collection>/<rkey>}. */
    public void deleteRecord(String atUri) throws IOException {
        String[] parts = splitAtUri(atUri);
        Session s = requireSession();
        if (parts == null || !parts[0].equals(s.did)) {
            throw new IOException("Not a record in your repo: " + atUri);
        }
        JSONObject body = new JSONObject();
        try {
            body.put("repo", s.did);
            body.put("collection", parts[1]);
            body.put("rkey", parts[2]);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        post("com.atproto.repo.deleteRecord", body);
    }

    /**
     * {@code com.atproto.repo.uploadBlob}: uploads {@code data} to the PDS
     * and returns the blob reference to put in a record.
     */
    public JSONObject uploadBlob(byte[] data, String mimeType) throws IOException {
        final String nsid = "com.atproto.repo.uploadBlob";
        Session s = requireSession();
        JSONObject resp;
        try {
            resp = xrpc.upload(s.pdsUrl, nsid, data, mimeType, s.accessJwt);
        } catch (XrpcException e) {
            if (!isExpiredAccess(e)) {
                throw e;
            }
            s = refresh(s);
            resp = xrpc.upload(s.pdsUrl, nsid, data, mimeType, s.accessJwt);
        }
        JSONObject blob = resp.optJSONObject("blob");
        if (blob == null) {
            throw new IOException("The server didn't return the uploaded image");
        }
        return blob;
    }

    /**
     * {@code com.atproto.identity.resolveHandle}: the DID for a handle, or
     * null if the handle doesn't resolve.
     */
    public String resolveHandle(String handle) throws IOException {
        Map<String, String> q = new java.util.HashMap<String, String>();
        q.put("handle", handle);
        try {
            String did = get("com.atproto.identity.resolveHandle", q).optString("did", "");
            return did.startsWith("did:") ? did : null;
        } catch (XrpcException e) {
            if (e.status == 400 || e.status == 404) {
                return null;
            }
            throw e;
        }
    }

    /** "at://did/collection/rkey" -> {did, collection, rkey}, or null. */
    static String[] splitAtUri(String uri) {
        if (uri == null || !uri.startsWith("at://")) {
            return null;
        }
        String[] parts = uri.substring("at://".length()).split("/");
        if (parts.length != 3 || parts[0].length() == 0 || parts[1].length() == 0
                || parts[2].length() == 0) {
            return null;
        }
        return parts;
    }

    private JSONObject call(String nsid, Map<String, String> params, JSONObject body, boolean isPost)
            throws IOException {
        Session s = requireSession();
        try {
            return send(s, nsid, params, body, isPost);
        } catch (XrpcException e) {
            if (!isExpiredAccess(e)) {
                throw e;
            }
        }
        s = refresh(s);
        return send(s, nsid, params, body, isPost);
    }

    private JSONObject send(Session s, String nsid, Map<String, String> params, JSONObject body,
            boolean isPost) throws IOException {
        return isPost
                ? xrpc.procedure(s.pdsUrl, nsid, body, s.accessJwt)
                : xrpc.query(s.pdsUrl, nsid, params, s.accessJwt);
    }

    private synchronized Session requireSession() throws SessionExpiredException {
        if (session == null) {
            throw new SessionExpiredException("Not logged in");
        }
        return session;
    }

    /**
     * {@code com.atproto.server.refreshSession}. If another call already
     * refreshed {@code stale}, returns the newer session instead.
     */
    private synchronized Session refresh(Session stale) throws IOException {
        if (session == null) {
            throw new SessionExpiredException("Logged out");
        }
        if (session != stale) {
            return session;
        }
        JSONObject resp;
        try {
            resp = xrpc.procedure(stale.pdsUrl, "com.atproto.server.refreshSession", null,
                    stale.refreshJwt);
        } catch (XrpcException e) {
            if (e.status == 400 || e.status == 401) {
                // Refresh token expired or revoked (e.g. app password deleted).
                session = null;
                store.clear();
                throw new SessionExpiredException("Session expired. Please log in again.");
            }
            throw e;
        }
        try {
            session = Session.fromResponse(resp, stale.pdsUrl);
        } catch (JSONException e) {
            throw new IOException("Unexpected refresh response");
        }
        store.save(session);
        return session;
    }

    private static boolean isExpiredAccess(XrpcException e) {
        return e.is("ExpiredToken") || (e.status == 401 && !e.is("AuthFactorTokenRequired"));
    }

    // ---- Input helpers for the login form ----

    /** "bsky.social", "https://example.com/" -> "https://example.com". Null if unusable. */
    public static String normalizeServer(String input) {
        String s = input == null ? "" : input.trim();
        if (s.length() == 0) {
            return DEFAULT_SERVER;
        }
        if (s.startsWith("http://")) {
            return null; // Only https.
        }
        if (!s.startsWith("https://")) {
            s = "https://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.length() > "https://".length() && s.indexOf(' ') < 0 ? s : null;
    }

    /**
     * Trims, drops a leading "@", lowercases handles, and adds ".bsky.social"
     * to a bare name when logging in to bsky.social.
     */
    public static String normalizeIdentifier(String input, String server) {
        String s = input == null ? "" : input.trim();
        if (s.startsWith("@")) {
            s = s.substring(1);
        }
        if (s.startsWith("did:") || s.indexOf('@') >= 0) {
            return s; // DID or email: leave as typed.
        }
        s = s.toLowerCase(Locale.US);
        if (s.length() > 0 && s.indexOf('.') < 0 && DEFAULT_SERVER.equals(server)) {
            s = s + ".bsky.social";
        }
        return s;
    }

    /** App passwords look like "abcd-efgh-ijkl-mnop". */
    public static boolean looksLikeAppPassword(String password) {
        return password != null && APP_PASSWORD.matcher(password.trim()).matches();
    }
}
