package app.qsky.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.BskyClient;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.Session;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.atproto.SessionStore;
import app.qsky.util.Background;
import app.qsky.util.ImageLoader;

/**
 * Home timeline. Launcher activity: sends the user to log in if there's no
 * stored session.
 *
 * Keys: R refresh, T top, B bottom, Space / Shift+Space page down / up,
 * J / K next / previous post, M load more, Enter open the post's thread,
 * I view the post's images, C new post, E reply, L like, S repost,
 * U the author's profile, Y your profile, O open a mention or link.
 * Long-press a post for the same actions. The menu turns images on or off.
 */
public class TimelineActivity extends Activity {

    static final String EXTRA_MESSAGE = "app.qsky.MESSAGE";

    private static final int PAGE_SIZE = 30;
    /** Stop paging past this many posts to keep memory use small. */
    private static final int MAX_ITEMS = 600;

    private TextView title;
    private TextView subtitle;
    private TextView status;
    private ProgressBar progress;
    private ListView list;
    private TextView footer;
    private PostAdapter adapter;
    private PostActions actions;

    private String cursor;
    private boolean loading;
    private boolean reachedEnd;

    /** What a background load returns. */
    private static final class Page {
        Session session;
        JSONObject profile;
        List<FeedItem> items;
        String cursor;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!QSkyApp.get(this).hasStoredSession()) {
            openLogin(null);
            return;
        }
        setContentView(R.layout.activity_timeline);
        title = (TextView) findViewById(R.id.title);
        subtitle = (TextView) findViewById(R.id.subtitle);
        status = (TextView) findViewById(R.id.status);
        progress = (ProgressBar) findViewById(R.id.progress);
        list = (ListView) findViewById(R.id.list);

        footer = (TextView) getLayoutInflater().inflate(android.R.layout.simple_list_item_1, list, false);
        footer.setTextSize(14);
        footer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadMore();
            }
        });
        list.addFooterView(footer, null, false);
        adapter = new PostAdapter(this);
        list.setAdapter(adapter);
        actions = new PostActions(this, adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                openThread(position);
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
                        ThreadActivity.open(TimelineActivity.this, i.uri);
                    }
                });
                return true;
            }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (adapter.getCount() > 0 && first + visible >= total - 5) {
                    loadMore();
                }
            }
        });

        Session s = new SessionStore(this).load();
        showIdentity(s, null);
        refresh();
    }

    // ---- Loading ----

    private void refresh() {
        if (loading) {
            return;
        }
        setLoading(true);
        final QSkyApp app = QSkyApp.get(this);
        Background.run(this, new Background.Job<Page>() {
            @Override
            public Page run() throws Exception {
                BskyClient client = app.client();
                Page p = fetchTimeline(client, null);
                p.session = client.session();
                try {
                    Map<String, String> q = new HashMap<String, String>();
                    q.put("actor", p.session.did);
                    p.profile = client.get("app.bsky.actor.getProfile", q);
                } catch (SessionExpiredException e) {
                    throw e;
                } catch (Exception e) {
                    // The header falls back to the handle.
                }
                return p;
            }
        }, new Background.Callback<Page>() {
            @Override
            public void done(Page page, Exception error) {
                setLoading(false);
                if (error != null) {
                    onLoadFailed(error);
                    return;
                }
                showIdentity(page.session, page.profile);
                adapter.replace(page.items);
                list.setSelection(0);
                cursor = page.cursor;
                reachedEnd = cursor == null || page.items.isEmpty();
                updateFooter();
            }
        });
    }

    private void loadMore() {
        if (loading || reachedEnd || cursor == null || adapter.getCount() >= MAX_ITEMS) {
            return;
        }
        setLoading(true);
        final String from = cursor;
        final QSkyApp app = QSkyApp.get(this);
        Background.run(this, new Background.Job<Page>() {
            @Override
            public Page run() throws Exception {
                return fetchTimeline(app.client(), from);
            }
        }, new Background.Callback<Page>() {
            @Override
            public void done(Page page, Exception error) {
                setLoading(false);
                if (error != null) {
                    onLoadFailed(error);
                    return;
                }
                adapter.append(page.items);
                cursor = page.cursor;
                reachedEnd = cursor == null || page.items.isEmpty();
                updateFooter();
            }
        });
    }

    private static Page fetchTimeline(BskyClient client, String cursor) throws Exception {
        Map<String, String> q = new HashMap<String, String>();
        q.put("limit", String.valueOf(PAGE_SIZE));
        q.put("cursor", cursor);
        JSONObject resp = client.get("app.bsky.feed.getTimeline", q);
        Page p = new Page();
        p.items = FeedItem.parseFeed(resp);
        p.cursor = resp.optString("cursor", null);
        return p;
    }

    private void onLoadFailed(Exception error) {
        if (error instanceof SessionExpiredException) {
            openLogin(getString(R.string.session_expired));
            return;
        }
        status.setText(Errors.describe(error));
        status.setVisibility(View.VISIBLE);
        updateFooter();
    }

    private void setLoading(boolean b) {
        loading = b;
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b) {
            status.setVisibility(View.GONE);
        }
        updateFooter();
    }

    private void updateFooter() {
        if (loading) {
            footer.setText(R.string.timeline_loading);
        } else if (adapter.getCount() == 0) {
            footer.setText(reachedEnd ? getString(R.string.timeline_empty) : "");
        } else if (reachedEnd || adapter.getCount() >= MAX_ITEMS) {
            footer.setText(R.string.timeline_end);
        } else {
            footer.setText(R.string.timeline_load_more);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.setShowImages(Prefs.showImages(this));
        }
    }

    private void showIdentity(Session s, JSONObject profile) {
        String name = profile != null ? profile.optString("displayName", "").trim() : "";
        String handle = s != null ? s.handle : "";
        title.setText(name.length() > 0 ? name : (handle.length() > 0 ? "@" + handle : getString(R.string.timeline_title)));
        StringBuilder sub = new StringBuilder();
        if (handle.length() > 0) {
            sub.append('@').append(handle);
        }
        if (s != null) {
            String host = s.pdsUrl.replaceFirst("^https://", "");
            sub.append(sub.length() > 0 ? " · " : "").append(host);
        }
        subtitle.setText(sub);
    }

    private void openThread(int position) {
        FeedItem item = itemAt(position);
        if (item != null && item.canOpen()) {
            ThreadActivity.open(this, item.uri);
        }
    }

    /** The row at {@code position}, or null for the footer or out of range. */
    private FeedItem itemAt(int position) {
        return position >= 0 && position < adapter.getCount() ? adapter.getItem(position) : null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PostActions.REQUEST_COMPOSE || resultCode != RESULT_OK) {
            return;
        }
        String parent = data != null ? data.getStringExtra(ComposeActivity.EXTRA_PARENT_URI) : null;
        if (parent != null) {
            // Stay where we are in the timeline.
            actions.replyPosted(parent);
            Toast.makeText(this, R.string.reply_posted, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.posted, Toast.LENGTH_SHORT).show();
            refresh();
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
                openThread(ListKeys.current(list));
            }
            return true;
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_R:
                if (event.getRepeatCount() == 0) {
                    refresh();
                }
                return true;
            case KeyEvent.KEYCODE_M:
                if (event.getRepeatCount() == 0) {
                    loadMore();
                }
                return true;
            default:
                if (isPostKey(event.getKeyCode())) {
                    if (event.getRepeatCount() == 0) {
                        postKey(event.getKeyCode(), itemAt(ListKeys.current(list)));
                    }
                    return true;
                }
                return ListKeys.handle(list, adapter.getCount(), event);
        }
    }

    /** Whether {@link #postKey} handles this key. */
    static boolean isPostKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_C:
            case KeyEvent.KEYCODE_P:
            case KeyEvent.KEYCODE_E:
            case KeyEvent.KEYCODE_I:
            case KeyEvent.KEYCODE_L:
            case KeyEvent.KEYCODE_S:
            case KeyEvent.KEYCODE_U:
            case KeyEvent.KEYCODE_Y:
            case KeyEvent.KEYCODE_O:
                return true;
            default:
                return false;
        }
    }

    /**
     * C new post, P photo post, E reply, I images, L like, S repost, U author's
     * profile, O mentions and links (on {@code item}, the current post), Y your profile.
     */
    static void postKey(PostActions actions, int keyCode, FeedItem item) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_U:
                actions.openProfile(item);
                break;
            case KeyEvent.KEYCODE_Y:
                actions.openOwnProfile();
                break;
            case KeyEvent.KEYCODE_O:
                actions.openLinks(item);
                break;
            case KeyEvent.KEYCODE_I:
                actions.viewImages(item);
                break;
            case KeyEvent.KEYCODE_C:
                actions.compose();
                break;
            case KeyEvent.KEYCODE_P:
                actions.cameraPost();
                break;
            case KeyEvent.KEYCODE_E:
                actions.reply(item);
                break;
            case KeyEvent.KEYCODE_L:
                actions.toggleLike(item);
                break;
            case KeyEvent.KEYCODE_S:
                actions.toggleRepost(item);
                break;
            default:
                break;
        }
    }

    private void postKey(int keyCode, FeedItem item) {
        postKey(actions, keyCode, item);
    }

    // ---- Menu ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.timeline, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem images = menu.findItem(R.id.menu_images);
        if (images != null) {
            images.setTitle(Prefs.showImages(this) ? R.string.menu_hide_images
                    : R.string.menu_show_images);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_refresh) {
            refresh();
            return true;
        }
        if (id == R.id.menu_compose) {
            actions.compose();
            return true;
        }
        if (id == R.id.menu_profile) {
            actions.openOwnProfile();
            return true;
        }
        if (id == R.id.menu_camera_post) {
            actions.cameraPost();
            return true;
        }
        if (id == R.id.menu_images) {
            boolean show = !Prefs.showImages(this);
            Prefs.setShowImages(this, show);
            adapter.setShowImages(show);
            if (!show) {
                ImageLoader.get(this).clearCache();
            }
            return true;
        }
        if (id == R.id.menu_logout) {
            confirmLogout();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void confirmLogout() {
        Session s = new SessionStore(this).load();
        String who = s != null ? "@" + s.handle : "Bluesky";
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.logout_confirm, who))
                .setPositiveButton(R.string.menu_logout, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        logout();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void logout() {
        final QSkyApp app = QSkyApp.get(this);
        setLoading(true);
        Background.run(null, new Background.Job<Void>() {
            @Override
            public Void run() throws Exception {
                app.client().logout();
                return null;
            }
        }, new Background.Callback<Void>() {
            @Override
            public void done(Void result, Exception error) {
                if (error != null) {
                    // Couldn't even build the client; clear the stored session directly.
                    new SessionStore(app).clear();
                }
            }
        });
        openLogin(null);
    }

    private void openLogin(String message) {
        Intent i = new Intent(this, LoginActivity.class);
        if (message != null) {
            i.putExtra(EXTRA_MESSAGE, message);
        }
        startActivity(i);
        finish();
    }
}
