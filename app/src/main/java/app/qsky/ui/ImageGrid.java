package app.qsky.ui;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

import app.qsky.R;
import app.qsky.atproto.PostEmbed;
import app.qsky.util.ImageLoader;

/**
 * Up to four thumbnails in a post row:
 *
 * <pre>
 *   1: [    one    ]   height from its aspect ratio, within limits
 *   2: [  a  ][  b  ]
 *   3: [ a ][ b ][ c ]
 *   4: [  a  ][  b  ]
 *      [  c  ][  d  ]
 * </pre>
 *
 * Thumbnails are centre-cropped. A video poster gets a "Video" badge.
 * Tapping a thumbnail calls the {@link OnImageClick} listener with its index.
 */
public final class ImageGrid extends ViewGroup {

    interface OnImageClick {
        void onImageClick(int index);
    }

    private static final int MAX = 4;

    private final ImageView[] cells = new ImageView[MAX];
    private final TextView badge;
    private final int gap;
    private int count;
    private float aspect;
    private OnImageClick listener;
    private final int[] box = new int[2];

    public ImageGrid(Context context) {
        this(context, null);
    }

    public ImageGrid(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = context.getResources().getDisplayMetrics().density;
        gap = Math.round(3 * density);
        int placeholder = context.getResources().getColor(R.color.image_placeholder);
        for (int i = 0; i < MAX; i++) {
            ImageView iv = new ImageView(context);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(placeholder);
            iv.setVisibility(GONE);
            final int index = i;
            iv.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (listener != null) {
                        listener.onImageClick(index);
                    }
                }
            });
            // Clickable children would otherwise eat the row's long-press.
            iv.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    return performLongClickOnRow();
                }
            });
            cells[i] = iv;
            addView(iv);
        }
        badge = new TextView(context);
        badge.setText(R.string.image_video_badge);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(13);
        badge.setGravity(Gravity.CENTER);
        badge.setBackgroundColor(0xB0000000);
        int p = Math.round(6 * density);
        badge.setPadding(p, p / 2, p, p / 2);
        badge.setVisibility(GONE);
        addView(badge);
    }

    /**
     * Shows {@code images}, requesting thumbnails sized for a grid
     * {@code width} pixels wide.
     */
    void setImages(List<PostEmbed.Image> images, boolean video, int width, ImageLoader loader,
            OnImageClick click) {
        count = Math.min(MAX, images.size());
        aspect = count > 0 ? images.get(0).aspect : 0;
        listener = click;
        for (int i = 0; i < MAX; i++) {
            ImageView iv = cells[i];
            if (i < count) {
                PostEmbed.Image img = images.get(i);
                cellSize(i, width, box);
                iv.setVisibility(VISIBLE);
                iv.setClickable(click != null);
                iv.setLongClickable(click != null);
                iv.setContentDescription(img.alt.length() > 0 ? img.alt : null);
                loader.load(iv, img.thumb, box[0], box[1], true, null);
            } else {
                loader.cancel(iv);
                iv.setVisibility(GONE);
            }
        }
        badge.setVisibility(video && count > 0 ? VISIBLE : GONE);
        requestLayout();
    }

    /** Stops loading and drops the images (for rows that don't show any). */
    void clear(ImageLoader loader) {
        for (ImageView iv : cells) {
            loader.cancel(iv);
            iv.setVisibility(GONE);
        }
        badge.setVisibility(GONE);
        count = 0;
        listener = null;
    }

    private boolean performLongClickOnRow() {
        // The row is the ListView child that contains this grid.
        View v = this;
        while (v.getParent() instanceof View) {
            View parent = (View) v.getParent();
            if (parent instanceof android.widget.AbsListView) {
                android.widget.AbsListView list = (android.widget.AbsListView) parent;
                int pos = list.getPositionForView(v);
                if (pos != android.widget.AdapterView.INVALID_POSITION
                        && list.getOnItemLongClickListener() != null) {
                    return list.getOnItemLongClickListener().onItemLongClick(list, v, pos,
                            list.getItemIdAtPosition(pos));
                }
                return false;
            }
            v = parent;
        }
        return false;
    }

    // ---- Layout ----

    /** Total height for a grid {@code width} pixels wide. */
    private int heightFor(int width) {
        switch (count) {
            case 0:
                return 0;
            case 1:
                cellSize(0, width, box);
                return box[1];
            case 4:
                cellSize(0, width, box);
                return box[1] * 2 + gap;
            default:
                cellSize(0, width, box);
                return box[1];
        }
    }

    /** Width and height of cell {@code i} in a grid {@code width} pixels wide. */
    private void cellSize(int i, int width, int[] out) {
        if (count <= 1) {
            float a = aspect > 0 ? aspect : 4f / 3f;
            int h = Math.round(width / a);
            // Not so flat it's a strip, not so tall it fills the square screen.
            h = Math.max(Math.round(width * 0.35f), Math.min(h, Math.round(width * 0.6f)));
            out[0] = width;
            out[1] = h;
        } else if (count == 3) {
            int w = (width - 2 * gap) / 3;
            out[0] = w;
            out[1] = w;
        } else {
            int w = (width - gap) / 2;
            out[0] = w;
            out[1] = count == 2 ? Math.round(w * 0.75f) : Math.round(w * 0.5f);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        for (int i = 0; i < count; i++) {
            cellSize(i, width, box);
            cells[i].measure(MeasureSpec.makeMeasureSpec(box[0], MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(box[1], MeasureSpec.EXACTLY));
        }
        if (badge.getVisibility() != GONE) {
            badge.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
        setMeasuredDimension(width, heightFor(width));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l;
        for (int i = 0; i < count; i++) {
            cellSize(i, width, box);
            int x;
            int y = 0;
            if (count == 4) {
                x = (i % 2) * (box[0] + gap);
                y = (i / 2) * (box[1] + gap);
            } else {
                x = i * (box[0] + gap);
            }
            cells[i].layout(x, y, x + box[0], y + box[1]);
        }
        if (badge.getVisibility() != GONE) {
            int bw = badge.getMeasuredWidth();
            int bh = badge.getMeasuredHeight();
            int x = (width - bw) / 2;
            int y = (heightFor(width) - bh) / 2;
            badge.layout(x, y, x + bw, y + bh);
        }
    }
}
