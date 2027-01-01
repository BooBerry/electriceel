package com.google.android.exoplayer2.source.sabr.parser.models;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.google.android.exoplayer2.source.sabr.protos.videostreaming.Cuepoint;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.Cuepoint.CuepointEvent;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.CuepointInfo;
import com.google.android.exoplayer2.source.sabr.protos.videostreaming.CuepointList;

import org.junit.Test;

/**
 * The ad break a live stream's server tells for the segment asked for, as recorded of a 190 s break (electriceel #300, GTaENpC2aF0,
 * 2026-12-31): its first segment 267995, the first one after it 268034, at 1331826288 ms
 */
public class SabrAdBreakTest {
    /**
     * Answers with no media: to a request for the break's first segment, and for one 79 s into it
     */
    public static final String START =
            "0a8a010a730801100119cff753e3a5bf674021d449373bb2dfd93f2a1b4b68494b44416f4654444666516d63644d7a50767752414147414532287974"
            + "2d62726f6164636173743a475461454e7043326146302e322d3137393837363439353838313639d449373bb2dfd93f41000000000000000048dbad10"
            + "100118dbad10220b0880b8ace2da0118c4d8023000";
    private static final String CONTINUE =
            "0a8a010a730801100219cff753e3a5bf674021b5585caca8da53402a1b4b68494b44416f4654444666516d63644d7a50767752414147414532287974"
            + "2d62726f6164636173743a475461454e7043326146302e322d3137393837363439353838313639d449373bb2dfd93f416b2121fac8c0534048dbad10"
            + "100118ebad10220b08808881e4da0118c4d8023000";
    /**
     * With the media of the segment before the break
     */
    private static final String PREDICT_START =
            "0a88010a710801100519cff753e3a5bf67402109c4ebfa053be5bf2a1b4b68494b44416f4654444666516d63644d7a50767752414147414532287974"
            + "2d62726f6164636173743a475461454e7043326146302e322d3137393837363439353838313639000000000000000041000000000000000048001001"
            + "18daad10220b0880c8a9e2da0118c4d8023077";

    /**
     * Whichever segment was asked for, it's the same break, and it ends where the first segment after it begins
     */
    @Test
    public void aSegmentInTheBreakTellsTheBreaksEnd() throws Exception {
        SabrAdBreak atStart = SabrAdBreak.from(CuepointList.parseFrom(bytes(START)));
        SabrAdBreak within = SabrAdBreak.from(CuepointList.parseFrom(bytes(CONTINUE)));

        assertNotNull(atStart);
        assertNotNull(within);
        assertNotNull(atStart.id);
        assertEquals(atStart.id, within.id);
        assertEquals(267_995, atStart.sequenceNumber);
        assertEquals(268_011, within.sequenceNumber);
        assertEquals(189_989, atStart.durationMs);
        assertEquals(1_331_826_288, atStart.endMs, 10);
        assertEquals(1_331_826_288, within.endMs, 10);
    }

    @Test
    public void aBreakToComeOrOverHoldsNothing() throws Exception {
        assertNull(SabrAdBreak.from(CuepointList.parseFrom(bytes(PREDICT_START))));
        assertNull(SabrAdBreak.from(cuepoint(1, CuepointEvent.STOP)));
        assertNull(SabrAdBreak.from(CuepointList.getDefaultInstance()));
    }

    @Test
    public void aCuepointOfAnotherKindIsntAnAdBreak() {
        assertNull(SabrAdBreak.from(cuepoint(2, CuepointEvent.START)));
    }

    /**
     * Nothing told of it but that it's one: still a break
     */
    @Test
    public void aBreakWithNoDurationHasNoEnd() {
        SabrAdBreak adBreak = SabrAdBreak.from(cuepoint(1, CuepointEvent.START));

        assertNotNull(adBreak);
        assertNull(adBreak.id);
        assertEquals(-1, adBreak.sequenceNumber);
        assertEquals(-1, adBreak.durationMs);
        assertEquals(-1, adBreak.endMs);
    }

    private static CuepointList cuepoint(int type, CuepointEvent event) {
        return CuepointList.newBuilder()
                .addCuepoints(CuepointInfo.newBuilder().setCuepoint(Cuepoint.newBuilder().setType(type).setEvent(event)))
                .build();
    }

    public static byte[] bytes(String hex) {
        byte[] result = new byte[hex.length() / 2];

        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }

        return result;
    }
}
