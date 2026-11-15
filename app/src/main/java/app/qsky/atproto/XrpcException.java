package app.qsky.atproto;

import java.io.IOException;

/**
 * An XRPC call that reached the server and got an error response.
 * {@link #error} is the XRPC error name (e.g. "ExpiredToken"), or null if
 * the body wasn't a standard XRPC error.
 */
public class XrpcException extends IOException {

    public final int status;
    public final String error;
    public final String serverMessage;

    public XrpcException(int status, String error, String serverMessage) {
        super(describe(status, error, serverMessage));
        this.status = status;
        this.error = error;
        this.serverMessage = serverMessage;
    }

    public boolean is(String name) {
        return name.equals(error);
    }

    private static String describe(int status, String error, String message) {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP ").append(status);
        if (error != null) {
            sb.append(' ').append(error);
        }
        if (message != null && message.length() > 0) {
            sb.append(": ").append(message);
        }
        return sb.toString();
    }
}
