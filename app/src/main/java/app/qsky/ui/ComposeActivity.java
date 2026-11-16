package app.qsky.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.InterruptedIOException;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.Posting;
import app.qsky.atproto.RichText;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.util.Background;

/**
 * Write a new post or a reply. The counter shows characters left of
 * Bluesky's 300. Mentions (@handle), links and #tags become facets.
 *
 * Keys: Alt+Enter posts; Back asks before throwing away the text.
 */
public class ComposeActivity extends Activity {

    /** Result: the URI of the post replied to (absent for a new post). */
    static final String EXTRA_PARENT_URI = "app.qsky.PARENT_URI";

    private static final String EXTRA_PARENT_CID = "app.qsky.PARENT_CID";
    private static final String EXTRA_ROOT_URI = "app.qsky.ROOT_URI";
    private static final String EXTRA_ROOT_CID = "app.qsky.ROOT_CID";
    private static final String EXTRA_PARENT_HANDLE = "app.qsky.PARENT_HANDLE";
    private static final String EXTRA_PARENT_TEXT = "app.qsky.PARENT_TEXT";

    /** Start the counter warning colour this close to the limit. */
    private static final int WARN_LEFT = 20;

    private EditText text;
    private TextView counter;
    private TextView status;
    private ProgressBar progress;
    private Button send;
    private Posting.ReplyRef reply;
    private boolean busy;

    static void newPost(Activity from, int requestCode) {
        from.startActivityForResult(new Intent(from, ComposeActivity.class), requestCode);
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
        updateCounter();
        text.requestFocus();
    }

    private void updateCounter() {
        String s = text.getText().toString();
        int left = RichText.MAX_GRAPHEMES - RichText.graphemeLength(s);
        boolean tooManyBytes = RichText.utf8Length(s, 0, s.length()) > RichText.MAX_BYTES;
        counter.setText(tooManyBytes ? getString(R.string.compose_too_long)
                : getString(R.string.compose_left, left));
        int color = left < 0 || tooManyBytes ? R.color.error
                : left <= WARN_LEFT ? R.color.warning : R.color.text_secondary;
        counter.setTextColor(getResources().getColor(color));
        send.setEnabled(!busy && left >= 0 && !tooManyBytes && s.trim().length() > 0);
    }

    private void submit() {
        if (busy) {
            return;
        }
        final String body = text.getText().toString();
        String problem = Posting.checkLength(body);
        if (problem != null) {
            showError(problem);
            return;
        }
        setBusy(true);
        final QSkyApp app = QSkyApp.get(this);
        final Posting.ReplyRef r = reply;
        Background.run(this, new Background.Job<String>() {
            @Override
            public String run() throws Exception {
                return new Posting(app.client()).publish(body, r);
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
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b) {
            status.setVisibility(View.GONE);
            send.setText(R.string.compose_sending);
        } else {
            send.setText(R.string.compose_send);
        }
        updateCounter();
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
        if (text.getText().toString().trim().length() == 0) {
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
        menu.add(Menu.NONE, R.id.menu_send, Menu.NONE, R.string.compose_send)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_send) {
            submit();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
