package app.qsky.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.io.InterruptedIOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.Posting;
import app.qsky.atproto.RichText;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.util.Background;
import app.qsky.util.ImagePrep;

/**
 * Write a new post or a reply, with up to four pictures from the camera or
 * the gallery. The counter shows characters left of Bluesky's 300.
 * Mentions (@handle), links and #tags become facets.
 *
 * Opened with {@link #cameraPost}, it goes straight to the camera and
 * comes back with the photo attached, ready to post.
 *
 * Keys: Alt+Enter posts; Back asks before throwing away the post.
 */
public class ComposeActivity extends Activity {

    /** Result: the URI of the post replied to (absent for a new post). */
    static final String EXTRA_PARENT_URI = "app.qsky.PARENT_URI";

    private static final String EXTRA_PARENT_CID = "app.qsky.PARENT_CID";
    private static final String EXTRA_ROOT_URI = "app.qsky.ROOT_URI";
    private static final String EXTRA_ROOT_CID = "app.qsky.ROOT_CID";
    private static final String EXTRA_PARENT_HANDLE = "app.qsky.PARENT_HANDLE";
    private static final String EXTRA_PARENT_TEXT = "app.qsky.PARENT_TEXT";
    private static final String EXTRA_START_CAMERA = "app.qsky.START_CAMERA";

    private static final String STATE_CAMERA_FILE = "cameraFile";
    private static final String STATE_FROM_CAMERA = "fromCamera";
    private static final String STATE_IMG_PATHS = "imgPaths";
    private static final String STATE_IMG_ALTS = "imgAlts";
    private static final String STATE_IMG_WIDTHS = "imgWidths";
    private static final String STATE_IMG_HEIGHTS = "imgHeights";

    private static final int REQUEST_CAMERA = 10;
    private static final int REQUEST_GALLERY = 11;

    /** Start the counter warning colour this close to the limit. */
    private static final int WARN_LEFT = 20;
    /** Thumbnail size in the attachment strip, in dp. */
    private static final int THUMB_DP = 76;
    /** Longest alt text accepted (the official app's limit). */
    private static final int MAX_ALT = 2000;

    /** A picture ready to post: the prepared JPEG, its alt text and a preview. */
    private static final class Attachment {
        final File file;
        final int width;
        final int height;
        String alt = "";
        Bitmap thumb;

        Attachment(File file, int width, int height) {
            this.file = file;
            this.width = width;
            this.height = height;
        }
    }

    private EditText text;
    private TextView counter;
    private TextView status;
    private ProgressBar progress;
    private Button send;
    private View attachmentsScroll;
    private LinearLayout attachmentsRow;
    private Posting.ReplyRef reply;
    private boolean busy;
    /** Pictures being prepared in the background. */
    private int preparing;
    private final List<Attachment> attachments = new ArrayList<Attachment>();
    /** Where the camera was asked to save its photo, while it's open. */
    private File cameraFile;
    /** Opened by cameraPost and nothing has been added yet: cancelling the camera leaves. */
    private boolean fromCamera;

    static void newPost(Activity from, int requestCode) {
        from.startActivityForResult(new Intent(from, ComposeActivity.class), requestCode);
    }

    /** A new post that starts by taking a photo. */
    static void cameraPost(Activity from, int requestCode) {
        from.startActivityForResult(new Intent(from, ComposeActivity.class)
                .putExtra(EXTRA_START_CAMERA, true), requestCode);
    }

    static void reply(Activity from, int requestCode, FeedItem parent) {
        Posting.ReplyRef r = Posting.ReplyRef.to(parent);
        Intent i = new Intent(from, ComposeActivity.class)
                .putExtra(EXTRA_PARENT_URI, r.parentUri)
                .putExtra(EXTRA_PARENT_CID, r.parentCid)
                .putExtra(EXTRA_ROOT_URI, r.rootUri)
                .putExtra(EXTRA_ROOT_CID, r.rootCid)
                .putExtra(EXTRA_PARENT_HANDLE, parent.authorHandle)
                .putExtra(EXTRA_PARENT_TEXT, parent.text);
        from.startActivityForResult(i, requestCode);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_compose);
        text = (EditText) findViewById(R.id.text);
        counter = (TextView) findViewById(R.id.counter);
        status = (TextView) findViewById(R.id.status);
        progress = (ProgressBar) findViewById(R.id.progress);
        send = (Button) findViewById(R.id.send);
        attachmentsScroll = findViewById(R.id.attachments_scroll);
        attachmentsRow = (LinearLayout) findViewById(R.id.attachments);
        TextView context = (TextView) findViewById(R.id.reply_context);

        Intent in = getIntent();
        String parentUri = in.getStringExtra(EXTRA_PARENT_URI);
        if (parentUri != null) {
            reply = new Posting.ReplyRef(parentUri, in.getStringExtra(EXTRA_PARENT_CID),
                    in.getStringExtra(EXTRA_ROOT_URI), in.getStringExtra(EXTRA_ROOT_CID));
            String handle = in.getStringExtra(EXTRA_PARENT_HANDLE);
            setTitle(getString(R.string.compose_reply_title, handle));
            String quoted = in.getStringExtra(EXTRA_PARENT_TEXT);
            if (quoted != null && quoted.trim().length() > 0) {
                context.setText("@" + handle + ": " + quoted.trim());
                context.setVisibility(View.VISIBLE);
            }
            text.setHint(R.string.compose_reply_hint);
        } else {
            setTitle(R.string.compose_title);
        }

        text.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateCounter();
            }
        });
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit();
            }
        });

        if (savedInstanceState == null) {
            clearWorkDir(); // Leftovers from a compose screen that was killed.
            if (in.getBooleanExtra(EXTRA_START_CAMERA, false)) {
                fromCamera = true;
                openCamera();
            }
        } else {
            restore(savedInstanceState);
        }
        updateCounter();
        text.requestFocus();
    }

    // ---- Saving state (the camera may push this screen out of memory) ----

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (cameraFile != null) {
            out.putString(STATE_CAMERA_FILE, cameraFile.getPath());
        }
        out.putBoolean(STATE_FROM_CAMERA, fromCamera);
        ArrayList<String> paths = new ArrayList<String>();
        ArrayList<String> alts = new ArrayList<String>();
        int[] widths = new int[attachments.size()];
        int[] heights = new int[attachments.size()];
        for (int i = 0; i < attachments.size(); i++) {
            Attachment a = attachments.get(i);
            paths.add(a.file.getPath());
            alts.add(a.alt);
            widths[i] = a.width;
            heights[i] = a.height;
        }
        out.putStringArrayList(STATE_IMG_PATHS, paths);
        out.putStringArrayList(STATE_IMG_ALTS, alts);
        out.putIntArray(STATE_IMG_WIDTHS, widths);
        out.putIntArray(STATE_IMG_HEIGHTS, heights);
    }

    private void restore(Bundle state) {
        String camera = state.getString(STATE_CAMERA_FILE);
        cameraFile = camera != null ? new File(camera) : null;
        fromCamera = state.getBoolean(STATE_FROM_CAMERA, false);
        ArrayList<String> paths = state.getStringArrayList(STATE_IMG_PATHS);
        ArrayList<String> alts = state.getStringArrayList(STATE_IMG_ALTS);
        int[] widths = state.getIntArray(STATE_IMG_WIDTHS);
        int[] heights = state.getIntArray(STATE_IMG_HEIGHTS);
        if (paths == null || alts == null || widths == null || heights == null) {
            return;
        }
        for (int i = 0; i < paths.size(); i++) {
            File f = new File(paths.get(i));
            if (!f.isFile()) {
                continue;
            }
            Attachment a = new Attachment(f, widths[i], heights[i]);
            a.alt = alts.get(i);
            a.thumb = ImagePrep.thumbnail(f, thumbPx());
            attachments.add(a);
        }
        renderAttachments();
    }

    // ---- Adding pictures ----

    private void openCamera() {
        if (!canAddImage()) {
            return;
        }
        File file = newCameraFile();
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (file != null) {
            i.putExtra(MediaStore.EXTRA_OUTPUT, Uri.fromFile(file));
        }
        try {
            startActivityForResult(i, REQUEST_CAMERA);
            cameraFile = file;
        } catch (ActivityNotFoundException e) {
            showError(getString(R.string.compose_no_camera));
            fromCamera = false;
        }
    }

    private void openGallery() {
        if (!canAddImage()) {
            return;
        }
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT)
                .setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(pick, REQUEST_GALLERY);
        } catch (ActivityNotFoundException e) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_PICK,
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI), REQUEST_GALLERY);
            } catch (ActivityNotFoundException e2) {
                showError(getString(R.string.compose_no_gallery));
            }
        }
    }

    private boolean canAddImage() {
        if (busy) {
            return false;
        }
        if (attachments.size() + preparing >= Posting.MAX_IMAGES) {
            showError(getString(R.string.compose_max_images));
            return false;
        }
        return true;
    }

    /**
     * A file for the camera to save into: in Pictures/QSky so the photo is
     * kept like any other, or in the app's external cache if that fails.
     * Null if there's no shared storage, in which case the camera's small
     * preview is used.
     */
    private File newCameraFile() {
        String name = "QSky_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date()) + ".jpg";
        if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), "QSky");
            if (dir.isDirectory() || dir.mkdirs()) {
                return new File(dir, name);
            }
        }
        File cache = getExternalCacheDir();
        return cache != null ? new File(cache, name) : null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CAMERA) {
            onCameraResult(resultCode, data);
        } else if (requestCode == REQUEST_GALLERY) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                addImage(data.getData(), null);
            }
        }
    }

    private void onCameraResult(int resultCode, Intent data) {
        File file = cameraFile;
        cameraFile = null;
        if (resultCode != RESULT_OK) {
            if (file != null) {
                file.delete(); // Some camera apps create the file even when cancelled.
            }
            if (fromCamera && attachments.isEmpty() && preparing == 0
                    && text.getText().toString().trim().length() == 0) {
                finish(); // Photo post cancelled before anything was written.
            }
            return;
        }
        fromCamera = false;
        if (file != null && file.length() > 0) {
            // Show it in the gallery too, like any photo taken on the phone.
            MediaScannerConnection.scanFile(getApplicationContext(),
                    new String[] {file.getPath()}, new String[] {"image/jpeg"}, null);
            addImage(Uri.fromFile(file), null);
            return;
        }
        if (file != null) {
            file.delete();
        }
        if (data != null && data.getData() != null) {
            addImage(data.getData(), null);
            return;
        }
        Object preview = data != null && data.getExtras() != null ? data.getExtras().get("data") : null;
        if (preview instanceof Bitmap) {
            addImage(null, (Bitmap) preview);
            showError(getString(R.string.compose_camera_small));
            return;
        }
        showError(getString(R.string.compose_camera_failed));
    }

    /** Prepares a picture (from {@code uri}, or else {@code bitmap}) and attaches it. */
    private void addImage(final Uri uri, final Bitmap bitmap) {
        preparing++;
        status.setVisibility(View.GONE);
        updateBusyViews();
        final File out = new File(workDir(), "img-" + System.currentTimeMillis() + ".jpg");
        final int thumbPx = thumbPx();
        final android.content.Context appContext = getApplicationContext();
        Background.run(this, new Background.Job<Attachment>() {
            @Override
            public Attachment run() throws Exception {
                ImagePrep.Result r = uri != null ? ImagePrep.prepare(appContext, uri, out)
                        : ImagePrep.prepare(bitmap, out);
                Attachment a = new Attachment(r.file, r.width, r.height);
                a.thumb = ImagePrep.thumbnail(r.file, thumbPx);
                return a;
            }
        }, new Background.Callback<Attachment>() {
            @Override
            public void done(Attachment a, Exception error) {
                preparing--;
                if (error != null) {
                    out.delete();
                    showError(getString(R.string.compose_image_failed, Errors.describe(error)));
                } else {
                    attachments.add(a);
                    renderAttachments();
                }
                updateBusyViews();
            }
        });
    }

    private void renderAttachments() {
        attachmentsRow.removeAllViews();
        int size = thumbPx();
        int gap = Math.round(6 * getResources().getDisplayMetrics().density);
        for (int i = 0; i < attachments.size(); i++) {
            final Attachment a = attachments.get(i);
            FrameLayout cell = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.rightMargin = gap;
            cell.setLayoutParams(lp);
            cell.setBackgroundColor(getResources().getColor(R.color.image_placeholder));
            cell.setContentDescription(getString(R.string.compose_image_desc, i + 1));
            cell.setFocusable(true);
            cell.setClickable(true);

            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            img.setImageBitmap(a.thumb);
            cell.addView(img, new FrameLayout.LayoutParams(size, size));

            if (a.alt.length() > 0) {
                TextView badge = new TextView(this);
                badge.setText(R.string.compose_alt_badge);
                badge.setTextSize(10);
                badge.setTextColor(0xFFFFFFFF);
                badge.setBackgroundColor(0xB0000000);
                badge.setPadding(gap / 2, 0, gap / 2, 0);
                FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.LEFT);
                bp.leftMargin = gap / 2;
                bp.bottomMargin = gap / 2;
                cell.addView(badge, bp);
            }
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    imageMenu(a);
                }
            });
            attachmentsRow.addView(cell);
        }
        attachmentsScroll.setVisibility(attachments.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void imageMenu(final Attachment a) {
        if (busy) {
            return;
        }
        String[] items = {getString(R.string.compose_image_menu_alt),
                getString(R.string.compose_image_menu_remove)};
        new AlertDialog.Builder(this)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            editAlt(a);
                        } else {
                            removeImage(a);
                        }
                    }
                })
                .show();
    }

    private void editAlt(final Attachment a) {
        final EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(MAX_ALT)});
        field.setHint(R.string.compose_alt_hint);
        field.setMinLines(3);
        field.setGravity(Gravity.TOP | Gravity.LEFT);
        field.setText(a.alt);
        field.setSelection(field.length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.compose_alt_title)
                .setView(field)
                .setPositiveButton(R.string.compose_alt_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        a.alt = field.getText().toString().trim();
                        renderAttachments();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void removeImage(Attachment a) {
        attachments.remove(a);
        a.file.delete();
        if (a.thumb != null) {
            a.thumb.recycle();
            a.thumb = null;
        }
        renderAttachments();
        updateCounter();
    }

    private File workDir() {
        File dir = new File(getCacheDir(), "compose");
        dir.mkdirs();
        return dir;
    }

    private void clearWorkDir() {
        File[] files = workDir().listFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
    }

    private int thumbPx() {
        return Math.round(THUMB_DP * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) {
            // Posted or abandoned: the prepared copies aren't needed any more.
            for (Attachment a : attachments) {
                a.file.delete();
            }
        }
    }

    // ---- Posting ----

    private void updateCounter() {
        String s = text.getText().toString();
        int left = RichText.MAX_GRAPHEMES - RichText.graphemeLength(s);
        boolean tooManyBytes = RichText.utf8Length(s, 0, s.length()) > RichText.MAX_BYTES;
        counter.setText(tooManyBytes ? getString(R.string.compose_too_long)
                : getString(R.string.compose_left, left));
        int color = left < 0 || tooManyBytes ? R.color.error
                : left <= WARN_LEFT ? R.color.warning : R.color.text_secondary;
        counter.setTextColor(getResources().getColor(color));
        boolean hasContent = s.trim().length() > 0 || !attachments.isEmpty();
        send.setEnabled(!busy && preparing == 0 && left >= 0 && !tooManyBytes && hasContent);
    }

    private void submit() {
        if (busy || preparing > 0) {
            return;
        }
        final String body = text.getText().toString();
        String problem = Posting.checkLength(body, !attachments.isEmpty());
        if (problem != null) {
            showError(problem);
            return;
        }
        setBusy(true);
        final QSkyApp app = QSkyApp.get(this);
        final Posting.ReplyRef r = reply;
        final List<Posting.Image> images = new ArrayList<Posting.Image>();
        for (Attachment a : attachments) {
            images.add(new Posting.Image(a.file, a.alt, a.width, a.height));
        }
        final Posting.Progress onProgress = new Posting.Progress() {
            @Override
            public void uploading(final int index, final int count) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (busy) {
                            send.setText(getString(R.string.compose_uploading, index + 1, count));
                        }
                    }
                });
            }
        };
        Background.run(this, new Background.Job<String>() {
            @Override
            public String run() throws Exception {
                return new Posting(app.client()).publish(body, r, images, onProgress);
            }
        }, new Background.Callback<String>() {
            @Override
            public void done(String uri, Exception error) {
                setBusy(false);
                if (error != null) {
                    onPostFailed(error);
                    return;
                }
                Intent result = new Intent();
                if (r != null) {
                    result.putExtra(EXTRA_PARENT_URI, r.parentUri);
                }
                setResult(RESULT_OK, result);
                finish();
            }
        });
    }

    private void onPostFailed(Exception error) {
        if (error instanceof SessionExpiredException) {
            // Keep the text on screen so it can be copied before logging in again.
            showError(getString(R.string.compose_session_expired));
            return;
        }
        if (error instanceof InterruptedIOException) {
            showError(getString(R.string.compose_timeout));
            return;
        }
        showError(getString(R.string.compose_failed, Errors.describe(error)));
    }

    private void setBusy(boolean b) {
        busy = b;
        text.setEnabled(!b);
        if (b) {
            status.setVisibility(View.GONE);
            send.setText(R.string.compose_sending);
        } else {
            send.setText(R.string.compose_send);
        }
        updateBusyViews();
    }

    private void updateBusyViews() {
        boolean working = busy || preparing > 0;
        progress.setVisibility(working ? View.VISIBLE : View.GONE);
        if (!busy) {
            send.setText(preparing > 0 ? R.string.compose_preparing : R.string.compose_send);
        }
        updateCounter();
        invalidateOptionsMenu();
    }

    private void showError(String message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    // ---- Keyboard and Back ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.isAltPressed()
                && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
            if (event.getRepeatCount() == 0) {
                submit();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            return; // Wait for the server; leaving now would hide the result.
        }
        if (text.getText().toString().trim().length() == 0 && attachments.isEmpty()
                && preparing == 0) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(R.string.compose_discard)
                .setPositiveButton(R.string.compose_discard_yes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .setNegativeButton(R.string.compose_keep, null)
                .show();
    }

    // ---- Menu ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, R.id.menu_camera, Menu.NONE, R.string.compose_camera)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(Menu.NONE, R.id.menu_gallery, Menu.NONE, R.string.compose_gallery)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(Menu.NONE, R.id.menu_send, Menu.NONE, R.string.compose_send)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean canAdd = !busy && attachments.size() + preparing < Posting.MAX_IMAGES;
        MenuItem camera = menu.findItem(R.id.menu_camera);
        MenuItem gallery = menu.findItem(R.id.menu_gallery);
        if (camera != null) {
            camera.setEnabled(canAdd);
        }
        if (gallery != null) {
            gallery.setEnabled(canAdd);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_send) {
            submit();
            return true;
        }
        if (id == R.id.menu_camera) {
            openCamera();
            return true;
        }
        if (id == R.id.menu_gallery) {
            openGallery();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
