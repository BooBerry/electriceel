package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.videoinfo.models.TranslatedCaptionTrack;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The lists of the subtitles dialog on the Android 8.0 devices with an opaque dialog (e.g. "XGIMI TV"): it stops the player's screen,
 * and that releases the engine with its tracks before a list is opened. Picking "Subtitles" did nothing (SmartTube #6701).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubtitleListTest {
    private static final String OFF = "off";
    // In lower case, as Format keeps them
    private static final String ENGLISH = "english";
    private static final String ARABIC = "arabic";
    private static final String FRENCH_AUTO = "french" + TranslatedCaptionTrack.TRANSLATE_MARKER;

    private boolean mIsPerChannel;

    @Before
    public void setUp() {
        mIsPerChannel = getData().isSubtitlesPerChannelEnabled();
        getData().setSubtitlesPerChannelEnabled(false);
        reset();
    }

    @After
    public void tearDown() {
        getData().setSubtitlesPerChannelEnabled(mIsPerChannel);
        reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void engineReleasedBehindTheDialog_theListsHaveTheTracksItHad() {
        TestController controller = new TestController();
        controller.openDialog();

        controller.player.release();

        assertEquals(Arrays.asList(OFF, ARABIC, ENGLISH), controller.languages(false));
        assertEquals(Arrays.asList(OFF, FRENCH_AUTO), controller.languages(true));
        assertEquals(Collections.singletonList(OFF), controller.checked(false));
    }

    /**
     * The player takes the pick when it's back, from the settings. Till then the list opened again shows it checked, and a second pick
     * in the list shown takes over.
     */
    @Test
    public void pickWithoutTheEngine_isSavedAndChecked() {
        TestController controller = new TestController();
        controller.openDialog();
        controller.player.release();
        List<OptionItem> shown = controller.createSubtitleOptions(false);

        find(shown, ENGLISH).onSelect(true);

        assertEquals(ENGLISH, getData().getFormat(FormatItem.TYPE_SUBTITLE).getLanguage());
        assertEquals(ENGLISH, controller.player.picked.getLanguage());
        assertEquals(Collections.singletonList(ENGLISH), controller.checked(false));

        find(shown, ARABIC).onSelect(true);

        assertEquals(ARABIC, getData().getFormat(FormatItem.TYPE_SUBTITLE).getLanguage());
        assertEquals(Collections.singletonList(ARABIC), controller.checked(false));

        find(shown, OFF).onSelect(true);

        assertTrue(getData().getFormat(FormatItem.TYPE_SUBTITLE).isDefault());
        assertEquals(Collections.singletonList(OFF), controller.checked(false));
    }

    /**
     * An engine without tracks is loading another video: not the subtitles of the one before
     */
    @Test
    public void engineWithoutTracks_theListsHaveNone() {
        TestController controller = new TestController();
        controller.openDialog();

        controller.player.tracks = null;

        assertNull(controller.createSubtitleOptions(false));
    }

    /**
     * With its engine (every other device's dialog) the lists have the player's tracks of now
     */
    @Test
    public void engineKept_theListsHaveItsTracksOfNow() {
        TestController controller = new TestController();
        controller.openDialog();

        controller.player.tracks = tracks(null, ENGLISH);

        assertEquals(Arrays.asList(OFF, ENGLISH), controller.languages(false));
    }

    private static void reset() {
        getData().setFormat(FormatItem.SUBTITLE_NONE);
        // The languages picked last come first in the lists
        getData().getLastSubtitleFormats().clear();
    }

    private static Set<MediaTrack> tracks(String... languages) {
        Set<MediaTrack> tracks = new LinkedHashSet<>();

        for (String language : languages) {
            MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_SUBTITLE);
            track.format = language != null ? Format.createTextSampleFormat(language, null, -1, language) : null;
            track.isSelected = language == null;
            tracks.add(track);
        }

        return tracks;
    }

    private static OptionItem find(List<OptionItem> options, String language) {
        for (OptionItem option : options) {
            if (language.equals(toLanguage(option))) {
                return option;
            }
        }

        throw new AssertionError("No " + language);
    }

    private static String toLanguage(OptionItem option) {
        FormatItem format = UiOptionItem.toFormat(option);

        return format.isDefault() ? OFF : format.getLanguage();
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestController extends PlayerUIController {
        private final FakePlayer player = new FakePlayer();
        private final SubtitlesLookupController lookup = new SubtitlesLookupController();

        private TestController() {
            setAltContext(RuntimeEnvironment.getApplication());
            onInit();
        }

        private void openDialog() {
            onButtonLongClicked(R.id.lb_control_closed_captioning, PlayerUI.BUTTON_OFF);
        }

        private List<String> languages(boolean isAuto) {
            List<String> result = new ArrayList<>();

            for (OptionItem option : createSubtitleOptions(isAuto)) {
                result.add(toLanguage(option));
            }

            return result;
        }

        private List<String> checked(boolean isAuto) {
            List<String> result = new ArrayList<>();

            for (OptionItem option : createSubtitleOptions(isAuto)) {
                if (option.isSelected()) {
                    result.add(toLanguage(option));
                }
            }

            return result;
        }

        @Override
        public PlaybackView getPlayer() {
            return player.view;
        }

        @SuppressWarnings("unchecked")
        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return clazz == SubtitlesLookupController.class ? (T) lookup : null;
        }
    }

    /**
     * The subtitle tracks and whether it has its engine. Returns the defaults (false, 0, null) for every other call.
     */
    private static class FakePlayer {
        private Set<MediaTrack> tracks = tracks(null, ARABIC, ENGLISH, FRENCH_AUTO);
        private boolean hasEngine = true;
        private FormatItem picked;
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getSubtitleFormats":
                            return ExoFormatItem.from(tracks);
                        case "isEngineInitialized":
                            return hasEngine;
                        case "setFormat":
                            picked = (FormatItem) args[0];
                            return null;
                    }

                    Class<?> type = method.getReturnType();

                    if (type == boolean.class) {
                        return false;
                    } else if (type == int.class) {
                        return 0;
                    } else if (type == long.class) {
                        return 0L;
                    } else if (type == float.class) {
                        return 0f;
                    } else if (type == double.class) {
                        return 0d;
                    }

                    return null;
                });

        /**
         * As PlaybackFragment#onStop: the track selector goes with the engine
         */
        private void release() {
            hasEngine = false;
            tracks = null;
        }
    }
}
