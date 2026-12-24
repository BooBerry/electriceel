package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The app's own log lines, read with logcat: an app reads the lines of its own uid without a permission, those of a process of it that
 * died too (e.g. a native crash's, see AppExits). Not on the main thread.
 */
final class OwnLog {
    private OwnLog() {
    }

    /**
     * The time logcat's -t takes, from a wall clock time: Android 7+'s logcat reads seconds since the epoch
     */
    static String formatSince(long sinceWallMs) {
        return String.format(Locale.US, "%d.%03d", sinceWallMs / 1000, sinceWallMs % 1000);
    }

    /**
     * The last lines logcat writes, as -v brief writes them. With -d it exits once written (it writes no more than its buffers hold).
     *
     * @param timeoutMs logcat is stopped after it: what it wrote till then
     * @param maxLines the last ones are kept
     * @param args logcat's, e.g. "-d", "-v", "brief", "-t", since, "*:W"
     */
    static List<String> read(long timeoutMs, int maxLines, String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add("logcat");
        command.addAll(Arrays.asList(args));
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(timeoutMs);
                process.destroy();
            } catch (InterruptedException e) {
                // Exited in time
            }
        }, "own-log");
        watchdog.setDaemon(true);
        watchdog.start();
        ArrayDeque<String> lines = new ArrayDeque<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;

            while ((line = reader.readLine()) != null) {
                if (lines.size() == maxLines) {
                    lines.removeFirst();
                }

                lines.addLast(line);
            }
        } finally {
            watchdog.interrupt();
            process.destroy();
        }

        return new ArrayList<>(lines);
    }
}
