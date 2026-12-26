package app.qsky.atproto;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Post text helpers: length limits, and finding mentions, links and
 * hashtags to send as {@code app.bsky.richtext.facet}s.
 *
 * Facet offsets are UTF-8 byte offsets, while Java strings index UTF-16
 * chars, so every offset is converted with {@link #utf8Length}.
 */
public final class RichText {

    /** Bluesky's limits on a post's text. */
    public static final int MAX_GRAPHEMES = 300;
    public static final int MAX_BYTES = 3000;

    public static final String MENTION = "mention";
    public static final String LINK = "link";
    public static final String TAG = "tag";

    private static final Pattern MENTION_RE =
            Pattern.compile("(^|[\\s(])@([a-zA-Z0-9][a-zA-Z0-9.-]*[a-zA-Z0-9])");
    private static final Pattern HANDLE_RE = Pattern.compile(
            "([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?");
    private static final Pattern LINK_RE =
            Pattern.compile("(^|[\\s(])(https?://[^\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_RE = Pattern.compile("(^|\\s)[#＃]([^\\s#＃]+)");
    /** Punctuation dropped from the end of a link or tag ("see x.com/a." ends at "a"). */
    private static final String TRAILING_LINK = ".,;:!?\"'";
    private static final int MAX_TAG_LENGTH = 64;

    private RichText() {
    }

    /** A mention, link or tag at chars [start, end) of the text. */
    public static final class Span {
        public final int start;
        public final int end;
        public final String type;
        /** Handle (lowercase, no "@"), URL, or tag (no "#"). */
        public final String value;

        Span(int start, int end, String type, String value) {
            this.start = start;
            this.end = end;
            this.type = type;
            this.value = value;
        }
    }

    /**
     * Mentions, links and tags from a record's {@code facets}, as char ranges
     * of {@code text}, in order and not overlapping. Values: a mention's DID,
     * a link's URI, a tag (no "#"). Facets with byte offsets that don't land
     * on character boundaries are skipped.
     */
    public static List<Span> fromFacets(String text, JSONArray facets) {
        List<Span> spans = new ArrayList<Span>();
        if (text == null || facets == null || facets.length() == 0) {
            return spans;
        }
        // charAt[b] = the char index that starts at UTF-8 byte b, or -1.
        int bytes = utf8Length(text, 0, text.length());
        int[] charAt = new int[bytes + 1];
        java.util.Arrays.fill(charAt, -1);
        int b = 0;
        for (int i = 0; i < text.length(); i++) {
            charAt[b] = i;
            char c = text.charAt(i);
            boolean pair = Character.isHighSurrogate(c) && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1));
            b += utf8Length(text, i, pair ? i + 2 : i + 1);
            if (pair) {
                i++;
            }
        }
        charAt[bytes] = text.length();

        for (int f = 0; f < facets.length(); f++) {
            JSONObject facet = facets.optJSONObject(f);
            JSONObject index = facet != null ? facet.optJSONObject("index") : null;
            JSONArray features = facet != null ? facet.optJSONArray("features") : null;
            if (index == null || features == null) {
                continue;
            }
            int bs = index.optInt("byteStart", -1);
            int be = index.optInt("byteEnd", -1);
            if (bs < 0 || be <= bs || be > bytes || charAt[bs] < 0 || charAt[be] < 0) {
                continue;
            }
            int start = charAt[bs];
            int end = charAt[be];
            for (int k = 0; k < features.length(); k++) {
                JSONObject feat = features.optJSONObject(k);
                if (feat == null) {
                    continue;
                }
                String type = feat.optString("$type", "");
                String value = null;
                String kind = null;
                if (type.endsWith("#mention")) {
                    kind = MENTION;
                    value = feat.optString("did", "");
                } else if (type.endsWith("#link")) {
                    kind = LINK;
                    value = feat.optString("uri", "");
                } else if (type.endsWith("#tag")) {
                    kind = TAG;
                    value = feat.optString("tag", "");
                }
                if (kind != null && value.length() > 0 && !overlaps(spans, start, end)) {
                    spans.add(new Span(start, end, kind, value));
                    break;
                }
            }
        }
        java.util.Collections.sort(spans, new java.util.Comparator<Span>() {
            @Override
            public int compare(Span a, Span b) {
                return a.start - b.start;
            }
        });
        return spans;
    }

    /** User-perceived characters, as Bluesky counts them for the 300 limit. */
    public static int graphemeLength(String text) {
        BreakIterator it = BreakIterator.getCharacterInstance(Locale.US);
        it.setText(text);
        int n = 0;
        while (it.next() != BreakIterator.DONE) {
            n++;
        }
        return n;
    }

    /** Bytes that chars [start, end) take in UTF-8. */
    public static int utf8Length(CharSequence s, int start, int end) {
        int bytes = 0;
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < end
                    && Character.isLowSurrogate(s.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else {
                bytes += 3; // BMP char, or a lone surrogate (encoded as "?" or U+FFFD).
            }
        }
        return bytes;
    }

    /** Mentions, links and tags in the text, in order, not overlapping. */
    public static List<Span> detect(String text) {
        List<Span> spans = new ArrayList<Span>();

        Matcher m = LINK_RE.matcher(text);
        while (m.find()) {
            int start = m.start(2);
            int end = trimLinkEnd(text, start, m.end(2));
            if (end - start > "https://".length()) {
                spans.add(new Span(start, end, LINK, text.substring(start, end)));
            }
        }

        m = MENTION_RE.matcher(text);
        while (m.find()) {
            String handle = m.group(2);
            if (HANDLE_RE.matcher(handle).matches() && !overlaps(spans, m.start(2) - 1, m.end(2))) {
                spans.add(new Span(m.start(2) - 1, m.end(2), MENTION,
                        handle.toLowerCase(Locale.US)));
            }
        }

        m = TAG_RE.matcher(text);
        while (m.find()) {
            int start = m.start(2) - 1; // Include the "#".
            int end = m.end(2);
            while (end > m.start(2) && isPunctuation(text.charAt(end - 1))) {
                end--;
            }
            String tag = text.substring(m.start(2), end);
            if (tag.length() == 0 || tag.length() > MAX_TAG_LENGTH || isAllDigits(tag)
                    || overlaps(spans, start, end)) {
                continue;
            }
            spans.add(new Span(start, end, TAG, tag));
        }

        // Sort by start (few spans, so insertion sort).
        for (int i = 1; i < spans.size(); i++) {
            Span s = spans.get(i);
            int j = i - 1;
            while (j >= 0 && spans.get(j).start > s.start) {
                spans.set(j + 1, spans.get(j));
                j--;
            }
            spans.set(j + 1, s);
        }
        return spans;
    }

    /** Distinct handles mentioned in the spans. */
    public static List<String> mentionedHandles(List<Span> spans) {
        List<String> out = new ArrayList<String>();
        for (Span s : spans) {
            if (MENTION.equals(s.type) && !out.contains(s.value)) {
                out.add(s.value);
            }
        }
        return out;
    }

    /**
     * Facets for the spans. Mentions whose handle isn't in {@code dids}
     * (it didn't resolve) are left as plain text.
     */
    public static JSONArray facets(String text, List<Span> spans, Map<String, String> dids)
            throws JSONException {
        JSONArray out = new JSONArray();
        int pos = 0;
        int bytePos = 0;
        for (Span s : spans) {
            JSONObject feature = new JSONObject();
            if (MENTION.equals(s.type)) {
                String did = dids.get(s.value);
                if (did == null) {
                    continue;
                }
                feature.put("$type", "app.bsky.richtext.facet#mention");
                feature.put("did", did);
            } else if (LINK.equals(s.type)) {
                feature.put("$type", "app.bsky.richtext.facet#link");
                feature.put("uri", s.value);
            } else {
                feature.put("$type", "app.bsky.richtext.facet#tag");
                feature.put("tag", s.value);
            }
            int byteStart = bytePos + utf8Length(text, pos, s.start);
            int byteEnd = byteStart + utf8Length(text, s.start, s.end);
            pos = s.end;
            bytePos = byteEnd;

            JSONObject index = new JSONObject();
            index.put("byteStart", byteStart);
            index.put("byteEnd", byteEnd);
            JSONObject facet = new JSONObject();
            facet.put("index", index);
            facet.put("features", new JSONArray().put(feature));
            out.put(facet);
        }
        return out;
    }

    private static int trimLinkEnd(String text, int start, int end) {
        while (end > start) {
            char c = text.charAt(end - 1);
            if (TRAILING_LINK.indexOf(c) >= 0) {
                end--;
            } else if (c == ')' && text.substring(start, end).indexOf('(') < 0) {
                end--; // "(see https://x.com)" doesn't take the ")".
            } else {
                break;
            }
        }
        return end;
    }

    private static boolean isPunctuation(char c) {
        switch (Character.getType(c)) {
            case Character.CONNECTOR_PUNCTUATION:
            case Character.DASH_PUNCTUATION:
            case Character.START_PUNCTUATION:
            case Character.END_PUNCTUATION:
            case Character.INITIAL_QUOTE_PUNCTUATION:
            case Character.FINAL_QUOTE_PUNCTUATION:
            case Character.OTHER_PUNCTUATION:
                return true;
            default:
                return false;
        }
    }

    private static boolean isAllDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean overlaps(List<Span> spans, int start, int end) {
        for (Span s : spans) {
            if (start < s.end && s.start < end) {
                return true;
            }
        }
        return false;
    }
}
