package app.qsky.tlstest;

import android.content.Context;
import android.os.Build;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import okhttp3.Handshake;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import app.qsky.net.HttpClients;
import app.qsky.net.TrustRoots;

/**
 * Runs the HTTPS checks and writes a plain-text report line by line.
 *
 * Each TLS mode is tried against each Bluesky host QSky will need. Some
 * URLs (the PDS, the avatar on the CDN) are discovered from earlier
 * responses, so later steps are skipped until some mode gets that far.
 */
final class TlsProbe {

    interface Listener {
        void line(String text);
    }

    private static final String PROFILE_ACTOR = "bsky.app";

    private final Context context;
    private final Listener out;

    // Filled in by whichever mode first succeeds at the relevant step.
    private String did;
    private String avatarUrl;
    private String pdsUrl;

    TlsProbe(Context context, Listener out) {
        this.context = context.getApplicationContext();
        this.out = out;
    }

    void run() {
        deviceInfo();
        List<String> summary = new ArrayList<String>();
        for (HttpClients.Mode mode : HttpClients.Mode.values()) {
            summary.add(runMode(mode));
        }
        out.line("");
        out.line("== Summary");
        for (String s : summary) {
            out.line(s);
        }
        out.line("");
        out.line("Done. Press C to copy, S to share or W to save this report.");
    }

    private void deviceInfo() {
        out.line("== Device");
        out.line("Model:    " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")");
        out.line("Android:  " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        out.line("Kernel:   " + System.getProperty("os.version"));
        out.line("VM:       " + System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version"));
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        out.line("Clock:    " + utc.format(new Date()) + "  (must be correct for TLS)");

        out.line("");
        out.line("== Stock TLS");
        try {
            SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
            out.line("Provider:  " + s.getClass().getName());
            out.line("Supported: " + Arrays.toString(s.getSupportedProtocols()));
            out.line("Enabled:   " + Arrays.toString(s.getEnabledProtocols()));
            out.line("GCM ciphers supported: " + countGcm(s.getSupportedCipherSuites()));
            s.close();
        } catch (Throwable t) {
            out.line("Could not inspect: " + describe(t));
        }

        out.line("");
        out.line("== Conscrypt");
        if (HttpClients.conscrypt() != null) {
            out.line("Loaded OK: " + HttpClients.conscrypt().getName() + " " + HttpClients.conscrypt().getInfo());
        } else {
            out.line("NOT loaded: " + describe(HttpClients.conscryptError()));
        }

        out.line("");
        out.line("== Bundled roots");
        try {
            out.line(Arrays.toString(TrustRoots.bundledNames(context)));
        } catch (IOException e) {
            out.line("Could not list: " + describe(e));
        }
    }

    private String runMode(HttpClients.Mode mode) {
        out.line("");
        out.line("== Mode: " + mode.label);
        OkHttpClient client;
        try {
            client = HttpClients.build(context, mode);
        } catch (Throwable t) {
            out.line("  Setup failed: " + describe(t));
            return mode.label + ": setup failed";
        }

        int pass = 0;
        int tried = 0;

        // 1. AppView: public, unauthenticated reads.
        tried++;
        String body = fetch(client, "AppView", "https://public.api.bsky.app/xrpc/app.bsky.actor.getProfile?actor="
                + PROFILE_ACTOR);
        if (body != null) {
            pass++;
            try {
                JSONObject profile = new JSONObject(body);
                did = profile.optString("did", did);
                avatarUrl = profile.optString("avatar", avatarUrl);
                out.line("    handle=" + profile.optString("handle") + " did=" + did);
            } catch (Exception e) {
                out.line("    Bad JSON: " + describe(e));
            }
        }

        // 2. Entryway: where app-password login happens.
        tried++;
        body = fetch(client, "Entryway", "https://bsky.social/xrpc/com.atproto.server.describeServer");
        if (body != null) {
            pass++;
        }

        // 3. PLC directory: resolves a DID to the user's PDS.
        if (did != null && did.startsWith("did:plc:")) {
            tried++;
            body = fetch(client, "PLC", "https://plc.directory/" + did);
            if (body != null) {
                pass++;
                String pds = findPds(body);
                if (pds != null) {
                    pdsUrl = pds;
                    out.line("    pds=" + pdsUrl);
                }
            }
        } else {
            out.line("  PLC: skipped (no DID yet)");
        }

        // 4. The user's PDS: where logged-in requests go.
        if (pdsUrl != null) {
            tried++;
            if (fetch(client, "PDS", pdsUrl + "/xrpc/_health") != null) {
                pass++;
            }
        } else {
            out.line("  PDS: skipped (no PDS URL yet)");
        }

        // 5. CDN: avatars and images.
        if (avatarUrl != null && avatarUrl.length() > 0) {
            tried++;
            if (fetch(client, "CDN", avatarUrl) != null) {
                pass++;
            }
        } else {
            out.line("  CDN: skipped (no avatar URL yet)");
        }

        return mode.label + ": " + pass + "/" + tried + " passed";
    }

    /** GETs a URL and reports the result. Returns the body on HTTP 2xx, else null. */
    private String fetch(OkHttpClient client, String name, String url) {
        long start = System.currentTimeMillis();
        Response response = null;
        try {
            response = client.newCall(new Request.Builder().url(url).build()).execute();
            long ms = System.currentTimeMillis() - start;
            Handshake hs = response.handshake();
            String tls = hs == null ? "no TLS?" : hs.tlsVersion().javaName() + " " + hs.cipherSuite().javaName();
            byte[] bytes = response.body() == null ? new byte[0] : response.body().bytes();
            boolean ok = response.isSuccessful();
            out.line("  " + name + ": " + (ok ? "PASS" : "HTTP-FAIL") + " HTTP " + response.code()
                    + ", " + bytes.length + " bytes, " + ms + " ms");
            out.line("    " + tls);
            out.line("    " + url);
            return ok ? new String(bytes, "UTF-8") : null;
        } catch (Throwable t) {
            long ms = System.currentTimeMillis() - start;
            out.line("  " + name + ": FAIL after " + ms + " ms");
            out.line("    " + url);
            out.line("    " + describe(t));
            return null;
        } finally {
            if (response != null) {
                response.close();
            }
        }
    }

    private static String findPds(String didDocJson) {
        try {
            JSONArray services = new JSONObject(didDocJson).optJSONArray("service");
            if (services == null) {
                return null;
            }
            for (int i = 0; i < services.length(); i++) {
                JSONObject s = services.getJSONObject(i);
                if ("#atproto_pds".equals(s.optString("id"))) {
                    String endpoint = s.optString("serviceEndpoint", null);
                    if (endpoint != null && endpoint.endsWith("/")) {
                        endpoint = endpoint.substring(0, endpoint.length() - 1);
                    }
                    return endpoint;
                }
            }
        } catch (Exception e) {
            // Fall through.
        }
        return null;
    }

    private static int countGcm(String[] suites) {
        int n = 0;
        for (String s : suites) {
            if (s.contains("GCM")) {
                n++;
            }
        }
        return n;
    }

    /** Exception class and message, followed by up to four causes. */
    static String describe(Throwable t) {
        if (t == null) {
            return "(no error recorded)";
        }
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        while (t != null && depth < 5) {
            if (depth > 0) {
                sb.append("\n      caused by ");
            }
            sb.append(t.getClass().getName());
            if (t.getMessage() != null) {
                sb.append(": ").append(t.getMessage());
            }
            t = t.getCause();
            depth++;
        }
        return sb.toString();
    }
}
