package app.qsky.atproto;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Flattens an {@code app.bsky.feed.getPostThread} response into list rows:
 * the parent chain (root first), the focused post, then its replies
 * depth-first, each with its reply depth for indenting.
 */
public final class PostThread {

    /** Replies past this many rows are dropped, to keep memory use small. */
    public static final int MAX_ROWS = 400;

    private static final String THREAD_VIEW = "app.bsky.feed.defs#threadViewPost";
    private static final String NOT_FOUND = "app.bsky.feed.defs#notFoundPost";
    private static final String BLOCKED = "app.bsky.feed.defs#blockedPost";

    public final List<FeedItem> rows;
    /** Index of the focused post in {@link #rows}. */
    public final int focusIndex;
    /** The focused post's author, or null if it couldn't be shown. */
    public final String focusAuthor;

    private PostThread(List<FeedItem> rows, int focusIndex, String focusAuthor) {
        this.rows = rows;
        this.focusIndex = focusIndex;
        this.focusAuthor = focusAuthor;
    }

    public static PostThread parse(JSONObject response) {
        List<FeedItem> rows = new ArrayList<FeedItem>();
        JSONObject node = response.optJSONObject("thread");

        if (node == null || !THREAD_VIEW.equals(node.optString("$type"))) {
            rows.add(FeedItem.placeholder(unavailable(node), null, 0));
            return new PostThread(rows, 0, null);
        }

        // Parents, nearest first; then reversed so the root comes first.
        List<FeedItem> parents = new ArrayList<FeedItem>();
        JSONObject p = node.optJSONObject("parent");
        JSONObject top = null;
        while (p != null) {
            if (THREAD_VIEW.equals(p.optString("$type"))) {
                parents.add(FeedItem.threadPost(p.optJSONObject("post"), null, 0, false));
                top = p;
            } else {
                parents.add(FeedItem.placeholder(unavailable(p), null, 0));
                top = null;
            }
            p = p.optJSONObject("parent");
        }
        boolean cutOff = top != null && top.optJSONObject("parent") == null
                && FeedItem.obj(FeedItem.obj(top, "post"), "record").has("reply");
        if (cutOff) {
            // The server stopped before the root; open the oldest shown to go further.
            parents.add(FeedItem.placeholder("Earlier posts not shown",
                    FeedItem.obj(top, "post").optString("uri", null), 0));
        }
        for (int i = parents.size() - 1; i >= 0; i--) {
            rows.add(parents.get(i));
        }

        JSONObject post = node.optJSONObject("post");
        int focusIndex = rows.size();
        rows.add(FeedItem.threadPost(post, null, 0, true));
        addReplies(rows, node, FeedItem.obj(post, "author").optString("handle", ""), 1);

        return new PostThread(rows, focusIndex,
                FeedItem.obj(post, "author").optString("handle", null));
    }

    private static void addReplies(List<FeedItem> rows, JSONObject node, String parentHandle,
            int depth) {
        JSONArray replies = node.optJSONArray("replies");
        int shown = 0;
        if (replies != null) {
            for (int i = 0; i < replies.length(); i++) {
                if (rows.size() >= MAX_ROWS) {
                    return;
                }
                JSONObject r = replies.optJSONObject(i);
                if (r == null) {
                    continue;
                }
                if (!THREAD_VIEW.equals(r.optString("$type"))) {
                    rows.add(FeedItem.placeholder(unavailable(r), null, depth));
                    continue;
                }
                JSONObject post = r.optJSONObject("post");
                rows.add(FeedItem.threadPost(post, parentHandle, depth, false));
                shown++;
                addReplies(rows, r, FeedItem.obj(post, "author").optString("handle", ""),
                        depth + 1);
            }
        }
        // Past the server's depth limit, replies exist but aren't included.
        JSONObject post = node.optJSONObject("post");
        int total = post != null ? post.optInt("replyCount", 0) : 0;
        if (shown == 0 && total > 0 && depth > 1 && rows.size() < MAX_ROWS) {
            rows.add(FeedItem.placeholder(total == 1 ? "1 more reply" : total + " more replies",
                    post.optString("uri", null), depth));
        }
    }

    private static String unavailable(JSONObject node) {
        String type = node != null ? node.optString("$type", "") : "";
        if (BLOCKED.equals(type)) {
            return "Blocked post";
        }
        if (NOT_FOUND.equals(type)) {
            return "Post not found (deleted?)";
        }
        return "Post unavailable";
    }
}
