package app.qsky.atproto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What a post's embed view (the "embed" of a postView) shows: its own
 * pictures or video poster, and a link card or quoted post as a line of
 * text with an optional small thumbnail.
 *
 * Only thumbnail URLs are used in lists; {@link Image#fullsize} is fetched
 * only when the user opens the image viewer.
 */
public final class PostEmbed {

    /** One picture (or a video's poster frame). */
    public static final class Image {
        /** Small CDN version, for lists. */
        public final String thumb;
        /** Full-size CDN version, for the viewer, or null (video posters). */
        public final String fullsize;
        /** Alt text, "" if none. */
        public final String alt;
        /** Width / height, or 0 if the post didn't say. */
        public final float aspect;

        Image(String thumb, String fullsize, String alt, float aspect) {
            this.thumb = thumb;
            this.fullsize = fullsize;
            this.alt = alt;
            this.aspect = aspect;
        }
    }

    static final PostEmbed NONE = new PostEmbed(Collections.<Image>emptyList(), false, null, null,
            null, Collections.<Image>emptyList(), null, null, null);

    /** The post's own pictures, or a one-item list with the video poster. */
    public final List<Image> images;
    /** {@link #images} is a video poster, not pictures. */
    public final boolean video;
    /** "[image]", "[3 images]" or "[video]", or null. Shown when pictures aren't. */
    public final String mediaSummary;
    /** Link card and/or quoted post as text, or null. */
    public final String cardSummary;
    /** Thumbnail beside {@link #cardSummary}: the link's, else the quoted post's first picture. */
    public final String cardThumb;
    /** The quoted post's pictures, for the viewer. */
    public final List<Image> quoteImages;
    /** The link card's URL, or null. */
    public final String linkUri;
    /** The quoted post's author, or null if there's no (visible) quoted post. */
    public final String quoteAuthorDid;
    public final String quoteAuthorHandle;

    private PostEmbed(List<Image> images, boolean video, String mediaSummary, String cardSummary,
            String cardThumb, List<Image> quoteImages, String linkUri, String quoteAuthorDid,
            String quoteAuthorHandle) {
        this.linkUri = linkUri;
        this.quoteAuthorDid = quoteAuthorDid;
        this.quoteAuthorHandle = quoteAuthorHandle;
        this.images = images;
        this.video = video;
        this.mediaSummary = mediaSummary;
        this.cardSummary = cardSummary;
        this.cardThumb = cardThumb;
        this.quoteImages = quoteImages;
    }

    /** Pictures the image viewer can show: the post's own, else the quoted post's. */
    public List<Image> viewable() {
        if (!images.isEmpty() && !video) {
            return images;
        }
        return quoteImages;
    }

    /** Parses an embed view (app.bsky.embed.*#view), or returns an empty embed for null. */
    public static PostEmbed parse(JSONObject embed) {
        if (embed == null) {
            return NONE;
        }
        Builder b = new Builder();
        b.add(embed);
        return b.build();
    }

    private static final class Builder {
        List<Image> images = new ArrayList<Image>();
        boolean video;
        String mediaSummary;
        String link;
        String linkUri;
        String linkThumb;
        String quoteDid;
        String quoteHandle;
        String quote;
        String quoteThumb;
        List<Image> quoteImages = Collections.emptyList();

        void add(JSONObject embed) {
            String type = embed.optString("$type", "");
            if (type.startsWith("app.bsky.embed.images")) {
                JSONArray arr = embed.optJSONArray("images");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    String thumb = o != null ? str(o, "thumb") : null;
                    if (thumb != null) {
                        images.add(new Image(thumb, str(o, "fullsize"), o.optString("alt", "").trim(),
                                aspect(o)));
                    }
                }
                int n = arr == null ? 0 : arr.length();
                mediaSummary = n == 1 ? "[image]" : "[" + n + " images]";
            } else if (type.startsWith("app.bsky.embed.video")) {
                video = true;
                mediaSummary = "[video]";
                String thumb = str(embed, "thumbnail");
                if (thumb != null) {
                    images.add(new Image(thumb, null, embed.optString("alt", "").trim(), aspect(embed)));
                }
            } else if (type.startsWith("app.bsky.embed.external")) {
                JSONObject ext = FeedItem.obj(embed, "external");
                String title = ext.optString("title", "").trim();
                link = "[link: " + (title.length() > 0 ? title : ext.optString("uri", "")) + "]";
                linkThumb = str(ext, "thumb");
                linkUri = str(ext, "uri");
            } else if (type.startsWith("app.bsky.embed.recordWithMedia")) {
                JSONObject media = embed.optJSONObject("media");
                if (media != null) {
                    add(media);
                }
                addQuote(FeedItem.obj(FeedItem.obj(embed, "record"), "record"));
            } else if (type.startsWith("app.bsky.embed.record")) {
                addQuote(FeedItem.obj(embed, "record"));
            }
        }

        /** {@code rec} is a viewRecord, viewNotFound, generatorView, etc. */
        void addQuote(JSONObject rec) {
            String recType = rec.optString("$type", "");
            if (recType.endsWith("#viewRecord")) {
                String who = FeedItem.obj(rec, "author").optString("handle", "?");
                quoteDid = str(FeedItem.obj(rec, "author"), "did");
                quoteHandle = who;
                String txt = FeedItem.obj(rec, "value").optString("text", "");
                if (txt.length() > 120) {
                    txt = txt.substring(0, 117) + "...";
                }
                quote = "[quote @" + who + ": " + txt + "]";
                JSONArray embeds = rec.optJSONArray("embeds");
                JSONObject inner = embeds != null ? embeds.optJSONObject(0) : null;
                if (inner != null) {
                    // Only its media; a quote inside a quote stays hidden.
                    Builder q = new Builder();
                    q.addMediaOnly(inner);
                    if (!q.images.isEmpty()) {
                        quoteThumb = q.images.get(0).thumb;
                        if (!q.video) {
                            quoteImages = q.images;
                        }
                    } else if (q.linkThumb != null) {
                        quoteThumb = q.linkThumb;
                    }
                    if (q.mediaSummary != null) {
                        quote = quote + " " + q.mediaSummary;
                    }
                }
            } else if (recType.endsWith("#viewNotFound") || recType.endsWith("#viewDetached")) {
                quote = "[quoted post unavailable]";
            } else if (recType.endsWith("#viewBlocked")) {
                quote = "[quoted post blocked]";
            } else if (recType.endsWith("#generatorView")) {
                quote = "[feed: " + rec.optString("displayName", "?") + "]";
            } else if (recType.endsWith("#listView")) {
                quote = "[list: " + rec.optString("name", "?") + "]";
            } else if (recType.endsWith("#starterPackViewBasic")) {
                quote = "[starter pack: " + FeedItem.obj(rec, "record").optString("name", "?") + "]";
            } else if (rec.length() > 0) {
                quote = "[embedded record]";
            }
        }

        void addMediaOnly(JSONObject embed) {
            String type = embed.optString("$type", "");
            if (type.startsWith("app.bsky.embed.recordWithMedia")) {
                JSONObject media = embed.optJSONObject("media");
                if (media != null) {
                    add(media);
                }
            } else if (!type.startsWith("app.bsky.embed.record")) {
                add(embed);
            }
        }

        PostEmbed build() {
            String card = join(link, quote);
            String thumb = linkThumb != null ? linkThumb : quoteThumb;
            List<Image> imgs = images.isEmpty() ? Collections.<Image>emptyList()
                    : Collections.unmodifiableList(images);
            if (imgs.isEmpty() && !video && mediaSummary == null && card == null) {
                return NONE;
            }
            return new PostEmbed(imgs, video, mediaSummary, card, thumb,
                    Collections.unmodifiableList(quoteImages), linkUri, quoteDid, quoteHandle);
        }
    }

    private static float aspect(JSONObject o) {
        JSONObject ar = o.optJSONObject("aspectRatio");
        if (ar == null) {
            return 0;
        }
        int w = ar.optInt("width", 0);
        int h = ar.optInt("height", 0);
        return w > 0 && h > 0 ? (float) w / h : 0;
    }

    /** A non-empty string value, or null. */
    private static String str(JSONObject o, String key) {
        String s = o.optString(key, "");
        return s.length() > 0 ? s : null;
    }

    private static String join(String a, String b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + " " + b;
    }
}
