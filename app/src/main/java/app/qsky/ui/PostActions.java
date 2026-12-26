package app.qsky.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.FeedItem;
import app.qsky.atproto.Posting;
import app.qsky.atproto.Session;
import app.qsky.atproto.SessionStore;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.util.Background;

/**
 * Reply, like and repost for the posts in a list. Likes and reposts show
 * at once and are undone on screen if the server call fails. The same post
 * can be in a list more than once (reposted by two people, say), so every
 * row with the post's URI is updated.
 *
 * Keys (handled by the activities): C new post, E reply, I images, L like,
 * S repost, U the author's profile, Y your own profile, O mentions and links.
 */
final class PostActions {

    static final int REQUEST_COMPOSE = 1;

    /** Shown as the record URI while a like or repost is being created. */
    private static final String PENDING = "";

    /** Opens a post's thread (the long-press menu's first item). */
    interface Opener {
        void open(FeedItem item);
    }

    private final Activity activity;
    private final PostAdapter adapter;
    /** Posts with a like or repost call in flight ("like:" / "repost:" + URI). */
    private final Set<String> busy = new HashSet<String>();

    PostActions(Activity activity, PostAdapter adapter) {
        this.activity = activity;
        this.adapter = adapter;
    }

    void compose() {
        ComposeActivity.newPost(activity, REQUEST_COMPOSE);
    }

    /** A new post that opens the camera first. */
    void cameraPost() {
        ComposeActivity.cameraPost(activity, REQUEST_COMPOSE);
    }

    /** Opens the post's pictures (or its quoted post's) full screen. */
    void viewImages(FeedItem item) {
        if (item != null && !item.placeholder) {
            ImageViewerActivity.openFor(activity, item);
        }
    }

    /** Opens the profile of the post's author. */
    void openProfile(FeedItem item) {
        if (item != null && !item.placeholder && item.authorDid.length() > 0) {
            ProfileActivity.open(activity, item.authorDid, item.authorHandle);
        }
    }

    /** Opens the logged-in user's own profile. */
    void openOwnProfile() {
        Session s = new SessionStore(activity).load();
        if (s != null) {
            ProfileActivity.open(activity, s.did, s.handle);
        }
    }

    /** The O key: the post's mentions and links, to open one. */
    void openLinks(FeedItem item) {
        if (item != null && !item.placeholder) {
            LinkText.choose(activity, LinkText.choices(activity, item));
        }
    }

    void reply(FeedItem item) {
        if (item == null || !item.isPost()) {
            return;
        }
        if (item.replyDisabled) {
            toast(activity.getString(R.string.reply_disabled));
            return;
        }
        ComposeActivity.reply(activity, REQUEST_COMPOSE, item);
    }

    void toggleLike(FeedItem item) {
        if (item == null || !item.isPost()) {
            return;
        }
        final String key = "like:" + item.uri;
        if (!busy.add(key)) {
            return;
        }
        final String uri = item.uri;
        final String cid = item.cid;
        final String old = item.viewerLike;
        final boolean liking = old == null;
        setLike(uri, liking ? PENDING : null, liking ? 1 : -1);

        final QSkyApp app = QSkyApp.get(activity);
        Background.run(activity, new Background.Job<String>() {
            @Override
            public String run() throws Exception {
                Posting posting = new Posting(app.client());
                if (liking) {
                    return posting.like(uri, cid);
                }
                posting.undo(old);
                return null;
            }
        }, new Background.Callback<String>() {
            @Override
            public void done(String record, Exception error) {
                busy.remove(key);
                if (error != null) {
                    setLike(uri, old, liking ? -1 : 1);
                    failed(error);
                    return;
                }
                setLike(uri, record, 0);
            }
        });
    }

    void toggleRepost(FeedItem item) {
        if (item == null || !item.isPost()) {
            return;
        }
        final String key = "repost:" + item.uri;
        if (!busy.add(key)) {
            return;
        }
        final String uri = item.uri;
        final String cid = item.cid;
        final String old = item.viewerRepost;
        final boolean reposting = old == null;
        setRepost(uri, reposting ? PENDING : null, reposting ? 1 : -1);

        final QSkyApp app = QSkyApp.get(activity);
        Background.run(activity, new Background.Job<String>() {
            @Override
            public String run() throws Exception {
                Posting posting = new Posting(app.client());
                if (reposting) {
                    return posting.repost(uri, cid);
                }
                posting.undo(old);
                return null;
            }
        }, new Background.Callback<String>() {
            @Override
            public void done(String record, Exception error) {
                busy.remove(key);
                if (error != null) {
                    setRepost(uri, old, reposting ? -1 : 1);
                    failed(error);
                    return;
                }
                setRepost(uri, record, 0);
                toast(activity.getString(reposting ? R.string.reposted : R.string.repost_undone));
            }
        });
    }

    /** A reply was posted: count it on the parent's rows. */
    void replyPosted(String parentUri) {
        if (parentUri == null) {
            return;
        }
        for (FeedItem i : rows(parentUri)) {
            i.replyCount++;
        }
        adapter.notifyDataSetChanged();
    }

    /**
     * Long-press menu: view images, reply, like, repost and, if {@code opener} isn't null,
     * open the thread.
     */
    void showMenu(final FeedItem item, final Opener opener) {
        if (item == null || !item.isPost()) {
            if (opener != null && item != null && item.canOpen()) {
                opener.open(item);
            }
            return;
        }
        final List<Runnable> actions = new ArrayList<Runnable>();
        List<String> labels = new ArrayList<String>();
        if (opener != null && item.canOpen()) {
            labels.add(activity.getString(R.string.action_open));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    opener.open(item);
                }
            });
        }
        if (!item.embed.viewable().isEmpty()) {
            labels.add(activity.getString(R.string.action_images));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    ImageViewerActivity.openFor(activity, item);
                }
            });
        }
        if (item.authorDid.length() > 0) {
            labels.add(activity.getString(R.string.action_profile, item.authorHandle));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    openProfile(item);
                }
            });
        }
        if (!LinkText.choices(activity, item).isEmpty()) {
            labels.add(activity.getString(R.string.action_links));
            actions.add(new Runnable() {
                @Override
                public void run() {
                    openLinks(item);
                }
            });
        }
        labels.add(activity.getString(R.string.action_reply));
        actions.add(new Runnable() {
            @Override
            public void run() {
                reply(item);
            }
        });
        labels.add(activity.getString(item.viewerLike == null ? R.string.action_like
                : R.string.action_unlike));
        actions.add(new Runnable() {
            @Override
            public void run() {
                toggleLike(item);
            }
        });
        labels.add(activity.getString(item.viewerRepost == null ? R.string.action_repost
                : R.string.action_unrepost));
        actions.add(new Runnable() {
            @Override
            public void run() {
                toggleRepost(item);
            }
        });
        new AlertDialog.Builder(activity)
                .setTitle("@" + item.authorHandle)
                .setItems(labels.toArray(new String[labels.size()]),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                actions.get(which).run();
                            }
                        })
                .show();
    }

    private void setLike(String uri, String record, int delta) {
        for (FeedItem i : rows(uri)) {
            i.viewerLike = record;
            i.likeCount = Math.max(0, i.likeCount + delta);
        }
        adapter.notifyDataSetChanged();
    }

    private void setRepost(String uri, String record, int delta) {
        for (FeedItem i : rows(uri)) {
            i.viewerRepost = record;
            i.repostCount = Math.max(0, i.repostCount + delta);
        }
        adapter.notifyDataSetChanged();
    }

    private List<FeedItem> rows(String uri) {
        List<FeedItem> out = new ArrayList<FeedItem>();
        for (int p = 0; p < adapter.getCount(); p++) {
            FeedItem i = adapter.getItem(p);
            if (!i.placeholder && uri.equals(i.uri)) {
                out.add(i);
            }
        }
        return out;
    }

    private void failed(Exception error) {
        if (error instanceof SessionExpiredException) {
            LoginActivity.reopenAfterExpiry(activity);
            return;
        }
        toast(activity.getString(R.string.action_failed, Errors.describe(error)));
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
