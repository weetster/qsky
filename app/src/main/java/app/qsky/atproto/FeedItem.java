package app.qsky.atproto;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One post row, flattened to what the list shows: a timeline entry
 * (app.bsky.feed.defs#feedViewPost) or a post in a thread. Embeds are
 * summarised as text until images are supported.
 *
 * A row can also be a placeholder ("Post not found", "More replies") with
 * only {@link #text}, and {@link #uri} if opening it makes sense.
 *
 * The counts and the viewer's like/repost are mutable so the UI can show a
 * like or repost straight away (UI thread only).
 */
public final class FeedItem {

    /** at:// URI of the post. Empty for placeholders that can't be opened. */
    public final String uri;
    /** CID of the post version shown; likes, reposts and replies refer to it. */
    public final String cid;
    /** Root of the thread this post replies to, or null if it's not a reply. */
    public final String rootUri;
    public final String rootCid;
    public final String authorHandle;
    public final String authorName;
    public final String text;
    /** ISO 8601; indexedAt, since createdAt is client-supplied and can be anything. */
    public final String indexedAt;
    public int replyCount;
    public int repostCount;
    public int likeCount;
    /** URI of the user's like / repost record for this post, or null. */
    public String viewerLike;
    public String viewerRepost;
    /** The author's reply settings don't let the user reply. */
    public final boolean replyDisabled;
    /** Handle of the account that reposted it into the timeline, or null. */
    public final String repostedBy;
    /** Handle of the parent post's author if this is a reply ("" if unknown), or null. */
    public final String replyTo;
    /** Short description of images, link card or quote, or null. */
    public final String embedSummary;

    /** Thread rows: reply depth below the focused post (0 for it and its parents). */
    public final int depth;
    /** Thread rows: the post the thread was opened on. */
    public final boolean focused;
    /** A note rather than a post: only {@link #text} (and maybe {@link #uri}) is set. */
    public final boolean placeholder;

    private FeedItem(JSONObject post, String repostedBy, String replyTo, int depth, boolean focused) {
        if (post == null) {
            post = new JSONObject();
        }
        JSONObject author = obj(post, "author");
        JSONObject record = obj(post, "record");
        JSONObject viewer = obj(post, "viewer");
        JSONObject root = obj(obj(record, "reply"), "root");

        uri = post.optString("uri", "");
        cid = post.optString("cid", "");
        rootUri = root.optString("uri", null);
        rootCid = root.optString("cid", null);
        authorHandle = author.optString("handle", "?");
        authorName = author.optString("displayName", "").trim();
        text = record.optString("text", "");
        indexedAt = post.optString("indexedAt", record.optString("createdAt", ""));
        replyCount = post.optInt("replyCount", 0);
        repostCount = post.optInt("repostCount", 0);
        likeCount = post.optInt("likeCount", 0);
        viewerLike = viewer.optString("like", null);
        viewerRepost = viewer.optString("repost", null);
        replyDisabled = viewer.optBoolean("replyDisabled", false);
        this.repostedBy = repostedBy;
        this.replyTo = replyTo;
        embedSummary = summarizeEmbed(post.optJSONObject("embed"));
        this.depth = depth;
        this.focused = focused;
        placeholder = false;
    }

    private FeedItem(String note, String uri, int depth) {
        this.uri = uri != null ? uri : "";
        cid = "";
        rootUri = null;
        rootCid = null;
        authorHandle = "";
        authorName = "";
        text = note;
        indexedAt = "";
        replyCount = 0;
        repostCount = 0;
        likeCount = 0;
        replyDisabled = false;
        repostedBy = null;
        replyTo = null;
        embedSummary = null;
        this.depth = depth;
        focused = false;
        placeholder = true;
    }

    /** A timeline entry (feedViewPost: post, plus optional reason and reply). */
    public static FeedItem parse(JSONObject feedViewPost) {
        JSONObject post = feedViewPost.optJSONObject("post");

        String repostedBy = null;
        JSONObject reason = feedViewPost.optJSONObject("reason");
        if (reason != null && "app.bsky.feed.defs#reasonRepost".equals(reason.optString("$type"))) {
            repostedBy = obj(reason, "by").optString("handle", null);
        }

        String replyTo = null;
        JSONObject reply = feedViewPost.optJSONObject("reply");
        if (reply != null) {
            replyTo = obj(obj(reply, "parent"), "author").optString("handle", null);
        }
        if (replyTo == null && obj(post, "record").has("reply")) {
            replyTo = "";
        }
        return new FeedItem(post, repostedBy, replyTo, 0, false);
    }

    /** A post (postView) in a thread. {@code replyTo} is shown above it if not null. */
    public static FeedItem threadPost(JSONObject postView, String replyTo, int depth, boolean focused) {
        return new FeedItem(postView, null, replyTo, depth, focused);
    }

    /** A note row. {@code uri} is the post to open when it's chosen, or null. */
    public static FeedItem placeholder(String note, String uri, int depth) {
        return new FeedItem(note, uri, depth);
    }

    /** Whether choosing this row should open a thread. */
    public boolean canOpen() {
        return !focused && uri.length() > 0;
    }

    /** Whether this is a real post that can be liked, reposted or replied to. */
    public boolean isPost() {
        return !placeholder && uri.length() > 0 && cid.length() > 0;
    }

    /** Parses the "feed" array of a getTimeline/getAuthorFeed response. */
    public static List<FeedItem> parseFeed(JSONObject response) {
        List<FeedItem> out = new ArrayList<FeedItem>();
        JSONArray feed = response.optJSONArray("feed");
        if (feed != null) {
            for (int i = 0; i < feed.length(); i++) {
                JSONObject o = feed.optJSONObject(i);
                if (o != null) {
                    out.add(parse(o));
                }
            }
        }
        return out;
    }

    private static String summarizeEmbed(JSONObject embed) {
        if (embed == null) {
            return null;
        }
        String type = embed.optString("$type", "");
        if (type.startsWith("app.bsky.embed.images")) {
            int n = arrayLength(embed, "images");
            return n == 1 ? "[image]" : "[" + n + " images]";
        }
        if (type.startsWith("app.bsky.embed.video")) {
            return "[video]";
        }
        if (type.startsWith("app.bsky.embed.external")) {
            JSONObject ext = obj(embed, "external");
            String title = ext.optString("title", "").trim();
            String uri = ext.optString("uri", "");
            return "[link: " + (title.length() > 0 ? title : uri) + "]";
        }
        if (type.startsWith("app.bsky.embed.recordWithMedia")) {
            String media = summarizeEmbed(embed.optJSONObject("media"));
            String rec = summarizeEmbed(wrapRecord(embed.optJSONObject("record")));
            return join(media, rec);
        }
        if (type.startsWith("app.bsky.embed.record")) {
            return summarizeEmbed(wrapRecord(embed));
        }
        if ("quote".equals(type)) {
            JSONObject rec = obj(embed, "record");
            String recType = rec.optString("$type", "");
            if (recType.endsWith("#viewRecord")) {
                String who = obj(rec, "author").optString("handle", "?");
                String txt = obj(rec, "value").optString("text", "");
                if (txt.length() > 120) {
                    txt = txt.substring(0, 117) + "...";
                }
                return "[quote @" + who + ": " + txt + "]";
            }
            if (recType.endsWith("#viewNotFound") || recType.endsWith("#viewDetached")) {
                return "[quoted post unavailable]";
            }
            if (recType.endsWith("#viewBlocked")) {
                return "[quoted post blocked]";
            }
            if (recType.endsWith("#generatorView")) {
                return "[feed: " + rec.optString("displayName", "?") + "]";
            }
            if (recType.endsWith("#listView")) {
                return "[list: " + rec.optString("name", "?") + "]";
            }
            if (recType.endsWith("#starterPackViewBasic")) {
                return "[starter pack: " + obj(rec, "record").optString("name", "?") + "]";
            }
            return "[embedded record]";
        }
        return null;
    }

    /** Normalises the two shapes of record embeds to {"$type":"quote","record":...}. */
    private static JSONObject wrapRecord(JSONObject recordEmbed) {
        if (recordEmbed == null) {
            return null;
        }
        JSONObject w = new JSONObject();
        try {
            w.put("$type", "quote");
            w.put("record", obj(recordEmbed, "record"));
        } catch (org.json.JSONException ignored) {
            return null;
        }
        return w;
    }

    private static String join(String a, String b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + " " + b;
    }

    private static int arrayLength(JSONObject o, String key) {
        JSONArray a = o.optJSONArray(key);
        return a == null ? 0 : a.length();
    }

    static JSONObject obj(JSONObject o, String key) {
        JSONObject v = o == null ? null : o.optJSONObject(key);
        return v != null ? v : new JSONObject();
    }
}
