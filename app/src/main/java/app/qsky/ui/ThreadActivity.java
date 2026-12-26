package app.qsky.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;

import org.json.JSONObject;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.PostThread;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.atproto.XrpcException;
import app.qsky.util.Background;

/**
 * One post in context ({@code app.bsky.feed.getPostThread}): the posts it
 * replies to, then the post itself (highlighted), then its replies,
 * indented by depth. Choosing another post opens its thread on top.
 *
 * Keys: Enter open post, I view the post's images, R refresh, F back to the focused post,
 * Backspace back, C new post, E reply, L like, S repost, plus T / B /
 * Space / Shift+Space / J / K as in the timeline. Long-press for the same
 * actions; the menu's Reply answers the focused post.
 */
public class ThreadActivity extends Activity {

    static final String EXTRA_URI = "app.qsky.URI";

    /** Reply levels and parent posts to ask the server for. */
    private static final int DEPTH = 6;
    private static final int PARENT_HEIGHT = 40;

    private String uri;
    private TextView title;
    private TextView subtitle;
    private TextView status;
    private ProgressBar progress;
    private ListView list;
    private PostAdapter adapter;
    private PostActions actions;
    private int focusIndex;
    private boolean loading;

    static void open(Context context, String uri) {
        context.startActivity(new Intent(context, ThreadActivity.class).putExtra(EXTRA_URI, uri));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        uri = getIntent().getStringExtra(EXTRA_URI);
        if (uri == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_timeline);
        title = (TextView) findViewById(R.id.title);
        subtitle = (TextView) findViewById(R.id.subtitle);
        status = (TextView) findViewById(R.id.status);
        progress = (ProgressBar) findViewById(R.id.progress);
        list = (ListView) findViewById(R.id.list);
        list.setFastScrollEnabled(false);

        title.setText(R.string.thread_title);
        subtitle.setText(R.string.thread_keys);
        adapter = new PostAdapter(this);
        list.setAdapter(adapter);
        actions = new PostActions(this, adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                openRow(position);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                FeedItem item = itemAt(position);
                if (item == null) {
                    return false;
                }
                actions.showMenu(item, new PostActions.Opener() {
                    @Override
                    public void open(FeedItem i) {
                        ThreadActivity.open(ThreadActivity.this, i.uri);
                    }
                });
                return true;
            }
        });
        load();
    }

    private void load() {
        if (loading) {
            return;
        }
        setLoading(true);
        final QSkyApp app = QSkyApp.get(this);
        final String target = uri;
        Background.run(this, new Background.Job<PostThread>() {
            @Override
            public PostThread run() throws Exception {
                Map<String, String> q = new HashMap<String, String>();
                q.put("uri", target);
                q.put("depth", String.valueOf(DEPTH));
                q.put("parentHeight", String.valueOf(PARENT_HEIGHT));
                JSONObject resp = app.client().get("app.bsky.feed.getPostThread", q);
                return PostThread.parse(resp);
            }
        }, new Background.Callback<PostThread>() {
            @Override
            public void done(PostThread thread, Exception error) {
                setLoading(false);
                if (error != null) {
                    onLoadFailed(error);
                    return;
                }
                adapter.replace(thread.rows);
                focusIndex = thread.focusIndex;
                list.setSelection(focusIndex);
                if (thread.focusAuthor != null) {
                    title.setText(getString(R.string.thread_by, thread.focusAuthor));
                }
            }
        });
    }

    private void onLoadFailed(Exception error) {
        if (error instanceof SessionExpiredException) {
            // Drop the timeline and any open threads underneath.
            LoginActivity.reopenAfterExpiry(this);
            return;
        }
        boolean gone = error instanceof XrpcException && ((XrpcException) error).is("NotFound");
        status.setText(gone ? getString(R.string.thread_not_found) : Errors.describe(error));
        status.setVisibility(View.VISIBLE);
    }

    private void setLoading(boolean b) {
        loading = b;
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b) {
            status.setVisibility(View.GONE);
        }
    }

    private void openRow(int position) {
        FeedItem item = itemAt(position);
        if (item != null && item.canOpen()) {
            open(this, item.uri);
        }
    }

    private FeedItem itemAt(int position) {
        return position >= 0 && position < adapter.getCount() ? adapter.getItem(position) : null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PostActions.REQUEST_COMPOSE && resultCode == RESULT_OK) {
            boolean isReply = data != null
                    && data.getStringExtra(ComposeActivity.EXTRA_PARENT_URI) != null;
            Toast.makeText(this, isReply ? R.string.reply_posted : R.string.posted,
                    Toast.LENGTH_SHORT).show();
            if (isReply) {
                load(); // Show the new reply.
            }
        }
    }

    // ---- Keyboard ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && handleKey(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleKey(KeyEvent event) {
        if (list == null || event.isAltPressed() || event.isCtrlPressed()) {
            return false;
        }
        if (ListKeys.isOpenKey(event)) {
            if (event.getRepeatCount() == 0) {
                openRow(ListKeys.current(list));
            }
            return true;
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_R:
                if (event.getRepeatCount() == 0) {
                    load();
                }
                return true;
            case KeyEvent.KEYCODE_F:
                if (focusIndex < adapter.getCount()) {
                    list.setSelection(focusIndex);
                }
                return true;
            case KeyEvent.KEYCODE_DEL:
                if (event.getRepeatCount() == 0) {
                    finish();
                }
                return true;
            case KeyEvent.KEYCODE_C:
            case KeyEvent.KEYCODE_P:
            case KeyEvent.KEYCODE_E:
            case KeyEvent.KEYCODE_I:
            case KeyEvent.KEYCODE_L:
            case KeyEvent.KEYCODE_S:
                if (event.getRepeatCount() == 0) {
                    TimelineActivity.postKey(actions, event.getKeyCode(),
                            itemAt(ListKeys.current(list)));
                }
                return true;
            default:
                return ListKeys.handle(list, adapter.getCount(), event);
        }
    }

    // ---- Menu ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, R.id.menu_reply, Menu.NONE, R.string.menu_reply)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(Menu.NONE, R.id.menu_refresh, Menu.NONE, R.string.menu_refresh)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(Menu.NONE, R.id.menu_compose, Menu.NONE, R.string.menu_compose)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        menu.add(Menu.NONE, R.id.menu_camera_post, Menu.NONE, R.string.menu_camera_post)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_refresh) {
            load();
            return true;
        }
        if (item.getItemId() == R.id.menu_reply) {
            // The post the thread was opened on, not whatever is scrolled to.
            actions.reply(itemAt(focusIndex));
            return true;
        }
        if (item.getItemId() == R.id.menu_compose) {
            actions.compose();
            return true;
        }
        if (item.getItemId() == R.id.menu_camera_post) {
            actions.cameraPost();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
