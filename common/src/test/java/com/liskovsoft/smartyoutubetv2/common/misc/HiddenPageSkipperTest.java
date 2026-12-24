package com.liskovsoft.smartyoutubetv2.common.misc;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The pages of a channel's grid or row read on past while each of their videos is hidden (upstream SmartTube #6624)
 */
public class HiddenPageSkipperTest {
    private final HiddenPageSkipper mSkipper = new HiddenPageSkipper();
    private final Object mGroup = new Object();

    @Test
    public void readsOnUntilAPageShowsACard() {
        assertTrue(mSkipper.shouldContinue(mGroup, 30, 30, "k0", "k1"));
        assertTrue(mSkipper.shouldContinue(mGroup, 30, 30, "k1", "k2"));
        assertFalse(mSkipper.shouldContinue(mGroup, 30, 33, "k2", "k3"));
    }

    @Test
    public void emptyGridReadsOn() {
        // Its first page all hidden: the grid has no card to move the focus onto
        assertTrue(mSkipper.shouldContinue(mGroup, 0, 0, "k0", "k1"));
    }

    @Test
    public void stopsAtTheLastPage() {
        assertFalse(mSkipper.shouldContinue(mGroup, 30, 30, "k0", null));
    }

    @Test
    public void stopsAfterMaxPages() {
        int pages = 1; // the user's

        while (mSkipper.shouldContinue(mGroup, 0, 0, "k" + (pages - 1), "k" + pages)) {
            pages++;
        }

        assertEquals(HiddenPageSkipper.MAX_PAGES, pages);

        // The user's next scroll: a run of its own
        assertTrue(mSkipper.shouldContinue(mGroup, 0, 0, "k" + pages, "k" + (pages + 1)));
    }

    @Test
    public void stopsOnAPageReadBefore() {
        assertTrue(mSkipper.shouldContinue(mGroup, 0, 0, "k0", "k1"));
        assertFalse(mSkipper.shouldContinue(mGroup, 0, 0, "k1", "k0"));
    }

    @Test
    public void stopsWhenTheKeyStaysTheSame() {
        // E.g. the page gave nothing: the group kept its key
        assertFalse(mSkipper.shouldContinue(mGroup, 0, 0, "k0", "k0"));
    }

    @Test
    public void aShownCardStartsTheCountAgain() {
        assertTrue(mSkipper.shouldContinue(mGroup, 0, 0, "k0", "k1"));
        assertFalse(mSkipper.shouldContinue(mGroup, 0, 1, "k1", "k2"));

        // k0 is of the run before
        assertTrue(mSkipper.shouldContinue(mGroup, 1, 1, "k2", "k0"));
    }

    @Test
    public void eachGroupHasItsOwnRun() {
        Object otherGroup = new Object();

        assertTrue(mSkipper.shouldContinue(mGroup, 0, 0, "k0", "k1"));
        // The same keys, of another row
        assertTrue(mSkipper.shouldContinue(otherGroup, 0, 0, "k1", "k0"));
        assertTrue(mSkipper.shouldContinue(mGroup, 0, 0, "k1", "k2"));
    }

    @Test
    public void noGroupNoPage() {
        assertFalse(mSkipper.shouldContinue(null, 0, 0, "k0", "k1"));
    }
}
