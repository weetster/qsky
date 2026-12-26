package app.qsky.ui;

import android.app.Activity;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Set;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.Posting;
import app.qsky.atproto.Profile;
import app.qsky.atproto.Session;
import app.qsky.atproto.SessionExpiredException;
import app.qsky.atproto.SessionStore;
import app.qsky.util.Background;

/**
 * Follow and unfollow ({@code app.bsky.graph.follow} records). Like likes,
 * the change shows at once and is rolled back if the server says no.
 */
final class FollowActions {

    /** Told on the UI thread whenever a profile's follow state changes. */
    interface Changed {
        void changed(Profile p);
    }

    private final Activity activity;
    private final Changed listener;
    private final String ownDid;
    private final Set<String> busy = new HashSet<String>();

    FollowActions(Activity activity, Changed listener) {
        this.activity = activity;
        this.listener = listener;
        Session s = new SessionStore(activity).load();
        ownDid = s != null ? s.did : "";
    }

    String ownDid() {
        return ownDid;
    }

    /** Follows {@code p}, or unfollows it if the user already follows it. */
    void toggle(final Profile p) {
        if (p == null) {
            return;
        }
        if (p.did.equals(ownDid)) {
            toast(activity.getString(R.string.follow_self));
            return;
        }
        if (p.blocking || p.blockedBy) {
            toast(activity.getString(R.string.follow_blocked));
            return;
        }
        if (!busy.add(p.did)) {
            return;
        }
        final String old = p.following;
        final boolean following = old == null;
        final int delta = following ? 1 : -1;
        p.following = following ? "" : null;
        p.followers = Math.max(0, p.followers + delta);
        listener.changed(p);

        final QSkyApp app = QSkyApp.get(activity);
        final String did = p.did;
        Background.run(activity, new Background.Job<String>() {
            @Override
            public String run() throws Exception {
                Posting posting = new Posting(app.client());
                if (following) {
                    return posting.follow(did);
                }
                posting.undo(old);
                return null;
            }
        }, new Background.Callback<String>() {
            @Override
            public void done(String record, Exception error) {
                busy.remove(did);
                if (error != null) {
                    p.following = old;
                    p.followers = Math.max(0, p.followers - delta);
                    listener.changed(p);
                    if (error instanceof SessionExpiredException) {
                        LoginActivity.reopenAfterExpiry(activity);
                    } else {
                        toast(activity.getString(R.string.action_failed, Errors.describe(error)));
                    }
                    return;
                }
                p.following = record;
                listener.changed(p);
                toast(activity.getString(following ? R.string.followed : R.string.unfollowed,
                        p.handle));
            }
        });
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
