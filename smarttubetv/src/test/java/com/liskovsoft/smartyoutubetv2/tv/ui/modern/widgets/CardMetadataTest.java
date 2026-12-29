package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CardMetadataTest {
    @Test
    public void authorViewsAge_splitsIntoTwoLines() {
        CardMetadata meta = CardMetadata.parse("BERRY • 80K views • 2 years ago", null);

        assertTrue(meta.labels.isEmpty());
        assertEquals("BERRY", meta.line1);
        assertEquals("80K views • 2 years ago", meta.line2);
    }

    @Test
    public void leadingLabel_isExtractedAsBadge() {
        CardMetadata meta = CardMetadata.parse("4K • Epico! • 76K views • 1 day ago", null);

        assertEquals(Collections.singletonList("4K"), meta.labels);
        assertEquals("Epico!", meta.line1);
        assertEquals("76K views • 1 day ago", meta.line2);
    }

    @Test
    public void singlePart_isAuthorOnly() {
        CardMetadata meta = CardMetadata.parse("Tintoria Podcast", null);

        assertEquals("Tintoria Podcast", meta.line1);
        assertNull(meta.line2);
    }

    @Test
    public void viewsOnly_goesToSecondLine() {
        CardMetadata meta = CardMetadata.parse("1.4M views • 5 days ago", null);

        assertNull(meta.line1);
        assertEquals("1.4M views • 5 days ago", meta.line2);
    }

    @Test
    public void liveMark_isRemoved() {
        CardMetadata meta = CardMetadata.parse("Sky TG24 • 3K watching • LIVE", null);

        assertEquals("Sky TG24", meta.line1);
        assertEquals("3K watching", meta.line2);
    }

    @Test
    public void empty_returnsNoLines() {
        CardMetadata meta = CardMetadata.parse(null, null);

        assertNull(meta.line1);
        assertNull(meta.line2);
        assertTrue(meta.labels.isEmpty());
    }

    /**
     * Of Subscriptions: no views yet. Without the video's badges "4K" was the start of line 2.
     */
    @Test
    public void badgeOfAShortSubtitle_isAChip() {
        CardMetadata meta = CardMetadata.parse("4K • DLC • 18 minutes ago", null, Collections.singletonList("4K"));

        assertEquals(Collections.singletonList("4K"), meta.labels);
        assertEquals("DLC", meta.line1);
        assertEquals("18 minutes ago", meta.line2);
    }

    /**
     * Of a channel's page: no author
     */
    @Test
    public void badgeWithoutAnAuthor_isAChip() {
        CardMetadata meta = CardMetadata.parse("4K • 1.2M views • 3 days ago", null, Collections.singletonList("4K"));

        assertEquals(Collections.singletonList("4K"), meta.labels);
        assertNull(meta.line1);
        assertEquals("1.2M views • 3 days ago", meta.line2);
    }

    /**
     * The newer cards don't have them in the subtitle
     */
    @Test
    public void badgesNotInTheSubtitle_areChipsInTheirOrder() {
        CardMetadata meta = CardMetadata.parse("Yarnhub • 3M views • 3 years ago", null, Arrays.asList("New", "4K"));

        assertEquals(Arrays.asList("New", "4K"), meta.labels);
        assertEquals("Yarnhub", meta.line1);
        assertEquals("3M views • 3 years ago", meta.line2);
    }

    /**
     * Only YouTube's first badge starts the subtitle: "4K" after "New" is no author
     */
    @Test
    public void firstBadgeInTheSubtitle_isOnlyAChip() {
        CardMetadata meta = CardMetadata.parse("New • Scrachit Gaming • 13K views", null, Arrays.asList("New", "4K"));

        assertEquals(Arrays.asList("New", "4K"), meta.labels);
        assertEquals("Scrachit Gaming", meta.line1);
        assertEquals("13K views", meta.line2);
    }

    /**
     * Another mark of a full subtitle is a chip as before, the first one
     */
    @Test
    public void otherLeadingMark_isAChipToo() {
        CardMetadata meta = CardMetadata.parse("Free with ads • Movies • 2019 • 1 hour", null, Collections.singletonList("TV-14"));

        assertEquals(Arrays.asList("Free with ads", "TV-14"), meta.labels);
        assertEquals("Movies", meta.line1);
        assertEquals("2019 • 1 hour", meta.line2);
    }

    @Test
    public void badgesWithoutASubtitle_areOnlyChips() {
        CardMetadata meta = CardMetadata.parse(null, null, Arrays.asList("4K", null, " "));

        assertEquals(Collections.singletonList("4K"), meta.labels);
        assertNull(meta.line1);
        assertNull(meta.line2);
    }

    /**
     * A channel whose name starts with a number, after a badge of the video's own
     */
    @Test
    public void channelStartingWithANumber_isAuthor() {
        CardMetadata meta = CardMetadata.parse("4K • 8K Gamer • 3 days ago", "8K Gamer", Collections.singletonList("4K"));

        assertEquals(Collections.singletonList("4K"), meta.labels);
        assertEquals("8K Gamer", meta.line1);
        assertEquals("3 days ago", meta.line2);
    }

    /**
     * A channel named as one of the badges, with the badge before it or not, and one before three parts
     */
    @Test
    public void channelNamedAsABadge_isAuthor() {
        for (String name : new String[] {"New", "4K"}) {
            for (String before : new String[] {"", name + " • "}) {
                CardMetadata meta = CardMetadata.parse(before + name + " • 15K views • 2 days ago", name, Arrays.asList("New", "4K"));

                assertEquals(Arrays.asList("New", "4K"), meta.labels);
                assertEquals(name, meta.line1);
                assertEquals("15K views • 2 days ago", meta.line2);
            }
        }

        CardMetadata meta = CardMetadata.parse("BERRY • 15K views • 2 days ago • Premiere", "BERRY", null);
        assertEquals(Collections.emptyList(), meta.labels);
        assertEquals("BERRY", meta.line1);
        assertEquals("15K views • 2 days ago • Premiere", meta.line2);

        meta = CardMetadata.parse("4K • Epico! • 76K views • 1 day ago", "Epico!", null);
        assertEquals(Collections.singletonList("4K"), meta.labels);
        assertEquals("Epico!", meta.line1);
    }
}
