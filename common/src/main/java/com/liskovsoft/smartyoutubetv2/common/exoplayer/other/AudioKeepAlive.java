package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Keeps the audio output awake while the app is open (see PlayerTweaksData#isKeepAudioAliveEnabled): a looped track of silence plays
 * whenever none of the app's players plays sound. A few seconds after the sound stops, Android puts the output to sleep, and a soundbar
 * or receiver (e.g. over HDMI eARC) locks onto it again once a video plays or resumes: its first seconds hitched while the player's
 * audio clock settled, or their sound was cut.<br/>
 * Paused while a player plays sound: that keeps the output awake, and the player's track has it to itself (e.g. a passthrough or a
 * tunneled one). Let go once the app is left (e.g. Home, or a player in picture-in-picture over another app): its silence isn't mixed
 * into other apps' sound. Off, nothing of it runs: no track.
 */
public final class AudioKeepAlive {
    private static final String TAG = AudioKeepAlive.class.getSimpleName();
    private static final int SAMPLE_RATE = 48_000;
    private static final int FRAME_BYTES = 4; // 16-bit stereo
    /**
     * Looped, so a short one: 100 ms
     */
    private static final int SILENCE_FRAMES = SAMPLE_RATE / 10;
    @Nullable
    private static Context sContext;
    /**
     * The app's activities started (see ActivityCallbacks): one or more, the app is open
     */
    private static int sStartedActivities;
    /**
     * The activity in picture-in-picture (see onPictureInPictureModeChanged): started, but another app is in front, the app counts as
     * left while no other of its activities is started
     */
    @Nullable
    private static WeakReference<Object> sPipActivity;
    /**
     * The players playing sound (see #onPlayerState), by identity: more than one may exist (e.g. a card's preview)
     */
    private static final Set<Object> sPlayingPlayers = Collections.newSetFromMap(new IdentityHashMap<>());
    @Nullable
    private static Track sTrack;
    /**
     * The device refused the track: not asked again till the app is opened again, the setting is set again or an output came or went
     */
    private static boolean sIsRefused;
    /**
     * The device refused a player's track (see #onPlayerTrackRefused): no silence till a player plays sound
     */
    private static boolean sIsHeldBack;
    /**
     * The silence plays: read off the main thread too (see AudioOutputProbe)
     */
    private static volatile boolean sIsPlaying;
    @VisibleForTesting
    static TrackFactory sTrackFactory = AudioKeepAlive::createSilence;

    @VisibleForTesting
    interface Track {
        boolean play();

        /**
         * @return false if it may still play
         */
        boolean pause();

        void release();
    }

    @VisibleForTesting
    interface TrackFactory {
        @Nullable
        Track create();
    }

    private AudioKeepAlive() {
    }

    /**
     * When the process starts (see MainApplication): the activities are counted from then on. Nothing else till the setting is on.
     */
    public static void init(Application app) {
        sContext = app.getApplicationContext();
        app.registerActivityLifecycleCallbacks(new ActivityCallbacks());
    }

    /**
     * @param isPlayingSound the player plays and has sound (e.g. not paused, buffering, or a preview without its audio)
     */
    public static void onPlayerState(Object player, boolean isPlayingSound) {
        if (isPlayingSound) {
            sIsHeldBack = false;
        }

        boolean isChanged = isPlayingSound ? sPlayingPlayers.add(player) : sPlayingPlayers.remove(player);

        if (isChanged) {
            update();
        }
    }

    /**
     * The setting was set (see PlayerSettingsPresenter): applied at once, a track refused before asked again
     */
    public static void onSettingChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Utils.post(AudioKeepAlive::onSettingChanged);
            return;
        }

        sIsRefused = false;
        update();
    }

    /**
     * The device refused a player's track: the silence's is let go, playing or paused, as it may be the one there's no room for. FIX:
     * it was kept, and the device was told as refusing any sound.
     *
     * @return true if there was one
     */
    public static boolean onPlayerTrackRefused() {
        boolean isHeld = sTrack != null;
        sIsHeldBack = true;
        Log.d(TAG, "Held back till a video plays sound: the device refused the player's track, silence held: %s", isHeld);
        releaseTrack();

        return isHeld;
    }

    /**
     * An output came or went (e.g. the TV switched off and on, see AudioOutputProbe): a track refused before is asked again, once
     */
    public static void onOutputChanged() {
        if (sIsRefused) {
            sIsRefused = false;
            update();
        }
    }

    /**
     * The silence plays now (e.g. for a refused AudioTrack's report, see AudioOutputProbe)
     */
    public static boolean isPlaying() {
        return sIsPlaying;
    }

    /**
     * An activity went in or out of picture-in-picture (see PlaybackActivity)
     */
    public static void onPictureInPictureModeChanged(Object activity, boolean isInPictureInPicture) {
        if (isInPictureInPicture) {
            sPipActivity = new WeakReference<>(activity);
        } else if (isPipActivity(activity)) {
            sPipActivity = null;
        }

        if (getOpenActivities() <= 0) {
            sIsRefused = false; // the app left, as in onActivityStopped
        }

        update();
    }

    private static void update() {
        if (getOpenActivities() <= 0 || !isEnabled()) {
            releaseTrack();
            return;
        }

        boolean play = sPlayingPlayers.isEmpty() && !sIsHeldBack;

        if (play == sIsPlaying) {
            return;
        }

        if (play) {
            // FIX: asked for once it's to play: refused while a player played sound, none was there for the pause after
            if (sTrack == null && !sIsRefused) {
                sTrack = sTrackFactory.create();
                sIsRefused = sTrack == null;
            }

            if (sTrack == null) {
                return;
            }

            if (!sTrack.play()) {
                sIsRefused = true;
                releaseTrack();
                return;
            }
        } else if (!sTrack.pause()) {
            // FIX: it may still play: let go, another is made for the next pause
            releaseTrack();
        }

        sIsPlaying = play;
    }

    @VisibleForTesting
    static void onActivityStarted() {
        onActivityStarted(null, false);
    }

    @VisibleForTesting
    static void onActivityStarted(@Nullable Object activity, boolean isInPip) {
        sStartedActivities++;

        if (isInPip && activity != null) {
            sPipActivity = new WeakReference<>(activity);
        }

        update();
    }

    @VisibleForTesting
    static void onActivityStopped(boolean isChangingConfigurations) {
        onActivityStopped(null, isChangingConfigurations);
    }

    @VisibleForTesting
    static void onActivityStopped(@Nullable Object activity, boolean isChangingConfigurations) {
        sStartedActivities = Math.max(0, sStartedActivities - 1);

        if (isPipActivity(activity)) {
            sPipActivity = null;
        }

        // FIX: the others than one in picture-in-picture: the app left with the player in it, the silence played on behind another app
        if (getOpenActivities() <= 0 && !isChangingConfigurations) {
            // Opened again, a track refused is asked again
            sIsRefused = false;
            update();
        }
    }

    /**
     * The activities started, but one in picture-in-picture
     */
    private static int getOpenActivities() {
        Object pipActivity = sPipActivity != null ? sPipActivity.get() : null;

        return sStartedActivities - (pipActivity != null ? 1 : 0);
    }

    private static boolean isPipActivity(@Nullable Object activity) {
        return sPipActivity != null && sPipActivity.get() == activity;
    }

    private static boolean isEnabled() {
        return sContext != null && PlayerTweaksData.instance(sContext).isKeepAudioAliveEnabled();
    }

    private static void releaseTrack() {
        if (sTrack != null) {
            sTrack.release();
            sTrack = null;
        }

        sIsPlaying = false;
    }

    /**
     * 100 ms of silence looped for good, of the player's attributes (see ExoPlayerInitializer#getAudioAttributes): to the same output
     *
     * @return null if the device refused it
     */
    @Nullable
    private static Track createSilence() {
        AudioTrack track = null;

        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            AudioFormat format = new AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build();
            int bytes = SILENCE_FRAMES * FRAME_BYTES;
            track = new AudioTrack(attributes, format, bytes, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
            track.write(new byte[bytes], 0, bytes);

            if (track.getState() != AudioTrack.STATE_INITIALIZED
                    || track.setLoopPoints(0, SILENCE_FRAMES, -1) != AudioTrack.SUCCESS) {
                Log.e(TAG, "The silence's track was refused");
                track.release();
                return null;
            }

            return new SilenceTrack(track);
        } catch (RuntimeException e) {
            // UnsupportedOperationException, IllegalArgumentException, IllegalStateException
            Log.e(TAG, "The silence's track was refused: %s", e.getMessage());

            if (track != null) {
                track.release();
            }

            return null;
        }
    }

    private static final class SilenceTrack implements Track {
        private final AudioTrack mTrack;

        SilenceTrack(AudioTrack track) {
            mTrack = track;
        }

        @Override
        public boolean play() {
            try {
                mTrack.play();
                return true;
            } catch (IllegalStateException e) {
                Log.e(TAG, "The silence didn't play: %s", e.getMessage());
                return false;
            }
        }

        @Override
        public boolean pause() {
            try {
                mTrack.pause();
                return true;
            } catch (IllegalStateException e) {
                Log.e(TAG, "The silence didn't pause: %s", e.getMessage());
                return false;
            }
        }

        @Override
        public void release() {
            mTrack.release();
        }
    }

    /**
     * The app is open with one of its activities started. An activity built again (e.g. its configuration changed) stops before the next
     * one starts: not taken as the app left.
     */
    private static final class ActivityCallbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        }

        @Override
        public void onActivityStarted(@NonNull Activity activity) {
            AudioKeepAlive.onActivityStarted(activity, activity.isInPictureInPictureMode());
        }

        @Override
        public void onActivityResumed(@NonNull Activity activity) {
        }

        @Override
        public void onActivityPaused(@NonNull Activity activity) {
        }

        @Override
        public void onActivityStopped(@NonNull Activity activity) {
            AudioKeepAlive.onActivityStopped(activity, activity.isChangingConfigurations());
        }

        @Override
        public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(@NonNull Activity activity) {
        }
    }

    @VisibleForTesting
    static void resetForTesting(@Nullable Context context) {
        releaseTrack();
        sContext = context;
        sStartedActivities = 0;
        sPipActivity = null;
        sPlayingPlayers.clear();
        sIsRefused = false;
        sIsHeldBack = false;
        sTrackFactory = AudioKeepAlive::createSilence;
    }
}
