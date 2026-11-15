package app.qsky.ui;

import java.io.InterruptedIOException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

import app.qsky.atproto.XrpcException;

/** Short, readable error text for the status line. Never includes tokens. */
final class Errors {

    private Errors() {
    }

    static String describe(Throwable t) {
        if (t instanceof UnknownHostException) {
            return "No connection (can't look up " + t.getMessage() + ").";
        }
        if (t instanceof InterruptedIOException) {
            return "The server took too long to answer. Try again.";
        }
        if (t instanceof SSLException) {
            return "Secure connection failed: " + t.getMessage()
                    + ". Check the phone's date and time.";
        }
        if (t instanceof XrpcException) {
            XrpcException x = (XrpcException) t;
            if (x.status == 429) {
                return "Rate limited by the server. Wait a minute and try again.";
            }
            if (x.status >= 500) {
                return "Bluesky server error (HTTP " + x.status + "). Try again later.";
            }
        }
        String msg = t.getMessage();
        return msg != null && msg.length() > 0 ? msg : t.getClass().getSimpleName();
    }
}
