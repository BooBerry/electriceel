package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Player;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;

/**
 * What the player of the video was told and did, the last ones, for a failure: e.g. a stop left it at the end, a play came from
 * the media session (a Bluetooth speaker or a remote's media key) and it stalled there
 */
public final class PlayerCommands {
    /**
     * The app's own: its controllers, its UI and the remote's keys it handles
     */
    public static final String SOURCE_APP = "app";
    /**
     * The media session's: a remote's media keys, a Bluetooth device (AVRCP), the system
     */
    public static final String SOURCE_MEDIA_SESSION = "media_session";
    /**
     * The player itself: its state changed
     */
    static final String SOURCE_PLAYER = "player";
    static final int MAX_COMMANDS = 20;
    private static final ArrayDeque<Command> sCommands = new ArrayDeque<>();
    /**
     * A seek told by the player's controls ends within this after it (see #takeUserSeek)
     */
    private static final long USER_SEEK_END_MS = 3_000;
    /**
     * When the last seek of the player's controls or the media session was told (see #onUserSeek), elapsed realtime; -1 for none
     * pending
     */
    private static volatile long sUserSeekMs = -1;
    /**
     * A subtitle load refused this soon after the user picked the subtitles is the pick's (see #takeUserSubtitles): YouTube answered
     * SEQ76YBC's picks with 429 in 0.5-0.6 s
     */
    private static final long USER_SUBTITLES_REFUSED_MS = 30_000;
    /**
     * When the user last picked subtitles that are on (see #onSubtitles), elapsed realtime; -1 for none pending
     */
    private static volatile long sUserSubtitlesMs = -1;
    @Nullable
    private static String sVideoId;
    private static int sLastState = -1;

    private static final class Command {
        final long time = SystemClock.elapsedRealtime();
        final String event;
        final String source;
        /**
         * Of the media session's: the app that told it (see #onPlayWhenReady), null when not known, and for the other sources
         */
        @Nullable
        final String sender;
        final long positionMs;
        /**
         * Of a format's: what it changed to, and why, e.g. "lowered 1280x720 avc1 50fps" (see #onFormat). Null for the others.
         */
        @Nullable
        String detail;

        Command(String event, String source, @Nullable String sender, long positionMs) {
            this.event = event;
            this.source = source;
            this.sender = sender;
            this.positionMs = positionMs;
        }
    }

    private PlayerCommands() {
    }

    /**
     * Another video: its own commands. The same one again (a reload) goes on with them
     */
    public static synchronized void onNewVideo(@Nullable String videoId) {
        if (Helpers.equals(videoId, sVideoId)) {
            return;
        }

        sVideoId = videoId;
        sCommands.clear();
        sLastState = -1;
    }

    /**
     * Told to play or pause
     */
    public static void onPlayWhenReady(boolean playWhenReady, String source, long positionMs) {
        onPlayWhenReady(playWhenReady, source, null, positionMs);
    }

    /**
     * Told to play or pause. Kept with the video's play too, failure or not (see Plays): pauses nobody at the remote asked for are
     * what a video "stopping at random" is.
     *
     * @param sender of the media session's: the package of the app that told it (see MediaSessionCompat#getCurrentControllerInfo),
     *               e.g. "android" for the system (HDMI-CEC, a media key it dispatched) or "com.android.bluetooth"; of the app's, its
     *               code that told it (see VideoStarts#describeCommandCaller); null when not known, and for the other sources. Six
     *               pauses came from the media session about every 64.5 s with nothing to say from what (QYZPW0FN).
     */
    public static void onPlayWhenReady(boolean playWhenReady, String source, @Nullable String sender, long positionMs) {
        add(playWhenReady ? "play" : "pause", source, sender, positionMs);
        Plays.onCommand(playWhenReady, source, sender, positionMs);
    }

    /**
     * Told to go to a position (e.g. a stopped video left at its end)
     */
    public static void onSeek(String source, long positionMs) {
        add("seek", source, null, positionMs);
        Plays.onSeek(source, positionMs);
        // What holds the main thread after it (see MainThreadHolds#addDetails)
        MainThreadHolds.onSeek();
    }

    /**
     * The user sought: the player's controls (its seek bar, the skip keys) or the media session (e.g. a remote's), which seek by the
     * player's dispatcher (see PlaybackFragment), where the app's own seeks don't (see ExoPlayerController#setPositionMs)
     */
    public static void onUserSeek() {
        sUserSeekMs = SystemClock.elapsedRealtime();
    }

    /**
     * Of a seek that ended (see ErrorFixerController#onSeekEnd): whether it was the user's (see #onUserSeek). Once.
     */
    public static boolean takeUserSeek() {
        long seekMs = sUserSeekMs;
        sUserSeekMs = -1;

        return seekMs >= 0 && SystemClock.elapsedRealtime() - seekMs <= USER_SEEK_END_MS;
    }

    /**
     * Told to go back to a position on a live stream that can't be rewound, and didn't (see ExoPlayerController#isRewindRefused): not
     * a seek, the player was told nothing
     */
    public static void onSeekRefused(String source, long positionMs) {
        add("seek_refused", source, null, positionMs);
    }

    /**
     * The user picked the subtitles in the player: its CC button or its subtitle menu (see PlayerUIController). Neither was a command,
     * and a subtitle load error after the user turned them on read as the app's (EQ82C19S).
     *
     * @param isOn a track picked, not "off"
     */
    public static void onSubtitles(String source, boolean isOn, long positionMs) {
        add(isOn ? "subtitles" : "subtitles_off", source, null, positionMs);
        sUserSubtitlesMs = isOn ? SystemClock.elapsedRealtime() : -1;
    }

    /**
     * Of a subtitle load refused (see ErrorFixerController#onSubtitleLoadError): whether it was of the user's pick, made within
     * USER_SUBTITLES_REFUSED_MS before it (see #onSubtitles). Once: the refusals after it are of a reload's restore or the player's
     * retries, not of a pick.
     */
    public static boolean takeUserSubtitles() {
        long pickMs = sUserSubtitlesMs;
        sUserSubtitlesMs = -1;

        return pickMs >= 0 && SystemClock.elapsedRealtime() - pickMs <= USER_SUBTITLES_REFUSED_MS;
    }

    /**
     * Told to play other formats: the user's pick in the player's quality menu, or the app's (see FormatAttempts#onSelected, whose
     * reason the next attempt has). A change of formats had no command before it, and read as a fallback or a guess (0HCC641V #1, #2).
     */
    public static void onFormat(String source, long positionMs) {
        onFormat(source, null, null, positionMs);
    }

    /**
     * As onFormat, with the format it changed to and why, e.g. "user_selected 1920x1080 avc1 50fps": NNF0PYTN #1, #4 had 7-8 "format app"
     * commands in 1.3 s that couldn't be told apart, a held key re-applying the menu's pick, or the app's.
     *
     * @param reason e.g. FormatAttempts#REASON_USER_SELECTED, REASON_LOWERED
     */
    public static void onFormat(String source, @Nullable String reason, @Nullable FormatItem format, long positionMs) {
        String described = format == null ? null
                : format.getType() == FormatItem.TYPE_AUDIO ? PlayerFailure.describeAudio(format) : PlayerFailure.describeVideo(format);
        String detail = reason != null && described != null ? reason + " " + described : reason != null ? reason : described;
        add("format", source, null, positionMs);

        if (detail != null) {
            setLastDetail(detail);
        }
    }

    /**
     * The user picked the player's network engine (see AppDialogUtil#createNetworkEngineCategory), e.g. "engine:cronet": the engine
     * restart after it and its failures' engineSelected flipping had nothing saying who did it (J7THN2M9: Cronet, OkHttp, Cronet in
     * 6 minutes; D4F2MAZ4, N3DNK9GZ)
     *
     * @param engine e.g. "okhttp" (see Utils#getNetworkEngineId)
     */
    public static void onEngine(String engine, String source, long positionMs) {
        add("engine:" + engine, source, null, positionMs);
        Plays.onEngine(engine, Plays.ENGINE_BY_USER, positionMs);
    }

    /**
     * The app plays the video with another network engine, for a fix (see NetworkEngineFallback)
     */
    public static void onEngineFix(String engine, long positionMs) {
        add("engine:" + engine, SOURCE_APP, null, positionMs);
        setLastDetail("fix");
        Plays.onEngine(engine, Plays.ENGINE_BY_FIX, positionMs);
    }

    /**
     * How long ago the video was last told to go to a position, -1 for not since it opened: a broken SABR response came 52-786 ms after
     * a seek in 15 of the 16 whose commands were known (V9H5DRS0, AYTTSQJK, FVNAAYZD, RF6HBNNH, F8DMFX2M, 2Q5RK79E, DMQEWB9B,
     * T33S5T0B, CX17FXZW), on Cronet and OkHttp alike
     */
    public static synchronized long getMsSinceSeek() {
        Command last = null;

        for (Command command : sCommands) {
            if ("seek".equals(command.event)) {
                last = command;
            }
        }

        return last != null ? SystemClock.elapsedRealtime() - last.time : -1;
    }

    /**
     * Its state, when it changes (see Player#STATE_IDLE)
     */
    public static synchronized void onState(int playbackState, long positionMs) {
        if (playbackState == sLastState) {
            return;
        }

        sLastState = playbackState;
        add(getStateName(playbackState), SOURCE_PLAYER, null, positionMs);
    }

    /**
     * Oldest first, each with how long before now it was. Null with none
     */
    @Nullable
    static synchronized JSONArray snapshot() {
        if (sCommands.isEmpty()) {
            return null;
        }

        long now = SystemClock.elapsedRealtime();
        JSONArray result = new JSONArray();

        try {
            for (Command command : sCommands) {
                JSONObject item = new JSONObject();
                item.put("msAgo", now - command.time);
                item.put("event", command.event);
                item.put("source", command.source);

                if (command.sender != null) {
                    item.put("sender", command.sender);
                }

                if (command.detail != null) {
                    item.put("detail", command.detail);
                }

                item.put("positionMs", command.positionMs);
                result.put(item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    static synchronized void resetForTesting() {
        sVideoId = null;
        sCommands.clear();
        sLastState = -1;
    }

    private static synchronized void setLastDetail(String detail) {
        Command last = sCommands.peekLast();

        if (last != null) {
            last.detail = detail;
        }
    }

    private static synchronized void add(String event, String source, @Nullable String sender, long positionMs) {
        if (sCommands.size() >= MAX_COMMANDS) {
            sCommands.removeFirst();
        }

        sCommands.addLast(new Command(event, source, sender, positionMs));
    }

    private static String getStateName(int playbackState) {
        switch (playbackState) {
            case Player.STATE_BUFFERING:
                return "buffering";
            case Player.STATE_READY:
                return "ready";
            case Player.STATE_ENDED:
                return "ended";
            default:
                return "idle";
        }
    }
}
