package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Live stream buffer is a list in Player > Video, under the video buffer: automatic by default. Disable buffer on streams, no more.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerSettingsLiveBufferTest {
    private PlayerTweaksData mData;
    private int mSavedBufferMs;

    @Before
    public void setUp() {
        mData = PlayerTweaksData.instance(getContext());
        mSavedBufferMs = mData.getLiveBufferMs();
        mData.setLiveBufferMs(LiveEdge.AUTO_BUFFER);
    }

    @After
    public void tearDown() {
        mData.setLiveBufferMs(mSavedBufferMs);
    }

    @Test
    public void aListUnderTheVideoBuffer() {
        List<OptionCategory> categories = videoRows();
        int index = indexOf(categories, str(R.string.live_stream_buffer));

        assertEquals(OptionCategory.TYPE_RADIO_LIST, categories.get(index).type);
        assertEquals(AppDialogUtil.createVideoBufferCategory(getContext()).title.toString(), categories.get(index - 1).title.toString());
        assertEquals(Arrays.asList("Automatic", "30 seconds", "15 seconds", "10 seconds", "5 seconds (normal latency)",
                "3 seconds (low latency)", "2 seconds (ultra low latency)"), titles(categories.get(index)));

        // Each latency mode is described
        for (OptionItem item : categories.get(index).options) {
            String title = String.valueOf(item.getTitle());
            assertEquals(title.contains("latency") || title.equals("Automatic"), item.getDescription() != null);
        }
    }

    @Test
    public void automaticPickedByDefault() {
        assertEquals(Arrays.asList("Automatic"), selected(liveBuffer()));
    }

    @Test
    public void aPickedBufferIsUsed() {
        pick("2 seconds (ultra low latency)");
        assertEquals(2_000, mData.getLiveBufferMs());
        assertEquals(Arrays.asList("2 seconds (ultra low latency)"), selected(liveBuffer()));

        // Choices before
        for (int bufferMs : new int[] {1_000, 0}) {
            mData.setLiveBufferMs(bufferMs);
            assertEquals(Arrays.asList("2 seconds (ultra low latency)"), selected(liveBuffer()));
        }

        pick("3 seconds (low latency)");
        assertEquals(3_000, mData.getLiveBufferMs());
        assertEquals(Arrays.asList("3 seconds (low latency)"), selected(liveBuffer()));

        // 60 s, a choice before
        mData.setLiveBufferMs(60_000);
        assertEquals(Arrays.asList("30 seconds"), selected(liveBuffer()));
    }

    /**
     * Buffer before playback, under it (see StartBuffer)
     */
    @Test
    public void bufferBeforePlayback() {
        List<OptionCategory> categories = videoRows();
        int index = indexOf(categories, str(R.string.start_buffer));
        assertEquals(str(R.string.live_stream_buffer), categories.get(index - 1).title.toString());
        assertEquals(Arrays.asList("Default (2.5 seconds)", "5 seconds", "10 seconds"),
                titles(categories.get(index)));
        assertEquals(Arrays.asList("Default (2.5 seconds)"), selected(categories.get(index)));

        try {
            categories.get(index).options.get(2).onSelect(true);

            assertEquals(10_000, mData.getStartBufferMs());
            assertEquals(Arrays.asList("10 seconds"), selected(videoRows().get(index)));

            // A choice before
            mData.setStartBufferMs(20_000);
            assertEquals(10_000, mData.getStartBufferMs());
            assertEquals(Arrays.asList("10 seconds"), selected(videoRows().get(index)));
        } finally {
            mData.setStartBufferMs(0);
        }
    }

    /**
     * As the player loads (see ExoPlayerInitializer#createLoadControl)
     */
    @Test
    public void theVideoBufferSaysHowMuch() {
        assertEquals(Arrays.asList("Low (up to 10 seconds)", "Medium (up to 30 seconds)", "High (up to 50 seconds)",
                "Highest (up to 100 seconds)"), titles(AppDialogUtil.createVideoBufferCategory(getContext())));
    }

    /**
     * The hours saved before the list was shortened stay picked
     */
    @Test
    public void theHoursOfTheOtherSleepTimer() {
        PlayerData playerData = PlayerData.instance(getContext());
        float saved = playerData.getSleepTimerHours();

        try {
            playerData.setSleepTimerHours(0);
            assertEquals(Arrays.asList("Disabled", "1 hour", "2 hours", "3 hours", "4 hours", "6 hours", "8 hours"),
                    titles(AppDialogUtil.createSleepTimerCategory(getContext())));
            playerData.setSleepTimerHours(2.5f);
            assertEquals(Arrays.asList("2.5 hours"), selected(AppDialogUtil.createSleepTimerCategory(getContext())));
            assertEquals("2.5 hours", titles(AppDialogUtil.createSleepTimerCategory(getContext())).get(3));
        } finally {
            playerData.setSleepTimerHours(saved);
        }
    }

    @Test
    public void noDisableBufferOnStreams() {
        List<OptionCategory> categories = new ArrayList<>();
        PlayerSettingsPresenter.instance(getContext()).appendDisablesRows(categories::add);

        for (OptionCategory category : categories) {
            if (category.options != null) {
                assertFalse(titles(category).contains(str(R.string.disable_stream_buffer)));
            }
        }
    }

    private void pick(String title) {
        for (OptionItem item : liveBuffer().options) {
            if (title.contentEquals(item.getTitle())) {
                item.onSelect(true);
                return;
            }
        }

        throw new AssertionError(title);
    }

    private static OptionCategory liveBuffer() {
        List<OptionCategory> categories = videoRows();
        return categories.get(indexOf(categories, str(R.string.live_stream_buffer)));
    }

    private static List<OptionCategory> videoRows() {
        List<OptionCategory> categories = new ArrayList<>();
        PlayerSettingsPresenter.instance(getContext()).appendVideoRows(categories::add);
        return categories;
    }

    private static int indexOf(List<OptionCategory> categories, String title) {
        for (int i = 0; i < categories.size(); i++) {
            if (title.contentEquals(categories.get(i).title)) {
                return i;
            }
        }

        throw new AssertionError(title);
    }

    private static List<String> titles(OptionCategory category) {
        List<String> titles = new ArrayList<>();

        for (OptionItem item : category.options) {
            titles.add(String.valueOf(item.getTitle()));
        }

        return titles;
    }

    private static List<String> selected(OptionCategory category) {
        List<String> selected = new ArrayList<>();

        for (OptionItem item : category.options) {
            if (item.isSelected()) {
                selected.add(String.valueOf(item.getTitle()));
            }
        }

        return selected;
    }

    private static String str(int resId) {
        return getContext().getString(resId);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
