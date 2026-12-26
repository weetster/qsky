package app.qsky.atproto;

import java.io.IOException;
import java.util.Map;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Bare XRPC over HTTP: GET for queries, POST JSON for procedures, at
 * {@code <service>/xrpc/<nsid>}. Knows nothing about sessions; callers pass
 * the bearer token. Blocking: call off the UI thread.
 *
 * Never logs requests or responses, since they carry tokens and passwords.
 */
public final class XrpcClient {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    /** Largest JSON response we'll read into memory. */
    private static final long MAX_BODY = 4L * 1024 * 1024;

    private final OkHttpClient http;

    public XrpcClient(OkHttpClient http) {
        this.http = http;
    }

    /** GET {@code nsid} with query parameters (null values are skipped). */
    public JSONObject query(String service, String nsid, Map<String, String> params, String bearer)
            throws IOException {
        HttpUrl.Builder url = xrpcUrl(service, nsid).newBuilder();
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                if (e.getValue() != null) {
                    url.addQueryParameter(e.getKey(), e.getValue());
                }
            }
        }
        Request.Builder rb = new Request.Builder().url(url.build()).get();
        return execute(rb, bearer);
    }

    /** POST {@code nsid} with a JSON body (or an empty body if null). */
    public JSONObject procedure(String service, String nsid, JSONObject body, String bearer)
            throws IOException {
        RequestBody rbody = body != null
                ? RequestBody.create(JSON, body.toString())
                : RequestBody.create(null, new byte[0]);
        Request.Builder rb = new Request.Builder().url(xrpcUrl(service, nsid)).post(rbody);
        return execute(rb, bearer);
    }

    /** POST {@code nsid} with raw bytes as the body (for uploadBlob). */
    public JSONObject upload(String service, String nsid, byte[] data, String contentType,
            String bearer) throws IOException {
        RequestBody rbody = RequestBody.create(MediaType.parse(contentType), data);
        Request.Builder rb = new Request.Builder().url(xrpcUrl(service, nsid)).post(rbody);
        return execute(rb, bearer);
    }

    private static HttpUrl xrpcUrl(String service, String nsid) throws IOException {
        HttpUrl base = HttpUrl.parse(service);
        if (base == null || !base.isHttps()) {
            throw new IOException("Not an https URL: " + service);
        }
        return base.newBuilder().encodedPath("/xrpc/" + nsid).build();
    }

    private JSONObject execute(Request.Builder rb, String bearer) throws IOException {
        rb.header("Accept", "application/json");
        if (bearer != null) {
            rb.header("Authorization", "Bearer " + bearer);
        }
        Response resp = http.newCall(rb.build()).execute();
        try {
            String text = readBody(resp.body());
            if (resp.isSuccessful()) {
                if (text.length() == 0) {
                    return new JSONObject();
                }
                try {
                    return new JSONObject(text);
                } catch (JSONException e) {
                    throw new IOException("Bad JSON from server (HTTP " + resp.code() + ")");
                }
            }
            String error = null;
            String message = null;
            try {
                JSONObject err = new JSONObject(text);
                error = err.optString("error", null);
                message = err.optString("message", null);
            } catch (JSONException ignored) {
                // Not an XRPC error body (proxy page, etc.).
            }
            throw new XrpcException(resp.code(), error, message);
        } finally {
            resp.close();
        }
    }

    private static String readBody(ResponseBody body) throws IOException {
        if (body == null) {
            return "";
        }
        if (body.contentLength() > MAX_BODY) {
            throw new IOException("Response too large: " + body.contentLength() + " bytes");
        }
        return body.string();
    }
}
