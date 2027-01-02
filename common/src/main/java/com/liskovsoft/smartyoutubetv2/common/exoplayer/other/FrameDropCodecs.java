package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The kinds of video (a codec at a size and the frame rate it's decoded at, e.g. "av1 1080p75") that dropped frames on the device with a
 * decoder that declares the video's frame rate (see ErrorFixerController#onHealthFailure), and the videos they did so on. Kept across
 * runs: the device's decoders drop them in every run alike, and each run paid two videos of drops to learn it again. A video's is kept
 * KEEP_MS (e.g. a firmware update may mend the decoder).
 * <p>
 * The rate is the video's times the playback speed: a Sansui's AV1 and AVC 1080p50 dropped frames on video after video at 1.5x, 75 frames
 * a second (6-14 % of AV1's first 10 s), and none at 1x (27XPFNZC: 0 and 1 of 523 and 532; AV1 1080p60 0 and 1), while VP9 1080p50 kept
 * up at 1.5x (9 of 808, 0HCC641V). Kept by the video's own rate, 1.5x drops took AV1 and AVC 1080p50 off at 1x too (0HCC641V,
 * 27XPFNZC, Y36K953Z: the speed was found only from the position against the time).
 * <p>
 * A codec and size that dropped at one rate drops at every higher one: the videos of a kind are counted with those of the same codec and
 * size at lower rates. FBHSKBXY #1: VP9 720p dropped at 2.05x ("vp9 720p62"), then at 2.15x ("vp9 720p65") the kind had no history.
 * Nor does a bigger size keep up at a rate a smaller one dropped at: they're counted with those of the same codec at smaller sizes too.
 * QERERR7C: AV1 720p dropped at 2x ("av1 720p120"), and the next run went straight to AV1 1440p at 2x ("av1 1440p120", no history),
 * 45,214 frames dropped.
 * <p>
 * An AVC video thinned for the speed is a codec of its own for each number of frames decoded, at the rate all of them would be, e.g.
 * "avc/60 1080p120", and one that left the screen short of new pictures is another too, "vp9/short 1080p120" (see FrameThinning).
 * <p>
 * Not the drops of a device that held (its main thread, a late sample, a still picture, see ErrorFixerController#onHealthFailure): a
 * start's burst at a 0.5-1.1 s hold put VP9 and AVC 720p60 here on the Proeletronic box and the HKC (A82ZMX0Z #9-#12, #15), AVC 1080p25
 * and 720p30 on the Skyworth (MGVXCBXR #2, #3), and, most likely from such a burst, a VP9 720p kind of 30 fps or less sent the
 * Proeletronic's 720p60 to AVC 720p30 over VP9 720p30 (H39TZ5YD #1, EQ82C19S #2, #3).
 */
public final class FrameDropCodecs {
    private static final String PREFS = "frame_drop_counts";
    /**
     * Cleared once (see #getPrefs). Of the apps that kept the kinds by the video's own frame rate, whatever the speed (see above): what
     * they kept isn't known to be of 1x. Of the apps that counted the drops of a device that held (see above): what they kept is mostly
     * those, kept 30 days, and a codec a start's burst put here would have been left on its next drops. Of the apps that counted the drops
     * of a playback-thread hold and of a surface that was lost or came back: JHX5G8QQ #2's put AVC 720p30 here, which plays there with no
     * trouble, and #5's 1080p60 went to 720p30, not 720p60, for one such count.
     */
    private static final String[] OLD_PREFS = {"frame_drop_codecs", "frame_drop_rates", "frame_drop_kinds"};
    private static boolean sIsOldCleared;
    @VisibleForTesting
    static final long KEEP_MS = 30L * 24 * 60 * 60 * 1_000;
    /**
     * Of a kind, the latest videos kept: a few more than it takes to tell it (see ErrorFixerController#FRAME_DROP_VIDEOS)
     */
    @VisibleForTesting
    static final int MAX_VIDEOS = 4;
    /**
     * The kinds kept, the one that dropped frames longest ago going first. An AVC one may have four at a speed (see FrameThinning).
     */
    @VisibleForTesting
    static final int MAX_KINDS = 32;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;
    /**
     * Of kindOf: the codec ("vp9"), the size (720), then the rate
     */
    private static final Pattern CODEC_SIZE_RATE = Pattern.compile("^(.+) (\\d{1,4})p(\\d{1,4})$");
    /**
     * Of this process: when each kind dropped frames last (see #hasDroppedLately)
     */
    private static final Map<String, Long> sDroppedMs = new HashMap<>();
    /**
     * Tried again after it: what held the decoder may be gone
     */
    @VisibleForTesting
    static final long LATELY_MS = 2 * 60 * 60 * 1_000;
    /**
     * Of two codecs that dropped frames on one video (see #hasVideoOfBoth): from one evening to the next morning (F3J3SVVA, 9 h)
     */
    @VisibleForTesting
    static final long BOTH_MS = 12 * 60 * 60 * 1_000;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    private FrameDropCodecs() {
    }

    /**
     * E.g. "av1 1080p75" for a 1080p50 video at 1.5x
     *
     * @param size the shorter side, as 1080 of 1920x1080 (or of 1080x1920)
     * @param frameRate the video's
     * @param speed the playback's, 1 for the normal speed: the decoder decodes frameRate times it a second
     */
    public static String kindOf(String codec, int size, float frameRate, float speed) {
        return String.format(Locale.US, "%s %dp%d", codec, size, Math.round(frameRate * (speed > 0 ? speed : 1)));
    }

    /**
     * The video dropped frames on the kind
     *
     * @return how many videos have, this one included, at its rate or a lower one (see #count). 0 with no context (e.g. the player's
     * controllers torn down).
     */
    public static synchronized int add(@Nullable Context context, String kind, String videoId) {
        if (context == null) {
            return 0;
        }

        SharedPreferences prefs = getPrefs(context);
        long now = sClock.now();
        sDroppedMs.put(kind, now);
        Map<String, Long> videos = read(prefs.getString(kind, null), now);
        boolean isNewKind = !prefs.contains(kind);
        // The latest last
        videos.remove(videoId);
        videos.put(videoId, now);

        Iterator<String> oldest = videos.keySet().iterator();

        while (videos.size() > MAX_VIDEOS) {
            oldest.next();
            oldest.remove();
        }

        SharedPreferences.Editor editor = prefs.edit().putString(kind, write(videos));

        if (isNewKind && prefs.getAll().size() >= MAX_KINDS) {
            String stalest = findStalest(prefs, now);

            if (stalest != null) {
                editor.remove(stalest);
            }
        }

        editor.apply();

        Set<String> all = collect(prefs, kind, now);
        all.addAll(videos.keySet());

        return all.size();
    }

    /**
     * The video played its start on the kind with hardly a frame dropped: one video that dropped counts no more, this one itself when it
     * did, else the one that dropped longest ago, of those #count counts for the kind (its decoder keeps up with every kind under it too).
     * Two starts' bursts aren't a decoder that doesn't keep up when others between them played clean. 2VBBTSYQ #13: "av1 2160p60" had
     * two, from starts that went on without a drop, and six videos at 4K60 AV1 between them dropped 0-32 of their first 600 frames: a
     * third start was lowered to 1440p 1.9 s in.
     *
     * @return how many are left, as #count
     */
    public static synchronized int onPlayedClean(@Nullable Context context, String kind, String videoId) {
        if (context == null) {
            return 0;
        }

        SharedPreferences prefs = getPrefs(context);
        long now = sClock.now();

        // The common case: nothing kept, nothing read but the kinds
        if (collect(prefs, kind, now).isEmpty()) {
            return 0;
        }

        Matcher matcher = CODEC_SIZE_RATE.matcher(kind);
        boolean isParsed = matcher.matches();
        String forgivenId = null;
        long forgivenMs = Long.MAX_VALUE;
        Map<String, Map<String, Long>> kinds = new HashMap<>();

        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (!(entry.getValue() instanceof String) || !entry.getKey().equals(kind) && !(isParsed && isDroppedBy(entry.getKey(),
                    matcher.group(1), Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3))))) {
                continue;
            }

            Map<String, Long> videos = read((String) entry.getValue(), now);
            kinds.put(entry.getKey(), videos);

            for (Map.Entry<String, Long> video : videos.entrySet()) {
                // This one before any other
                long ms = video.getKey().equals(videoId) ? Long.MIN_VALUE : video.getValue();

                if (ms < forgivenMs) {
                    forgivenId = video.getKey();
                    forgivenMs = ms;
                }
            }
        }

        SharedPreferences.Editor editor = prefs.edit();

        for (Map.Entry<String, Map<String, Long>> entry : kinds.entrySet()) {
            if (entry.getValue().remove(forgivenId) == null) {
                continue;
            }

            if (entry.getValue().isEmpty()) {
                editor.remove(entry.getKey());
                sDroppedMs.remove(entry.getKey());
            } else {
                editor.putString(entry.getKey(), write(entry.getValue()));
            }
        }

        editor.apply();

        return collect(prefs, kind, now).size();
    }

    /**
     * Some video dropped frames on the kind, within KEEP_MS
     */
    public static synchronized boolean hasDropped(@Nullable Context context, @Nullable String kind) {
        return count(context, kind) > 0;
    }

    /**
     * How many videos dropped frames on the kind, within KEEP_MS (up to MAX_VIDEOS of each kind): at its rate, or a lower one of the same
     * codec and size (a decoder that drops at 62 frames a second drops at 65), or at a rate no higher at a smaller size of the codec
     */
    public static synchronized int count(@Nullable Context context, @Nullable String kind) {
        return context != null && kind != null ? collect(getPrefs(context), kind, sClock.now()).size() : 0;
    }

    /**
     * The video itself dropped frames on the kind, within KEEP_MS, as #count counts it: what it dropped at is no one video's quirk for it
     */
    public static synchronized boolean hasVideo(@Nullable Context context, @Nullable String kind, @Nullable String videoId) {
        return context != null && kind != null && videoId != null && collect(getPrefs(context), kind, sClock.now()).contains(videoId);
    }

    /**
     * One video dropped frames on both kinds, each as #count counts it, within BOTH_MS: two codecs of a size and rate, so it's the rate
     * the device doesn't keep up with, not the one codec's decoder. In another process too, unlike #hasDroppedLately: one codec's drops
     * may be a run's, not those of two on one video. Of the 11 devices that dropped 1080p60 on two codecs, those that did so on videos
     * apart played it for hours otherwise.
     */
    public static synchronized boolean hasVideoOfBoth(@Nullable Context context, @Nullable String kind, @Nullable String otherKind) {
        if (context == null || kind == null || otherKind == null) {
            return false;
        }

        SharedPreferences prefs = getPrefs(context);
        long now = sClock.now();
        Set<String> videos = collect(prefs, kind, now, BOTH_MS);
        videos.retainAll(collect(prefs, otherKind, now, BOTH_MS));

        return !videos.isEmpty();
    }

    /**
     * Some video dropped frames on the kind in this process, within LATELY_MS, as #count counts it. For the normal speed, where a decoder
     * that keeps up with the kind in one run may not in the next: a Mi Box 3's AVC 720p60 and 1080p60 dropped 40-50 frames a second on
     * seven videos of one process, and none of 637 in the next one (E4BHS0RP #11-#38).
     */
    public static synchronized boolean hasDroppedLately(@Nullable String kind) {
        Matcher matcher = kind != null ? CODEC_SIZE_RATE.matcher(kind) : null;
        long now = sClock.now();

        boolean isParsed = matcher != null && matcher.matches();

        for (Map.Entry<String, Long> entry : sDroppedMs.entrySet()) {
            if (now - entry.getValue() > LATELY_MS) {
                continue;
            }

            if (entry.getKey().equals(kind) || isParsed && isDroppedBy(entry.getKey(), matcher.group(1),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)))) {
                return true;
            }
        }

        return false;
    }

    /**
     * What dropped frames on the other kind drops them on the codec at the size and rate: it's of the codec, at the size and a lower rate,
     * or at a smaller size and a rate no higher
     */
    private static boolean isDroppedBy(String otherKind, String codec, int size, int rate) {
        Matcher other = CODEC_SIZE_RATE.matcher(otherKind);

        if (!other.matches() || !codec.equals(other.group(1))) {
            return false;
        }

        int otherSize = Integer.parseInt(other.group(2));
        int otherRate = Integer.parseInt(other.group(3));

        return otherSize == size && otherRate < rate || otherSize < size && otherRate <= rate;
    }

    /**
     * The videos of the kind, of the kinds of its codec and size at a lower rate, and of its codec at a smaller size and a rate no higher
     */
    private static Set<String> collect(SharedPreferences prefs, String kind, long now) {
        return collect(prefs, kind, now, KEEP_MS);
    }

    /**
     * @param withinMs of the drops at most this long ago
     */
    private static Set<String> collect(SharedPreferences prefs, String kind, long now, long withinMs) {
        Set<String> videos = new HashSet<>(read(prefs.getString(kind, null), now, withinMs).keySet());
        Matcher matcher = CODEC_SIZE_RATE.matcher(kind);

        if (!matcher.matches()) {
            return videos;
        }

        String codec = matcher.group(1);
        int size = Integer.parseInt(matcher.group(2));
        int rate = Integer.parseInt(matcher.group(3));

        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (entry.getValue() instanceof String && isDroppedBy(entry.getKey(), codec, size, rate)) {
                videos.addAll(read((String) entry.getValue(), now, withinMs).keySet());
            }
        }

        return videos;
    }

    /**
     * The kind whose latest drops are the oldest
     */
    @Nullable
    private static String findStalest(SharedPreferences prefs, long now) {
        String stalest = null;
        long stalestMs = Long.MAX_VALUE;

        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            long latestMs = Long.MIN_VALUE;

            for (Long ms : read(entry.getValue() instanceof String ? (String) entry.getValue() : null, now).values()) {
                latestMs = Math.max(latestMs, ms);
            }

            if (latestMs < stalestMs) {
                stalest = entry.getKey();
                stalestMs = latestMs;
            }
        }

        return stalest;
    }

    /**
     * "videoId:ms,videoId:ms", oldest first: a video ID has no ':' nor ','. Those older than KEEP_MS left out.
     */
    private static Map<String, Long> read(@Nullable String value, long now) {
        return read(value, now, KEEP_MS);
    }

    private static Map<String, Long> read(@Nullable String value, long now, long withinMs) {
        Map<String, Long> videos = new LinkedHashMap<>();

        if (value == null || value.isEmpty()) {
            return videos;
        }

        for (String item : value.split(",")) {
            int colon = item.lastIndexOf(':');

            if (colon <= 0) {
                continue;
            }

            try {
                long ms = Long.parseLong(item.substring(colon + 1));

                if (now - ms <= withinMs) {
                    videos.put(item.substring(0, colon), ms);
                }
            } catch (NumberFormatException e) {
                // Not one of ours
            }
        }

        return videos;
    }

    private static String write(Map<String, Long> videos) {
        StringBuilder value = new StringBuilder();

        for (Map.Entry<String, Long> video : videos.entrySet()) {
            if (value.length() > 0) {
                value.append(',');
            }

            value.append(video.getKey()).append(':').append(video.getValue());
        }

        return value.toString();
    }

    @VisibleForTesting
    static synchronized void resetForTesting() {
        sIsOldCleared = false;
        sDroppedMs.clear();
    }

    private static SharedPreferences getPrefs(Context context) {
        Context app = context.getApplicationContext();

        if (!sIsOldCleared) {
            sIsOldCleared = true;

            for (String name : OLD_PREFS) {
                SharedPreferences old = app.getSharedPreferences(name, Context.MODE_PRIVATE);

                if (!old.getAll().isEmpty()) {
                    old.edit().clear().apply();
                }
            }
        }

        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
