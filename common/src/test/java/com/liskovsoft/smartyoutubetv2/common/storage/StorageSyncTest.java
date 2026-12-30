package com.liskovsoft.smartyoutubetv2.common.storage;

import android.content.Context;

import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SyncedSettings;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.ServiceProfileData;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.youtubeapi.service.internal.YouTubeAccountManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The sync against a fake electriceel-storage (the API's behaviour, in memory): joining takes the server's values and sends the
 * missing ones, a change on either side reaches the other, Child mode stops both directions and its end joins again, and a
 * revoked device stops.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class StorageSyncTest {
    private static final String SCOPE = "account:" + AccountKeys.SIGNED_OUT;
    /**
     * The key of the account of signInInArabic, and the one older versions gave it (see AccountKeysTest)
     */
    private static final String ACCOUNT_KEY = "e69667e8d97e664654e4a53fa2ec2a5e";
    private static final String OLD_ACCOUNT_KEY = "b0f797d6f345e2c9dfb604e453fc4dc5";
    private static final String ACCOUNT_SCOPE = "account:" + ACCOUNT_KEY;
    private static final String OLD_ACCOUNT_SCOPE = "account:" + OLD_ACCOUNT_KEY;
    private Context mContext;
    private FakeServer mServer;

    /**
     * The API, in memory: revisions, pulls and pushes (every push applied), an authorization approved at once
     */
    static final class FakeServer {
        final ServerSocket socket;
        final Map<String, Map<String, Object[]>> scopes = new HashMap<>(); // scope -> key -> {json, revision}
        long revision;
        volatile boolean revoked;
        /**
         * The network gone: each connection closed before an answer
         */
        volatile boolean down;
        /**
         * Authorization requests stay waiting rather than approved at once
         */
        volatile boolean undecided;
        /**
         * The requests withdrawn: "<id> <authorization>"
         */
        final java.util.List<String> withdrawn = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile int pushes;
        /**
         * The last push of each key had ifAbsent
         */
        final Map<String, Boolean> ifAbsent = new java.util.concurrent.ConcurrentHashMap<>();
        /**
         * The cursor of each scope in the last pull: the revision the device had pulled to
         */
        final Map<String, Long> pulledTo = new java.util.concurrent.ConcurrentHashMap<>();
        /**
         * The database's ID in the pulls (the server's Group.DatabaseID), null: a server that doesn't tell
         */
        String databaseId;
        /**
         * Restored right after the next push, before the device can pull: {scope, key, json}
         */
        String[] restoreAfterPush;

        FakeServer() throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Thread accept = new Thread(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket client = socket.accept();
                        new Thread(() -> serve(client)).start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            accept.setDaemon(true);
            accept.start();
        }

        void stop() {
            try {
                socket.close();
            } catch (IOException e) {
                // closed
            }
        }

        String url() {
            return "http://127.0.0.1:" + socket.getLocalPort();
        }

        /**
         * One request per connection (Connection: close): the request line, the headers, the body by its length
         */
        private void serve(Socket client) {
            try (Socket c = client) {
                if (down) {
                    return;
                }

                InputStream in = c.getInputStream();
                String requestLine = line(in);
                int length = 0;
                String authorization = "";

                for (String header = line(in); !header.isEmpty(); header = line(in)) {
                    if (header.toLowerCase().startsWith("content-length:")) {
                        length = Integer.parseInt(header.substring(15).trim());
                    } else if (header.toLowerCase().startsWith("authorization:")) {
                        authorization = header.substring(14).trim();
                    }
                }

                byte[] body = new byte[length];
                int read = 0;

                while (read < length) {
                    int n = in.read(body, read, length - read);
                    if (n < 0) {
                        break;
                    }
                    read += n;
                }

                String target = requestLine.split(" ")[1];
                String path = target.contains("?") ? target.substring(0, target.indexOf('?')) : target;
                String method = requestLine.split(" ")[0];
                Object[] response = method.equals("DELETE") && path.startsWith("/api/v1/pairings/")
                        ? withdraw(path.substring("/api/v1/pairings/".length()), authorization)
                        : handle(path.substring("/api/v1".length()), new String(body, StandardCharsets.UTF_8));
                byte[] bytes = ((String) response[1]).getBytes(StandardCharsets.UTF_8);
                OutputStream out = c.getOutputStream();
                out.write(("HTTP/1.1 " + response[0] + " X\r\nContent-Type: application/json\r\nContent-Length: " + bytes.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(bytes);
                out.flush();
            } catch (IOException | RuntimeException e) {
                // The client went away
            }
        }

        private static String line(InputStream in) throws IOException {
            StringBuilder sb = new StringBuilder();
            int b;

            while ((b = in.read()) >= 0 && b != '\n') {
                if (b != '\r') {
                    sb.append((char) b);
                }
            }

            return sb.toString();
        }

        synchronized void set(String scope, String key, String json) {
            revision++;
            scope(scope).put(key, new Object[] {json, revision});
        }

        /**
         * The database restored from an older backup: fewer revisions, other values
         */
        synchronized void restore(String scope, String key, String json) {
            scopes.clear();
            revision = 0;
            set(scope, key, json);
        }

        /**
         * Restored with a new database ID, then taken to the revision given by other devices' changes (of settings of another app
         * version), all before the device pulls again
         */
        synchronized void restore(String scope, String key, String json, String databaseId, long toRevision) {
            restore(scope, key, json);
            this.databaseId = databaseId;

            while (revision < toRevision) {
                set(scope, "another.version" + revision, "1");
            }
        }

        synchronized void setDatabaseId(String databaseId) {
            this.databaseId = databaseId;
        }

        synchronized void restoreAfterPush(String scope, String key, String json) {
            restoreAfterPush = new String[] {scope, key, json};
        }

        synchronized String get(String scope, String key) {
            Object[] entry = scope(scope).get(key);
            return entry != null ? (String) entry[0] : null;
        }

        synchronized long revision() {
            return revision;
        }

        /**
         * The device has pulled the revisions up to this one (its own pushes included), -1 before its first pull
         */
        long pulledTo(String scope) {
            Long cursor = pulledTo.get(scope);
            return cursor != null ? cursor : -1;
        }

        private Map<String, Object[]> scope(String scope) {
            Map<String, Object[]> map = scopes.get(scope);

            if (map == null) {
                map = new HashMap<>();
                scopes.put(scope, map);
            }

            return map;
        }

        private Object[] handle(String path, String body) {
            int status = 200;
            String out;

            try {
                if (path.equals("/info")) {
                    out = "{\"service\":\"electriceel-storage\",\"name\":\"Fake\",\"instanceId\":\"fake\",\"version\":\"test\"}";
                } else if (path.equals("/pairings")) {
                    status = 201;
                    out = "{\"pairingId\":\"p1\",\"pairingSecret\":\"s\",\"code\":\"123 456\",\"expiresAt\":" + (System.currentTimeMillis() + 600_000) + "}";
                } else if (path.startsWith("/pairings/") && undecided) {
                    out = "{\"status\":\"pending\",\"code\":\"123 456\"}";
                } else if (path.startsWith("/pairings/")) {
                    out = "{\"status\":\"approved\",\"deviceId\":\"d1\",\"token\":\"eesd_t\",\"group\":{\"id\":\"g1\",\"name\":\"Test group\"}}";
                } else if (revoked) {
                    status = 401;
                    out = "{\"error\":\"device_unknown\"}";
                } else if (path.equals("/device")) {
                    out = "{\"deviceId\":\"d1\",\"deviceName\":\"TV\",\"group\":{\"id\":\"g1\",\"name\":\"Test group\"},\"needsManifest\":false}";
                } else if (path.equals("/manifest")) {
                    out = "{}";
                } else if (path.equals("/sync/pull")) {
                    out = pull(new JSONObject(body));
                } else if (path.equals("/sync/push")) {
                    out = push(new JSONObject(body));
                } else {
                    status = 404;
                    out = "{}";
                }
            } catch (JSONException e) {
                status = 400;
                out = "{}";
            }

            return new Object[] {status, out};
        }

        private Object[] withdraw(String id, String authorization) {
            withdrawn.add(id + " " + authorization);
            return new Object[] {204, ""};
        }

        private String pull(JSONObject req) throws JSONException {
            JSONObject cursors = req.getJSONObject("cursors");
            boolean waits = req.optInt("wait") > 0;
            JSONArray changes = new JSONArray();
            JSONObject next = new JSONObject();
            String database;

            synchronized (this) {
                database = databaseId;

                for (Iterator<String> it = cursors.keys(); it.hasNext(); ) {
                    String scope = it.next();
                    long since = cursors.getLong(scope);
                    pulledTo.put(scope, since);

                    for (Map.Entry<String, Object[]> e : scope(scope).entrySet()) {
                        if ((long) e.getValue()[1] > since) {
                            JSONObject c = new JSONObject();
                            c.put("scope", scope);
                            c.put("key", e.getKey());
                            c.put("value", new org.json.JSONTokener((String) e.getValue()[0]).nextValue());
                            c.put("revision", e.getValue()[1]);
                            changes.put(c);
                        }
                    }

                    next.put(scope, revision);
                }
            }

            if (changes.length() == 0 && waits) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }

            JSONObject res = new JSONObject().put("changes", changes).put("cursors", next).put("more", false);

            if (database != null) {
                res.put("databaseId", database);
            }

            return res.toString();
        }

        private synchronized String push(JSONObject req) throws JSONException {
            JSONArray changes = req.getJSONArray("changes");
            JSONArray results = new JSONArray();

            for (int i = 0; i < changes.length(); i++) {
                JSONObject c = changes.getJSONObject(i);
                ifAbsent.put(c.getString("key"), c.optBoolean("ifAbsent"));
                Object value = c.get("value");
                String json = value instanceof String ? JSONObject.quote((String) value) : String.valueOf(value);
                set(c.getString("scope"), c.getString("key"), json);
                results.put(new JSONObject().put("scope", c.getString("scope")).put("key", c.getString("key"))
                        .put("status", "applied").put("revision", revision));
            }

            pushes++;
            String res = new JSONObject().put("results", results).put("revision", revision).toString();

            if (restoreAfterPush != null) {
                restore(restoreAfterPush[0], restoreAfterPush[1], restoreAfterPush[2]);
                restoreAfterPush = null;
            }

            return res;
        }

    }

    @Before
    public void setUp() throws IOException {
        mContext = RuntimeEnvironment.getApplication();
        // The services' store is written through MediaServicePrefs (see ServiceProfileData.setData), which reads the app's context from it
        GlobalPreferences.instance(mContext);
        AppPrefs.instance(mContext).onAccountChanged(null); // signed out
        FileHelpers.delete(new File(FileHelpers.getFilesDir(mContext), StorageConfig.DIR));
        StorageSync.resetForTesting();
        mServer = new FakeServer();
    }

    @After
    public void tearDown() {
        StorageSync.resetForTesting();
        YouTubeSignInService.instance().getAccounts().clear();
        AppPrefs.instance(mContext).onAccountChanged(null);
        mServer.stop();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    private static void await(String what, BooleanSupplier condition) {
        await(what, 20_000, condition);
    }

    private static void await(String what, long timeoutMs, BooleanSupplier condition) {
        long end = System.currentTimeMillis() + timeoutMs;

        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper();

            if (condition.getAsBoolean()) {
                return;
            }

            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }

        fail("Timed out waiting for: " + what);
    }

    /**
     * The settings changed are on the disk: a save writes them on another thread (see PendingSave), and the sync reads the files. Woken
     * before, it synced the settings of before, and nothing told it of the new ones: the FileObserver doesn't run in the tests (see
     * StorageSync.pushForTesting).
     */
    private static void saveSettings() {
        ShadowLooper.idleMainLooper();
        SharedPreferencesBase.awaitWrites();
    }

    private void connect() throws IOException {
        StorageSettings.setEnabled(mContext, true);
        StorageSettings.setServer(mContext, mServer.url());
        StorageSettings.setAccountSynced(mContext, AccountKeys.SIGNED_OUT, true);
        StorageSettings.requestAuthorization(mContext);
        await("authorized", () -> StorageSync.instance(mContext).getConfig().isAuthorized());
    }

    @Test
    public void joinsThenSyncsBothWays() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.25f);
        general.setScreensaverTimeoutMs(60_000);
        saveSettings();
        // The group has a subtitle size already, not the screensaver timeout
        mServer.set(SCOPE, "player.subtitleScale", "2");

        connect();
        assertEquals("Test group", StorageSync.instance(mContext).getConfig().getGroupName());

        // Joining: the group's size is taken, the device's timeout sent
        await("the group's size taken", () -> Math.abs(player.getSubtitleScale() - 2.0f) < 0.001);
        await("the timeout sent", () -> "60000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
        assertEquals("2", mServer.get(SCOPE, "player.subtitleScale"));
        // Never had from the server: the group's value would win
        assertEquals(Boolean.TRUE, mServer.ifAbsent.get("general.screensaverTimeoutMs"));
        // Only what's listed: no Child mode, no password
        assertNull(mServer.get(SCOPE, "general.childMode"));

        // Another device changes the size
        mServer.set(SCOPE, "player.subtitleScale", "1.75");
        await("the new size taken", () -> Math.abs(player.getSubtitleScale() - 1.75f) < 0.001);

        // Changed here: sent
        general.setScreensaverTimeoutMs(90_000);
        saveSettings();
        StorageSync.instance(mContext).wake();
        await("the change sent", () -> "90000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
        // A change of a synced setting: the newer one wins
        assertEquals(Boolean.FALSE, mServer.ifAbsent.get("general.screensaverTimeoutMs"));
    }

    @Test
    public void childModeStopsTheSyncAndItsEndJoinsAgain() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));

        general.setChildModeEnabled(true);
        saveSettings();
        StorageSync.instance(mContext).wake();
        sleepPumping(1_500);

        // Neither way: the child's size isn't sent, the group's isn't taken
        player.setSubtitleScale(0.5f);
        saveSettings();
        mServer.set(SCOPE, "player.subtitleScale", "3");
        StorageSync.instance(mContext).wake();
        sleepPumping(1_500);
        assertEquals(0.5f, player.getSubtitleScale(), 0.001f);
        assertEquals("3", mServer.get(SCOPE, "player.subtitleScale"));

        // Child mode off: the account joins again and takes the group's settings
        general.setChildModeEnabled(false);
        saveSettings();
        StorageSync.instance(mContext).wake();
        await("the group's size after Child mode", () -> Math.abs(player.getSubtitleScale() - 3.0f) < 0.001);
    }

    @Test
    public void aRevokedDeviceKeepsItsSettings() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));

        mServer.revoked = true;
        StorageSync.instance(mContext).wake();
        // The status is told after the authorization is forgotten
        await("not authorized", () -> StorageSync.instance(mContext).getStatus().state == StorageSync.State.NOT_AUTHORIZED);
        assertEquals(1.5f, player.getSubtitleScale(), 0.001f);
        assertFalse(StorageSync.instance(mContext).getConfig().isAuthorized());
    }

    @Test
    public void aRestoredServerIsJoinedAgain() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.5f);
        general.setScreensaverTimeoutMs(30_000);
        saveSettings();
        connect();
        await("sent", () -> "30000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
        // Restored once the device has pulled past its pushes: its cursor goes back (aServerRestoredBeforeThePullIsJoinedAgain
        // restores it before that)
        long head = mServer.revision();
        await("pulled past the pushes", () -> mServer.pulledTo(SCOPE) >= head);

        // Back to a backup with one revision: its value is taken, and the revisions this device knew don't hide the next ones
        mServer.restore(SCOPE, "player.subtitleScale", "2.5");
        StorageSync.instance(mContext).wake();
        await("the restored value taken", () -> Math.abs(player.getSubtitleScale() - 2.5f) < 0.001);
        await("the device's own value sent again", () -> "30000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
        mServer.set(SCOPE, "player.subtitleScale", "1.1");
        await("the next change taken", () -> Math.abs(player.getSubtitleScale() - 1.1f) < 0.001);
    }

    @Test
    public void aServerRestoredBeforeThePullIsJoinedAgain() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.5f);
        general.setScreensaverTimeoutMs(30_000);
        saveSettings();
        // Restored right after the device's first push: its cursor is still below the backup's revision, so nothing goes back,
        // and the backup's value has a revision the device had from its push. Only that the cursor is below the revisions of its
        // pushes shows the restore.
        mServer.restoreAfterPush(SCOPE, "player.subtitleScale", "2.5");

        connect();
        await("the restored value taken", () -> Math.abs(player.getSubtitleScale() - 2.5f) < 0.001);
        await("the device's own value sent again", () -> "30000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
    }

    @Test
    public void aRestoredDatabaseIsJoinedAgainAfterTheGroupWentPast() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.5f);
        general.setScreensaverTimeoutMs(30_000);
        saveSettings();
        mServer.setDatabaseId("first");
        connect();
        await("sent", () -> "30000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
        long head = mServer.revision();
        await("pulled past the pushes", () -> mServer.pulledTo(SCOPE) >= head);

        // Restored, and the other devices take the group past this device's cursor before it pulls again: no revision goes back,
        // only the database's ID shows the restore
        mServer.restore(SCOPE, "player.subtitleScale", "2.5", "restored", head + 2);
        StorageSync.instance(mContext).wake();
        await("the restored value taken", () -> Math.abs(player.getSubtitleScale() - 2.5f) < 0.001);
        await("the device's own value sent again", () -> "30000".equals(mServer.get(SCOPE, "general.screensaverTimeoutMs")));
        mServer.set(SCOPE, "player.subtitleScale", "1.1");
        await("the next change taken", () -> Math.abs(player.getSubtitleScale() - 1.1f) < 0.001);
    }

    @Test
    public void syncsTheAccountsContent() throws IOException {
        // Where the services keep it: under Robolectric their context is the first test's (see ServiceProfileData.dataDir)
        File serviceDir = ServiceProfileData.dataDir();
        File searchTags = new File(serviceDir, "anonymous_search_tag_data");
        AppPrefs prefs = AppPrefs.instance(mContext);
        File hiddenVideos = prefs.getDataFile(prefs.getAccountDataKey(null, "hidden_videos_data"));
        FileHelpers.delete(searchTags);
        FileHelpers.delete(hiddenVideos);
        // The services' store and the app's: both taken from the group
        mServer.set(SCOPE, "content.searchHistory", JSONObject.quote("cats%AR%dogs"));
        mServer.set(SCOPE, "content.hiddenVideos", JSONObject.quote("1%OB%Home%OB%card"));

        connect();
        await("the search history taken", () -> "cats%AR%dogs".equals(FileHelpers.getFileContents(searchTags)));
        await("the hidden videos taken", () -> "1%OB%Home%OB%card".equals(FileHelpers.getFileContents(hiddenVideos)));

        // Changed here: sent
        FileHelpers.stringToFileAtomic("cats%AR%dogs%AR%eels", searchTags);
        StorageSync.instance(mContext).wake();
        await("the search history sent", () -> JSONObject.quote("cats%AR%dogs%AR%eels").equals(mServer.get(SCOPE, "content.searchHistory")));
    }

    @Test
    public void aCancelledCodeIsWithdrawnFromTheServer() throws IOException {
        mServer.undecided = true;
        StorageSync sync = StorageSync.instance(mContext);
        StorageSettings.setEnabled(mContext, true);
        StorageSettings.setServer(mContext, mServer.url());
        StorageSettings.requestAuthorization(mContext);
        await("waiting for the authorization", () -> sync.getStatus().state == StorageSync.State.PAIRING);
        assertEquals("123 456", sync.getConfig().getPairingCode());

        // Cancelled here: the server is told, with the request's secret, so the request can't be approved any more
        StorageSettings.cancelAuthorization(mContext);
        await("withdrawn", () -> mServer.withdrawn.contains("p1 Pairing s"));
        assertNull(sync.getConfig().getPairingCode());
        assertFalse(sync.getConfig().isAuthorized());
        assertEquals(StorageSync.State.NOT_AUTHORIZED, sync.getStatus().state);
    }

    @Test
    public void aChangeMadeWhileOffDoesntBeatTheGroup() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));
        long head = mServer.revision();
        await("pulled past the pushes", () -> mServer.pulledTo(SCOPE) >= head);

        // Off: a change here, then a later one from another device
        StorageSettings.setEnabled(mContext, false);
        player.setSubtitleScale(1.2f);
        saveSettings();
        mServer.set(SCOPE, "player.subtitleScale", "2.5");

        // On again: it joins as a new account would, so the group's later value stays and is taken here (it used to be overwritten:
        // the change made while off was sent as made now)
        StorageSettings.setEnabled(mContext, true);
        await("the group's size taken", () -> Math.abs(player.getSubtitleScale() - 2.5f) < 0.001);
        sleepPumping(1_000);
        assertEquals("2.5", mServer.get(SCOPE, "player.subtitleScale"));
    }

    @Test
    public void failedPushesDontPostponeTheRecovery() throws Exception {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));
        StorageSync sync = StorageSync.instance(mContext);

        // The network goes: the loop learns it and waits
        mServer.down = true;
        sync.wake();
        await("offline", () -> sync.getStatus().state == StorageSync.State.OFFLINE);

        // Settings changed meanwhile: each save's push fails, and none of them may lengthen the loop's wait (each used to double
        // it: 2 minutes after six changes)
        for (float scale : new float[] {1.6f, 1.7f, 1.8f, 1.9f, 2.0f, 2.1f}) {
            player.setSubtitleScale(scale);
            saveSettings();
            sync.pushForTesting();
            // A change now and then, as a user makes them: the loop's retry is over before the next one
            sleepPumping(300);
        }

        // Back within seconds: the loop's next try syncs both ways
        mServer.down = false;
        mServer.set(SCOPE, "general.screensaverTimeoutMs", "45000");
        await("the other device's change taken", 12_000, () -> general.getScreensaverTimeoutMs() == 45_000);
        await("the change made offline sent", () -> "2.1".equals(mServer.get(SCOPE, "player.subtitleScale")));
    }

    @Test
    public void syncNowDuringAnOutageDoesntPostponeTheRecovery() throws Exception {
        GeneralData general = GeneralData.instance(mContext);
        connect();
        StorageSync sync = StorageSync.instance(mContext);
        await("synced", () -> sync.getStatus().state == StorageSync.State.SYNCED);

        mServer.down = true;
        sync.wake();
        await("offline", () -> sync.getStatus().state == StorageSync.State.OFFLINE);

        // Sync now, pressed again and again: each press tries at once, and none may lengthen the wait after it
        for (int i = 0; i < 6; i++) {
            sync.wake();
            sleepPumping(300);
        }

        mServer.down = false;
        mServer.set(SCOPE, "general.screensaverTimeoutMs", "45000");
        await("the other device's change taken", 12_000, () -> general.getScreensaverTimeoutMs() == 45_000);
    }

    @Test
    public void aSuccessfulPushEndsTheBackoff() throws Exception {
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));
        StorageSync sync = StorageSync.instance(mContext);

        mServer.down = true;
        sync.wake();
        await("offline", () -> sync.getStatus().state == StorageSync.State.OFFLINE);
        // The loop's tries: at once, after 2 s, after 4 s more; the next one 8 s later
        sleepPumping(7_000);

        // Back, and a setting changed here: its push gets through, so the loop syncs now rather than at the end of its wait
        mServer.down = false;
        mServer.set(SCOPE, "general.screensaverTimeoutMs", "45000");
        player.setSubtitleScale(1.8f);
        saveSettings();
        sync.pushForTesting();
        assertEquals("1.8", mServer.get(SCOPE, "player.subtitleScale"));
        await("the other device's change taken", 4_000, () -> general.getScreensaverTimeoutMs() == 45_000);
        await("synced", () -> sync.getStatus().state == StorageSync.State.SYNCED);
    }

    /**
     * Killed while taking another device's value: written to the data, the sync state not past it yet. It used to look changed
     * here at the next start, and be sent back as made then, beating a later change from a third device.
     */
    @Test
    public void aValueWrittenBeforeAKillIsntSentBack() throws Exception {
        PlayerData player = PlayerData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));
        long head = mServer.revision();
        await("pulled past the pushes", () -> mServer.pulledTo(SCOPE) >= head);

        StorageSync.resetForTesting();
        mServer.set(SCOPE, "player.subtitleScale", "2");
        long taken = mServer.revision();
        player.setSubtitleScale(2.0f);
        saveSettings();
        editState(SCOPE, "player.subtitleScale", key -> key.put("pendingRevision", taken).put("pendingValue", "2").put("pendingExpected", "1.5"));
        // Then a third device
        mServer.set(SCOPE, "player.subtitleScale", "3");

        StorageSync.instance(mContext).start();
        await("the later value taken", () -> Math.abs(player.getSubtitleScale() - 3.0f) < 0.001);
        sleepPumping(1_000);
        assertEquals("3", mServer.get(SCOPE, "player.subtitleScale"));
    }

    /**
     * Killed before the value noted was written, after the pull: the cursor is past it, so only the note brings it
     */
    @Test
    public void aValueNotWrittenBeforeAKillIsWrittenAtTheNextStart() throws Exception {
        PlayerData player = PlayerData.instance(mContext);
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));
        long head = mServer.revision();
        await("pulled past the pushes", () -> mServer.pulledTo(SCOPE) >= head);

        StorageSync.resetForTesting();
        mServer.set(SCOPE, "player.subtitleScale", "2");
        long taken = mServer.revision();
        editState(SCOPE, "player.subtitleScale", key -> key.put("pendingRevision", taken).put("pendingValue", "2").put("pendingExpected", "1.5"));
        editScope(SCOPE, scope -> scope.put("cursor", taken));

        StorageSync.instance(mContext).start();
        await("the value noted written", () -> Math.abs(player.getSubtitleScale() - 2.0f) < 0.001);
        sleepPumping(1_000);
        assertEquals("2", mServer.get(SCOPE, "player.subtitleScale"));
    }

    /**
     * Set to null in the web interface: the app's default here (it used to be refused as a value that doesn't fit, the device
     * keeping its own for good), and nothing sent back
     */
    @Test
    public void aNullFromTheGroupIsTheDefault() throws IOException {
        PlayerData player = PlayerData.instance(mContext);
        AppPrefs prefs = AppPrefs.instance(mContext);
        File playerData = prefs.getDataFile(prefs.getAccountDataKey(null, "video_player_data"));
        player.setSubtitleScale(1.5f);
        saveSettings();
        connect();
        await("the size sent", () -> "1.5".equals(mServer.get(SCOPE, "player.subtitleScale")));

        // A whole data key's null (no data) is SyncValuesTest's
        mServer.set(SCOPE, "player.subtitleScale", "null");
        SyncedSettings.Field scale = SyncedSettings.get("player.subtitleScale");
        await("the size back to the default", () -> SyncValues.read(scale, FileHelpers.getFileContents(playerData)) == null);
        await("the size read again", () -> Math.abs(player.getSubtitleScale() - 1.0f) < 0.001);
        sleepPumping(1_000);
        assertEquals("null", mServer.get(SCOPE, "player.subtitleScale"));
    }

    /**
     * Synced by an older version in Arabic, whose key took the marks around the email and the name in: the tick and the group's
     * settings move to the key every language has, and the device's own fill the gaps
     */
    @Test
    public void whatWasSyncedUnderTheOldKeyIsCarriedOver() throws IOException {
        signInInArabic();
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        player.setSubtitleScale(1.25f);
        general.setScreensaverTimeoutMs(60_000);
        saveSettings();
        mServer.set(OLD_ACCOUNT_SCOPE, "player.subtitleScale", "2");
        new StorageConfig(mContext).setAccountSynced(OLD_ACCOUNT_KEY, true);

        connect();
        await("the group's size taken", () -> Math.abs(player.getSubtitleScale() - 2.0f) < 0.001);
        await("the group's size sent", () -> "2".equals(mServer.get(ACCOUNT_SCOPE, "player.subtitleScale")));
        await("the timeout sent", () -> "60000".equals(mServer.get(ACCOUNT_SCOPE, "general.screensaverTimeoutMs")));
        // The other devices may still be on the older version
        assertEquals("2", mServer.get(OLD_ACCOUNT_SCOPE, "player.subtitleScale"));
        assertNull(mServer.get(OLD_ACCOUNT_SCOPE, "general.screensaverTimeoutMs"));

        StorageConfig config = new StorageConfig(mContext);
        assertTrue(config.isAccountSynced(ACCOUNT_KEY));
        assertFalse(config.isAccountSynced(OLD_ACCOUNT_KEY));

        // Synced as any account from then on
        mServer.set(ACCOUNT_SCOPE, "player.subtitleScale", "1.75");
        await("the new size taken", () -> Math.abs(player.getSubtitleScale() - 1.75f) < 0.001);
    }

    /**
     * Another device, in English or updated already, has synced the account under its key: joined as always, the old key not looked at
     */
    @Test
    public void theGroupsSettingsBeatTheOnesUnderTheOldKey() throws IOException {
        signInInArabic();
        PlayerData player = PlayerData.instance(mContext);
        player.setSubtitleScale(1.25f);
        saveSettings();
        mServer.set(OLD_ACCOUNT_SCOPE, "player.subtitleScale", "2");
        mServer.set(ACCOUNT_SCOPE, "player.subtitleScale", "3");
        new StorageConfig(mContext).setAccountSynced(OLD_ACCOUNT_KEY, true);

        connect();
        await("the group's size taken", () -> Math.abs(player.getSubtitleScale() - 3.0f) < 0.001);
        assertEquals("3", mServer.get(ACCOUNT_SCOPE, "player.subtitleScale"));
        assertEquals(-1, mServer.pulledTo(OLD_ACCOUNT_SCOPE));
    }

    /**
     * Changed offline, then the app updated: the change isn't undone by the value under the old key
     */
    @Test
    public void aChangeNotSentUnderTheOldKeyIsKept() throws Exception {
        signInInArabic();
        PlayerData player = PlayerData.instance(mContext);
        GeneralData general = GeneralData.instance(mContext);
        connect();
        StorageSync.resetForTesting();

        player.setSubtitleScale(1.75f);
        general.setScreensaverTimeoutMs(60_000);
        saveSettings();
        mServer.set(OLD_ACCOUNT_SCOPE, "player.subtitleScale", "1.5");
        mServer.set(OLD_ACCOUNT_SCOPE, "general.screensaverTimeoutMs", "45000");
        new StorageConfig(mContext).setAccountSynced(OLD_ACCOUNT_KEY, true);
        // The sync last had 1.5 and 60 s: the size was changed here since, the timeout by another device
        JSONObject keys = new JSONObject()
                .put("player.subtitleScale", new JSONObject().put("base", 1).put("value", "1.5"))
                .put("general.screensaverTimeoutMs", new JSONObject().put("base", 1).put("value", "60000"));
        JSONObject scope = new JSONObject().put("joined", true).put("cursor", 1).put("keys", keys);
        JSONObject state = new JSONObject().put("version", 1).put("scopes", new JSONObject().put(OLD_ACCOUNT_SCOPE, scope));
        FileHelpers.stringToFileAtomic(state.toString(), stateFile());

        StorageSync.instance(mContext).start();
        await("the change sent", () -> "1.75".equals(mServer.get(ACCOUNT_SCOPE, "player.subtitleScale")));
        await("the other device's change taken", () -> general.getScreensaverTimeoutMs() == 45_000);
        await("the other device's change sent", () -> "45000".equals(mServer.get(ACCOUNT_SCOPE, "general.screensaverTimeoutMs")));
        assertEquals(1.75f, player.getSubtitleScale(), 0.001f);
        StorageSync.instance(mContext).awaitWorker();
        assertFalse(new JSONObject(FileHelpers.getFileContents(stateFile())).getJSONObject("scopes").has(OLD_ACCOUNT_SCOPE));
    }

    /**
     * The account as it's stored on a device in Arabic, selected. Without its token: nothing is asked of YouTube.
     */
    private void signInInArabic() {
        YouTubeAccountManager.instance(YouTubeSignInService.instance()).syncStorage(null); // done: YouTube isn't asked for the accounts
        YouTubeAccount account = YouTubeAccount.from(Helpers.mergeData(1, AccountKeysTest.inArabic("John Doe"), null, true, "token",
                AccountKeysTest.inArabic("john@example.com"), true, null, null, "John_Doe"));
        account.setRefreshToken(null);
        List<Account> accounts = YouTubeSignInService.instance().getAccounts();
        accounts.clear();
        accounts.add(account);
        AppPrefs.instance(mContext).onAccountChanged(account);
    }

    private interface JsonEdit {
        void edit(JSONObject json) throws JSONException;
    }

    private File stateFile() {
        return new File(new File(FileHelpers.getFilesDir(mContext), StorageConfig.DIR), "state.json");
    }

    /**
     * The sync state as a kill leaves it, with the sync stopped
     */
    private void editScope(String scope, JsonEdit edit) throws JSONException {
        JSONObject state = new JSONObject(FileHelpers.getFileContents(stateFile()));
        edit.edit(state.getJSONObject("scopes").getJSONObject(scope));
        FileHelpers.stringToFileAtomic(state.toString(), stateFile());
    }

    private void editState(String scope, String key, JsonEdit edit) throws JSONException {
        editScope(scope, s -> edit.edit(s.getJSONObject("keys").getJSONObject(key)));
    }

    private static void sleepPumping(long ms) {
        long end = System.currentTimeMillis() + ms;

        while (System.currentTimeMillis() < end) {
            ShadowLooper.idleMainLooper();

            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }
}
