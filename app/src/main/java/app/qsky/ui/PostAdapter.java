package app.qsky.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.PostEmbed;
import app.qsky.util.ImageLoader;
import app.qsky.util.Times;

/**
 * Post rows: context line, author + time, text, thumbnails, link card or
 * quote (text with a small thumbnail), counts. With images off, pictures
 * are a text placeholder like "[2 images]".
 * Thread rows are indented by reply depth, and the focused post is
 * highlighted with a larger font and its full date. Placeholders are a
 * single line of grey text.
 */
final class PostAdapter extends BaseAdapter {

    /** Deeper replies stop indenting and say who they reply to instead. */
    static final int MAX_INDENT = 5;

    private static final int TYPE_POST = 0;
    private static final int TYPE_NOTE = 1;

    private final LayoutInflater inflater;
    private final int secondary;
    private final int accent;
    private final int focusBackground;
    private final int padding;
    private final int indent;
    private final int cardThumbSize;
    private final Context context;
    private final ImageLoader loader;
    private final List<FeedItem> items = new ArrayList<FeedItem>();
    private boolean showImages;

    PostAdapter(Context context) {
        this.context = context;
        inflater = LayoutInflater.from(context);
        loader = ImageLoader.get(context);
        showImages = Prefs.showImages(context);
        secondary = context.getResources().getColor(R.color.text_secondary);
        accent = context.getResources().getColor(R.color.accent);
        focusBackground = context.getResources().getColor(R.color.focus_bg);
        float density = context.getResources().getDisplayMetrics().density;
        padding = Math.round(12 * density);
        indent = Math.round(14 * density);
        cardThumbSize = Math.round(56 * density);
    }

    /** Turns thumbnails on or off. Returns true if that changed anything. */
    boolean setShowImages(boolean show) {
        if (show == showImages) {
            return false;
        }
        showImages = show;
        notifyDataSetChanged();
        return true;
    }

    void replace(List<FeedItem> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    void append(List<FeedItem> more) {
        items.addAll(more);
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public FeedItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).placeholder ? TYPE_NOTE : TYPE_POST;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int position) {
        FeedItem item = items.get(position);
        return !item.placeholder || item.uri.length() > 0;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        FeedItem item = items.get(position);
        View v = convertView;
        if (item.placeholder) {
            TextView note = (TextView) (v != null ? v : inflater.inflate(R.layout.item_note, parent, false));
            note.setText(item.text);
            note.setPadding(padding + indentFor(item), note.getPaddingTop(), padding,
                    note.getPaddingBottom());
            return note;
        }
        Holder h;
        if (v == null) {
            v = inflater.inflate(R.layout.item_post, parent, false);
            h = new Holder(v);
            v.setTag(h);
        } else {
            h = (Holder) v.getTag();
        }
        v.setPadding(padding + indentFor(item), v.getPaddingTop(), padding, v.getPaddingBottom());
        v.setBackgroundColor(item.focused ? focusBackground : 0);
        int width = parent.getWidth() > 0 ? parent.getWidth()
                : context.getResources().getDisplayMetrics().widthPixels;
        bind(h, item, width - v.getPaddingLeft() - v.getPaddingRight());
        return v;
    }

    private int indentFor(FeedItem item) {
        return Math.min(item.depth, MAX_INDENT) * indent;
    }

    private void bind(Holder h, final FeedItem item, int contentWidth) {
        String context = null;
        boolean indentShowsParent = item.depth > 0 && item.depth <= MAX_INDENT;
        if (item.repostedBy != null) {
            context = "Reposted by @" + item.repostedBy;
        } else if (item.pinned) {
            context = "Pinned";
        } else if (item.replyTo != null && !indentShowsParent) {
            context = item.replyTo.length() > 0 ? "Reply to @" + item.replyTo : "Reply";
        }
        show(h.context, context);

        SpannableStringBuilder header = new SpannableStringBuilder();
        if (item.authorName.length() > 0) {
            header.append(item.authorName);
            header.setSpan(new StyleSpan(Typeface.BOLD), 0, header.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            header.append("  ");
        }
        int start = header.length();
        header.append('@').append(item.authorHandle);
        String when = item.focused ? Times.absolute(item.indexedAt)
                : Times.relative(item.indexedAt, System.currentTimeMillis());
        if (when.length() > 0) {
            header.append(" · ").append(when);
        }
        header.setSpan(new ForegroundColorSpan(secondary), start, header.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        h.header.setText(header);

        h.body.setTextSize(item.focused ? 17 : 15);
        h.body.setText(LinkText.style(this.context, item.text, item.spans));
        h.body.setVisibility(item.text.length() > 0 ? View.VISIBLE : View.GONE);
        bindEmbed(h, item, contentWidth);
        SpannableStringBuilder counts = new SpannableStringBuilder();
        counts.append(count(item.replyCount, "reply", "replies")).append("   ");
        appendCount(counts, count(item.repostCount, "repost", "reposts"), item.viewerRepost != null);
        counts.append("   ");
        appendCount(counts, count(item.likeCount, "like", "likes"), item.viewerLike != null);
        h.counts.setText(counts);
    }

    private void bindEmbed(Holder h, final FeedItem item, int contentWidth) {
        PostEmbed e = item.embed;
        boolean pictures = showImages && !e.images.isEmpty();
        if (pictures) {
            h.images.setVisibility(View.VISIBLE);
            h.images.setImages(e.images, e.video, contentWidth, loader,
                    e.video ? null : new ImageGrid.OnImageClick() {
                        @Override
                        public void onImageClick(int index) {
                            ImageViewerActivity.open(context, item.embed.images, index);
                        }
                    });
        } else {
            h.images.clear(loader);
            h.images.setVisibility(View.GONE);
        }

        String media = pictures && !e.video ? null : e.mediaSummary;
        String text = media == null ? e.cardSummary
                : e.cardSummary == null ? media : media + " " + e.cardSummary;
        if (text == null) {
            h.embedRow.setVisibility(View.GONE);
            loader.cancel(h.embedThumb);
            return;
        }
        h.embedRow.setVisibility(View.VISIBLE);
        h.embed.setText(text);
        if (showImages && e.cardThumb != null) {
            h.embedThumb.setVisibility(View.VISIBLE);
            loader.load(h.embedThumb, e.cardThumb, cardThumbSize, cardThumbSize, true, null);
        } else {
            loader.cancel(h.embedThumb);
            h.embedThumb.setVisibility(View.GONE);
        }
    }

    /** Appends a count, in bold accent colour if it includes the user's own like or repost. */
    private void appendCount(SpannableStringBuilder sb, String text, boolean mine) {
        int start = sb.length();
        sb.append(text);
        if (mine) {
            sb.setSpan(new ForegroundColorSpan(accent), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    private static void show(TextView tv, String text) {
        if (text == null) {
            tv.setVisibility(View.GONE);
        } else {
            tv.setText(text);
            tv.setVisibility(View.VISIBLE);
        }
    }

    private static final class Holder {
        final TextView context;
        final TextView header;
        final TextView body;
        final ImageGrid images;
        final View embedRow;
        final ImageView embedThumb;
        final TextView embed;
        final TextView counts;

        Holder(View v) {
            context = (TextView) v.findViewById(R.id.context);
            header = (TextView) v.findViewById(R.id.header);
            body = (TextView) v.findViewById(R.id.body);
            LinkText.makeTouchable(body);
            images = (ImageGrid) v.findViewById(R.id.images);
            embedRow = v.findViewById(R.id.embed_row);
            embedThumb = (ImageView) v.findViewById(R.id.embed_thumb);
            embed = (TextView) v.findViewById(R.id.embed);
            counts = (TextView) v.findViewById(R.id.counts);
        }
    }
}
