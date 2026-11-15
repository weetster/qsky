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
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.util.Times;

/** Timeline rows: context line, author + time, text, embed summary, counts. */
final class PostAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final int secondary;
    private final List<FeedItem> items = new ArrayList<FeedItem>();

    PostAdapter(Context context) {
        inflater = LayoutInflater.from(context);
        secondary = context.getResources().getColor(R.color.text_secondary);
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
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView;
        Holder h;
        if (v == null) {
            v = inflater.inflate(R.layout.item_post, parent, false);
            h = new Holder(v);
            v.setTag(h);
        } else {
            h = (Holder) v.getTag();
        }
        bind(h, items.get(position));
        return v;
    }

    private void bind(Holder h, FeedItem item) {
        String context = null;
        if (item.repostedBy != null) {
            context = "Reposted by @" + item.repostedBy;
        } else if (item.replyTo != null) {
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
        String when = Times.relative(item.indexedAt, System.currentTimeMillis());
        if (when.length() > 0) {
            header.append(" · ").append(when);
        }
        header.setSpan(new ForegroundColorSpan(secondary), start, header.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        h.header.setText(header);

        h.body.setText(item.text);
        h.body.setVisibility(item.text.length() > 0 ? View.VISIBLE : View.GONE);
        show(h.embed, item.embedSummary);
        h.counts.setText(item.replyCount + " replies   " + item.repostCount + " reposts   "
                + item.likeCount + " likes");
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
        final TextView embed;
        final TextView counts;

        Holder(View v) {
            context = (TextView) v.findViewById(R.id.context);
            header = (TextView) v.findViewById(R.id.header);
            body = (TextView) v.findViewById(R.id.body);
            embed = (TextView) v.findViewById(R.id.embed);
            counts = (TextView) v.findViewById(R.id.counts);
        }
    }
}
