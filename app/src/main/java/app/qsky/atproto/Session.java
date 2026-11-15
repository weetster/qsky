package app.qsky.atproto;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A logged-in account: identity, tokens, and the PDS to send requests to. */
public final class Session {

    public final String did;
    public final String handle;
    public final String accessJwt;
    public final String refreshJwt;
    /** The account's PDS, from the didDoc; all authenticated calls go here. */
    public final String pdsUrl;

    public Session(String did, String handle, String accessJwt, String refreshJwt, String pdsUrl) {
        this.did = did;
        this.handle = handle;
        this.accessJwt = accessJwt;
        this.refreshJwt = refreshJwt;
        this.pdsUrl = pdsUrl;
    }

    /**
     * Reads a createSession / refreshSession response. The PDS comes from
     * the response's didDoc; if it has none, {@code fallbackPds} (the server
     * that answered) is used.
     */
    public static Session fromResponse(JSONObject json, String fallbackPds) throws JSONException {
        String did = json.getString("did");
        String pds = pdsFromDidDoc(json.optJSONObject("didDoc"), did);
        return new Session(
                did,
                json.optString("handle", did),
                json.getString("accessJwt"),
                json.getString("refreshJwt"),
                pds != null ? pds : fallbackPds);
    }

    /**
     * Finds the {@code #atproto_pds} service endpoint in a DID document.
     * Returns null if missing or not https.
     */
    static String pdsFromDidDoc(JSONObject didDoc, String did) {
        if (didDoc == null) {
            return null;
        }
        String docId = didDoc.optString("id", null);
        if (docId != null && !docId.equals(did)) {
            // A didDoc for some other identity: don't trust its endpoints.
            return null;
        }
        JSONArray services = didDoc.optJSONArray("service");
        if (services == null) {
            return null;
        }
        for (int i = 0; i < services.length(); i++) {
            JSONObject s = services.optJSONObject(i);
            if (s == null) {
                continue;
            }
            String id = s.optString("id", "");
            boolean isPds = id.equals("#atproto_pds") || id.equals(did + "#atproto_pds");
            if (isPds && "AtprotoPersonalDataServer".equals(s.optString("type"))) {
                String endpoint = s.optString("serviceEndpoint", null);
                if (endpoint != null && endpoint.startsWith("https://")) {
                    while (endpoint.endsWith("/")) {
                        endpoint = endpoint.substring(0, endpoint.length() - 1);
                    }
                    return endpoint;
                }
            }
        }
        return null;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("did", did);
        o.put("handle", handle);
        o.put("accessJwt", accessJwt);
        o.put("refreshJwt", refreshJwt);
        o.put("pdsUrl", pdsUrl);
        return o;
    }

    public static Session fromJson(JSONObject o) throws JSONException {
        return new Session(
                o.getString("did"),
                o.getString("handle"),
                o.getString("accessJwt"),
                o.getString("refreshJwt"),
                o.getString("pdsUrl"));
    }

    /** No tokens here, so this is safe to show or log. */
    @Override
    public String toString() {
        return "Session(" + handle + ", " + did + ", " + pdsUrl + ")";
    }
}
