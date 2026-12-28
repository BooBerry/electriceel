package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import com.google.android.exoplayer2.source.sabr.parser.ump.UMPPartId;

/**
 * How far an init request's answer has come, by its parts alone: a UMP part is its type, its size (see UMPDecoder's varints) and that many
 * bytes. Its init segment is in whole once a MEDIA_END part is: the first segment of an init's answer is its init segment, and all the
 * next request needs comes before it (see SabrExtractorInput). An answer that says the stream can't go on has none.
 */
final class InitAnswer {
    /**
     * Where the next part not in whole yet begins
     */
    private int mPosition;

    /**
     * @param data the answer from its first byte, more of it each time
     * @param length how much of it came
     * @return whether nothing more of it is waited for
     */
    boolean isSegmentIn(byte[] data, int length) {
        while (true) {
            int typeSize = getVarIntSize(data, mPosition, length);

            if (typeSize < 0) {
                return false;
            }

            int sizeSize = getVarIntSize(data, mPosition + typeSize, length);

            if (sizeSize < 0) {
                return false;
            }

            long type = readVarInt(data, mPosition, typeSize);
            long end = mPosition + typeSize + sizeSize + readVarInt(data, mPosition + typeSize, sizeSize);

            if (end > length) {
                return false;
            }

            mPosition = (int) end;

            if (type == UMPPartId.MEDIA_END || type == UMPPartId.SABR_ERROR || type == UMPPartId.RELOAD_PLAYER_RESPONSE) {
                return true;
            }
        }
    }

    /**
     * @return -1 for one not in whole yet
     */
    private static int getVarIntSize(byte[] data, int position, int length) {
        if (position >= length) {
            return -1;
        }

        int first = data[position] & 0xFF;
        int size = first < 128 ? 1 : first < 192 ? 2 : first < 224 ? 3 : first < 240 ? 4 : 5;

        return position + size <= length ? size : -1;
    }

    /**
     * As UMPDecoder#readVarInt
     */
    private static long readVarInt(byte[] data, int position, int size) {
        long result = 0;
        int shift = 0;

        if (size != 5) {
            shift = 8 - size;
            result = data[position] & 0xFF & ((1 << shift) - 1);
        }

        for (int i = 1; i < size; i++) {
            result |= (data[position + i] & 0xFFL) << shift;
            shift += 8;
        }

        return result;
    }
}
