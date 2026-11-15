package app.qsky.atproto;

import java.io.IOException;

/** The stored session can't be refreshed any more; the user must log in again. */
public class SessionExpiredException extends IOException {

    public SessionExpiredException(String message) {
        super(message);
    }
}
