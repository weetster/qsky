package app.qsky.atproto;

import org.json.JSONObject;

/**
 * An account's profile ({@code app.bsky.actor.defs#profileViewDetailed},
 * from {@code app.bsky.actor.getProfile}), flattened to what the profile
 * screen shows, plus how the logged-in user relates to it.
 */
public final class Profile {

    public final String did;
    public final String handle;
    /** Trimmed; "" if the account has none. */
    public final String displayName;
    public final String description;
    /** Small avatar URL (the CDN's thumbnail size when it's a Bluesky CDN URL), or null. */
    public final String avatar;
    public final int followers;
    public final int follows;
    public final int posts;
    /** ISO 8601 account creation time, or "". */
    public final String createdAt;
    /** URI of the user's follow record for this account, or null. */
    public final String following;
    public final boolean followedBy;
    public final boolean muted;
    /** The user blocks this account. */
    public final boolean blocking;
    /** This account blocks the user. */
    public final boolean blockedBy;

    private Profile(JSONObject o) {
        JSONObject viewer = FeedItem.obj(o, "viewer");
        did = o.optString("did", "");
        handle = o.optString("handle", "?");
        displayName = o.optString("displayName", "").trim();
        description = o.optString("description", "").trim();
        avatar = thumbnail(o.optString("avatar", null));
        followers = o.optInt("followersCount", 0);
        follows = o.optInt("followsCount", 0);
        posts = o.optInt("postsCount", 0);
        createdAt = o.optString("createdAt", "");
        following = viewer.optString("following", null);
        followedBy = viewer.has("followedBy");
        muted = viewer.optBoolean("muted", false);
        blocking = viewer.has("blocking");
        blockedBy = viewer.optBoolean("blockedBy", false);
    }

    public static Profile parse(JSONObject getProfileResponse) {
        return new Profile(getProfileResponse != null ? getProfileResponse : new JSONObject());
    }

    /**
     * getProfile returns the full-size avatar; the CDN serves a small one at
     * the same path under "avatar_thumbnail", which is all a 64dp image needs.
     */
    static String thumbnail(String url) {
        if (url == null || url.length() == 0) {
            return null;
        }
        String full = "https://cdn.bsky.app/img/avatar/";
        if (url.startsWith(full)) {
            return "https://cdn.bsky.app/img/avatar_thumbnail/" + url.substring(full.length());
        }
        return url;
    }
}
