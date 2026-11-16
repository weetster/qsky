package app.qsky.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;

import app.qsky.QSkyApp;
import app.qsky.R;
import app.qsky.atproto.BskyClient;
import app.qsky.atproto.Session;
import app.qsky.atproto.SessionStore;
import app.qsky.atproto.XrpcException;
import app.qsky.util.Background;

/**
 * Handle + app password + server. Enter in the password field logs in, so
 * the whole form works from the Q10 keyboard.
 */
public class LoginActivity extends Activity {

    private EditText identifier;
    private EditText password;
    private EditText code;
    private EditText server;
    private Button login;
    private ProgressBar progress;
    private TextView status;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        identifier = (EditText) findViewById(R.id.identifier);
        password = (EditText) findViewById(R.id.password);
        code = (EditText) findViewById(R.id.code);
        server = (EditText) findViewById(R.id.server);
        login = (Button) findViewById(R.id.login);
        progress = (ProgressBar) findViewById(R.id.progress);
        status = (TextView) findViewById(R.id.status);

        SessionStore store = new SessionStore(this);
        identifier.setText(store.lastIdentifier());
        String lastServer = store.lastServer();
        server.setText(displayServer(lastServer != null ? lastServer : BskyClient.DEFAULT_SERVER));
        if (identifier.length() > 0) {
            password.requestFocus();
        }

        String message = getIntent().getStringExtra(TimelineActivity.EXTRA_MESSAGE);
        if (message != null) {
            showError(message);
        }

        TextView.OnEditorActionListener submit = new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                    submit();
                    return true;
                }
                return false;
            }
        };
        password.setOnEditorActionListener(submit);
        code.setOnEditorActionListener(submit);
        server.setOnEditorActionListener(submit);
        login.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit();
            }
        });
    }

    private void submit() {
        if (busy) {
            return;
        }
        final String srv = BskyClient.normalizeServer(server.getText().toString());
        if (srv == null) {
            showError(getString(R.string.login_bad_server));
            server.requestFocus();
            return;
        }
        final String id = BskyClient.normalizeIdentifier(identifier.getText().toString(), srv);
        if (id.length() == 0) {
            showError(getString(R.string.login_need_identifier));
            identifier.requestFocus();
            return;
        }
        // Generated app passwords are lowercase; the Q10 keyboard may have
        // capitalised the first letter.
        final String pw = password.getText().toString().trim().toLowerCase(Locale.US);
        if (pw.length() == 0) {
            showError(getString(R.string.login_need_password));
            password.requestFocus();
            return;
        }
        if (!BskyClient.looksLikeAppPassword(pw)) {
            showError(getString(R.string.login_not_app_password));
            password.requestFocus();
            return;
        }
        final String token = code.getVisibility() == View.VISIBLE
                ? code.getText().toString().trim() : null;

        setBusy(true);
        status.setVisibility(View.GONE);
        final QSkyApp app = QSkyApp.get(this);
        Background.run(this, new Background.Job<Session>() {
            @Override
            public Session run() throws Exception {
                return app.client().login(srv, id, pw, token);
            }
        }, new Background.Callback<Session>() {
            @Override
            public void done(Session session, Exception error) {
                setBusy(false);
                if (error != null) {
                    onLoginFailed(error);
                    return;
                }
                password.setText("");
                startActivity(new Intent(LoginActivity.this, TimelineActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                finish();
            }
        });
    }

    private void onLoginFailed(Exception error) {
        if (error instanceof XrpcException) {
            XrpcException x = (XrpcException) error;
            if (x.is("AuthFactorTokenRequired")) {
                code.setVisibility(View.VISIBLE);
                code.requestFocus();
                showError(getString(R.string.login_need_code));
                return;
            }
            if (x.is("AuthenticationRequired") || x.status == 401) {
                showError(getString(R.string.login_wrong_password));
                password.requestFocus();
                return;
            }
            if (x.status == 429) {
                showError(getString(R.string.login_rate_limited));
                return;
            }
            if (x.serverMessage != null && x.serverMessage.length() > 0) {
                showError(x.serverMessage);
                return;
            }
        }
        showError(Errors.describe(error));
    }

    private void setBusy(boolean b) {
        busy = b;
        login.setEnabled(!b);
        login.setText(b ? R.string.login_in_progress : R.string.login_button);
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private static String displayServer(String url) {
        return url.startsWith("https://") ? url.substring("https://".length()) : url;
    }

    /**
     * The session expired somewhere deep in the app: drop every screen and
     * show the login form with a note.
     */
    static void reopenAfterExpiry(Activity from) {
        Intent i = new Intent(from, LoginActivity.class)
                .putExtra(TimelineActivity.EXTRA_MESSAGE, from.getString(R.string.session_expired))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        from.startActivity(i);
        from.finish();
    }

    /** Back from login leaves the app rather than returning to a dead timeline. */
    @Override
    public void onBackPressed() {
        moveTaskToBack(true);
    }
}
