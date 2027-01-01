package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.app.Application;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Settings - Player - Audio: its rows and the switches of its Audio options are alphabetical
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AudioSettingsOrderTest {
    private final Application mApp = RuntimeEnvironment.getApplication();

    /**
     * The presenter made the sidebar (see SettingsTogglesTest)
     */
    @After
    public void tearDown() {
        SidebarServiceTesting.reset();
    }

    @Test
    public void rows_areAlphabetical() {
        List<String> titles = new ArrayList<>();

        for (OptionCategory category : collectRows()) {
            // Surround sound, a single switch, has it on its item
            titles.add(String.valueOf(category.title != null ? category.title : category.options.get(0).getTitle()));
        }

        assertEquals(strings(R.string.audio_shift, R.string.audio_language, R.string.settings_audio_options, R.string.audio_formats,
                R.string.audio_codec_order, R.string.audio_surround, R.string.player_volume), titles);
    }

    @Test
    public void audioOptions_areAlphabetical() {
        List<String> titles = new ArrayList<>();

        for (OptionCategory category : collectRows()) {
            if (mApp.getString(R.string.settings_audio_options).equals(String.valueOf(category.title))) {
                for (OptionItem item : category.options) {
                    titles.add(item.getTitle().toString());
                }
            }
        }

        assertEquals(strings(R.string.player_audio_focus, R.string.audio_sync_fix, R.string.player_time_stretching,
                R.string.player_auto_volume, R.string.keep_audio_alive, R.string.audio_prefer_drc, R.string.audio_prefer_voice_boost,
                R.string.prevent_auto_dubs, R.string.unlock_high_bitrate_audio_formats), titles);
    }

    private List<OptionCategory> collectRows() {
        return SettingsPanel.collect(rows -> PlayerSettingsPresenter.instance(mApp).appendAudioRows(rows));
    }

    private List<String> strings(int... ids) {
        List<String> result = new ArrayList<>();

        for (int id : ids) {
            result.add(mApp.getString(id));
        }

        return result;
    }
}
