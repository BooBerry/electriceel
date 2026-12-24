package com.google.android.exoplayer2.ui;

import com.google.android.exoplayer2.text.Cue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Every cue given is drawn, as ExoPlayer draws them: e.g. the romaji of a song at the top while its translation shows at the bottom
 * (_vrfkvf8BKk at 0:16), as YouTube shows them. Cues that would be drawn over each other are put together before they get here (see
 * StyledCaptions#together).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubtitleViewTest {
    private static final Cue TOP = new Cue("Kare ga itta kotoba", null, 0f, Cue.LINE_TYPE_FRACTION, Cue.ANCHOR_TYPE_START,
            Cue.DIMEN_UNSET, Cue.TYPE_UNSET, Cue.DIMEN_UNSET);
    private static final Cue BOTTOM = new Cue("Those words he said,");

    @Test
    public void cues_areAllDrawn() throws Exception {
        SubtitleView view = new SubtitleView(RuntimeEnvironment.getApplication());

        view.setCues(Arrays.asList(TOP, BOTTOM));

        assertEquals(Arrays.asList(TOP, BOTTOM), drawnCues(view));
    }

    @SuppressWarnings("unchecked")
    private static List<Cue> drawnCues(SubtitleView view) throws Exception {
        Field cues = SubtitleView.class.getDeclaredField("cues");
        cues.setAccessible(true);

        return (List<Cue>) cues.get(view);
    }
}
