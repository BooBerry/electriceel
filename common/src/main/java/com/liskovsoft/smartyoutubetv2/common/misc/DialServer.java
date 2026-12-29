package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.RemoteControlService;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal DIAL server (http://www.dial-multiscreen.org) that makes the app show up in the cast dialog of
 * YouTube senders on the same network, the way smart TVs do.
 *
 * <p>The sender finds us with an SSDP M-SEARCH for {@link #DIAL_ST}, reads the device description
 * (which carries the {@code Application-URL} header) and the state of the "YouTube" app, and launches it with
 * {@code POST /apps/YouTube} and a body of {@code pairingCode=...&theme=cl&dialLaunch=watch|browse}.
 * We register that pairing code for our lounge screen, after which the sender controls us through the lounge
 * session the app already listens to for "Link with TV code".
 *
 * <p>It's started with the app, on a boot before the network is up, and runs for as long as the app does: both listeners start again
 * after an error, and the one for the searches after the network changed too. Each used to end at its first error, for as long as the
 * app ran (TSWWYHMB: both of its runs had the requests' thread and not the searches' one, one of them with the Wi-Fi up).
 */
public class DialServer {
    private static final String TAG = DialServer.class.getSimpleName();
    private static final String SSDP_ADDRESS = "239.255.255.250";
    private static final int SSDP_PORT = 1900;
    private static final String DIAL_ST = "urn:dial-multiscreen-org:service:dial:1";
    private static final String APP_NAME = "YouTube";
    // A port few other apps listen on, as SmartTube's since 35e610d5d: the server can't start while another app holds it
    private static final int HTTP_PORT = 8765;
    private static final int MAX_BODY_SIZE = 16 * 1024;
    /**
     * Of a request's line and of each of its headers, and how many headers: a sender's are a few short ones. What goes past them isn't
     * read on (see readLine): a peer that sent one line without end took the app's memory, and the app with it.
     */
    private static final int MAX_LINE_LENGTH = 8 * 1024;
    private static final int MAX_HEADERS = 100;
    /**
     * Requests handled at once, each on a thread of its own: more are closed unanswered, so a peer can't open them without end
     */
    private static final int MAX_CLIENTS = 8;
    /**
     * A listener that failed starts again after this long, twice as long each time it fails again, or at once when the network changed
     */
    private static final int MIN_RETRY_MS = 3_000;
    private static final int MAX_RETRY_MS = 30_000;
    /**
     * The network's addresses are looked at this often, for a change the system didn't tell of (see watchNetwork)
     */
    private static final int ADDRESS_CHECK_MS = 15_000;
    /**
     * The multicast group is joined anew this often: a switch or an access point that only passes a group's packets on to its members
     * forgets one it hasn't heard of for 260 s (the default of RFC 3376), when nothing on the network asks for them
     */
    private static final int REJOIN_MS = 2 * 60_000;
    /**
     * Who the device says made it, to a sender that reads its description
     */
    private static final String MANUFACTURER = "Electric Eel";
    private static DialServer sInstance;

    private final Context mContext;
    private final String mUdn;
    private final String mFriendlyName;
    private final RemoteControlService mRemoteControlService;
    private final Runnable mOnLaunch;
    private WifiManager.MulticastLock mMulticastLock;
    /**
     * Of the sockets, mRunning and mRestarts: a socket opened as the server stops, or as the network changes, is closed too
     */
    private final Object mLock = new Object();
    private MulticastSocket mSsdpSocket;
    private volatile ServerSocket mHttpSocket;
    /**
     * How many times the listeners were told to start again (see restartSearches)
     */
    private volatile int mRestarts;
    /**
     * The addresses the searches are listened for on (see getLanAddresses), null while they aren't
     */
    @Nullable private volatile String mSearchedAddresses;
    private boolean mIsNetworkWatched;
    private volatile boolean mRunning;
    private volatile boolean mAppRunning;
    private final AtomicInteger mClients = new AtomicInteger();
    private final ConnectivityManager.NetworkCallback mNetworkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            restartSearches();
        }

        @Override
        public void onLost(@NonNull Network network) {
            restartSearches();
        }

        @Override
        public void onLinkPropertiesChanged(@NonNull Network network, @NonNull LinkProperties linkProperties) {
            // Told of its DNS servers, its IPv6 addresses and the like too
            if (!getLanAddresses().toString().equals(mSearchedAddresses)) {
                restartSearches();
            }
        }
    };
    /**
     * The network may have forgotten the device while it slept (see REJOIN_MS), with its Wi-Fi on all along
     */
    private final BroadcastReceiver mScreenOnReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            restartSearches();
        }
    };

    public interface Factory {
        DialServer create();
    }

    public DialServer(Context context, String udn, String friendlyName, RemoteControlService remoteControlService, Runnable onLaunch) {
        mContext = context.getApplicationContext();
        mUdn = udn;
        mFriendlyName = friendlyName;
        mRemoteControlService = remoteControlService;
        mOnLaunch = onLaunch;
    }

    public static synchronized void startStop(boolean enable, Factory factory) {
        if (enable && sInstance == null) {
            sInstance = factory.create();
            sInstance.start();
        } else if (!enable && sInstance != null) {
            sInstance.stop();
            sInstance = null;
        }
    }

    private void start() {
        mRunning = true;

        WifiManager wifiManager = (WifiManager) mContext.getSystemService(Context.WIFI_SERVICE);
        if (wifiManager != null) {
            mMulticastLock = wifiManager.createMulticastLock(TAG);
            mMulticastLock.setReferenceCounted(false);
            mMulticastLock.acquire();
        }

        watchNetwork();
        mContext.registerReceiver(mScreenOnReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON));

        Thread httpThread = new Thread(this::runHttp, "DialHttp");
        httpThread.setDaemon(true);
        httpThread.start();

        Thread ssdpThread = new Thread(this::runSsdp, "DialSsdp");
        ssdpThread.setDaemon(true);
        ssdpThread.start();
    }

    private void stop() {
        synchronized (mLock) {
            mRunning = false;
            closeQuietly(mSsdpSocket);
            closeQuietly(mHttpSocket);
            mLock.notifyAll();
        }
        mContext.unregisterReceiver(mScreenOnReceiver);
        if (mIsNetworkWatched) {
            getConnectivityManager().unregisterNetworkCallback(mNetworkCallback);
            mIsNetworkWatched = false;
        }
        if (mMulticastLock != null && mMulticastLock.isHeld()) {
            mMulticastLock.release();
        }
    }

    private ConnectivityManager getConnectivityManager() {
        return (ConnectivityManager) mContext.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    /**
     * Asks to be told of the Wi-Fi and Ethernet networks as they come, go and change, one without internet too
     */
    private void watchNetwork() {
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build();

        try {
            getConnectivityManager().registerNetworkCallback(request, mNetworkCallback);
            mIsNetworkWatched = true;
        } catch (RuntimeException e) {
            // E.g. the app has too many of them. A change is found all the same, only later (see ADDRESS_CHECK_MS).
            Log.e(TAG, "Can't watch the network: %s", e.getMessage());
        }
    }

    /**
     * The searches are listened for anew, on the network as it is now: at once, also when it's waited for after an error
     */
    private void restartSearches() {
        synchronized (mLock) {
            mRestarts++;
            closeQuietly(mSsdpSocket);
            mLock.notifyAll();
        }
    }

    /**
     * After an error of a listener
     *
     * @param restarts mRestarts when the listener started
     * @return how long to wait after the next one
     */
    private int awaitRetry(int retryMs, int restarts) {
        long endMs = SystemClock.elapsedRealtime() + retryMs;

        synchronized (mLock) {
            while (mRunning && mRestarts == restarts) {
                long leftMs = endMs - SystemClock.elapsedRealtime();

                if (leftMs <= 0) {
                    return Math.min(retryMs * 2, MAX_RETRY_MS);
                }

                try {
                    mLock.wait(leftMs);
                } catch (InterruptedException e) {
                    // Nobody interrupts the listeners: they're told by the lock
                }
            }
        }

        return MIN_RETRY_MS;
    }

    // SSDP

    private void runSsdp() {
        int retryMs = MIN_RETRY_MS;

        while (mRunning) {
            int restarts = mRestarts;

            try (MulticastSocket socket = new MulticastSocket(null)) {
                synchronized (mLock) {
                    if (!mRunning || mRestarts != restarts) {
                        continue;
                    }

                    mSsdpSocket = socket;
                }

                List<LanAddress> addresses = getLanAddresses();
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(SSDP_PORT));
                joinGroup(socket, addresses);
                mSearchedAddresses = addresses.toString();
                retryMs = MIN_RETRY_MS;
                Log.d(TAG, "SSDP listening");
                answerSearches(socket, addresses);
                continue; // listened for anew
            } catch (IOException | RuntimeException e) {
                // Uncaught on this thread, a RuntimeException would end the app. Closed by a restart or the stop, it's no error.
                if (mRunning && mRestarts == restarts) {
                    Log.e(TAG, "SSDP error, trying again in %s ms: %s", retryMs, e.getMessage());
                }
            } finally {
                mSearchedAddresses = null;
            }

            retryMs = awaitRetry(retryMs, restarts);
        }
    }

    /**
     * On each of the device's interfaces: with both Wi-Fi and Ethernet, the sender may be on either's network
     *
     * @throws IOException when it's joined on none
     */
    private static void joinGroup(MulticastSocket socket, List<LanAddress> addresses) throws IOException {
        InetSocketAddress group = new InetSocketAddress(InetAddress.getByName(SSDP_ADDRESS), SSDP_PORT);
        IOException error = new IOException("No network yet");
        List<String> joined = new ArrayList<>();

        for (LanAddress address : addresses) {
            String name = address.networkInterface.getName();

            if (joined.contains(name)) {
                continue; // it has more than one address
            }

            try {
                socket.joinGroup(group, address.networkInterface);
                joined.add(name);
            } catch (IOException e) {
                Log.e(TAG, "Can't join the group on %s: %s", name, e.getMessage());
                error = e;
            }
        }

        if (joined.isEmpty()) {
            throw error;
        }
    }

    /**
     * Till it's to be listened for them anew: the network's addresses changed, or the group is to be joined anew (see REJOIN_MS)
     */
    private void answerSearches(MulticastSocket socket, List<LanAddress> addresses) throws IOException {
        byte[] buffer = new byte[2048];
        long nowMs = SystemClock.elapsedRealtime();
        long rejoinMs = nowMs + REJOIN_MS;
        long checkMs = nowMs + ADDRESS_CHECK_MS;

        while (mRunning && nowMs < rejoinMs) {
            if (nowMs >= checkMs) {
                if (!getLanAddresses().toString().equals(addresses.toString())) {
                    return;
                }

                checkMs = nowMs + ADDRESS_CHECK_MS;
            }

            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            socket.setSoTimeout((int) (checkMs - nowMs));

            try {
                socket.receive(packet);
                handleSearch(packet, addresses);
            } catch (SocketTimeoutException e) {
                // Nobody searched meanwhile
            }

            nowMs = SystemClock.elapsedRealtime();
        }
    }

    private void handleSearch(DatagramPacket packet, List<LanAddress> addresses) throws UnsupportedEncodingException {
        String request = new String(packet.getData(), 0, packet.getLength(), "UTF-8");
        if (!request.startsWith("M-SEARCH")) {
            return;
        }
        String st = getHeader(request, "ST");
        if (!DIAL_ST.equals(st) && !"ssdp:all".equals(st)) {
            return;
        }
        // Nothing to find while another app has the port (see runHttp)
        ServerSocket httpSocket = mHttpSocket;
        if (httpSocket == null || !httpSocket.isBound() || httpSocket.isClosed()) {
            return;
        }
        answerSearch(packet.getAddress(), packet.getPort(), getAddressFor(packet.getAddress(), addresses));
    }

    /**
     * The device's address on the sender's network. A sender of none of them (e.g. its search was passed on from another VLAN) gets the
     * first one, which it may reach through its router.
     */
    private static String getAddressFor(InetAddress sender, List<LanAddress> addresses) {
        for (LanAddress address : addresses) {
            if (address.isSameNetwork(sender)) {
                return address.address.getHostAddress();
            }
        }

        return addresses.get(0).address.getHostAddress();
    }

    private void answerSearch(InetAddress address, int port, String ip) throws UnsupportedEncodingException {
        String response = "HTTP/1.1 200 OK\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "EXT:\r\n" +
                "LOCATION: http://" + ip + ":" + HTTP_PORT + "/dd.xml\r\n" +
                "SERVER: Linux/" + Build.VERSION.RELEASE + " UPnP/1.0 ElectricEel/1.0\r\n" +
                "ST: " + DIAL_ST + "\r\n" +
                "USN: uuid:" + mUdn + "::" + DIAL_ST + "\r\n" +
                "BOOTID.UPNP.ORG: 1\r\n" +
                "\r\n";
        byte[] data = response.getBytes("UTF-8");
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.send(new DatagramPacket(data, data.length, address, port));
        } catch (IOException e) {
            Log.e(TAG, "SSDP reply failed: %s", e.getMessage());
        }
    }

    // HTTP

    private void runHttp() {
        int retryMs = MIN_RETRY_MS;

        while (mRunning) {
            int restarts = mRestarts;

            try (ServerSocket socket = new ServerSocket()) {
                synchronized (mLock) {
                    // Stopped before, the stop had nothing to close: the port would stay taken, and the next start couldn't bind it
                    if (!mRunning) {
                        return;
                    }

                    mHttpSocket = socket;
                }

                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(HTTP_PORT));
                retryMs = MIN_RETRY_MS;
                Log.d(TAG, "HTTP listening on %s", HTTP_PORT);
                acceptClients(socket);
            } catch (IOException | RuntimeException e) {
                // E.g. another app has the port
                if (mRunning) {
                    Log.e(TAG, "HTTP error, trying again in %s ms: %s", retryMs, e.getMessage());
                }
            }

            retryMs = awaitRetry(retryMs, restarts);
        }
    }

    private void acceptClients(ServerSocket socket) throws IOException {
        while (mRunning) {
            Socket client = socket.accept();

            if (mClients.incrementAndGet() > MAX_CLIENTS) {
                mClients.decrementAndGet();
                closeQuietly(client);
                continue;
            }

            Thread thread = new Thread(() -> handle(client), "DialClient");
            thread.setDaemon(true);
            thread.start();
        }
    }

    private void handle(Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(10_000);
            InputStream in = socket.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            String requestLine = readLine(reader);
            if (requestLine == null) {
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                return;
            }
            String method = parts[0];
            String path = parts[1];
            int contentLength = 0;
            int headers = 0;
            String line;
            while ((line = readLine(reader)) != null && !line.isEmpty()) {
                if (++headers > MAX_HEADERS) {
                    return;
                }

                int colon = line.indexOf(':');
                if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                    try {
                        contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            String body = "";
            if (contentLength > 0 && contentLength <= MAX_BODY_SIZE) {
                char[] chars = new char[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int count = reader.read(chars, read, contentLength - read);
                    if (count < 0) {
                        break;
                    }
                    read += count;
                }
                body = new String(chars, 0, read);
            }

            OutputStream out = socket.getOutputStream();
            // The address the sender reached the device by, one of its own (see getAddressFor)
            String base = "http://" + socket.getLocalAddress().getHostAddress() + ":" + HTTP_PORT;
            String appPath = "/apps/" + APP_NAME;

            if ("GET".equals(method) && path.startsWith("/dd.xml")) {
                respond(out, "200 OK", "text/xml; charset=utf-8", deviceDescription(),
                        Collections.singletonMap("Application-URL", base + "/apps/"));
            } else if ("GET".equals(method) && stripSlash(path).equals(appPath)) {
                respond(out, "200 OK", "text/xml; charset=utf-8", appStatus(), null);
            } else if ("POST".equals(method) && stripSlash(path).equals(appPath)) {
                String pairingCode = parseForm(body).get("pairingCode");
                mAppRunning = true;
                respond(out, "201 Created", null, null, Collections.singletonMap("Location", base + appPath + "/run"));
                // The sender has the whole of its answer, as it had when the pairing ran apart from the request
                socket.shutdownOutput();
                onLaunch(pairingCode);
            } else if ("DELETE".equals(method) && path.startsWith(appPath)) {
                mAppRunning = false;
                respond(out, "200 OK", null, null, null);
            } else {
                respond(out, "404 Not Found", null, null, null);
            }
        } catch (IOException | RuntimeException e) {
            // Whatever a peer sent: uncaught on this thread, it would end the app
            Log.d(TAG, "HTTP client error: %s", e.getMessage());
        } finally {
            mClients.decrementAndGet();
        }
    }

    /**
     * A line of the request, without its end; null when there's no more. BufferedReader#readLine keeps a line of any length.
     */
    private static String readLine(BufferedReader reader) throws IOException {
        StringBuilder line = new StringBuilder();
        int c;

        while ((c = reader.read()) != -1 && c != '\n') {
            if (line.length() >= MAX_LINE_LENGTH) {
                throw new IOException("A line of more than " + MAX_LINE_LENGTH + " characters");
            }

            if (c != '\r') {
                line.append((char) c);
            }
        }

        return c == -1 && line.length() == 0 ? null : line.toString();
    }

    private void onLaunch(String pairingCode) {
        Log.d(TAG, "Launch requested, pairing code present: %s", pairingCode != null);
        if (pairingCode == null) {
            return;
        }

        // On the request's own thread, answered already: a thread per launch had no limit (see MAX_CLIENTS)
        try {
            // Not once the setting was turned off meanwhile
            if (mRunning && mRemoteControlService.registerPairingCode(pairingCode) && mRunning && mOnLaunch != null) {
                mOnLaunch.run();
            }
        } catch (RuntimeException e) {
            // YouTube can't be reached (e.g. its name isn't resolved): the request throws (see RetrofitHelper#getResponse). Uncaught
            // on a thread of its own, that ended the app.
            Log.e(TAG, "Can't register the pairing code: %s", e.getMessage());
        }
    }

    private String deviceDescription() {
        return "<?xml version=\"1.0\"?>\n" +
                "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">\n" +
                "  <specVersion><major>1</major><minor>0</minor></specVersion>\n" +
                "  <device>\n" +
                "    <deviceType>urn:dial-multiscreen-org:device:dial:1</deviceType>\n" +
                "    <friendlyName>" + escapeXml(mFriendlyName) + "</friendlyName>\n" +
                "    <manufacturer>" + MANUFACTURER + "</manufacturer>\n" +
                "    <modelName>" + escapeXml(Build.MODEL) + "</modelName>\n" +
                "    <UDN>uuid:" + mUdn + "</UDN>\n" +
                "  </device>\n" +
                "</root>";
    }

    private String appStatus() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<service xmlns=\"urn:dial-multiscreen-org:schemas:dial\" dialVer=\"1.7\">\n" +
                "  <name>" + APP_NAME + "</name>\n" +
                "  <options allowStop=\"false\"/>\n" +
                "  <state>" + (mAppRunning ? "running" : "stopped") + "</state>\n" +
                "</service>";
    }

    private static void respond(OutputStream out, String status, String contentType, String body, Map<String, String> headers)
            throws IOException {
        byte[] data = body != null ? body.getBytes("UTF-8") : new byte[0];
        StringBuilder head = new StringBuilder("HTTP/1.1 ").append(status).append("\r\n");
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                head.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
            }
        }
        if (contentType != null) {
            head.append("Content-Type: ").append(contentType).append("\r\n");
        }
        head.append("Content-Length: ").append(data.length).append("\r\n");
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes("UTF-8"));
        out.write(data);
        out.flush();
    }

    // Helpers

    private static String getHeader(String message, String name) {
        for (String line : message.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) {
                return line.substring(colon + 1).trim();
            }
        }
        return null;
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> result = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                result.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private static String stripSlash(String path) {
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    private static String escapeXml(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * The device's IPv4 addresses on its Wi-Fi and Ethernet networks, empty for none
     */
    private static List<LanAddress> getLanAddresses() {
        List<LanAddress> result = new ArrayList<>();

        try {
            Enumeration<NetworkInterface> networkInterfaces = NetworkInterface.getNetworkInterfaces();
            if (networkInterfaces == null) {
                return result;
            }
            for (NetworkInterface networkInterface : Collections.list(networkInterfaces)) {
                if (!networkInterface.isUp() || networkInterface.isLoopback() || networkInterface.isVirtual()) {
                    continue;
                }
                String name = networkInterface.getName().toLowerCase(Locale.ROOT);
                if (!name.startsWith("wlan") && !name.startsWith("eth")) {
                    continue;
                }
                for (InterfaceAddress address : networkInterface.getInterfaceAddresses()) {
                    if (address.getAddress() instanceof Inet4Address && !address.getAddress().isLoopbackAddress()) {
                        result.add(new LanAddress(networkInterface, address.getAddress(), address.getNetworkPrefixLength()));
                    }
                }
            }
        } catch (SocketException | RuntimeException e) {
            // Also called on the system's thread (see mNetworkCallback): uncaught there, it would end the app
            Log.e(TAG, "Can't get local address: %s", e.getMessage());
        }

        return result;
    }

    private static final class LanAddress {
        final NetworkInterface networkInterface;
        final InetAddress address;
        final int prefixLength;

        LanAddress(NetworkInterface networkInterface, InetAddress address, int prefixLength) {
            this.networkInterface = networkInterface;
            this.address = address;
            this.prefixLength = prefixLength;
        }

        boolean isSameNetwork(InetAddress other) {
            if (!(other instanceof Inet4Address) || prefixLength <= 0) {
                return false;
            }

            int mask = -1 << (32 - prefixLength);

            return (toInt(address) & mask) == (toInt(other) & mask);
        }

        private static int toInt(InetAddress address) {
            return ByteBuffer.wrap(address.getAddress()).getInt();
        }

        /**
         * The same for the same address on the same interface. One that went and came back is another one, by its index.
         */
        @NonNull
        @Override
        public String toString() {
            return networkInterface.getName() + "#" + networkInterface.getIndex() + " " + address.getHostAddress() + "/" + prefixLength;
        }
    }

    private static void closeQuietly(DatagramSocket socket) {
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static void closeQuietly(ServerSocket socket) {
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
