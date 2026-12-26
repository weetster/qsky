package app.qsky.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.RichText;

/**
 * Mentions and links in post text and bios: coloured, tappable, and listed
 * by the O key's chooser so they work without touch. A mention opens the
 * profile, a link the browser. Tags are coloured but don't open anything.
 *
 * Tapping uses a touch listener rather than LinkMovementMethod, which would
 * swallow every tap and long-press on a list row. A touch that doesn't start
 * on a link is left for the row.
 */
final class LinkText {

    private LinkText() {
    }

    /** One mention or link to open. */
    static final class Choice {
        final String label;
        final String type;
        final String value;

        Choice(String label, String type, String value) {
            this.label = label;
            this.type = type;
            this.value = value;
        }
    }

    /** A tappable mention or link. */
    static final class LinkSpan extends ClickableSpan {
        final Choice choice;
        private final int color;

        LinkSpan(Choice choice, int color) {
            this.choice = choice;
            this.color = color;
        }

        @Override
        public void onClick(View widget) {
            open(widget.getContext(), choice);
        }

        @Override
        public void updateDrawState(TextPaint ds) {
            ds.setColor(color);
            ds.setUnderlineText(false);
        }
    }

    /** A tappable span that runs {@code action}, drawn in the accent colour. */
    static ClickableSpan action(Context context, final Runnable action) {
        final int color = context.getResources().getColor(R.color.accent);
        return new ClickableSpan() {
            @Override
            public void onClick(View widget) {
                action.run();
            }

            @Override
            public void updateDrawState(TextPaint ds) {
                ds.setColor(color);
                ds.setUnderlineText(false);
            }
        };
    }

    /**
     * {@code text} with its mentions and links made tappable and tags
     * coloured. Mention values may be DIDs (from facets) or handles (detected
     * in a bio). Returns {@code text} itself if there's nothing to style.
     */
    static CharSequence style(Context context, String text, List<RichText.Span> spans) {
        if (spans == null || spans.isEmpty()) {
            return text;
        }
        int color = context.getResources().getColor(R.color.accent);
        SpannableString s = new SpannableString(text);
        for (RichText.Span sp : spans) {
            if (sp.start < 0 || sp.end > text.length() || sp.start >= sp.end) {
                continue;
            }
            if (RichText.TAG.equals(sp.type)) {
                s.setSpan(new ForegroundColorSpan(color), sp.start, sp.end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                Choice c = new Choice(text.substring(sp.start, sp.end), sp.type, sp.value);
                s.setSpan(new LinkSpan(c, color), sp.start, sp.end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return s;
    }

    /** Lets taps on {@code tv}'s links open them, leaving other taps to its parent. */
    static void makeTouchable(TextView tv) {
        tv.setOnTouchListener(TOUCH);
    }

    private static final View.OnTouchListener TOUCH = new View.OnTouchListener() {
        @Override
        public boolean onTouch(View v, MotionEvent e) {
            TextView tv = (TextView) v;
            Object pressed = tv.getTag(R.id.link_pressed);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    ClickableSpan span = spanAt(tv, e.getX(), e.getY());
                    tv.setTag(R.id.link_pressed, span);
                    return span != null;
                }
                case MotionEvent.ACTION_UP: {
                    tv.setTag(R.id.link_pressed, null);
                    if (pressed == null) {
                        return false;
                    }
                    if (pressed == spanAt(tv, e.getX(), e.getY())) {
                        ((ClickableSpan) pressed).onClick(tv);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    tv.setTag(R.id.link_pressed, null);
                    return pressed != null;
                default:
                    return pressed != null;
            }
        }
    };

    private static ClickableSpan spanAt(TextView tv, float x, float y) {
        CharSequence text = tv.getText();
        Layout layout = tv.getLayout();
        if (!(text instanceof Spanned) || layout == null) {
            return null;
        }
        int px = (int) x - tv.getTotalPaddingLeft() + tv.getScrollX();
        int py = (int) y - tv.getTotalPaddingTop() + tv.getScrollY();
        if (py < 0 || py > layout.getHeight()) {
            return null;
        }
        int line = layout.getLineForVertical(py);
        if (px < layout.getLineLeft(line) || px > layout.getLineRight(line)) {
            return null;
        }
        int offset = layout.getOffsetForHorizontal(line, px);
        ClickableSpan[] spans = ((Spanned) text).getSpans(offset, offset, ClickableSpan.class);
        return spans.length > 0 ? spans[0] : null;
    }

    /** Opens a mention's profile or a link in the browser. */
    static void open(Context context, Choice c) {
        if (RichText.MENTION.equals(c.type)) {
            String handle = c.label.startsWith("@") ? c.label.substring(1) : c.label;
            ProfileActivity.open(context, c.value, c.value.startsWith("did:") ? handle : c.value);
            return;
        }
        if (!RichText.LINK.equals(c.type)) {
            return;
        }
        String url = c.value;
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.link_no_browser, Toast.LENGTH_SHORT).show();
        }
    }

    /** Mentions and links in {@code text}, from {@code spans}, without repeats. */
    static List<Choice> choices(String text, List<RichText.Span> spans) {
        List<Choice> out = new ArrayList<Choice>();
        Set<String> seen = new HashSet<String>();
        for (RichText.Span sp : spans) {
            if (RichText.TAG.equals(sp.type) || sp.end > text.length()) {
                continue;
            }
            String label = text.substring(sp.start, sp.end);
            if (RichText.LINK.equals(sp.type)) {
                label = sp.value;
            }
            if (seen.add(sp.type + sp.value)) {
                out.add(new Choice(label, sp.type, sp.value));
            }
        }
        return out;
    }

    /** A post's mentions and links, its link card, and the quoted post's author. */
    static List<Choice> choices(Context context, FeedItem item) {
        List<Choice> out = choices(item.text, item.spans);
        if (item.embed.linkUri != null) {
            out.add(new Choice(context.getString(R.string.link_card, item.embed.linkUri),
                    RichText.LINK, item.embed.linkUri));
        }
        if (item.embed.quoteAuthorDid != null) {
            out.add(new Choice(context.getString(R.string.link_quoted,
                    item.embed.quoteAuthorHandle), RichText.MENTION, item.embed.quoteAuthorDid));
        }
        return out;
    }

    /** The O key: a list of {@code choices} to open, or a note if there are none. */
    static void choose(final Activity activity, final List<Choice> choices) {
        if (choices.isEmpty()) {
            Toast.makeText(activity, R.string.link_none, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[choices.size()];
        for (int i = 0; i < labels.length; i++) {
            String l = choices.get(i).label;
            labels[i] = l.length() > 80 ? l.substring(0, 77) + "..." : l;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.link_choose)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        open(activity, choices.get(which));
                    }
                })
                .show();
    }
}
