package app.qsky.atproto;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One post row, flattened to what the list shows: a timeline entry
 * (app.bsky.feed.defs#feedViewPost) or a post in a thread. Pictures, link
 * cards and quotes are in {@link #embed}.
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
    /** The author's DID ("" for placeholders); opens their profile. */
    public final String authorDid;
    public final String authorHandle;
    public final String authorName;
    public final String text;
    /** Mentions (DIDs), links and tags in {@link #text}, from the record's facets. Never null. */
    public final List<RichText.Span> spans;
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
    /** Pinned to the top of its author's profile (author feeds with pins only). */
    public final boolean pinned;
    /** Handle of the parent post's author if this is a reply ("" if unknown), or null. */
    public final String replyTo;
    /** Pictures, video poster, link card and quoted post. Never null. */
    public final PostEmbed embed;

    /** Thread rows: reply depth below the focused post (0 for it and its parents). */
    public final int depth;
    /** Thread rows: the post the thread was opened on. */
    public final boolean focused;
    /** A note rather than a post: only {@link #text} (and maybe {@link #uri}) is set. */
    public final boolean placeholder;

    private FeedItem(JSONObject post, String repostedBy, boolean pinned, String replyTo, int depth,
            boolean focused) {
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
        authorDid = author.optString("did", "");
        authorHandle = author.optString("handle", "?");
        authorName = author.optString("displayName", "").trim();
        text = record.optString("text", "");
        spans = RichText.fromFacets(text, record.optJSONArray("facets"));
        indexedAt = post.optString("indexedAt", record.optString("createdAt", ""));
        replyCount = post.optInt("replyCount", 0);
        repostCount = post.optInt("repostCount", 0);
        likeCount = post.optInt("likeCount", 0);
        viewerLike = viewer.optString("like", null);
        viewerRepost = viewer.optString("repost", null);
        replyDisabled = viewer.optBoolean("replyDisabled", false);
        this.repostedBy = repostedBy;
        this.pinned = pinned;
        this.replyTo = replyTo;
        embed = PostEmbed.parse(post.optJSONObject("embed"));
        this.depth = depth;
        this.focused = focused;
        placeholder = false;
    }

    private FeedItem(String note, String uri, int depth) {
        this.uri = uri != null ? uri : "";
        cid = "";
        rootUri = null;
        rootCid = null;
        authorDid = "";
        authorHandle = "";
        authorName = "";
        text = note;
        spans = new ArrayList<RichText.Span>();
        indexedAt = "";
        replyCount = 0;
        repostCount = 0;
        likeCount = 0;
        replyDisabled = false;
        repostedBy = null;
        pinned = false;
        replyTo = null;
        embed = PostEmbed.NONE;
        this.depth = depth;
        focused = false;
        placeholder = true;
    }

    /** A timeline entry (feedViewPost: post, plus optional reason and reply). */
    public static FeedItem parse(JSONObject feedViewPost) {
        JSONObject post = feedViewPost.optJSONObject("post");

        String repostedBy = null;
        boolean pinned = false;
        JSONObject reason = feedViewPost.optJSONObject("reason");
        String reasonType = reason != null ? reason.optString("$type") : "";
        if ("app.bsky.feed.defs#reasonRepost".equals(reasonType)) {
            repostedBy = obj(reason, "by").optString("handle", null);
        } else if ("app.bsky.feed.defs#reasonPin".equals(reasonType)) {
            pinned = true;
        }

        String replyTo = null;
        JSONObject reply = feedViewPost.optJSONObject("reply");
        if (reply != null) {
            replyTo = obj(obj(reply, "parent"), "author").optString("handle", null);
        }
        if (replyTo == null && obj(post, "record").has("reply")) {
            replyTo = "";
        }
        return new FeedItem(post, repostedBy, pinned, replyTo, 0, false);
    }

    /** A post (postView) in a thread. {@code replyTo} is shown above it if not null. */
    public static FeedItem threadPost(JSONObject postView, String replyTo, int depth, boolean focused) {
        return new FeedItem(postView, null, false, replyTo, depth, focused);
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

    static JSONObject obj(JSONObject o, String key) {
        JSONObject v = o == null ? null : o.optJSONObject(key);
        return v != null ? v : new JSONObject();
    }
}
