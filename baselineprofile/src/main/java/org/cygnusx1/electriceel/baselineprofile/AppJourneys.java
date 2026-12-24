package org.cygnusx1.electriceel.baselineprofile;

import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.view.KeyEvent;

import androidx.benchmark.macro.MacrobenchmarkScope;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.BySelector;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import java.io.IOException;
import java.util.List;

/**
 * What a user does most, for the profile and the benchmarks: the start to Home's cards, Browse's rows and sections, a search and a
 * video's start in the player. The app is a fresh install of its own package: signed out, so nothing reaches an account, and on the
 * skin a fresh install has (Modern: the rail on the left, ModernBrowseActivity).
 */
final class AppJourneys {
    /**
     * Home's rows, a section's, the player's first frames: each from the network
     */
    private static final long LOAD_TIMEOUT_MS = 30_000;
    /**
     * Between D-pad presses: the row selected loads its cards' images
     */
    private static final long STEP_MS = 500;
    /**
     * A section selected in the rail loads its rows
     */
    private static final long SECTION_MS = 2_000;
    /**
     * The rail's entries signed out, below Home: Shorts, Kids, Sports, Live, Gaming, News, Music have cards (Channels, Subscriptions
     * and History below them ask to sign in)
     */
    private static final int RAIL_SECTIONS_WITH_CARDS = 7;
    /**
     * More than the rail's entries: UP that many times from any of them reaches its top
     */
    private static final int RAIL_MAX_PRESSES = 16;
    /**
     * A public video that plays signed out everywhere (Rick Astley, Never Gonna Give You Up)
     */
    private static final String VIDEO_URL = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
    private static final String SEARCH_URL = "https://www.youtube.com/results?search_query=nature+documentary";
    /**
     * After the video started: the player's first seconds (the next chunks, the controls' auto-hide)
     */
    private static final long PLAY_MS = 8_000;

    private AppJourneys() {
    }

    static String targetPackage() {
        String packageName = InstrumentationRegistry.getArguments().getString("targetAppId");

        if (packageName == null) {
            throw new IllegalStateException("targetAppId not passed as an instrumentation runner argument (see baselineprofile/build.gradle)");
        }

        return packageName;
    }

    /**
     * The app as freshly installed, each round the same. Without it, Home came back with no rows (the sign-in prompt shown signed
     * out) at the start of a later round, once videos had played: the 4th round of one run, and 4 starts of 4 after one by hand
     * (emulator, 2026-12-16). pm clear keeps the ART profiles, which the profile is read from.
     */
    static void clearData(MacrobenchmarkScope scope) {
        try {
            String result = scope.getDevice().executeShellCommand("pm clear " + scope.getPackageName()).trim();

            if (!result.equals("Success")) {
                throw new AssertionError("pm clear: " + result);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * From the launcher, cold, to Home's first cards
     */
    static void startToHome(MacrobenchmarkScope scope) {
        scope.pressHome();
        scope.startActivityAndWait();
        waitForCards(scope, "Home");
    }

    /**
     * Down Home's rows and along one, then every section of the rail that has cards, then into the last one's rows
     */
    static void browse(MacrobenchmarkScope scope) {
        UiDevice device = scope.getDevice();

        press(device, KeyEvent.KEYCODE_DPAD_DOWN, 3);
        press(device, KeyEvent.KEYCODE_DPAD_RIGHT, 3);
        press(device, KeyEvent.KEYCODE_DPAD_UP, 3);

        // Back along the row to its first card, then the rail
        press(device, KeyEvent.KEYCODE_DPAD_LEFT, 4);

        BySelector railLabel = By.res(scope.getPackageName(), "modern_rail_label");
        BySelector railFocused = By.focused(true).hasDescendant(railLabel);

        if (!device.wait(Until.hasObject(railFocused), LOAD_TIMEOUT_MS)) {
            throw new AssertionError("The rail didn't take the focus");
        }

        // Each entry focused selects its section: up to Home, the rail's second entry (the first is the account's, "Sign in"), then
        // down the sections with cards
        List<UiObject2> labels = device.findObjects(railLabel);

        if (labels.size() < 2) {
            throw new AssertionError("The rail has " + labels.size() + " entries");
        }

        String home = labels.get(1).getText();

        if (home == null) {
            throw new AssertionError("The rail's second entry has no label");
        }

        for (int i = 0; i < RAIL_MAX_PRESSES && !home.equals(focusedText(device, railFocused, railLabel)); i++) {
            press(device, KeyEvent.KEYCODE_DPAD_UP, 1);
        }

        if (!home.equals(focusedText(device, railFocused, railLabel))) {
            throw new AssertionError("The rail's " + home + " wasn't reached");
        }

        for (int i = 0; i < RAIL_SECTIONS_WITH_CARDS; i++) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN);
            SystemClock.sleep(SECTION_MS);
            waitForCards(scope, "the rail's section " + (i + 1));
        }

        press(device, KeyEvent.KEYCODE_DPAD_RIGHT, 1);
        press(device, KeyEvent.KEYCODE_DPAD_DOWN, 2);
        press(device, KeyEvent.KEYCODE_DPAD_RIGHT, 2);
    }

    /**
     * A search from a link (the way voice search and other apps open one) to its results, and along them
     */
    static void search(MacrobenchmarkScope scope) {
        startLink(scope, SEARCH_URL);
        waitForCards(scope, "the search results");
        SystemClock.sleep(SECTION_MS);

        UiDevice device = scope.getDevice();
        press(device, KeyEvent.KEYCODE_DPAD_DOWN, 2);
        press(device, KeyEvent.KEYCODE_DPAD_RIGHT, 2);
    }

    /**
     * A video's start from a link (the way other apps and the launcher's cards open one), till it plays and some seconds after
     */
    static void playVideo(MacrobenchmarkScope scope) {
        startLink(scope, VIDEO_URL);

        long deadline = SystemClock.uptimeMillis() + LOAD_TIMEOUT_MS;

        while (!isPlaying(scope)) {
            if (SystemClock.uptimeMillis() > deadline) {
                throw new AssertionError("The video didn't start playing within " + LOAD_TIMEOUT_MS + " ms");
            }

            SystemClock.sleep(500);
        }

        SystemClock.sleep(PLAY_MS);
        scope.getDevice().pressBack();
        scope.getDevice().waitForIdle();
    }

    private static void startLink(MacrobenchmarkScope scope, String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.setPackage(scope.getPackageName());
        scope.startActivityAndWait(intent);
    }

    private static void waitForCards(MacrobenchmarkScope scope, String where) {
        if (!scope.getDevice().wait(Until.hasObject(By.res(scope.getPackageName(), "modern_card_title")), LOAD_TIMEOUT_MS)) {
            throw new AssertionError("No cards in " + where + " within " + LOAD_TIMEOUT_MS + " ms");
        }
    }

    /**
     * The label of the rail's entry with the focus, null when none has it
     */
    private static String focusedText(UiDevice device, BySelector railFocused, BySelector railLabel) {
        UiObject2 focused = device.findObject(railFocused);
        UiObject2 label = focused != null ? focused.findObject(railLabel) : null;

        return label != null ? label.getText() : null;
    }

    private static void press(UiDevice device, int keyCode, int times) {
        for (int i = 0; i < times; i++) {
            device.pressKeyCode(keyCode);
            SystemClock.sleep(STEP_MS);
        }

        device.waitForIdle();
    }

    /**
     * The app's media session is PLAYING: "{state=PLAYING(3)," in dumpsys media_session since Android 14, "{state=3," before
     */
    private static boolean isPlaying(MacrobenchmarkScope scope) {
        String sessions;

        try {
            sessions = scope.getDevice().executeShellCommand("dumpsys media_session");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }

        boolean inApp = false;

        for (String line : sessions.split("\n")) {
            String trimmed = line.trim();

            if (trimmed.startsWith("package=")) {
                inApp = trimmed.equals("package=" + scope.getPackageName());
            } else if (inApp && (trimmed.contains("{state=PLAYING(3),") || trimmed.contains("{state=3,"))) {
                return true;
            }
        }

        return false;
    }
}
