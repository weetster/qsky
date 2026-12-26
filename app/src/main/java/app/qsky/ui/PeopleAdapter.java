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
import app.qsky.atproto.Profile;
import app.qsky.util.ImageLoader;

/** Rows of accounts: avatar, name and handle, how you relate, two lines of bio. */
final class PeopleAdapter extends BaseAdapter {

    private final Context context;
    private final LayoutInflater inflater;
    private final ImageLoader loader;
    private final String ownDid;
    private final int secondary;
    private final int avatarSize;
    private final List<Profile> items = new ArrayList<Profile>();
    private boolean showImages;

    PeopleAdapter(Context context, String ownDid) {
        this.context = context;
        this.ownDid = ownDid;
        inflater = LayoutInflater.from(context);
        loader = ImageLoader.get(context);
        showImages = Prefs.showImages(context);
        secondary = context.getResources().getColor(R.color.text_secondary);
        avatarSize = Math.round(44 * context.getResources().getDisplayMetrics().density);
    }

    void setShowImages(boolean show) {
        if (show != showImages) {
            showImages = show;
            notifyDataSetChanged();
        }
    }

    void replace(List<Profile> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    void append(List<Profile> more) {
        items.addAll(more);
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Profile getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView != null ? convertView
                : inflater.inflate(R.layout.item_person, parent, false);
        Profile p = items.get(position);
        ImageView avatar = (ImageView) v.findViewById(R.id.avatar);
        TextView name = (TextView) v.findViewById(R.id.name);
        TextView relation = (TextView) v.findViewById(R.id.relation);
        TextView description = (TextView) v.findViewById(R.id.description);

        if (showImages) {
            avatar.setVisibility(View.VISIBLE);
            if (p.avatar != null) {
                loader.load(avatar, p.avatar, avatarSize, avatarSize, true, null);
            } else {
                loader.cancel(avatar);
                avatar.setImageDrawable(null);
            }
        } else {
            loader.cancel(avatar);
            avatar.setVisibility(View.GONE);
        }

        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (p.displayName.length() > 0) {
            sb.append(p.displayName);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("  ");
        }
        int start = sb.length();
        sb.append('@').append(p.handle);
        sb.setSpan(new ForegroundColorSpan(secondary), start, sb.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        name.setText(sb);

        String rel = ProfileActivity.relationText(context, p, ownDid);
        relation.setText(rel);
        relation.setVisibility(rel != null ? View.VISIBLE : View.GONE);

        description.setText(p.description);
        description.setVisibility(p.description.length() > 0 ? View.VISIBLE : View.GONE);
        return v;
    }
}
