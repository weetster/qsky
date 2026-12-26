package app.qsky.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.json.JSONObject;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.BskyClient;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.Profile;
import app.qsky.atproto.Session;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.atproto.SessionStore;
import app.qsky.atproto.XrpcException;
import app.qsky.util.Background;
import app.qsky.util.ImageLoader;
import app.qsky.util.Times;

/**
 * An account's profile ({@code app.bsky.actor.getProfile}): avatar, name,
 * handle, bio, counts and how you relate to it, above its posts
 * ({@code app.bsky.feed.getAuthorFeed}, pinned post first). The header
 * scrolls with the posts so the 720x720 screen isn't half header.
 *
 * Keys: F switch posts / posts and replies / media, Enter open thread,
 * U the current post's author (for reposts), R refresh, M load more,
 * Backspace back, plus C / P / E / I / L / S / Y and T / B / Space /
 * Shift+Space / J / K as in the timeline.
 */
public class ProfileActivity extends Activity {

    static final String EXTRA_ACTOR = "app.qsky.ACTOR";
    static final String EXTRA_HANDLE = "app.qsky.HANDLE";

    private static final int PAGE_SIZE = 30;
    private static final int MAX_ITEMS = 600;

    /** getAuthorFeed filters, in the order F cycles through them. */
    private static final String[] FILTERS = {
            "posts_and_author_threads", "posts_with_replies", "posts_with_media"};
    private static final int[] FILTER_NAMES = {
            R.string.profile_filter_posts, R.string.profile_filter_replies,
            R.string.profile_filter_media};

    private String actor;
    private String handleHint;
    private String ownDid;

    private TextView title;
    private TextView status;
    private ProgressBar progress;
    private ListView list;
    private View header;
    private ImageView avatar;
    private TextView name;
    private TextView handle;
    private TextView relation;
    private TextView description;
    private TextView stats;
    private TextView filterLabel;
    private TextView footer;
    private PostAdapter adapter;
    private PostActions actions;
    private int avatarSize;

    private Profile profile;
    private int filter;
    private String cursor;
    private boolean loading;
    private boolean reachedEnd;
    /** Feed can't be shown (a block); the footer says why. */
    private boolean feedBlocked;
    /** Bumped on every reload so a late page for an old filter is dropped. */
    private int generation;

    private static final class Page {
        Profile profile;
        List<FeedItem> items = new ArrayList<FeedItem>();
        String cursor;
        boolean blocked;
    }

    /** Opens the profile of {@code actor} (a DID or handle); {@code handle} titles it while loading. */
    static void open(Context context, String actor, String handle) {
        context.startActivity(new Intent(context, ProfileActivity.class)
                .putExtra(EXTRA_ACTOR, actor).putExtra(EXTRA_HANDLE, handle));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        actor = getIntent().getStringExtra(EXTRA_ACTOR);
        if (actor == null || actor.length() == 0) {
            finish();
            return;
        }
        handleHint = getIntent().getStringExtra(EXTRA_HANDLE);
        Session s = new SessionStore(this).load();
        ownDid = s != null ? s.did : "";

        setContentView(R.layout.activity_timeline);
        title = (TextView) findViewById(R.id.title);
        TextView subtitle = (TextView) findViewById(R.id.subtitle);
        status = (TextView) findViewById(R.id.status);
        progress = (ProgressBar) findViewById(R.id.progress);
        list = (ListView) findViewById(R.id.list);
        title.setText(handleHint != null ? "@" + handleHint : getString(R.string.profile_title));
        subtitle.setText(R.string.profile_keys);
        avatarSize = Math.round(64 * getResources().getDisplayMetrics().density);

        header = getLayoutInflater().inflate(R.layout.profile_header, list, false);
        avatar = (ImageView) header.findViewById(R.id.avatar);
        name = (TextView) header.findViewById(R.id.name);
        handle = (TextView) header.findViewById(R.id.handle);
        relation = (TextView) header.findViewById(R.id.relation);
        description = (TextView) header.findViewById(R.id.description);
        stats = (TextView) header.findViewById(R.id.stats);
        filterLabel = (TextView) header.findViewById(R.id.filter);
        filterLabel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                nextFilter();
            }
        });
        handle.setText(handleHint != null ? "@" + handleHint : "");
        avatar.setVisibility(View.INVISIBLE);
        updateFilterLabel();
        list.addHeaderView(header, null, false);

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
                        ThreadActivity.open(ProfileActivity.this, i.uri);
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
        refresh(true);
    }

    // ---- Loading ----

    /** Reloads the first page of posts, and the profile too if {@code withProfile}. */
    private void refresh(final boolean withProfile) {
        final int gen = ++generation;
        setLoading(true);
        final QSkyApp app = QSkyApp.get(this);
        final String who = actor;
        final String f = FILTERS[filter];
        Background.run(this, new Background.Job<Page>() {
            @Override
            public Page run() throws Exception {
                BskyClient client = app.client();
                Profile p = null;
                if (withProfile) {
                    Map<String, String> q = new HashMap<String, String>();
                    q.put("actor", who);
                    p = Profile.parse(client.get("app.bsky.actor.getProfile", q));
                }
                Page page = fetchFeed(client, who, f, null);
                page.profile = p;
                return page;
            }
        }, new Background.Callback<Page>() {
            @Override
            public void done(Page page, Exception error) {
                if (gen != generation) {
                    return;
                }
                setLoading(false);
                if (error != null) {
                    onLoadFailed(error, true);
                    return;
                }
                if (page.profile != null) {
                    showProfile(page.profile);
                }
                feedBlocked = page.blocked;
                adapter.replace(page.items);
                list.setSelection(0);
                cursor = page.cursor;
                reachedEnd = cursor == null || page.items.isEmpty();
                updateFooter();
            }
        });
    }

    private void loadMore() {
        if (loading || reachedEnd || feedBlocked || cursor == null
                || adapter.getCount() >= MAX_ITEMS) {
            return;
        }
        final int gen = generation;
        setLoading(true);
        final String from = cursor;
        final QSkyApp app = QSkyApp.get(this);
        final String who = actor;
        final String f = FILTERS[filter];
        Background.run(this, new Background.Job<Page>() {
            @Override
            public Page run() throws Exception {
                return fetchFeed(app.client(), who, f, from);
            }
        }, new Background.Callback<Page>() {
            @Override
            public void done(Page page, Exception error) {
                if (gen != generation) {
                    return;
                }
                setLoading(false);
                if (error != null) {
                    onLoadFailed(error, false);
                    return;
                }
                adapter.append(page.items);
                cursor = page.cursor;
                reachedEnd = cursor == null || page.items.isEmpty();
                updateFooter();
            }
        });
    }

    private static Page fetchFeed(BskyClient client, String actor, String filter, String cursor)
            throws Exception {
        Map<String, String> q = new HashMap<String, String>();
        q.put("actor", actor);
        q.put("limit", String.valueOf(PAGE_SIZE));
        q.put("filter", filter);
        q.put("cursor", cursor);
        if (cursor == null) {
            q.put("includePins", "true");
        }
        Page p = new Page();
        JSONObject resp;
        try {
            resp = client.get("app.bsky.feed.getAuthorFeed", q);
        } catch (XrpcException e) {
            if (e.is("BlockedActor") || e.is("BlockedByActor")) {
                p.blocked = true;
                return p;
            }
            throw e;
        }
        p.items = FeedItem.parseFeed(resp);
        p.cursor = resp.optString("cursor", null);
        return p;
    }

    private void onLoadFailed(Exception error, boolean firstPage) {
        if (error instanceof SessionExpiredException) {
            LoginActivity.reopenAfterExpiry(this);
            return;
        }
        boolean gone = firstPage && profile == null && error instanceof XrpcException
                && (((XrpcException) error).status == 400 || ((XrpcException) error).status == 404);
        status.setText(gone ? getString(R.string.profile_not_found) : Errors.describe(error));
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
        } else if (feedBlocked) {
            footer.setText(R.string.profile_feed_blocked);
        } else if (adapter.getCount() == 0) {
            footer.setText(reachedEnd ? getString(R.string.profile_empty) : "");
        } else if (reachedEnd || adapter.getCount() >= MAX_ITEMS) {
            footer.setText(R.string.profile_end);
        } else {
            footer.setText(R.string.timeline_load_more);
        }
    }

    // ---- Header ----

    private void showProfile(Profile p) {
        profile = p;
        actor = p.did.length() > 0 ? p.did : actor;
        title.setText(p.displayName.length() > 0 ? p.displayName : "@" + p.handle);
        name.setText(p.displayName.length() > 0 ? p.displayName : p.handle);
        handle.setText("@" + p.handle);

        String rel = relationText(p);
        relation.setText(rel);
        relation.setVisibility(rel != null ? View.VISIBLE : View.GONE);
        relation.setTextColor(getResources().getColor(p.blocking || p.blockedBy
                ? R.color.warning : R.color.accent));

        description.setText(p.description);
        description.setVisibility(p.description.length() > 0 ? View.VISIBLE : View.GONE);

        StringBuilder sb = new StringBuilder();
        sb.append(count(p.followers, "follower", "followers")).append(" · ")
                .append(String.format(Locale.US, "%,d", p.follows)).append(" following · ")
                .append(count(p.posts, "post", "posts"));
        long joined = Times.parseIso(p.createdAt);
        if (joined != 0) {
            sb.append(" · ").append(getString(R.string.profile_joined,
                    new SimpleDateFormat("MMM yyyy", Locale.US).format(new Date(joined))));
        }
        stats.setText(sb);
        bindAvatar();
    }

    private String relationText(Profile p) {
        List<String> parts = new ArrayList<String>();
        if (p.did.equals(ownDid)) {
            parts.add(getString(R.string.profile_you));
        } else if (p.blocking) {
            parts.add(getString(R.string.profile_blocking));
        } else if (p.blockedBy) {
            parts.add(getString(R.string.profile_blocked_by));
        } else if (p.following != null && p.followedBy) {
            parts.add(getString(R.string.profile_mutuals));
        } else if (p.following != null) {
            parts.add(getString(R.string.profile_following));
        } else if (p.followedBy) {
            parts.add(getString(R.string.profile_follows_you));
        }
        if (p.muted) {
            parts.add(getString(R.string.profile_muted));
        }
        if (parts.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String s : parts) {
            sb.append(sb.length() > 0 ? " · " : "").append(s);
        }
        return sb.toString();
    }

    private void bindAvatar() {
        ImageLoader loader = ImageLoader.get(this);
        if (profile != null && profile.avatar != null && Prefs.showImages(this)) {
            avatar.setVisibility(View.VISIBLE);
            loader.load(avatar, profile.avatar, avatarSize, avatarSize, true, null);
        } else {
            loader.cancel(avatar);
            avatar.setImageDrawable(null);
            avatar.setVisibility(profile != null && profile.avatar == null
                    && Prefs.showImages(this) ? View.VISIBLE : View.GONE);
        }
    }

    private static String count(int n, String one, String many) {
        return String.format(Locale.US, "%,d", n) + " " + (n == 1 ? one : many);
    }

    private void nextFilter() {
        filter = (filter + 1) % FILTERS.length;
        updateFilterLabel();
        refresh(false);
    }

    private void updateFilterLabel() {
        filterLabel.setText(getString(R.string.profile_showing, getString(FILTER_NAMES[filter])));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) {
            adapter.setShowImages(Prefs.showImages(this));
            bindAvatar();
        }
    }

    // ---- Rows ----

    private void openThread(int position) {
        FeedItem item = itemAt(position);
        if (item != null && item.canOpen()) {
            ThreadActivity.open(this, item.uri);
        }
    }

    /** The post at list {@code position} (which counts the header), or null. */
    private FeedItem itemAt(int position) {
        int p = position - list.getHeaderViewsCount();
        return p >= 0 && p < adapter.getCount() ? adapter.getItem(p) : null;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PostActions.REQUEST_COMPOSE || resultCode != RESULT_OK) {
            return;
        }
        String parent = data != null ? data.getStringExtra(ComposeActivity.EXTRA_PARENT_URI) : null;
        if (parent != null) {
            actions.replyPosted(parent);
            Toast.makeText(this, R.string.reply_posted, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.posted, Toast.LENGTH_SHORT).show();
            if (actor.equals(ownDid)) {
                refresh(true);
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
                openThread(ListKeys.current(list));
            }
            return true;
        }
        int key = event.getKeyCode();
        boolean first = event.getRepeatCount() == 0;
        switch (key) {
            case KeyEvent.KEYCODE_R:
                if (first) {
                    refresh(true);
                }
                return true;
            case KeyEvent.KEYCODE_M:
                if (first) {
                    loadMore();
                }
                return true;
            case KeyEvent.KEYCODE_F:
                if (first) {
                    nextFilter();
                }
                return true;
            case KeyEvent.KEYCODE_DEL:
                if (first) {
                    finish();
                }
                return true;
            case KeyEvent.KEYCODE_U:
                if (first) {
                    FeedItem item = itemAt(ListKeys.current(list));
                    if (item == null || actor.equals(item.authorDid)) {
                        list.setSelection(0); // Already here: show the header.
                    } else {
                        actions.openProfile(item);
                    }
                }
                return true;
            case KeyEvent.KEYCODE_Y:
                if (first) {
                    if (actor.equals(ownDid)) {
                        list.setSelection(0);
                    } else {
                        actions.openOwnProfile();
                    }
                }
                return true;
            default:
                if (TimelineActivity.isPostKey(key)) {
                    if (first) {
                        TimelineActivity.postKey(actions, key, itemAt(ListKeys.current(list)));
                    }
                    return true;
                }
                return ListKeys.handle(list, list.getHeaderViewsCount() + adapter.getCount(),
                        event);
        }
    }

    // ---- Menu ----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, R.id.menu_filter, Menu.NONE, R.string.menu_filter)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(Menu.NONE, R.id.menu_refresh, Menu.NONE, R.string.menu_refresh)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(Menu.NONE, R.id.menu_compose, Menu.NONE, R.string.menu_compose)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        if (!actor.equals(ownDid)) {
            menu.add(Menu.NONE, R.id.menu_profile, Menu.NONE, R.string.menu_profile)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_filter) {
            nextFilter();
            return true;
        }
        if (id == R.id.menu_refresh) {
            refresh(true);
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
        return super.onOptionsItemSelected(item);
    }
}
