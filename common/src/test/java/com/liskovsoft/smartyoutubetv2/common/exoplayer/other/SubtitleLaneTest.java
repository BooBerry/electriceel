package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.text.Cue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * One track's cues put in the middle at the bottom (see SubtitleManager.Lane), and a second track's put under the first's (see
 * StyledCaptions#withUnder)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubtitleLaneTest {
    /**
     * The second track's events send the first's cues again: the repeated lines fix taken twice cut the line out of itself
     */
    @Test
    public void theSameCuesAgain_showTheSameLines() {
        SubtitleManager.Lane lane = new SubtitleManager.Lane();
        List<Cue> line = Collections.singletonList(new Cue("I thought that carrying a giant"));

        assertEquals(Arrays.asList("I thought that carrying a giant"), textsOf(lane.align(line)));
        assertEquals(Arrays.asList("I thought that carrying a giant"), textsOf(lane.align(line)));
    }

    /**
     * TTML's automatic captions: the line before, then the new one under it
     */
    @Test
    public void rollingLines_againShowTheNewLine() {
        SubtitleManager.Lane lane = new SubtitleManager.Lane();
        lane.align(Collections.singletonList(new Cue("so we went\nto the shop")));
        List<Cue> next = Collections.singletonList(new Cue("to the shop\nand bought bread"));

        assertEquals(Arrays.asList("and bought bread"), textsOf(lane.align(next)));
        assertEquals(Arrays.asList("and bought bread"), textsOf(lane.align(next)));
    }

    @Test
    public void reset_takesTheCuesAsNew() {
        SubtitleManager.Lane lane = new SubtitleManager.Lane();
        lane.align(Collections.singletonList(new Cue("so we went\nto the shop")));
        lane.reset();

        assertEquals(Arrays.asList("to the shop\nand bought bread"),
                textsOf(lane.align(Collections.singletonList(new Cue("to the shop\nand bought bread")))));
    }

    @Test
    public void under_goesUnderTheBottomOne() {
        Cue top = new Cue("Hello Stonehenge!", null, 0.14f, Cue.LINE_TYPE_FRACTION, Cue.ANCHOR_TYPE_START, Cue.DIMEN_UNSET,
                Cue.TYPE_UNSET, Cue.DIMEN_UNSET);
        List<Cue> placed = Arrays.asList(top, new Cue("and that's actually part of the problem."));
        List<Cue> result = StyledCaptions.withUnder(placed, Collections.singletonList(new Cue("und das ist eigentlich Teil des Problems.")));

        assertEquals(2, result.size());
        assertEquals(top, result.get(0));
        assertEquals("and that's actually part of the problem.\nund das ist eigentlich Teil des Problems.", result.get(1).text.toString());
    }

    @Test
    public void under_aloneAtTheBottom_withOnlyOneAtTheTop() {
        Cue top = new Cue("Hello Stonehenge!", null, 0.14f, Cue.LINE_TYPE_FRACTION, Cue.ANCHOR_TYPE_START, Cue.DIMEN_UNSET,
                Cue.TYPE_UNSET, Cue.DIMEN_UNSET);
        List<Cue> result = StyledCaptions.withUnder(Collections.singletonList(top), Collections.singletonList(new Cue("Hallo Stonehenge!")));

        assertEquals(2, result.size());
        assertEquals(top, result.get(0));
        assertEquals("Hallo Stonehenge!", result.get(1).text.toString());
        assertEquals(Cue.DIMEN_UNSET, result.get(1).line, 0);
    }

    @Test
    public void nothingUnder_leavesThemAsPlaced() {
        List<Cue> placed = Collections.singletonList(new Cue("And it was."));

        assertEquals(placed, StyledCaptions.withUnder(placed, Collections.emptyList()));
    }

    private static List<String> textsOf(List<Cue> cues) {
        List<String> texts = new ArrayList<>();

        for (Cue cue : cues) {
            texts.add(String.valueOf(cue.text));
        }

        return texts;
    }
}
