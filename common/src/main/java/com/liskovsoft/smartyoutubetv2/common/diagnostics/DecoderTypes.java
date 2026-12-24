package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.HashMap;
import java.util.Map;

/**
 * The MIME types each of the device's decoders takes, as its codec list says (see MediaCodecList): a decoder made for a track whose
 * type it doesn't take is the player's mistake, not the stream's nor the codec's. MJVAAQGF #2, #4: an AVC track was configured on
 * OMX.MS.VP9.Decoder after a VP9 play behind the screen (the vendored ExoPlayer kept the VP9 format's codec list, see
 * MediaCodecRenderer#onInputFormatChanged), took 192 and 1335 input buffers, showed no frame for 9-10 s, and nothing flagged it. Read
 * once, at the first look.
 */
public final class DecoderTypes {
    /**
     * By decoder name, its types; null till read. Under the class's lock.
     */
    @Nullable
    private static Map<String, String[]> sTypes;

    private DecoderTypes() {
    }

    /**
     * Of a decoder made for a track of the type, the type when the decoder doesn't take it: e.g. "video/avc" for OMX.MS.VP9.Decoder.
     * Null when it takes it, or when that can't be told (a name the list doesn't have, Dolby Vision played by an HEVC decoder).
     */
    @Nullable
    public static String getWrongType(@Nullable String decoderName, @Nullable String mimeType) {
        if (decoderName == null || mimeType == null || mimeType.contains("dolby-vision")) {
            return null;
        }

        String[] types = getTypes(decoderName);

        if (types == null || types.length == 0) {
            return null;
        }

        for (String type : types) {
            if (mimeType.equalsIgnoreCase(type)) {
                return null;
            }
        }

        return mimeType;
    }

    @Nullable
    private static synchronized String[] getTypes(String decoderName) {
        if (sTypes == null) {
            sTypes = read();
        }

        return sTypes.get(decoderName);
    }

    private static Map<String, String[]> read() {
        Map<String, String[]> result = new HashMap<>();

        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
                if (!info.isEncoder()) {
                    result.put(info.getName(), info.getSupportedTypes());
                }
            }
        } catch (RuntimeException e) {
            // Not known: nothing flagged
        }

        return result;
    }

    @VisibleForTesting
    static synchronized void setForTesting(@Nullable Map<String, String[]> types) {
        sTypes = types;
    }
}
