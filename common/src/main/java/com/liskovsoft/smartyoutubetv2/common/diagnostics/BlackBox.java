package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.prefs.DebuggingData;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

/**
 * Super logging (Settings → Debugging, see DebuggingData#isSuperLoggingEnabled): the app's state (see LastState#buildNow) every 2 s, with
 * the whole process's memory (see ProcessMemory#summarize) taken every 30 s, in a file mapped into memory. A write to it is the
 * kernel's page once made: a kill (the low memory killer's SIGKILL runs nothing of the app's) or a native crash leaves the last one, so
 * the next start tells the process's last seconds (see LastState#findPrevious), not its last save, which is up to 30 s or a screen
 * change before the end (8HZX9306's and 12PSY2W4's were 20 s and 72 s).<br/>
 * Two slots, written in turn, each with its sequence number and the CRC of its record: one cut short by the end is skipped for the
 * other. The sequence goes on from the process before's, and this one's slots are cleared before its first write, so a slot of the
 * process before is never taken for this one's.
 */
public final class BlackBox {
    static final long INTERVAL_MS = 2_000;
    /**
     * Of the writes: the memory's summary is slow (the process's every mapping is read), taken every 30 s
     */
    static final int SUMMARY_EVERY = 15;
    /**
     * Not backed up with the app's files (see BackupAndRestoreManager): a restored one would be another process's, another device's
     */
    private static final String FILE_NAME = "diagnostics_black_box";
    private static final int MAGIC = 0x45454242;
    private static final int SLOTS = 2;
    private static final int SLOT_BYTES = 4096;
    /**
     * The magic, the sequence number, the record's length and its CRC
     */
    private static final int HEADER_BYTES = 4 + 8 + 4 + 8;
    private static final int MAX_RECORD_BYTES = SLOT_BYTES - HEADER_BYTES;
    /**
     * The process before's last record, read as this one starts (see #init). Null for none.
     */
    @Nullable
    private static volatile String sPrevious;
    /**
     * Null while it's off
     */
    @Nullable
    private static MappedByteBuffer sBuffer;
    private static long sSeq;
    @Nullable
    private static ScheduledExecutorService sTimer;
    @Nullable
    private static ScheduledFuture<?> sTask;
    /**
     * On the timer's thread
     */
    private static int sWrites;
    @Nullable
    private static JSONObject sSummary;
    private static long sSummaryMs;

    private BlackBox() {
    }

    /**
     * As the process starts (see LastState#onProcessStart): the process before's last record is kept, then the file is written from
     * now on with Super logging on, or removed with it off (its record would be another process's by the next start)
     */
    public static synchronized void init(Context context) {
        File file = getFile(context);
        long[] seq = {0};
        sPrevious = readLast(file, seq);
        sSeq = seq[0];

        if (DebuggingData.instance(context).isSuperLoggingEnabled()) {
            start(context);
        } else if (file.exists() && !file.delete()) {
            android.util.Log.e("BlackBox", "Can't remove " + file);
        }
    }

    /**
     * Super logging turned on or off (Settings → Debugging)
     */
    public static synchronized void setEnabled(Context context, boolean isEnabled) {
        if (isEnabled) {
            start(context);
        } else {
            stop(context);
        }
    }

    /**
     * The process before's last record, with its "ts" (wall clock) and "pid": a copy. Null for none.
     */
    @Nullable
    static JSONObject getPrevious() {
        String previous = sPrevious;

        try {
            return previous != null ? new JSONObject(previous) : null;
        } catch (JSONException e) {
            return null;
        }
    }

    /**
     * Written now, on the caller's thread: e.g. as the process ends (see LastState#onEnding). Nothing while it's off. Never throws.
     */
    static synchronized void recordNow(JSONObject state) {
        MappedByteBuffer buffer = sBuffer;

        if (buffer == null) {
            return;
        }

        try {
            state.put("superLogging", true);
            byte[] record = state.toString().getBytes(StandardCharsets.UTF_8);

            if (record.length > MAX_RECORD_BYTES) {
                android.util.Log.e("BlackBox", "Can't record: " + record.length + " bytes");
                return;
            }

            CRC32 crc = new CRC32();
            crc.update(record);
            long seq = ++sSeq;
            int offset = (int) (seq % SLOTS) * SLOT_BYTES;
            // Not a record while it's written: an end in the middle leaves the other slot's
            buffer.putInt(offset, 0);
            ByteBuffer body = buffer.duplicate();
            body.position(offset + HEADER_BYTES);
            body.put(record);
            buffer.putLong(offset + 4, seq);
            buffer.putInt(offset + 12, record.length);
            buffer.putLong(offset + 16, crc.getValue());
            buffer.putInt(offset, MAGIC);
        } catch (JSONException | RuntimeException e) {
            android.util.Log.e("BlackBox", "Can't record: " + e);
        }
    }

    private static void start(Context context) {
        if (sTask != null) {
            return;
        }

        Context app = context.getApplicationContext();

        if (!open(getFile(app))) {
            return;
        }

        if (sTimer == null) {
            sTimer = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "black-box");
                thread.setDaemon(true);
                return thread;
            });
        }

        sWrites = 0;
        sSummary = null;
        sTask = sTimer.scheduleWithFixedDelay(() -> write(app), 0, INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private static void stop(Context context) {
        if (sTask != null) {
            sTask.cancel(false);
            sTask = null;
        }

        sBuffer = null;
        File file = getFile(context);

        if (file.exists() && !file.delete()) {
            android.util.Log.e("BlackBox", "Can't remove " + file);
        }
    }

    /**
     * On the timer's thread. A task that throws isn't run again: nothing is thrown.
     */
    private static void write(Context context) {
        try {
            JSONObject state = LastState.buildNow(context);

            if (sWrites++ % SUMMARY_EVERY == 0) {
                JSONObject summary = ProcessMemory.summarize();

                if (summary != null) {
                    sSummary = summary;
                    sSummaryMs = System.currentTimeMillis();
                }
            }

            if (sSummary != null) {
                JSONObject memory = new JSONObject(sSummary.toString());
                memory.put("agoMs", Math.max(0, System.currentTimeMillis() - sSummaryMs));
                state.put("memory", memory);
            }

            recordNow(state);
        } catch (Throwable e) {
            android.util.Log.e("BlackBox", "Can't record: " + e);
        }
    }

    /**
     * The file, both slots cleared: the process before's records were read (see #init)
     */
    private static boolean open(File file) {
        try (RandomAccessFile access = new RandomAccessFile(file, "rw")) {
            access.setLength((long) SLOTS * SLOT_BYTES);
            // Kept after the channel closes
            MappedByteBuffer buffer = access.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, (long) SLOTS * SLOT_BYTES);

            for (int i = 0; i < SLOTS; i++) {
                buffer.putInt(i * SLOT_BYTES, 0);
            }

            sBuffer = buffer;

            return true;
        } catch (IOException | RuntimeException e) {
            android.util.Log.e("BlackBox", "Can't open " + file + ": " + e);
            sBuffer = null;

            return false;
        }
    }

    /**
     * The newest whole record of the file, null for none
     *
     * @param seq given its sequence number, 0 for none
     */
    @Nullable
    private static String readLast(File file, long[] seq) {
        if (!file.isFile()) {
            return null;
        }

        byte[] bytes = new byte[SLOTS * SLOT_BYTES];
        int read = 0;

        try (FileInputStream input = new FileInputStream(file)) {
            int count;

            while (read < bytes.length && (count = input.read(bytes, read, bytes.length - read)) > 0) {
                read += count;
            }
        } catch (IOException e) {
            return null;
        }

        ByteBuffer buffer = ByteBuffer.wrap(bytes, 0, read);
        String result = null;

        for (int i = 0; i < SLOTS; i++) {
            int offset = i * SLOT_BYTES;

            if (offset + HEADER_BYTES > read || buffer.getInt(offset) != MAGIC) {
                continue;
            }

            long slotSeq = buffer.getLong(offset + 4);
            int length = buffer.getInt(offset + 12);
            long crc = buffer.getLong(offset + 16);

            if (length <= 0 || length > MAX_RECORD_BYTES || offset + HEADER_BYTES + length > read || slotSeq <= seq[0]) {
                continue;
            }

            CRC32 check = new CRC32();
            check.update(bytes, offset + HEADER_BYTES, length);

            if (check.getValue() != crc) {
                continue;
            }

            seq[0] = slotSeq;
            result = new String(bytes, offset + HEADER_BYTES, length, StandardCharsets.UTF_8);
        }

        return result;
    }

    private static File getFile(Context context) {
        return new File(context.getApplicationContext().getNoBackupFilesDir(), FILE_NAME);
    }
}
