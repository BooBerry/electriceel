package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import com.liskovsoft.appupdatechecker2.AppUpdateChecker;
import com.liskovsoft.appupdatechecker2.AppUpdateCheckerListener;
import com.liskovsoft.appupdatechecker2.InstallSpace;
import com.liskovsoft.appupdatechecker2.UpdateCheckException;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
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
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpdateErrorsTest {
    private static final String MANIFEST_URL = "https://raw.githubusercontent.com/cygnusx-1-org/electriceel/master/updates/electriceel_stable.json";
    private static final long MIB = 1024 * 1024;
    /**
     * Of Android_TV_11, where the room an update needs was measured (see InstallSpace): 5 % of it is the system's reserve
     */
    private static final long DATA = 6_240_665_600L;
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private int mSavedEngine;
    private Server mServer;

    @Before
    public void setUp() throws IOException {
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(getContext()).getPlayerDataSource();
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        mServer = new Server();
        // Room for the apks: the download asks the storage before it begins (see AppDownloader), and Robolectric's isn't a device's
        InstallSpace.useForTesting(new InstallSpace.Disk(32L * 1024 * MIB, 64L * 1024 * MIB, 16L * 1024 * MIB));
    }

    @After
    public void tearDown() {
        mServer.stop();
        Scrubber.setProxyHost(null);
        PlayerFailureLog.useForTesting(null);
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(mSavedEngine);
        InstallSpace.useForTesting(null);
    }

    @Test
    public void upToDateAndSkippedChecksArentFailures() {
        assertFalse(UpdateErrors.isFailure(new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION)));
        assertFalse(UpdateErrors.isFailure(new IllegalStateException(AppUpdateCheckerListener.UPDATE_CHECK_DISABLED)));
        assertFalse(UpdateErrors.isFailure(null));
        assertTrue(UpdateErrors.isFailure(new UnknownHostException("github.com")));
    }

    @Test
    public void upToDateIsntRecorded() {
        UpdateErrors.record(getContext(), new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION), UpdateErrors.TRIGGER_STARTUP,
                1, -1);
        UpdateErrors.record(getContext(), new IllegalStateException(AppUpdateCheckerListener.UPDATE_CHECK_DISABLED),
                UpdateErrors.TRIGGER_STARTUP, 1, -1);

        assertTrue(PlayerFailureLog.instance(getContext()).readAll().isEmpty());
    }

    /**
     * Written to the failures' log, and so sent with them
     */
    @Test
    public void aFailureIsRecorded() throws Exception {
        UpdateErrors.record(getContext(), new UnknownHostException("github.com"), UpdateErrors.TRIGGER_STARTUP, 1, -1);

        List<JSONObject> failures = PlayerFailureLog.instance(getContext()).readAll();
        assertEquals(1, failures.size());
        JSONObject failure = failures.get(0);
        assertEquals(UpdateErrors.KIND_UPDATE_ERROR, failure.getString("kind"));
        assertEquals("UnknownHostException", failure.getJSONObject("error").getString("class"));
        assertEquals(UpdateErrors.TRIGGER_STARTUP, failure.getJSONObject("details").getString("trigger"));
        assertEquals(1, failure.getJSONObject("details").getInt("attempt"));
        assertFalse(failure.getJSONObject("details").has("retryInMs"));
        // Where the device was at: its network, how long it had been up
        assertTrue(failure.getJSONObject("state").has("network"));
        assertTrue(failure.getJSONObject("state").has("deviceUpMs"));
        // The network settings its requests were made with
        assertTrue(failure.getJSONObject("settings").has("dns"));
        // Not of the player: neither its engine nor what it was told
        assertFalse(failure.has("player"));
        assertFalse(failure.has("commands"));
    }

    /**
     * Each try's answer and error, the stage, the version, the check's attempt and the network
     */
    @Test
    public void theTriesAreInTheDetails() throws Exception {
        IllegalStateException lookup = new IllegalStateException("Interrupted OkHttp request to " + MANIFEST_URL,
                new UnknownHostException("Unable to resolve host \"raw.githubusercontent.com\": No address associated with hostname"));
        JSONException notJson = new JSONException("Value <html><head><title>Hotel of type java.lang.String cannot be converted to JSONObject");
        UpdateCheckException error = new UpdateCheckException(UpdateCheckException.STAGE_APK, "Update apk not downloaded", Arrays.asList(
                new UpdateCheckException.Try(MANIFEST_URL + "?token=secret", 31, -1, null, -1, null, lookup),
                new UpdateCheckException.Try("https://example.com/m.json", 950, 200, "text/html; charset=utf-8", 1_234,
                        "<html><head><title>Sign in</title></head><body>Your address: 192.168.1.20", notJson),
                new UpdateCheckException.Try("https://example.com/ok.json", 120, 200, "application/json", 456, null, null)), "32.90.1");

        JSONObject failure = UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 2, 20_000, false).toJson(1_000, "1", 1, 1);
        JSONObject details = failure.getJSONObject("details");

        assertEquals(UpdateErrors.KIND_UPDATE_ERROR, failure.getString("kind"));
        assertEquals("UpdateCheckException", failure.getJSONObject("error").getString("class"));
        assertEquals("Update apk not downloaded", failure.getJSONObject("error").getString("message"));
        assertEquals("apk", details.getString("stage"));
        assertEquals("32.90.1", details.getString("version"));
        assertEquals("manual", details.getString("trigger"));
        assertEquals(2, details.getInt("attempt"));
        assertEquals(20_000, details.getLong("retryInMs"));
        assertFalse(details.getBoolean("networkValidated"));

        JSONArray tries = details.getJSONArray("tries");
        assertEquals(3, tries.length());

        // No answer: the exception and its cause, and that it couldn't connect. The query is left out.
        JSONObject first = tries.getJSONObject(0);
        assertEquals(MANIFEST_URL + "?…", first.getString("url"));
        assertEquals(31, first.getLong("ms"));
        assertFalse(first.has("httpCode"));
        assertFalse(first.has("contentType"));
        assertFalse(first.has("bytes"));
        assertFalse(first.has("bodyStart"));
        assertEquals(Arrays.asList("IllegalStateException: Interrupted OkHttp request to " + MANIFEST_URL,
                "UnknownHostException: Unable to resolve host \"raw.githubusercontent.com\": No address associated with hostname"),
                strings(first.getJSONArray("error")));
        assertEquals(ConnectionErrors.NO_ADDRESS, first.getString("connectionError"));

        // An answer that isn't JSON: what answered, without the user's address
        JSONObject second = tries.getJSONObject(1);
        assertEquals(200, second.getInt("httpCode"));
        assertEquals("text/html; charset=utf-8", second.getString("contentType"));
        assertEquals(1_234, second.getLong("bytes"));
        assertEquals("<html><head><title>Sign in</title></head><body>Your address: <ip>", second.getString("bodyStart"));
        assertFalse(second.has("connectionError"));

        // One that got what it asked for: no error
        JSONObject third = tries.getJSONObject(2);
        assertEquals(456, third.getLong("bytes"));
        assertFalse(third.has("error"));
    }

    /**
     * An error that isn't the checker's own (e.g. a check asked for while one runs) is recorded with what it has
     */
    @Test
    public void anotherErrorHasNoTries() throws Exception {
        JSONObject failure = UpdateErrors.create(getContext(), new IllegalStateException("checkForUpdates() called while already checking"),
                UpdateErrors.TRIGGER_STARTUP, 1, -1, null).toJson(1_000, "1", 1, 1);
        JSONObject details = failure.getJSONObject("details");

        assertFalse(details.has("stage"));
        assertFalse(details.has("tries"));
        assertFalse(details.has("networkValidated"));
        assertEquals("startup", details.getString("trigger"));
    }

    /**
     * The manifest's server answers 404 with text: its code, type, size and text, the JSON error
     */
    @Test
    public void aManifestNotFound() throws Exception {
        mServer.respond("/m.json", 404, "text/plain; charset=utf-8", "404: Not Found");

        JSONObject aTry = onlyTry(check(mServer.url("/m.json")), UpdateCheckException.STAGE_MANIFEST);

        assertEquals(404, aTry.getInt("httpCode"));
        assertEquals("text/plain; charset=utf-8", aTry.getString("contentType"));
        assertEquals(14, aTry.getLong("bytes"));
        assertEquals("404: Not Found", aTry.getString("bodyStart"));
        assertTrue(aTry.getJSONArray("error").getString(0), aTry.getJSONArray("error").getString(0).startsWith("JSONException: "));
        assertFalse(aTry.has("connectionError"));
    }

    /**
     * A captive portal's page in its place
     */
    @Test
    public void aManifestThatIsntJson() throws Exception {
        mServer.respond("/m.json", 200, "text/html", "<html>\n  <head><title>Hotel Wi-Fi</title></head>\n  <body>Log in from 10.0.0.7</body>\n</html>");

        JSONObject aTry = onlyTry(check(mServer.url("/m.json")), UpdateCheckException.STAGE_MANIFEST);

        assertEquals(200, aTry.getInt("httpCode"));
        assertEquals("text/html", aTry.getString("contentType"));
        assertEquals("<html> <head><title>Hotel Wi-Fi</title></head> <body>Log in from <ip></body> </html>", aTry.getString("bodyStart"));
    }

    /**
     * JSON, but no update manifest: the try that read it has the error
     */
    @Test
    public void jsonThatIsntAManifest() throws Exception {
        mServer.respond("/m.json", 200, "application/json", "{\"hello\": \"world\"}");

        UpdateCheckException error = check(mServer.url("/m.json"));
        JSONObject aTry = onlyTry(error, UpdateCheckException.STAGE_MANIFEST);

        assertEquals("Error in JSON version file.", error.getMessage());
        assertEquals(200, aTry.getInt("httpCode"));
        assertEquals(18, aTry.getLong("bytes"));
        assertEquals("{\"hello\": \"world\"}", aTry.getString("bodyStart"));
        assertTrue(aTry.getJSONArray("error").getString(0), aTry.getJSONArray("error").getString(0).startsWith("JSONException: "));
    }

    /**
     * Nothing listens: it couldn't connect
     */
    @Test
    public void aManifestServerThatRefuses() throws Exception {
        String url;

        try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            url = "http://127.0.0.1:" + closed.getLocalPort() + "/m.json";
        }

        UpdateCheckException error = check(url);
        JSONObject aTry = onlyTry(error, UpdateCheckException.STAGE_MANIFEST);

        assertEquals("Update manifest not read", error.getMessage());
        assertFalse(aTry.has("httpCode"));
        assertFalse(aTry.has("bytes"));
        assertEquals(ConnectionErrors.REFUSED, aTry.getString("connectionError"));
        // The failure's own error is the try's: its causes go down to the refusal
        JSONObject failure = UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 1, 10_000, true).toJson(1_000, "1", 1, 1);
        assertTrue(failure.getJSONObject("error").getJSONArray("causes").toString(),
                failure.getJSONObject("error").getJSONArray("causes").toString().contains("ConnectException"));
    }

    /**
     * Every manifest URL tried, in order
     */
    @Test
    public void eachManifestUrlIsTried() throws Exception {
        mServer.respond("/a.json", 503, "text/plain", "busy");
        mServer.respond("/b.json", 500, "text/plain", "error");

        JSONArray tries = buildTries(check(mServer.url("/a.json"), mServer.url("/b.json")));

        assertEquals(2, tries.length());
        // The local server's address is left out, as any other
        assertEquals(mServer.scrubbedUrl("/a.json"), tries.getJSONObject(0).getString("url"));
        assertEquals(503, tries.getJSONObject(0).getInt("httpCode"));
        assertEquals(mServer.scrubbedUrl("/b.json"), tries.getJSONObject(1).getString("url"));
        assertEquals(500, tries.getJSONObject(1).getInt("httpCode"));
    }

    /**
     * The manifest read, its apk a page: the apk's try, with the version it was to be
     */
    @Test
    public void anApkThatIsAPage() throws Exception {
        mServer.respond("/m.json", 200, "application/json", "{\"package\": {\"downloadUrl\": \"" + mServer.url("/app.apk") +
                "\"}, \"999.0.0\": {\"versionCode\": 9999, \"changelog\": [\"New\"]}}");
        mServer.respond("/app.apk", 200, "text/html", "<html><body>Rate limited</body></html>");

        UpdateCheckException error = check(mServer.url("/m.json"));
        JSONObject details = UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 1, 10_000, true)
                .toJson(1_000, "1", 1, 1).getJSONObject("details");

        assertEquals(UpdateCheckException.STAGE_APK, details.getString("stage"));
        assertEquals("999.0.0", details.getString("version"));
        JSONObject aTry = details.getJSONArray("tries").getJSONObject(0);
        assertEquals(mServer.scrubbedUrl("/app.apk"), aTry.getString("url"));
        assertEquals(200, aTry.getInt("httpCode"));
        assertEquals("text/html", aTry.getString("contentType"));
        assertEquals(38, aTry.getLong("bytes"));
        assertEquals("<html><body>Rate limited</body></html>", aTry.getString("bodyStart"));
        assertTrue(aTry.getJSONArray("error").getString(0), aTry.getJSONArray("error").getString(0)
                .startsWith("IllegalStateException: Too small for an apk: 38 bytes"));
    }

    /**
     * Downloaded whole, but not an apk of the app: the try that downloaded it has why
     */
    @Test
    public void anApkThatIsntTheApps() throws Exception {
        byte[] notAnApk = new byte[1_100_000];
        Arrays.fill(notAnApk, (byte) 'x');
        mServer.respond("/m.json", 200, "application/json", "{\"package\": {\"downloadUrl\": \"" + mServer.url("/app.apk") +
                "\"}, \"999.0.0\": {\"versionCode\": 9999, \"changelog\": [\"New\"]}}");
        mServer.respond("/app.apk", 200, "application/vnd.android.package-archive", notAnApk);

        UpdateCheckException error = check(mServer.url("/m.json"));
        JSONObject details = UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 1, 10_000, true)
                .toJson(1_000, "1", 1, 1).getJSONObject("details");

        assertEquals(UpdateCheckException.STAGE_APK, details.getString("stage"));
        assertEquals("Downloaded apk isn't an update of " + getContext().getPackageName(), error.getMessage());
        JSONObject aTry = details.getJSONArray("tries").getJSONObject(0);
        assertEquals(1_100_000, aTry.getLong("bytes"));
        assertEquals(Collections.singletonList("IllegalStateException: not an apk: 1100000 bytes"), strings(aTry.getJSONArray("error")));
    }

    /**
     * No room for the apk and the installer's copies of it (SmartTube #6654): refused before its body is read, nothing written, and the
     * other server not asked (it's the same storage). The details have the storage's numbers.
     */
    @Test
    public void anApkWithoutRoomIsntDownloaded() throws Exception {
        // Where it's downloaded to (see AppDownloader#APK_DIR)
        File apkFile = new File(new File(getContext().getNoBackupFilesDir(), "updates"), "update.apk");
        apkFile.delete();
        // 37 MiB free, all of it in the system's reserve: the system says 0 can be written
        InstallSpace.useForTesting(new InstallSpace.Disk(37 * MIB, DATA, 0));
        byte[] apk = new byte[1_100_000];
        mServer.respond("/m.json", 200, "application/json", "{\"package\": {\"downloadUrlList\": [\"" + mServer.url("/a.apk") + "\", \"" +
                mServer.url("/b.apk") + "\"]}, \"999.0.0\": {\"versionCode\": 9999, \"changelog\": [\"New\"]}}");
        mServer.respond("/a.apk", 200, "application/vnd.android.package-archive", apk);
        mServer.respond("/b.apk", 200, "application/vnd.android.package-archive", apk);

        UpdateCheckException error = check(mServer.url("/m.json"));
        JSONObject details = UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 1, -1, true)
                .toJson(1_000, "1", 1, 1).getJSONObject("details");

        assertEquals("Not enough space for the update", error.getMessage());
        assertEquals(UpdateCheckException.STAGE_APK, details.getString("stage"));
        assertEquals("999.0.0", details.getString("version"));
        JSONArray tries = details.getJSONArray("tries");
        assertEquals(1, tries.length());
        JSONObject aTry = tries.getJSONObject(0);
        assertEquals(mServer.scrubbedUrl("/a.apk"), aTry.getString("url"));
        assertEquals(200, aTry.getInt("httpCode"));
        assertFalse(aTry.has("bytes"));
        assertTrue(aTry.getJSONArray("error").getString(0),
                aTry.getJSONArray("error").getString(0).startsWith("NotEnoughSpaceException: Not enough space: "));
        assertFalse(apkFile.exists());

        JSONObject space = details.getJSONObject("space");
        assertEquals(1_100_000, space.getLong("apkBytes"));
        // The download and the installer's 2 (Android 8 to 13)
        assertEquals(3, space.getInt("copies"));
        // Not known before the download: the check before the install counts them
        assertEquals(0, space.getLong("libBytes"));
        assertEquals(37 * MIB, space.getLong("freeBytes"));
        assertEquals(0, space.getLong("allocatableBytes"));
        // The copies and the reserve, 5 % of DATA
        assertEquals(3 * 1_100_000 + 312_033_280, space.getLong("neededBytes"));
        assertEquals(DATA, space.getLong("totalBytes"));
    }

    /**
     * A check of the URLs, forced, till it fails
     */
    private UpdateCheckException check(String... urls) {
        Exception[] result = new Exception[1];
        AppUpdateChecker checker = new AppUpdateChecker(getContext(), new AppUpdateCheckerListener() {
            @Override
            public void onUpdateFound(String versionName, List<String> changelog, String apkPath) {
                result[0] = new IllegalStateException("An update was found: " + versionName);
            }

            @Override
            public void onUpdateError(Exception error) {
                result[0] = error;
            }
        });

        checker.forceCheckForUpdates(urls);
        long endMs = System.currentTimeMillis() + 20_000;

        while (result[0] == null && System.currentTimeMillis() < endMs) {
            ShadowLooper.idleMainLooper();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        assertNotNull("The check didn't end", result[0]);
        assertTrue(String.valueOf(result[0]), result[0] instanceof UpdateCheckException);

        return (UpdateCheckException) result[0];
    }

    private JSONObject onlyTry(UpdateCheckException error, String stage) throws JSONException {
        JSONObject details = UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 1, 10_000, true)
                .toJson(1_000, "1", 1, 1).getJSONObject("details");
        assertEquals(stage, details.getString("stage"));
        JSONArray tries = details.getJSONArray("tries");
        assertEquals(1, tries.length());

        return tries.getJSONObject(0);
    }

    private JSONArray buildTries(UpdateCheckException error) throws JSONException {
        return UpdateErrors.create(getContext(), error, UpdateErrors.TRIGGER_MANUAL, 1, 10_000, true)
                .toJson(1_000, "1", 1, 1).getJSONObject("details").getJSONArray("tries");
    }

    private static List<String> strings(JSONArray array) throws JSONException {
        String[] result = new String[array.length()];

        for (int i = 0; i < array.length(); i++) {
            result[i] = array.getString(i);
        }

        return Arrays.asList(result);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    /**
     * Answers each path as told, one request per connection
     */
    private static final class Server {
        private final ServerSocket mSocket;
        private final Map<String, Object[]> mResponses = new ConcurrentHashMap<>(); // path -> {code, type, body}

        Server() throws IOException {
            mSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Thread accept = new Thread(() -> {
                while (!mSocket.isClosed()) {
                    try {
                        Socket client = mSocket.accept();
                        new Thread(() -> serve(client)).start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            accept.setDaemon(true);
            accept.start();
        }

        void respond(String path, int code, String contentType, String body) {
            respond(path, code, contentType, body.getBytes(StandardCharsets.UTF_8));
        }

        void respond(String path, int code, String contentType, byte[] body) {
            mResponses.put(path, new Object[] {code, contentType, body});
        }

        String url(String path) {
            return "http://127.0.0.1:" + mSocket.getLocalPort() + path;
        }

        /**
         * As a report has it (see Scrubber)
         */
        String scrubbedUrl(String path) {
            return "http://<ip>:" + mSocket.getLocalPort() + path;
        }

        void stop() {
            try {
                mSocket.close();
            } catch (IOException e) {
                // closed
            }
        }

        private void serve(Socket client) {
            try (Socket c = client) {
                InputStream in = c.getInputStream();
                String requestLine = line(in);

                for (String header = line(in); !header.isEmpty(); header = line(in)) {
                    // The request's headers aren't needed
                }

                Object[] response = mResponses.get(requestLine.split(" ")[1]);
                int code = response != null ? (int) response[0] : 404;
                String type = response != null ? (String) response[1] : "text/plain";
                byte[] body = response != null ? (byte[]) response[2] : new byte[0];
                OutputStream out = c.getOutputStream();
                out.write(("HTTP/1.1 " + code + " X\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length +
                        "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(body);
                out.flush();
            } catch (IOException | RuntimeException e) {
                // The client went away
            }
        }

        private static String line(InputStream in) throws IOException {
            StringBuilder result = new StringBuilder();

            for (int b = in.read(); b != -1 && b != '\n'; b = in.read()) {
                if (b != '\r') {
                    result.append((char) b);
                }
            }

            return result.toString();
        }
    }
}
