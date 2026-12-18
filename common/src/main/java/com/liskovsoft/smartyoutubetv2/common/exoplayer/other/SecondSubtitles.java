package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.text.Cue;
import com.google.android.exoplayer2.text.SimpleSubtitleDecoder;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.text.SubtitleDecoder;
import com.google.android.exoplayer2.text.SubtitleDecoderException;
import com.google.android.exoplayer2.text.SubtitleDecoderFactory;
import com.google.android.exoplayer2.util.Util;
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SubtitleLoads;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * A second subtitle track shown under the first, e.g. its translation (issue yuliskov/SmartTube#6635): the language learner reads
 * the words as said and what they mean at once.<br/>
 * ExoPlayer shows one text track: every track group goes to the first text renderer that takes it (see
 * MappingTrackSelector#findRenderer), so a second renderer would get none. The second file is loaded apart from the player (see
 * #load), and the first's subtitle shows both (see Merged, SentenceSubtitles#setSecond). Only whole files: a live stream's
 * subtitles come in segments.
 */
public final class SecondSubtitles {
    private SecondSubtitles() {
    }

    /**
     * Loads and decodes a whole subtitle file, on the caller's thread
     *
     * @param mimeType the file's, e.g. text/vtt (see MediaSubtitle#getMimeType)
     * @param visitorCookie the video's (see MediaItemFormatInfo#getVisitorCookie), null for none
     * @throws IOException its request failed, naming the server: "HTTP 429 (www.youtube.com)" is an HttpError
     * @throws SubtitleDecoderException the file isn't one
     */
    public static Subtitle load(String url, String mimeType, @Nullable String visitorCookie) throws IOException, SubtitleDecoderException {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("User-Agent", DefaultHeaders.APP_USER_AGENT);

        // As the player asks for a subtitle file (see DefaultSabrChunkSource#newMediaChunk): YouTube answered every translation asked
        // for without it with HTTP 429, and the player's request of the same URL, with it, got the file (2026-12-14)
        if (visitorCookie != null) {
            builder.header("Cookie", visitorCookie);
        }

        Request request = builder.build();

        int code;
        byte[] data;

        try (Response response = OkHttpManager.instance().getClient().newCall(request).execute()) {
            ResponseBody body = response.body();
            code = response.code();
            data = body != null ? body.bytes() : new byte[0];
        } catch (IOException e) {
            // With the request's URL: what the user is told names the server, e.g. "timed out (www.youtube.com)"
            throw ErrorMessages.withRequest(e, request.url());
        }

        boolean isTranslated = SubtitleLoads.isTranslated(url);

        if (code < 200 || code >= 300) {
            // E.g. "HTTP 429 (www.youtube.com)": YouTube's rate limit of translated subtitles
            SubtitleLoads.onRefused(isTranslated);
            throw new HttpError(code, request.url().host());
        }

        if (data.length == 0) {
            throw new IOException(RetrofitHelper.withHost("empty answer", request.url().host()));
        }

        SubtitleLoads.onLoaded(isTranslated);

        return decode(data, mimeType);
    }

    /**
     * The server's error answer, e.g. "HTTP 429 (www.youtube.com)", its code and server apart: recorded as a failure (see
     * SecondSubtitlesController#createFailure)
     */
    public static final class HttpError extends IOException {
        public final int code;
        @NonNull
        public final String host;

        public HttpError(int code, @NonNull String host) {
            super(RetrofitHelper.withHost("HTTP " + code, host));
            this.code = code;
            this.host = host;
        }
    }

    /**
     * A whole subtitle file, as the player's text renderer decodes it (see SubtitleDecoderFactory#DEFAULT)
     */
    static Subtitle decode(byte[] data, String mimeType) throws SubtitleDecoderException {
        Format format = Format.createTextSampleFormat(null, mimeType, 0, null);
        SubtitleDecoder decoder;

        try {
            decoder = SubtitleDecoderFactory.DEFAULT.createDecoder(format);
        } catch (IllegalArgumentException e) {
            throw new SubtitleDecoderException("Not a subtitle file: " + mimeType, e);
        }

        try {
            if (!(decoder instanceof SimpleSubtitleDecoder)) {
                throw new SubtitleDecoderException("Not a whole subtitle file: " + mimeType);
            }

            return ((SimpleSubtitleDecoder) decoder).decodeFile(data);
        } finally {
            // Its own thread, started with it
            decoder.release();
        }
    }

    /**
     * A cue of the second track (see Merged): SubtitleManager shows it under the first's. A cue of its own, so that whatever reads
     * the cues without knowing of the second shows its text.
     */
    public static final class SecondCue extends Cue {
        /**
         * As the second track has it
         */
        @NonNull
        public final Cue cue;

        SecondCue(@NonNull Cue cue) {
            super(cue.text);
            this.cue = cue;
        }
    }

    /**
     * The cues of the first track, and those of the second each in a SecondCue: the second's as they were (see SecondCue#cue)
     */
    public static void split(@NonNull List<Cue> cues, @NonNull List<Cue> first, @NonNull List<Cue> second) {
        for (Cue cue : cues) {
            if (cue instanceof SecondCue) {
                second.add(((SecondCue) cue).cue);
            } else {
                first.add(cue);
            }
        }
    }

    /**
     * Two subtitles as one: the events of both, the cues of the first, then the second's (see SecondCue). Their times are the
     * video's, as both are whole files of it.
     */
    static final class Merged implements Subtitle {
        private final Subtitle mFirst;
        private final Subtitle mSecond;
        private final long[] mEventTimesUs;

        Merged(@NonNull Subtitle first, @NonNull Subtitle second) {
            mFirst = first;
            mSecond = second;
            mEventTimesUs = mergeEventTimes(first, second);
        }

        @NonNull
        Subtitle getFirst() {
            return mFirst;
        }

        @NonNull
        Subtitle getSecond() {
            return mSecond;
        }

        @Override
        public int getNextEventTimeIndex(long timeUs) {
            int index = Util.binarySearchCeil(mEventTimesUs, timeUs, /* inclusive= */ false, /* stayInBounds= */ false);
            return index < mEventTimesUs.length ? index : C.INDEX_UNSET;
        }

        @Override
        public int getEventTimeCount() {
            return mEventTimesUs.length;
        }

        @Override
        public long getEventTime(int index) {
            return mEventTimesUs[index];
        }

        @Override
        public List<Cue> getCues(long timeUs) {
            List<Cue> first = mFirst.getCues(timeUs);
            List<Cue> second = mSecond.getCues(timeUs);

            if (second.isEmpty()) {
                return first;
            }

            List<Cue> result = new ArrayList<>(first.size() + second.size());
            result.addAll(first);

            for (Cue cue : second) {
                result.add(new SecondCue(cue));
            }

            return result;
        }

        /**
         * Sorted, each once
         */
        private static long[] mergeEventTimes(Subtitle first, Subtitle second) {
            int firstCount = first.getEventTimeCount();
            int secondCount = second.getEventTimeCount();
            long[] all = new long[firstCount + secondCount];

            for (int i = 0; i < firstCount; i++) {
                all[i] = first.getEventTime(i);
            }

            for (int i = 0; i < secondCount; i++) {
                all[firstCount + i] = second.getEventTime(i);
            }

            Arrays.sort(all);
            int count = 0;

            for (int i = 0; i < all.length; i++) {
                if (count == 0 || all[i] != all[count - 1]) {
                    all[count++] = all[i];
                }
            }

            return count == all.length ? all : Arrays.copyOf(all, count);
        }
    }
}
