package app.qsky.atproto;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import app.qsky.util.Times;

/**
 * Writes to the user's repo: posts and replies, likes, reposts, and undoing
 * a like or repost. Blocking: call off the UI thread.
 */
public final class Posting {

    public static final String POST = "app.bsky.feed.post";
    public static final String LIKE = "app.bsky.feed.like";
    public static final String REPOST = "app.bsky.feed.repost";
    public static final String FOLLOW = "app.bsky.graph.follow";

    /** Where a reply goes: the post answered and the root of its thread. */
    public static final class ReplyRef {
        public final String parentUri;
        public final String parentCid;
        public final String rootUri;
        public final String rootCid;

        public ReplyRef(String parentUri, String parentCid, String rootUri, String rootCid) {
            this.parentUri = parentUri;
            this.parentCid = parentCid;
            this.rootUri = rootUri;
            this.rootCid = rootCid;
        }

        /** A reply to {@code item}: same root as it, or it if it's a root post. */
        public static ReplyRef to(FeedItem item) {
            boolean hasRoot = item.rootUri != null && item.rootCid != null;
            return new ReplyRef(item.uri, item.cid,
                    hasRoot ? item.rootUri : item.uri,
                    hasRoot ? item.rootCid : item.cid);
        }
    }

    /** Bluesky allows up to four pictures in a post. */
    public static final int MAX_IMAGES = 4;
    private static final String EMBED_IMAGES = "app.bsky.embed.images";

    /** A prepared JPEG to attach, with its alt text and size in pixels. */
    public static final class Image {
        public final File file;
        public final String alt;
        public final int width;
        public final int height;

        public Image(File file, String alt, int width, int height) {
            this.file = file;
            this.alt = alt == null ? "" : alt;
            this.width = width;
            this.height = height;
        }
    }

    /** Told (on the background thread) before each picture uploads. */
    public interface Progress {
        void uploading(int index, int count);
    }

    private final BskyClient client;

    public Posting(BskyClient client) {
        this.client = client;
    }

    /** Text the post would be rejected for, or null if its length is fine. */
    public static String checkLength(String text) {
        return checkLength(text, false);
    }

    /** As {@link #checkLength(String)}; a post with pictures may have no text. */
    public static String checkLength(String text, boolean hasImages) {
        if (text.trim().length() == 0 && !hasImages) {
            return "Write something first.";
        }
        int graphemes = RichText.graphemeLength(text);
        if (graphemes > RichText.MAX_GRAPHEMES) {
            return "Too long: " + graphemes + " of " + RichText.MAX_GRAPHEMES + " characters.";
        }
        if (RichText.utf8Length(text, 0, text.length()) > RichText.MAX_BYTES) {
            return "Too long for Bluesky (over " + RichText.MAX_BYTES + " bytes).";
        }
        return null;
    }

    /**
     * Creates a post, or a reply if {@code reply} isn't null. Mentions that
     * don't resolve to an account are posted as plain text. Returns the new
     * post's at:// URI.
     */
    public String publish(String text, ReplyRef reply) throws IOException {
        return publish(text, reply, Collections.<Image>emptyList(), null);
    }

    /**
     * As {@link #publish(String, ReplyRef)}, with up to four pictures. The
     * pictures upload first, one by one; the post is only created once they
     * have all gone up.
     */
    public String publish(String text, ReplyRef reply, List<Image> images, Progress progress)
            throws IOException {
        if (images.size() > MAX_IMAGES) {
            throw new IOException("At most " + MAX_IMAGES + " pictures per post.");
        }
        text = trimEnd(text);
        String problem = checkLength(text, !images.isEmpty());
        if (problem != null) {
            throw new IOException(problem);
        }
        List<RichText.Span> spans = RichText.detect(text);
        Map<String, String> dids = new HashMap<String, String>();
        for (String handle : RichText.mentionedHandles(spans)) {
            String did = client.resolveHandle(handle);
            if (did != null) {
                dids.put(handle, did);
            }
        }
        JSONArray uploaded = new JSONArray();
        for (int i = 0; i < images.size(); i++) {
            if (progress != null) {
                progress.uploading(i, images.size());
            }
            Image img = images.get(i);
            JSONObject blob = client.uploadBlob(readFile(img.file), "image/jpeg");
            try {
                JSONObject entry = new JSONObject();
                entry.put("image", blob);
                entry.put("alt", img.alt);
                if (img.width > 0 && img.height > 0) {
                    JSONObject ratio = new JSONObject();
                    ratio.put("width", img.width);
                    ratio.put("height", img.height);
                    entry.put("aspectRatio", ratio);
                }
                uploaded.put(entry);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
        try {
            JSONObject record = new JSONObject();
            record.put("$type", POST);
            record.put("text", text);
            record.put("createdAt", Times.nowIso());
            JSONArray facets = RichText.facets(text, spans, dids);
            if (facets.length() > 0) {
                record.put("facets", facets);
            }
            if (reply != null) {
                JSONObject r = new JSONObject();
                r.put("root", strongRef(reply.rootUri, reply.rootCid));
                r.put("parent", strongRef(reply.parentUri, reply.parentCid));
                record.put("reply", r);
            }
            if (uploaded.length() > 0) {
                JSONObject embed = new JSONObject();
                embed.put("$type", EMBED_IMAGES);
                embed.put("images", uploaded);
                record.put("embed", embed);
            }
            return client.createRecord(POST, record).optString("uri", "");
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Likes the post; returns the like record's URI (needed to undo it). */
    public String like(String uri, String cid) throws IOException {
        return subjectRecord(LIKE, uri, cid);
    }

    /** Reposts the post; returns the repost record's URI (needed to undo it). */
    public String repost(String uri, String cid) throws IOException {
        return subjectRecord(REPOST, uri, cid);
    }

    /** Follows the account; returns the follow record's URI (needed to unfollow). */
    public String follow(String did) throws IOException {
        if (did == null || !did.startsWith("did:")) {
            throw new IllegalArgumentException("Not a DID: " + did);
        }
        try {
            JSONObject record = new JSONObject();
            record.put("$type", FOLLOW);
            record.put("subject", did);
            record.put("createdAt", Times.nowIso());
            String created = client.createRecord(FOLLOW, record).optString("uri", "");
            if (created.length() == 0) {
                throw new IOException("The server didn't return the new record");
            }
            return created;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Deletes a like, repost or follow record by its URI. */
    public void undo(String recordUri) throws IOException {
        client.deleteRecord(recordUri);
    }

    private String subjectRecord(String collection, String uri, String cid) throws IOException {
        try {
            JSONObject record = new JSONObject();
            record.put("$type", collection);
            record.put("subject", strongRef(uri, cid));
            record.put("createdAt", Times.nowIso());
            String created = client.createRecord(collection, record).optString("uri", "");
            if (created.length() == 0) {
                throw new IOException("The server didn't return the new record");
            }
            return created;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject strongRef(String uri, String cid) throws JSONException {
        if (uri == null || uri.length() == 0 || cid == null || cid.length() == 0) {
            throw new IllegalArgumentException("Post reference is missing its URI or CID");
        }
        JSONObject o = new JSONObject();
        o.put("uri", uri);
        o.put("cid", cid);
        return o;
    }

    private static byte[] readFile(File file) throws IOException {
        long len = file.length();
        if (len <= 0 || len > 1000000) {
            throw new IOException("A picture is missing or too large to upload.");
        }
        byte[] data = new byte[(int) len];
        InputStream in = new FileInputStream(file);
        try {
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) {
                    throw new IOException("A picture file was cut short.");
                }
                off += n;
            }
        } finally {
            in.close();
        }
        return data;
    }

    private static String trimEnd(String s) {
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end);
    }
}
