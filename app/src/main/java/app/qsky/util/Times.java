package app.qsky.util;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

/** ISO 8601 timestamps from the API, shown as "5m", "3h", "2d", or a date. */
public final class Times {

    private Times() {
    }

    /**
     * Parses "2026-11-14T12:34:56.789Z" or "...+01:00". Android 4.2's
     * SimpleDateFormat has no 'X' pattern, so the zone is handled by hand.
     * Returns 0 if it can't be parsed.
     */
    public static long parseIso(String s) {
        if (s == null || s.length() < 19) {
            return 0;
        }
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long t = f.parse(s.substring(0, 19)).getTime();
            int i = 19;
            if (i < s.length() && s.charAt(i) == '.') {
                int start = ++i;
                while (i < s.length() && Character.isDigit(s.charAt(i))) {
                    i++;
                }
                String frac = (s.substring(start, i) + "000").substring(0, 3);
                t += Integer.parseInt(frac);
            }
            if (i < s.length()) {
                char c = s.charAt(i);
                if ((c == '+' || c == '-') && s.length() >= i + 6) {
                    int h = Integer.parseInt(s.substring(i + 1, i + 3));
                    int m = Integer.parseInt(s.substring(i + 4, i + 6));
                    long off = (h * 60L + m) * 60000L;
                    t += c == '+' ? -off : off;
                }
            }
            return t;
        } catch (ParseException e) {
            return 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** "now", "45s", "12m", "3h", "6d", then "14 Nov" or "14 Nov 2025". */
    public static String relative(String iso, long now) {
        long t = parseIso(iso);
        if (t == 0) {
            return "";
        }
        long secs = Math.max(0, (now - t) / 1000);
        if (secs < 10) {
            return "now";
        }
        if (secs < 60) {
            return secs + "s";
        }
        if (secs < 3600) {
            return (secs / 60) + "m";
        }
        if (secs < 86400) {
            return (secs / 3600) + "h";
        }
        if (secs < 7 * 86400) {
            return (secs / 86400) + "d";
        }
        SimpleDateFormat thisYear = new SimpleDateFormat("yyyy", Locale.US);
        boolean sameYear = thisYear.format(new java.util.Date(t)).equals(thisYear.format(new java.util.Date(now)));
        return new SimpleDateFormat(sameYear ? "d MMM" : "d MMM yyyy", Locale.US).format(new java.util.Date(t));
    }

    /** The current time as "2026-11-14T12:34:56.789Z", for record createdAt fields. */
    public static String nowIso() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date());
    }

    /** "14 Nov 2026, 12:34" in the phone's time zone, or "" if unparseable. */
    public static String absolute(String iso) {
        long t = parseIso(iso);
        if (t == 0) {
            return "";
        }
        return new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(new java.util.Date(t));
    }
}
