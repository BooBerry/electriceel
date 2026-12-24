package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import androidx.annotation.VisibleForTesting;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;

import javax.net.SocketFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * A new connection's TLS handshake under the short read limit, whatever the requests' limit (see AdaptiveReadTimeout): a handshake that
 * a path blocks doesn't go through by waiting, and another connection does (the class note there, 7146dc08a). Under the long limit, which
 * a slow answer or a slow connect gives every request for 5 minutes, the handshake's socket read timeout was the long one too, and each
 * blocked handshake cost 12 s: C407H0FY's 10 handshake timeouts at 12.0-12.3 s, VQGT8RG7 #1's three at 12.05 s, MYVCTJAM's four in a
 * start that gave up at 60 s, CP4Y7MMZ #1's 12016 ms on the default engine, where the handshakes that went through took 80-900 ms.
 * The answer's reads keep the long limit: the engines set it on the socket again once the handshake is done.
 */
final class HandshakeTimeout {
    private HandshakeTimeout() {
    }

    /**
     * For OkHttp: its sockets, whose first read timeout, set before they connect and their TLS handshake reads under, is kept to
     * handshakeTimeoutMs at most (see ConnectPlan#connectSocket). The next ones, set for the answers' reads once the handshake is done
     * (see RealConnection#newCodec), are as given.
     */
    static SocketFactory socketFactory(int handshakeTimeoutMs) {
        return new ShortFirstSocketFactory(handshakeTimeoutMs);
    }

    /**
     * For HttpURLConnection: its TLS sockets, made over a connected socket, whose read timeout is handshakeTimeoutMs at most till the
     * handshake is done, then the one it had again (the engine sets it again for the answer too, see StreamAllocation#newStream). The
     * delegate's own socket is given back: the engine configures its TLS extensions on it (SNI, ALPN).
     */
    static SSLSocketFactory sslSocketFactory(SSLSocketFactory delegate, int handshakeTimeoutMs) {
        return new ShortHandshakeSslSocketFactory(delegate, handshakeTimeoutMs);
    }

    /**
     * @return the shorter of the two, the handshake's when the one given is none (0: no timeout)
     */
    @VisibleForTesting
    static int shorten(int timeoutMs, int handshakeTimeoutMs) {
        return timeoutMs > 0 ? Math.min(timeoutMs, handshakeTimeoutMs) : handshakeTimeoutMs;
    }

    /**
     * The first read timeout set on it is kept to the handshake's at most
     */
    @VisibleForTesting
    static final class ShortFirstSocket extends Socket {
        private final int mHandshakeTimeoutMs;
        private boolean mIsTimeoutSet;

        ShortFirstSocket(int handshakeTimeoutMs) {
            mHandshakeTimeoutMs = handshakeTimeoutMs;
        }

        @Override
        public synchronized void setSoTimeout(int timeout) throws SocketException {
            if (!mIsTimeoutSet) {
                mIsTimeoutSet = true;
                super.setSoTimeout(shorten(timeout, mHandshakeTimeoutMs));
                return;
            }

            super.setSoTimeout(timeout);
        }
    }

    private static final class ShortFirstSocketFactory extends SocketFactory {
        private final int mHandshakeTimeoutMs;

        ShortFirstSocketFactory(int handshakeTimeoutMs) {
            mHandshakeTimeoutMs = handshakeTimeoutMs;
        }

        @Override
        public Socket createSocket() {
            return new ShortFirstSocket(mHandshakeTimeoutMs);
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            Socket socket = createSocket();
            socket.connect(new InetSocketAddress(host, port));
            return socket;
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            Socket socket = createSocket();
            socket.bind(new InetSocketAddress(localHost, localPort));
            socket.connect(new InetSocketAddress(host, port));
            return socket;
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            Socket socket = createSocket();
            socket.connect(new InetSocketAddress(host, port));
            return socket;
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            Socket socket = createSocket();
            socket.bind(new InetSocketAddress(localAddress, localPort));
            socket.connect(new InetSocketAddress(address, port));
            return socket;
        }
    }

    private static final class ShortHandshakeSslSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory mDelegate;
        private final int mHandshakeTimeoutMs;

        ShortHandshakeSslSocketFactory(SSLSocketFactory delegate, int handshakeTimeoutMs) {
            mDelegate = delegate;
            mHandshakeTimeoutMs = handshakeTimeoutMs;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return mDelegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return mDelegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
            int timeoutMs = socket.getSoTimeout();
            socket.setSoTimeout(shorten(timeoutMs, mHandshakeTimeoutMs));
            Socket result = mDelegate.createSocket(socket, host, port, autoClose);

            if (result instanceof SSLSocket) {
                // The one it had again, as soon as the handshake is done: the engine sets it again for the answer as well
                ((SSLSocket) result).addHandshakeCompletedListener(event -> {
                    try {
                        socket.setSoTimeout(timeoutMs);
                    } catch (SocketException e) {
                        // Closed meanwhile: nothing more is read on it
                    }
                });
            }

            return result;
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return mDelegate.createSocket(host, port);
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return mDelegate.createSocket(host, port, localHost, localPort);
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return mDelegate.createSocket(host, port);
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return mDelegate.createSocket(address, port, localAddress, localPort);
        }

        @Override
        public Socket createSocket() throws IOException {
            return mDelegate.createSocket();
        }
    }
}
