package app.qsky.net;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.conscrypt.Conscrypt;

/**
 * Wraps an {@link SSLSocketFactory} so every socket it makes has TLS 1.2
 * (and 1.1) turned on.
 *
 * Android 4.1 to 4.4 support TLS 1.2 but leave it off for client sockets,
 * and Bluesky's servers refuse anything older. For Conscrypt sockets this
 * also sets the SNI hostname explicitly.
 */
public final class Tls12SocketFactory extends SSLSocketFactory {

    private static final String[] WANTED = {"TLSv1.2", "TLSv1.1", "TLSv1"};

    private final SSLSocketFactory delegate;

    public Tls12SocketFactory(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return delegate.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return patch(delegate.createSocket(s, host, port, autoClose), host);
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return patch(delegate.createSocket(host, port), host);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return patch(delegate.createSocket(host, port, localHost, localPort), host);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return patch(delegate.createSocket(host, port), null);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
            throws IOException {
        return patch(delegate.createSocket(address, port, localAddress, localPort), null);
    }

    private static Socket patch(Socket socket, String host) {
        if (socket instanceof SSLSocket) {
            SSLSocket ssl = (SSLSocket) socket;
            List<String> supported = Arrays.asList(ssl.getSupportedProtocols());
            List<String> enabled = new ArrayList<String>();
            for (String p : WANTED) {
                if (supported.contains(p)) {
                    enabled.add(p);
                }
            }
            if (!enabled.isEmpty()) {
                ssl.setEnabledProtocols(enabled.toArray(new String[0]));
            }
            if (host != null && isConscrypt(ssl)) {
                Conscrypt.setHostname(ssl, host);
            }
        }
        return socket;
    }

    private static boolean isConscrypt(SSLSocket socket) {
        try {
            return Conscrypt.isConscrypt(socket);
        } catch (Throwable t) {
            // Conscrypt classes or native code not available.
            return false;
        }
    }
}
