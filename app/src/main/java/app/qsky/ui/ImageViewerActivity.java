package app.qsky.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.PostEmbed;
import app.qsky.util.ImageLoader;

/**
 * A post's pictures, one at a time, full screen. Loads the full-size
 * version (decoded to fit the screen), which is the only place QSky asks
 * for it.
 *
 * Keys: Space / N / J / right next, Shift+Space / P / K / left previous,
 * A show or hide the alt text, Backspace back. Touch: tap the right or left
 * third for next / previous, the middle to show or hide the alt text.
 */
public class ImageViewerActivity extends Activity {

    private static final String EXTRA_FULL = "app.qsky.FULL";
    private static final String EXTRA_ALT = "app.qsky.ALT";
    private static final String EXTRA_INDEX = "app.qsky.INDEX";
    private static final String STATE_INDEX = "index";
    private static final String STATE_CAPTION = "caption";

    private String[] full;
    private String[] alts;
    private int index;
    private boolean captionShown = true;

    private ImageView image;
    private ProgressBar progress;
    private TextView position;
    private TextView caption;
    private TextView error;
    private ImageLoader loader;

    /** Opens the viewer on {@code images}, starting at {@code start}. */
    static void open(Context context, List<PostEmbed.Image> images, int start) {
        int n = images.size();
        if (n == 0) {
            return;
        }
        String[] full = new String[n];
        String[] alts = new String[n];
        for (int i = 0; i < n; i++) {
            PostEmbed.Image img = images.get(i);
            full[i] = img.fullsize != null ? img.fullsize : img.thumb;
            alts[i] = img.alt;
        }
        openUrls(context, full, alts, start);
    }

    /** Opens the viewer on images by URL ({@code alts} may hold "" for none). */
    static void openUrls(Context context, String[] full, String[] alts, int start) {
        int n = full.length;
        if (n == 0) {
            return;
        }
        context.startActivity(new Intent(context, ImageViewerActivity.class)
                .putExtra(EXTRA_FULL, full)
                .putExtra(EXTRA_ALT, alts)
                .putExtra(EXTRA_INDEX, Math.max(0, Math.min(start, n - 1))));
    }

    /** Opens a post's pictures (or its quoted post's), or says it has none. */
    static void openFor(Context context, FeedItem item) {
        List<PostEmbed.Image> images = item != null ? item.embed.viewable()
                : java.util.Collections.<PostEmbed.Image>emptyList();
        if (images.isEmpty()) {
            Toast.makeText(context, R.string.images_none, Toast.LENGTH_SHORT).show();
            return;
        }
        open(context, images, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        full = in.getStringArrayExtra(EXTRA_FULL);
        alts = in.getStringArrayExtra(EXTRA_ALT);
        if (full == null || full.length == 0 || alts == null
                || alts.length != full.length) {
            finish();
            return;
        }
        index = in.getIntExtra(EXTRA_INDEX, 0);
        if (savedInstanceState != null) {
            index = savedInstanceState.getInt(STATE_INDEX, index);
            captionShown = savedInstanceState.getBoolean(STATE_CAPTION, true);
        }
        loader = ImageLoader.get(this);
        buildViews();
        show();
    }

    private void buildViews() {
        float density = getResources().getDisplayMetrics().density;
        int pad = Math.round(10 * density);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        error = new TextView(this);
        error.setText(R.string.image_failed);
        error.setTextColor(getResources().getColor(R.color.text_secondary));
        error.setVisibility(View.GONE);
        root.addView(error, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(0xC0000000);
        bottom.setPadding(pad, pad / 2, pad, pad / 2);

        position = new TextView(this);
        position.setTextColor(getResources().getColor(R.color.text_secondary));
        position.setTextSize(12);
        bottom.addView(position);

        caption = new TextView(this);
        caption.setTextColor(Color.WHITE);
        caption.setTextSize(14);
        caption.setMaxLines(8);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bottom.addView(caption);

        root.addView(bottom, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        root.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    float x = event.getX() / Math.max(1, v.getWidth());
                    if (x > 2f / 3f) {
                        step(1);
                    } else if (x < 1f / 3f) {
                        step(-1);
                    } else {
                        toggleCaption();
                    }
                }
                return true;
            }
        });
        setContentView(root);
    }

    private void show() {
        String alt = alts[index];
        position.setText(getString(R.string.image_position, index + 1, full.length) + "   ·   "
                + getString(R.string.image_keys));
        caption.setText(alt.length() > 0 ? alt : getString(R.string.image_no_alt));
        caption.setVisibility(captionShown ? View.VISIBLE : View.GONE);
        error.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        final int shown = index;
        loader.load(image, full[index], dm.widthPixels, dm.heightPixels, false,
                new ImageLoader.Listener() {
                    @Override
                    public void loaded(boolean ok) {
                        if (shown != index || isFinishing()) {
                            return;
                        }
                        progress.setVisibility(View.GONE);
                        error.setVisibility(ok ? View.GONE : View.VISIBLE);
                    }
                });
    }

    private void step(int delta) {
        int next = index + delta;
        if (next < 0 || next >= full.length) {
            return;
        }
        index = next;
        show();
    }

    private void toggleCaption() {
        captionShown = !captionShown;
        caption.setVisibility(captionShown ? View.VISIBLE : View.GONE);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && !event.isAltPressed()
                && !event.isCtrlPressed() && handleKey(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleKey(KeyEvent event) {
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_SPACE:
                step(event.isShiftPressed() ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_N:
            case KeyEvent.KEYCODE_J:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                step(1);
                return true;
            case KeyEvent.KEYCODE_P:
            case KeyEvent.KEYCODE_K:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_UP:
                step(-1);
                return true;
            case KeyEvent.KEYCODE_A:
                if (event.getRepeatCount() == 0) {
                    toggleCaption();
                }
                return true;
            case KeyEvent.KEYCODE_DEL:
                if (event.getRepeatCount() == 0) {
                    finish();
                }
                return true;
            default:
                return false;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE_INDEX, index);
        out.putBoolean(STATE_CAPTION, captionShown);
    }

    @Override
    protected void onDestroy() {
        if (image != null) {
            loader.cancel(image);
        }
        super.onDestroy();
    }
}
