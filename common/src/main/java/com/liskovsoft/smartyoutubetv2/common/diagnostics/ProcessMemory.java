package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Debug;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * The whole process's memory, not only the Java heap: what the low memory killer goes by. The Onn 2k stick's process died in front of
 * the user twice in half an hour (8HZX9306, 12PSY2W4), its Java heap at 59-61 of 224 MB each time, and nothing told how big the rest of
 * it was: on the onn 4K Pro the native heap, the code and the graphics were 4 times the Java heap while browsing (104 and 26 MB), and
 * on shield1 the native heap and the graphics alone were 280 of 600 MB playing 4K. Not on the main thread: /proc is read.
 */
final class ProcessMemory {
    private static final int MEGABYTE = 1024 * 1024;
    private static final String STATUS = "/proc/self/status";

    private ProcessMemory() {
    }

    /**
     * Cheap, for each state saved (see LastState): rssMb (what the process has in RAM, the shared code whole), rssAnonMb (its own
     * memory: the heaps, the buffers, the graphics it maps), rssFileMb (its files mapped: the code), swapMb (what's swapped out, zram on
     * most TVs), nativeHeapMb (allocated by malloc: native code's, and the bitmaps' pixels since Android 8). Each left out when the
     * kernel doesn't tell it (RssAnon and RssFile are 4.5+'s).
     */
    static void putUsage(JSONObject state) throws JSONException {
        long[] status = readStatus();
        putKb(state, "rssMb", status[0]);
        putKb(state, "rssAnonMb", status[1]);
        putKb(state, "rssFileMb", status[2]);
        putKb(state, "swapMb", status[3]);
        state.put("nativeHeapMb", Debug.getNativeHeapAllocatedSize() / MEGABYTE);
    }

    /**
     * As dumpsys meminfo's App Summary tells it, in MB: pssMb (the total), javaMb, nativeMb, codeMb, stackMb, graphicsMb (the GPU's and
     * the windows' buffers), privateOtherMb, systemMb. Slow: the process's every mapping is read (tens of ms, more on a slow box), so
     * taken when memory runs low (see LastState#onTrimMemory) and every 30 s with Super logging (see BlackBox). Null when Android
     * doesn't tell it.
     */
    @Nullable
    static JSONObject summarize() {
        try {
            Debug.MemoryInfo info = new Debug.MemoryInfo();
            Debug.getMemoryInfo(info);
            JSONObject result = new JSONObject();
            result.put("pssMb", info.getTotalPss() / 1024);
            putStat(result, "javaMb", info, "summary.java-heap");
            putStat(result, "nativeMb", info, "summary.native-heap");
            putStat(result, "codeMb", info, "summary.code");
            putStat(result, "stackMb", info, "summary.stack");
            putStat(result, "graphicsMb", info, "summary.graphics");
            putStat(result, "privateOtherMb", info, "summary.private-other");
            putStat(result, "systemMb", info, "summary.system");

            return result;
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    /**
     * VmRSS, RssAnon, RssFile and VmSwap in kB, -1 for one not told
     */
    private static long[] readStatus() {
        long[] result = {-1, -1, -1, -1};

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(STATUS), StandardCharsets.US_ASCII))) {
            String line;

            while ((line = reader.readLine()) != null) {
                if (line.startsWith("VmRSS:")) {
                    result[0] = parseKb(line);
                } else if (line.startsWith("RssAnon:")) {
                    result[1] = parseKb(line);
                } else if (line.startsWith("RssFile:")) {
                    result[2] = parseKb(line);
                } else if (line.startsWith("VmSwap:")) {
                    result[3] = parseKb(line);
                }
            }
        } catch (IOException | RuntimeException e) {
            // What was read
        }

        return result;
    }

    /**
     * "VmRSS:	  334304 kB": its kB, -1 when it isn't a number
     */
    private static long parseKb(String line) {
        String value = line.substring(line.indexOf(':') + 1).trim();
        int space = value.indexOf(' ');

        try {
            return Long.parseLong(space > 0 ? value.substring(0, space) : value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void putKb(JSONObject state, String name, long kb) throws JSONException {
        if (kb >= 0) {
            state.put(name, kb / 1024);
        }
    }

    private static void putStat(JSONObject result, String name, Debug.MemoryInfo info, String stat) throws JSONException {
        String kb = info.getMemoryStat(stat);

        if (kb != null) {
            try {
                result.put(name, Long.parseLong(kb) / 1024);
            } catch (NumberFormatException e) {
                // Not told
            }
        }
    }
}
