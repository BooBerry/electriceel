package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * FIX (fork): what the video playing has in place of the player's settings: its channel's own quality and audio, and Night mode's sound
 * and picture. The channel's audio is over Night mode's, its volume limit is for every channel. The settings themselves aren't changed:
 * PlayerData asks here for what plays (see PlayerData#getFormat, #getPlayingAudioVariant, #getPlayingVolume).
 */
public class PlaybackRules implements ProfileChangeListener {
    /**
     * The device's, not synced, as the formats and the volume of the other videos (see SyncedSettings)
     */
    static final String CHANNEL_RULES_DATA = "channel_rules_data";
    static final String NIGHT_MODE_DATA = "night_mode_data";
    /**
     * Of a channel: as the other channels
     */
    public static final int SAME = -1;
    public static final int NO_VOLUME_LIMIT = 100;
    public static final int DAY_MINUTES = 24 * 60;
    private static final int NIGHT_ENABLED = 0;
    private static final int NIGHT_START = 1;
    private static final int NIGHT_END = 2;
    private static final int NIGHT_STABLE_VOLUME = 3;
    private static final int NIGHT_VOLUME_LIMIT = 4;
    private static final int NIGHT_SDR = 5;
    @SuppressLint("StaticFieldLeak")
    private static PlaybackRules sInstance;
    private final AppPrefs mPrefs;
    private final SettingsRecord mChannels;
    private final SettingsRecord mNight;
    private final SettingsRecord[] mRecords;
    // Of the video playing. Read on the player's thread too.
    private volatile String mVideoId;
    private volatile String mChannelId;
    private volatile String mChannelName;
    private volatile boolean mIsNightSound;
    private volatile boolean mIsNightPicture;

    /**
     * What a channel has of its own
     */
    public static final class ChannelRule {
        public final String channelId;
        public final String name;
        /**
         * Null: as the other channels
         */
        @Nullable
        public final FormatItem videoFormat;
        /**
         * One of AutoAudio's VARIANT_, or SAME
         */
        public final int audioVariant;
        /**
         * 0 or 1, or SAME
         */
        public final int surround;

        public ChannelRule(String channelId, String name, @Nullable FormatItem videoFormat, int audioVariant, int surround) {
            this.channelId = channelId;
            this.name = name;
            this.videoFormat = videoFormat;
            this.audioVariant = audioVariant;
            this.surround = surround;
        }

        public ChannelRule withVideoFormat(@Nullable FormatItem videoFormat) {
            return new ChannelRule(channelId, name, videoFormat, audioVariant, surround);
        }

        public ChannelRule withAudioVariant(int audioVariant) {
            return new ChannelRule(channelId, name, videoFormat, audioVariant, surround);
        }

        public ChannelRule withSurround(int surround) {
            return new ChannelRule(channelId, name, videoFormat, audioVariant, surround);
        }

        public boolean hasAudio() {
            return audioVariant != SAME || surround != SAME;
        }

        private boolean isEmpty() {
            return videoFormat == null && !hasAudio();
        }

        @Nullable
        private static ChannelRule fromString(String specs) {
            String[] split = Helpers.splitObj(specs);
            String channelId = Helpers.parseStr(split, 0);

            return channelId == null ? null : new ChannelRule(channelId, Helpers.parseStr(split, 1),
                    ExoFormatItem.from(Helpers.parseStr(split, 2)), Helpers.parseInt(split, 3, SAME), Helpers.parseInt(split, 4, SAME));
        }

        @NonNull
        @Override
        public String toString() {
            return Helpers.mergeObj(channelId, name, videoFormat, audioVariant, surround);
        }
    }

    public interface RuleChange {
        ChannelRule apply(ChannelRule rule);
    }

    private PlaybackRules(Context context) {
        mPrefs = AppPrefs.instance(context);
        mChannels = new SettingsRecord(mPrefs, CHANNEL_RULES_DATA, Helpers.mergeList(new ArrayList<>()));
        mNight = new SettingsRecord(mPrefs, NIGHT_MODE_DATA, false, 22 * 60, 7 * 60, true, 50, false);
        mRecords = new SettingsRecord[] {mChannels, mNight};
        mPrefs.addListener(this);
        read(false);
    }

    public static PlaybackRules instance(Context context) {
        if (sInstance == null) {
            sInstance = new PlaybackRules(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * A video's formats came. Night mode's sound and picture are the ones of its start: not changed while it plays, nor by its reloads.
     */
    public void setVideo(@Nullable String videoId, @Nullable String channelId, @Nullable String channelName) {
        if (!Helpers.equals(videoId, mVideoId)) {
            mIsNightSound = isNight();
            mIsNightPicture = mIsNightSound;
        }

        mVideoId = videoId;
        mChannelId = channelId;
        mChannelName = channelName;
    }

    /**
     * Opened, not reloaded: Night mode's sound and picture are looked at again once its formats come (see setVideo)
     *
     * @param isSameVideo e.g. a card's preview opened in the player
     */
    public void onNewVideo(boolean isSameVideo) {
        mVideoId = null;

        if (!isSameVideo) {
            mChannelId = null;
            mChannelName = null;
        }
    }

    /**
     * Loaded, its formats still to come. After a card's preview, back in the player: the channel is the preview's then, and a change would
     * be saved for it.
     */
    public void onLoad(@Nullable String videoId, @Nullable String channelId, @Nullable String channelName) {
        if (mVideoId != null && !mVideoId.equals(videoId)) {
            mVideoId = null;
            mChannelId = channelId;
            mChannelName = channelName;
        }
    }

    @Nullable
    public String getChannelId() {
        return mChannelId;
    }

    @Nullable
    public String getChannelName() {
        return mChannelName;
    }

    /**
     * The user picked another audio for the video playing
     */
    public void dropNightSound() {
        mIsNightSound = false;
    }

    /**
     * The user picked a video format for the video playing
     */
    public void dropNightPicture() {
        mIsNightPicture = false;
    }

    public boolean isStableVolumePlaying() {
        return mIsNightSound && isNightEnabled() && isNightStableVolumeEnabled();
    }

    public boolean isSdrPlaying() {
        return mIsNightPicture && isNightEnabled() && isNightSdrEnabled();
    }

    /**
     * Of the channel of the video playing, null for none
     */
    @Nullable
    public ChannelRule getPlayingChannelRule() {
        return mChannelId != null ? findChannelRule(mChannelId) : null;
    }

    /**
     * @return the channel's, or one that changes nothing
     */
    public ChannelRule getChannelRule(String channelId, @Nullable String name) {
        ChannelRule rule = findChannelRule(channelId);

        return rule != null ? rule : new ChannelRule(channelId, name, null, SAME, SAME);
    }

    @Nullable
    private ChannelRule findChannelRule(String channelId) {
        for (ChannelRule rule : getChannelRules()) {
            if (channelId.equals(rule.channelId)) {
                return rule;
            }
        }

        return null;
    }

    public List<ChannelRule> getChannelRules() {
        return parseRules(mChannels.get(0));
    }

    /**
     * Only what's changed of the channel's: the rest stays as saved, also when it can't be read yet (see SettingsRecord#change). One that
     * changes nothing is removed.
     */
    public void changeChannelRule(String channelId, @Nullable String name, RuleChange change) {
        mChannels.change(0, saved -> {
            List<ChannelRule> rules = new ArrayList<>();
            ChannelRule changed = new ChannelRule(channelId, name, null, SAME, SAME);

            for (ChannelRule rule : parseRules(saved)) {
                if (rule.channelId.equals(channelId)) {
                    changed = rule;
                } else {
                    rules.add(rule);
                }
            }

            changed = change.apply(changed);

            if (!changed.isEmpty()) {
                rules.add(changed);
            }

            return Helpers.mergeList(rules);
        });
        mChannels.save();
    }

    private static List<ChannelRule> parseRules(String list) {
        List<ChannelRule> result = new ArrayList<>();
        String[] items = Helpers.parseArray(new String[] {list}, 0);

        if (items != null) {
            for (String item : items) {
                ChannelRule rule = ChannelRule.fromString(item);

                if (rule != null) {
                    result.add(rule);
                }
            }
        }

        return result;
    }

    public boolean isNightEnabled() {
        return mNight.getBoolean(NIGHT_ENABLED);
    }

    public void setNightEnabled(boolean enable) {
        setNight(NIGHT_ENABLED, enable);
    }

    /**
     * Minutes from midnight
     */
    public int getNightStart() {
        return mNight.getInt(NIGHT_START);
    }

    public void setNightStart(int minutes) {
        setNight(NIGHT_START, minutes);
    }

    public int getNightEnd() {
        return mNight.getInt(NIGHT_END);
    }

    public void setNightEnd(int minutes) {
        setNight(NIGHT_END, minutes);
    }

    public boolean isNightStableVolumeEnabled() {
        return mNight.getBoolean(NIGHT_STABLE_VOLUME);
    }

    public void setNightStableVolumeEnabled(boolean enable) {
        setNight(NIGHT_STABLE_VOLUME, enable);
    }

    /**
     * Percents, NO_VOLUME_LIMIT for none
     */
    public int getNightVolumeLimit() {
        return mNight.getInt(NIGHT_VOLUME_LIMIT);
    }

    public void setNightVolumeLimit(int percents) {
        setNight(NIGHT_VOLUME_LIMIT, percents);
    }

    public boolean isNightSdrEnabled() {
        return mNight.getBoolean(NIGHT_SDR);
    }

    public void setNightSdrEnabled(boolean enable) {
        setNight(NIGHT_SDR, enable);
    }

    private void setNight(int index, Object value) {
        mNight.set(index, value);
        mNight.save();
    }

    /**
     * Enabled, and it's between its hours now
     */
    public boolean isNight() {
        if (!isNightEnabled()) {
            return false;
        }

        Calendar now = Calendar.getInstance();

        return isBetween(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE), getNightStart(), getNightEnd());
    }

    /**
     * The end isn't in it. The whole day when it's the start.
     */
    @VisibleForTesting
    static boolean isBetween(int minute, int start, int end) {
        return start < end ? minute >= start && minute < end : minute >= start || minute < end;
    }

    /**
     * The loudest the player plays now, 1 for 100%. Infinite for no limit: the settings go over 100%.
     */
    public float getVolumeLimit() {
        int percents = getNightVolumeLimit();

        return percents < NO_VOLUME_LIMIT && isNight() ? percents / 100f : Float.POSITIVE_INFINITY;
    }

    private void read(boolean isSameAccount) {
        for (SettingsRecord record : mRecords) {
            record.read(isSameAccount);
        }
    }

    @Override
    public void onProfileChanged() {
        read(false);
    }

    @Override
    public void onProfileSelectedAgain() {
        read(true);
    }

    @Override
    public void persistPendingData() {
        for (SettingsRecord record : mRecords) {
            record.saveEdits();
        }
    }

    @VisibleForTesting
    public static void resetInstanceForTesting() {
        sInstance = null;
    }
}
