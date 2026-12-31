package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.text.format.DateFormat;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SleepTimerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.misc.AppDataSourceManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VideoPreset;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules.ChannelRule;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * FIX (fork): the rows of the one-time sleep timer, Night mode, the channels' own quality and audio, and Go back on resume
 */
public class PlaybackRulesDialogs {
    private static final int ONE_TIME_SLEEP_TIMER_ID = 171;

    public static OptionCategory createOneTimeSleepTimerCategory(Context context) {
        List<OptionItem> options = new ArrayList<>();
        SleepTimerController sleepTimer = PlaybackPresenter.instance(context).getController(SleepTimerController.class);

        for (int option : SleepTimerController.OPTIONS) {
            options.add(UiOptionItem.from(
                    option == SleepTimerController.OFF ? context.getString(R.string.option_disabled)
                            : option == SleepTimerController.END_OF_VIDEO ? context.getString(R.string.sleep_timer_end_of_video)
                            : getMinutes(context, option),
                    item -> {
                        sleepTimer.setOption(option);

                        if (option > 0) {
                            MessageHelpers.showMessage(context, context.getString(R.string.sleep_timer_set, getMinutes(context, option)));
                        }
                    },
                    sleepTimer.getOption() == option));
        }

        return OptionCategory.from(ONE_TIME_SLEEP_TIMER_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.sleep_timer_once), options);
    }

    private static String getMinutes(Context context, int minutes) {
        return context.getResources().getQuantityString(R.plurals.minutes, minutes, String.valueOf(minutes));
    }

    public static void appendResumeBackRows(Context context, SettingsRows rows) {
        PlayerTweaksData data = PlayerTweaksData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (int backMs : new int[] {0, 5_000, 10_000, PlayerTweaksData.RESUME_BACK_BY_TIME}) {
            int seconds = backMs / 1_000;
            boolean isByTime = backMs == PlayerTweaksData.RESUME_BACK_BY_TIME;
            String title = context.getString(isByTime ? R.string.resume_back_by_time : R.string.option_disabled);

            options.add(UiOptionItem.from(
                    seconds > 0 ? context.getResources().getQuantityString(R.plurals.seconds, seconds, String.valueOf(seconds)) : title,
                    isByTime ? context.getString(R.string.resume_back_by_time_desc) : null,
                    option -> data.setResumeBackMs(backMs), data.getResumeBackMs() == backMs));
        }

        rows.appendRadioCategory(context.getString(R.string.resume_back), options);
    }

    public static void appendNightModeRows(Context context, SettingsRows rows) {
        PlaybackRules rules = PlaybackRules.instance(context);

        rows.appendSingleSwitch(UiOptionItem.from(context.getString(R.string.night_mode), context.getString(R.string.night_mode_desc),
                option -> rules.setNightEnabled(option.isSelected()), rules.isNightEnabled()));
        rows.appendRadioCategory(context.getString(R.string.night_mode_start),
                createTimes(context, rules.getNightStart(), rules::setNightStart));
        rows.appendRadioCategory(context.getString(R.string.night_mode_end), createTimes(context, rules.getNightEnd(), rules::setNightEnd));
        rows.appendSingleSwitch(UiOptionItem.from(context.getString(R.string.audio_stable_volume),
                context.getString(R.string.audio_stable_volume_desc),
                option -> rules.setNightStableVolumeEnabled(option.isSelected()), rules.isNightStableVolumeEnabled()));

        List<OptionItem> volumes = new ArrayList<>();

        for (int percents = PlaybackRules.NO_VOLUME_LIMIT; percents > 0; percents -= 10) {
            int limit = percents;
            volumes.add(UiOptionItem.from(limit == PlaybackRules.NO_VOLUME_LIMIT ? context.getString(R.string.option_disabled) : limit + "%",
                    option -> rules.setNightVolumeLimit(limit), rules.getNightVolumeLimit() == limit));
        }

        rows.appendRadioCategory(context.getString(R.string.night_mode_volume), volumes);
        rows.appendSingleSwitch(UiOptionItem.from(context.getString(R.string.night_mode_sdr), context.getString(R.string.night_mode_sdr_desc),
                option -> rules.setNightSdrEnabled(option.isSelected()), rules.isNightSdrEnabled()));
    }

    private interface OnTime {
        void onTime(int minutes);
    }

    private static List<OptionItem> createTimes(Context context, int selected, OnTime onTime) {
        List<OptionItem> options = new ArrayList<>();
        Calendar time = Calendar.getInstance();

        for (int minutes = 0; minutes < PlaybackRules.DAY_MINUTES; minutes += 30) {
            int option = minutes;
            time.set(2026, Calendar.JANUARY, 1, minutes / 60, minutes % 60, 0);
            options.add(UiOptionItem.from(DateFormat.getTimeFormat(context).format(time.getTime()), item -> onTime.onTime(option),
                    selected == option));
        }

        return options;
    }

    /**
     * The channels that have settings of their own
     */
    public static void appendChannelsRows(Context context, SettingsRows rows) {
        List<ChannelRule> rules = PlaybackRules.instance(context).getChannelRules();

        OptionItem note = UiOptionItem.from(context.getString(R.string.channel_settings_note));
        note.setNote(true);
        rows.appendSingleButton(note);

        for (ChannelRule rule : rules) {
            rows.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(rule.name != null ? rule.name : rule.channelId,
                    option -> showChannelDialog(context, rule.channelId, rule.name, () -> {}, () -> {}))));
        }
    }

    /**
     * @param onVideo the video quality changed
     */
    public static void showChannelDialog(Context context, String channelId, @Nullable String name, Runnable onVideo, Runnable onAudio) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        PlaybackRules rules = PlaybackRules.instance(context);
        ChannelRule shown = rules.getChannelRule(channelId, name);
        String same = context.getString(R.string.channel_settings_same);

        List<OptionItem> qualities = new ArrayList<>();
        qualities.add(createQuality(rules, shown, same, null, onVideo));
        qualities.add(createQuality(rules, shown, context.getString(R.string.video_preset_auto), FormatItem.VIDEO_AUTO_QUALITY, onVideo));

        VideoPreset[] presets = AppDataSourceManager.instance().getVideoPresets();
        boolean isAllUnlocked = PlayerTweaksData.instance(context).isAllFormatsUnlocked();

        // The highest first, as in the video presets
        for (int i = presets.length - 1; i >= 0; i--) {
            if (isAllUnlocked || Utils.isPresetSupported(presets[i])) {
                qualities.add(createQuality(rules, shown, presets[i].name, presets[i].format, onVideo));
            }
        }

        dialog.appendRadioCategory(context.getString(R.string.title_video_presets), qualities);

        List<OptionItem> variants = new ArrayList<>();
        int[] variantIds = {PlaybackRules.SAME, AutoAudio.VARIANT_NONE, AutoAudio.VARIANT_VOICE_BOOST, AutoAudio.VARIANT_STABLE_VOLUME};
        String[] variantTitles = {same, context.getString(R.string.channel_settings_standard), context.getString(R.string.audio_voice_boost),
                context.getString(R.string.audio_stable_volume)};

        for (int i = 0; i < variantIds.length; i++) {
            int variant = variantIds[i];
            variants.add(UiOptionItem.from(variantTitles[i], option -> {
                rules.saveChannelRule(rules.getChannelRule(channelId, name).withAudioVariant(variant));
                onAudio.run();
            }, shown.audioVariant == variant));
        }

        dialog.appendRadioCategory(context.getString(R.string.settings_audio), variants);

        List<OptionItem> surrounds = new ArrayList<>();
        int[] surroundIds = {PlaybackRules.SAME, 1, 0};
        String[] surroundTitles = {same, context.getString(R.string.modern_on), context.getString(R.string.modern_off)};

        for (int i = 0; i < surroundIds.length; i++) {
            int surround = surroundIds[i];
            surrounds.add(UiOptionItem.from(surroundTitles[i], option -> {
                rules.saveChannelRule(rules.getChannelRule(channelId, name).withSurround(surround));
                onAudio.run();
            }, shown.surround == surround));
        }

        dialog.appendRadioCategory(context.getString(R.string.audio_surround), surrounds);
        dialog.showDialog(name != null ? name : context.getString(R.string.channel_settings));
    }

    private static OptionItem createQuality(PlaybackRules rules, ChannelRule shown, String title, @Nullable FormatItem format, Runnable onVideo) {
        return UiOptionItem.from(title, option -> {
            rules.saveChannelRule(rules.getChannelRule(shown.channelId, shown.name).withVideoFormat(format));
            onVideo.run();
        }, Helpers.equals(format, shown.videoFormat));
    }
}
