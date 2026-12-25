package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.SyncedSettings;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.PendingSave;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * The settings changed, with what changed them, kept over app restarts: for a setting that's reported not to stay as it was set (e.g.
 * the auto frame rate back on after it was turned off). Turned on in Settings - Debugging (off by default) and shown there only: it
 * isn't in Submit data, whose server knows the report's fields. Texts aren't recorded, only that they changed (see describe).
 * Written on a thread of its own, in the order made.
 */
public final class SettingsLog {
    private static final String TAG = "SettingsLog";
    static final String FILE = "settings_log.txt";
    static final int MAX_LINES = 300;
    /**
     * Past it, the file is cut to its last lines: it isn't rewritten for each one
     */
    static final long MAX_BYTES = 64 * 1024;
    /**
     * Of the app's own calls that led to a change
     */
    private static final int MAX_CALLS = 4;
    /**
     * Of a save, at most: the first one of a setting has all its defaults
     */
    private static final int MAX_FIELDS = 8;
    private static final int MAX_SOURCES_CHARS = 600;
    private static final String APP_PACKAGE = "com.liskovsoft.";
    /**
     * What every save goes through: not told
     */
    private static final Set<String> SAVERS = new HashSet<>(Arrays.asList(SettingsLog.class.getName(), PendingSave.class.getName(),
            DataSaverBase.class.getName(), AppPrefs.class.getName()));
    private static final Pattern NUMBER = Pattern.compile("-?\\d{1,15}(\\.\\d{1,10})?");
    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, TAG);
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Known once the Debugging settings are read (see DebuggingData#isSettingsLogEnabled): asked at each change of a setting
     */
    private static volatile boolean sIsEnabled;
    @SuppressLint("StaticFieldLeak")
    private static volatile Context sAppContext;
    /**
     * What asked for the save going on (see PendingSave), of the thread it's on
     */
    private static final ThreadLocal<String> sSaveSource = new ThreadLocal<>();

    private SettingsLog() {
    }

    public static void record(String event) {
        if (!sIsEnabled) {
            return;
        }

        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date()) + " " + event;
        File file = getFile();

        sExecutor.execute(() -> append(file, line));
    }

    /**
     * As {@link #record}, with the calls that led to it
     */
    public static void recordWithSource(String event) {
        if (sIsEnabled) {
            record(event + ", by " + describeSource(new Throwable().getStackTrace()));
        }
    }

    public static boolean isEnabled() {
        return sIsEnabled;
    }

    public static void setEnabled(Context context, boolean enable) {
        sAppContext = context.getApplicationContext();
        sIsEnabled = enable;
    }

    /**
     * What's asking now, null with the log off
     */
    @Nullable
    public static String getSource() {
        return sIsEnabled ? describeSource(new Throwable().getStackTrace()) : null;
    }

    /**
     * A save made later than it was asked for (see PendingSave): the changes in it are told by what asked for it
     */
    public static void runSave(@Nullable String source, Runnable save) {
        if (source == null) {
            save.run();
            return;
        }

        sSaveSource.set(source);

        try {
            save.run();
        } finally {
            sSaveSource.remove();
        }
    }

    /**
     * The fields a save changes, by their index, e.g. "Saving video_player_data: 16: true -> false". None changed: not recorded.
     *
     * @param key of the settings, without the account's profile
     */
    public static void recordSave(String key, @Nullable String oldData, @Nullable String newData) {
        if (!sIsEnabled) {
            return;
        }

        String changes = describeChanges(oldData, newData, !SyncedSettings.generalDataKey().equals(key));

        if (changes != null) {
            String source = sSaveSource.get();
            record("Saving " + key + ": " + changes + ", by " + (source != null ? source : getSource()));
        }
    }

    /**
     * The settings are read again (the account changed, or they were synced) before a change was saved
     *
     * @param source of the change (see getSource)
     */
    public static void recordDropped(@Nullable String source) {
        if (sIsEnabled) {
            record("Dropped, not saved yet: a change by " + source);
        }
    }

    /**
     * Of a save that several changes wait for: each of them, the first ones of many
     */
    @Nullable
    public static String joinSources(@Nullable String waiting, @Nullable String source) {
        if (waiting == null || source == null) {
            return source;
        }

        return waiting.contains(source) || waiting.length() > MAX_SOURCES_CHARS ? waiting : waiting + " and " + source;
    }

    /**
     * @param showNumbers no for the general settings: the settings password may be a number
     */
    @Nullable
    static String describeChanges(@Nullable String oldData, @Nullable String newData, boolean showNumbers) {
        String[] oldFields = split(oldData);
        String[] newFields = split(newData);
        StringBuilder result = new StringBuilder();
        int changes = 0;

        for (int i = 0; i < Math.max(oldFields.length, newFields.length); i++) {
            String oldField = getField(oldFields, i);
            String newField = getField(newFields, i);

            if (oldField.equals(newField)) {
                continue;
            }

            if (changes++ < MAX_FIELDS) {
                result.append(changes > 1 ? ", " : "").append(i).append(": ").append(describe(oldField, showNumbers)).append(" -> ")
                        .append(describe(newField, showNumbers));
            }
        }

        if (changes > MAX_FIELDS) {
            result.append(" and ").append(changes - MAX_FIELDS).append(" more");
        }

        return changes > 0 ? result.toString() : null;
    }

    private static String[] split(@Nullable String data) {
        String[] fields = data != null && !data.isEmpty() ? Helpers.splitData(data) : null;

        return fields != null ? fields : new String[0];
    }

    private static String getField(String[] fields, int index) {
        return index < fields.length && fields[index] != null && !fields[index].equals("null") ? fields[index] : "";
    }

    /**
     * A switch or a number as it is. A text isn't told: a password, a name, what was searched for.
     */
    private static String describe(String field, boolean showNumbers) {
        if (field.isEmpty()) {
            return "none";
        }

        return field.equals("true") || field.equals("false") || (showNumbers && NUMBER.matcher(field).matches()) ? field : "text";
    }

    public static String toOnOff(boolean isEnabled) {
        return isEnabled ? "On" : "Off";
    }

    /**
     * Newest first. Blocks till the ones recorded before are written: not on the main thread.
     */
    public static List<String> readAll() throws Exception {
        File file = getFile();

        return sExecutor.submit(() -> {
            List<String> lines = getLast(readLines(file));
            Collections.reverse(lines);
            return lines;
        }).get();
    }

    public static void clear() {
        File file = getFile();

        sExecutor.execute(file::delete);
    }

    /**
     * E.g. "AutoFrameRateController.createAutoFrameRateCategory:1632 < UiOptionItem.onSelect:120"
     */
    static String describeSource(StackTraceElement[] stack) {
        StringBuilder result = new StringBuilder();
        int calls = 0;

        for (StackTraceElement call : stack) {
            String name = call.getClassName();

            if (!name.startsWith(APP_PACKAGE) || SAVERS.contains(name) || call.getMethodName().startsWith("persist")) {
                continue;
            }

            // Of a lambda: the method it's in, e.g. "lambda$applyAfr$3"
            String[] lambda = call.getMethodName().split("\\$");
            String method = lambda.length > 1 && lambda[0].equals("lambda") ? lambda[1] : call.getMethodName();

            result.append(calls == 0 ? "" : " < ").append(name.substring(name.lastIndexOf('.') + 1)).append('.').append(method)
                    .append(':').append(call.getLineNumber());

            if (++calls == MAX_CALLS) {
                break;
            }
        }

        return calls == 0 ? "unknown" : result.toString();
    }

    private static File getFile() {
        return new File(new File(sAppContext.getFilesDir(), PlayerFailureLog.DIR), FILE);
    }

    private static void append(File file, String line) {
        File dir = file.getParentFile();

        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            return;
        }

        if (file.length() > MAX_BYTES) {
            List<String> lines = getLast(readLines(file));
            lines.add(line);
            write(file, lines, false);
        } else {
            write(file, Collections.singletonList(line), true);
        }
    }

    private static List<String> getLast(List<String> lines) {
        return new ArrayList<>(lines.subList(Math.max(0, lines.size() - MAX_LINES), lines.size()));
    }

    private static void write(File file, List<String> lines, boolean append) {
        StringBuilder text = new StringBuilder();

        for (String line : lines) {
            text.append(line).append('\n');
        }

        try (OutputStream out = new FileOutputStream(file, append)) {
            out.write(text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            android.util.Log.e(TAG, "Can't write " + file + ": " + e.getMessage());
        }
    }

    private static List<String> readLines(File file) {
        List<String> result = new ArrayList<>();

        if (!file.exists()) {
            return result;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;

            while ((line = reader.readLine()) != null) {
                result.add(line);
            }
        } catch (IOException e) {
            android.util.Log.e(TAG, "Can't read " + file + ": " + e.getMessage());
        }

        return result;
    }
}
