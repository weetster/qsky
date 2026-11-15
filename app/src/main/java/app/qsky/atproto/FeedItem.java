package app.qsky.atproto;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One timeline entry (app.bsky.feed.defs#feedViewPost), flattened to what
 * the list shows. Embeds are summarised as text until images are supported.
 */
public final class FeedItem {

    public final String uri;
    public final String authorHandle;
    public final String authorName;
    public final String text;
    /** ISO 8601; indexedAt, since createdAt is client-supplied and can be anything. */
    public final String indexedAt;
    public final int replyCount;
    public final int repostCount;
    public final int likeCount;
    /** Handle of the account that reposted it into the timeline, or null. */
    public final String repostedBy;
    /** Handle of the parent post's author if this is a reply, or null. */
    public final String replyTo;
    /** Short description of images, link card or quote, or null. */
    public final String embedSummary;

    private FeedItem(JSONObject feedViewPost) {
        JSONObject post = feedViewPost.optJSONObject("post");
        if (post == null) {
            post = new JSONObject();
        }
        JSONObject author = obj(post, "author");
        JSONObject record = obj(post, "record");

        uri = post.optString("uri", "");
        authorHandle = author.optString("handle", "?");
        authorName = author.optString("displayName", "").trim();
        text = record.optString("text", "");
        indexedAt = post.optString("indexedAt", record.optString("createdAt", ""));
        replyCount = post.optInt("replyCount", 0);
        repostCount = post.optInt("repostCount", 0);
        likeCount = post.optInt("likeCount", 0);

        JSONObject reason = feedViewPost.optJSONObject("reason");
        if (reason != null && "app.bsky.feed.defs#reasonRepost".equals(reason.optString("$type"))) {
            repostedBy = obj(reason, "by").optString("handle", null);
        } else {
            repostedBy = null;
        }

        JSONObject reply = feedViewPost.optJSONObject("reply");
        String parentAuthor = null;
        if (reply != null) {
            parentAuthor = obj(obj(reply, "parent"), "author").optString("handle", null);
        }
        if (parentAuthor == null && record.has("reply")) {
            parentAuthor = "";
        }
        replyTo = parentAuthor;

        embedSummary = summarizeEmbed(post.optJSONObject("embed"));
    }

    public static FeedItem parse(JSONObject feedViewPost) {
        return new FeedItem(feedViewPost);
    }

    /** Parses the "feed" array of a getTimeline/getAuthorFeed response. */
    public static List<FeedItem> parseFeed(JSONObject response) {
        List<FeedItem> out = new ArrayList<FeedItem>();
        JSONArray feed = response.optJSONArray("feed");
        if (feed != null) {
            for (int i = 0; i < feed.length(); i++) {
                JSONObject o = feed.optJSONObject(i);
                if (o != null) {
                    out.add(new FeedItem(o));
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

    private static JSONObject obj(JSONObject o, String key) {
        JSONObject v = o == null ? null : o.optJSONObject(key);
        return v != null ? v : new JSONObject();
    }
}
