package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.content.Context;
import android.util.Pair;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelection.Definition;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.AutoDubsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * Prevent auto-dubs (see AutoDubsData): the audio language plays the creator's dub, or the original when it has only an auto-dub.
 * Every format here has the same bitrate, so without the language filter the first group wins.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PreventAutoDubsTest {
    private TrackSelectorManager mManager;
    private String mAudioLanguage;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        mAudioLanguage = PlayerData.instance(context).getAudioLanguage();
        PlayerData.instance(context).setAudioLanguage("de");
        AutoDubsData.instance(context).setPreventEnabled(true);
        mManager = new TrackSelectorManager(context);
    }

    @After
    public void tearDown() {
        Context context = RuntimeEnvironment.getApplication();
        PlayerData.instance(context).setAudioLanguage(mAudioLanguage);
        AutoDubsData.instance(context).setPreventEnabled(true); // the default
    }

    @Test
    public void off_autoDubOfTheLanguagePlays() {
        AutoDubsData.instance(RuntimeEnvironment.getApplication()).setPreventEnabled(false);
        Format autoDub = audio("de (dubbed-auto)");

        assertSame(autoDub, select(saved(), audio("pt (dubbed-auto)"), autoDub, audio("en (original)")));
    }

    @Test
    public void onlyAutoDubOfTheLanguage_originalPlays() {
        Format original = audio("en (original)");

        assertSame(original, select(saved(), audio("pt (dubbed-auto)"), audio("de (dubbed-auto)"), original));
    }

    @Test
    public void creatorsDubOfTheLanguagePlays() {
        Format dub = audio("de (dubbed)");

        assertSame(dub, select(saved(), audio("pt (dubbed-auto)"), audio("en (original)"), dub));
    }

    /**
     * 2 groups are left without the auto-dubs, as many as a video with no dubs has: the language still counts
     */
    @Test
    public void creatorsDubPlays_withOnlyTheOriginalBesideIt() {
        Format dub = audio("de (dubbed)");

        assertSame(dub, select(saved(), audio("en (original)"), audio("fr (dubbed-auto)"), dub));
    }

    @Test
    public void creatorsDubOfAnotherLanguage_originalPlays() {
        Format original = audio("en (original)");

        assertSame(original, select(saved(), audio("fr (dubbed)"), audio("de (dubbed-auto)"), original));
    }

    @Test
    public void originalInTheLanguagePlays() {
        Format original = audio("de (original)");

        assertSame(original, select(saved(), audio("en (dubbed-auto)"), audio("fr (dubbed-auto)"), original));
    }

    /**
     * One codec: 2 groups, as many as a video with no dubs has
     */
    @Test
    public void oneAutoDubInOneCodec_originalPlays() {
        Format original = audio("en (original)");

        assertSame(original, select(saved(), audio("de (dubbed-auto)"), original));
    }

    @Test
    public void unlabelledOriginalPlays() {
        Format original = audio("en");

        assertSame(original, select(saved(), audio("pt (dubbed-auto)"), audio("de (dubbed-auto)"), original));
    }

    @Test
    public void originalAsTheAudioLanguage_originalPlays() {
        PlayerData.instance(RuntimeEnvironment.getApplication()).setAudioLanguage("");
        Format original = audio("en (original)");

        assertSame(original, select(saved(), audio("de (dubbed-auto)"), original));
    }

    /**
     * Nothing else to play: not silence
     */
    @Test
    public void onlyAutoDubs_theLanguagesPlays() {
        Format autoDub = audio("de (dubbed-auto)");

        assertSame(autoDub, select(saved(), audio("pt (dubbed-auto)"), autoDub, audio("fr (dubbed-auto)")));
    }

    /**
     * Picked in the player's audio formats, for this video
     */
    @Test
    public void autoDubPickedByTheUserPlays() {
        Format autoDub = audio("fr (dubbed-auto)");

        assertSame(autoDub, select(track("fr (dubbed-auto)"), audio("en (original)"), audio("de (dubbed-auto)"), autoDub));
    }

    /**
     * A picked auto-dub goes by the audio language once that's changed in the player (see HQDialogController#addAudioLanguage)
     */
    @Test
    public void pickedAutoDub_thenTheLanguageChanged_originalPlays() {
        MediaTrack picked = track("fr (dubbed-auto)");
        picked.isSaved = true;
        Format original = audio("en (original)");

        assertSame(original, select(picked, audio("fr (dubbed-auto)"), audio("de (dubbed-auto)"), original));
    }

    private Format select(MediaTrack wanted, Format... formats) {
        mManager.selectTrack(wanted);

        TrackGroup[] groups = new TrackGroup[formats.length];

        for (int i = 0; i < formats.length; i++) {
            groups[i] = new TrackGroup(formats[i]); // one group per language
        }

        Pair<Definition, MediaTrack> selection = mManager.onSelectAudioTrack(new TrackGroupArray(groups), DefaultTrackSelector.Parameters.DEFAULT);

        assertNotNull(selection);
        return selection.second.format;
    }

    /**
     * The format restored from the saved preferences: the audio language picks its language
     */
    private static MediaTrack saved() {
        MediaTrack track = track("en");
        track.isSaved = true;
        return track;
    }

    private static MediaTrack track(String language) {
        return ExoFormatItem.from(FormatItem.TYPE_AUDIO, TrackSelectorManager.RENDERER_INDEX_AUDIO, "251", "opus",
                -1, -1, -1, language, false, 140_000, false, false).getTrack();
    }

    private static Format audio(String language) {
        return Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", 140_000, Format.NO_VALUE, 2, 48_000,
                null, null, 0, language, false, false);
    }
}
