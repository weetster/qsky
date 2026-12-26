package app.qsky.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Context;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.BskyClient;
import app.qsky.atproto.Profile;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.util.Background;

/**
 * An account's followers ({@code app.bsky.graph.getFollowers}) or the
 * accounts it follows ({@code app.bsky.graph.getFollows}).
 *
 * Keys: Enter open profile, F follow / unfollow, R refresh, M load more,
 * Backspace back, Y your profile, plus T / B / Space / Shift+Space / J / K.
 */
public class PeopleActivity extends Activity {

    static final String EXTRA_ACTOR = "app.qsky.ACTOR";
    static final String EXTRA_HANDLE = "app.qsky.HANDLE";
    static final String EXTRA_FOLLOWERS = "app.qsky.FOLLOWERS";

    private static final int PAGE_SIZE = 50;
    private static final int MAX_ITEMS = 1000;

    private String actor;
    private boolean followers;

    private TextView status;
    private ProgressBar progress;
    private ListView list;
    private TextView footer;
    private PeopleAdapter adapter;
    private FollowActions follows;

    private String cursor;
    private boolean loading;
    private boolean reachedEnd;

    private static final class Page {
        List<Profile> items;
        String cursor;
    }

    /** {@code followers}: who follows {@code actor}; otherwise who {@code actor} follows. */
    static void open(Context context, String actor, String handle, boolean followers) {
        context.startActivity(new Intent(context, PeopleActivity.class)
                .putExtra(EXTRA_ACTOR, actor).putExtra(EXTRA_HANDLE, handle)
                .putExtra(EXTRA_FOLLOWERS, followers));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        actor = getIntent().getStringExtra(EXTRA_ACTOR);
        if (actor == null || actor.length() == 0) {
            finish();
            return;
        }
        String handle = getIntent().getStringExtra(EXTRA_HANDLE);
        followers = getIntent().getBooleanExtra(EXTRA_FOLLOWERS, true);

        setContentView(R.layout.activity_timeline);
        TextView title = (TextView) findViewById(R.id.title);
        TextView subtitle = (TextView) findViewById(R.id.subtitle);
        status = (TextView) findViewById(R.id.status);
        progress = (ProgressBar) findViewById(R.id.progress);
        list = (ListView) findViewById(R.id.list);
        String who = handle != null ? handle : actor;
        title.setText(getString(followers ? R.string.people_followers : R.string.people_follows,
                who));
        subtitle.setText(R.string.people_keys);

        footer = (TextView) getLayoutInflater().inflate(android.R.layout.simple_list_item_1, list, false);
        footer.setTextSize(14);
        footer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadMore();
            }
        });
        list.addFooterView(footer, null, false);

        follows = new FollowActions(this, new FollowActions.Changed() {
            @Override
            public void changed(Profile p) {
                adapter.notifyDataSetChanged();
            }
        });
        adapter = new PeopleAdapter(this, follows.ownDid());
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                openProfile(position);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                final Profile p = itemAt(position);
                if (p == null) {
                    return false;
                }
                showMenu(p);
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
        refresh();
    }

    private void refresh() {
        if (loading) {
            return;
        }
        setLoading(true);
        final QSkyApp app = QSkyApp.get(this);
        final String who = actor;
        final boolean f = followers;
        Background.run(this, new Background.Job<Page>() {
            @Override
            public Page run() throws Exception {
                return fetch(app.client(), who, f, null);
            }
        }, new Background.Callback<Page>() {
            @Override
            public void done(Page page, Exception error) {
                setLoading(false);
                if (error != null) {
                    onLoadFailed(error);
                    return;
                }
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
        final String who = actor;
        final boolean f = followers;
        Background.run(this, new Background.Job<Page>() {
            @Override
            public Page run() throws Exception {
                return fetch(app.client(), who, f, from);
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

    private static Page fetch(BskyClient client, String actor, boolean followers, String cursor)
            throws Exception {
        Map<String, String> q = new HashMap<String, String>();
        q.put("actor", actor);
        q.put("limit", String.valueOf(PAGE_SIZE));
        q.put("cursor", cursor);
        JSONObject resp = client.get(followers ? "app.bsky.graph.getFollowers"
                : "app.bsky.graph.getFollows", q);
        Page p = new Page();
        p.items = Profile.parseList(resp, followers ? "followers" : "follows");
        p.cursor = resp.optString("cursor", null);
        return p;
    }

    private void onLoadFailed(Exception error) {
        if (error instanceof SessionExpiredException) {
            LoginActivity.reopenAfterExpiry(this);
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
            footer.setText(reachedEnd ? getString(R.string.people_empty) : "");
        } else if (reachedEnd || adapter.getCount() >= MAX_ITEMS) {
            footer.setText(R.string.people_end);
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

    /** Long-press: open the profile, or follow / unfollow. */
    private void showMenu(final Profile p) {
        final boolean canFollow = p.canFollow(follows.ownDid());
        String[] labels = canFollow
                ? new String[] {getString(R.string.people_open),
                        getString(p.following != null ? R.string.menu_unfollow : R.string.menu_follow)}
                : new String[] {getString(R.string.people_open)};
        new AlertDialog.Builder(this)
                .setTitle("@" + p.handle)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            ProfileActivity.open(PeopleActivity.this, p.did, p.handle);
                        } else {
                            follows.toggle(p);
                        }
                    }
                })
                .show();
    }

    private Profile itemAt(int position) {
        return position >= 0 && position < adapter.getCount() ? adapter.getItem(position) : null;
    }

    private void openProfile(int position) {
        Profile p = itemAt(position);
        if (p != null) {
            ProfileActivity.open(this, p.did, p.handle);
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
        boolean first = event.getRepeatCount() == 0;
        if (ListKeys.isOpenKey(event)) {
            if (first) {
                openProfile(ListKeys.current(list));
            }
            return true;
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_R:
                if (first) {
                    refresh();
                }
                return true;
            case KeyEvent.KEYCODE_M:
                if (first) {
                    loadMore();
                }
                return true;
            case KeyEvent.KEYCODE_F:
                if (first) {
                    follows.toggle(itemAt(ListKeys.current(list)));
                }
                return true;
            case KeyEvent.KEYCODE_Y:
                if (first) {
                    ProfileActivity.open(this, follows.ownDid(), null);
                }
                return true;
            case KeyEvent.KEYCODE_DEL:
                if (first) {
                    finish();
                }
                return true;
            default:
                return ListKeys.handle(list, adapter.getCount(), event);
        }
    }

    // ---- Menu ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, R.id.menu_refresh, Menu.NONE, R.string.menu_refresh)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_refresh) {
            refresh();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
