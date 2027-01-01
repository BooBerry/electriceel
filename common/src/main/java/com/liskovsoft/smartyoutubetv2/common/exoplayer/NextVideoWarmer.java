package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.sabr.SabrHeldStart;
import com.google.android.exoplayer2.source.sabr.SabrStartWarmer;
import com.google.android.exoplayer2.source.sabr.manifest.AdaptationSet;
import com.google.android.exoplayer2.source.sabr.manifest.Representation;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifestParser;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SabrDirectUrlFetcher;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import java.util.ArrayList;
import java.util.List;

/**
 * The beginning of the video that plays next is fetched into its servers' caches while the one before it ends (see SabrStartWarmer), once
 * its formats came (see VideoLoaderController#prefetchNext). A SABR video's: the others' formats have URLs of their own, asked for at
 * their start. The formats are the ones the player will likely select: another selected costs the head start, nothing else.
 */
public final class NextVideoWarmer {
    private static final String TAG = NextVideoWarmer.class.getSimpleName();
    /**
     * Of the last video asked for, null for none: guarded by the class
     */
    @Nullable
    private static String sVideoId;
    @Nullable
    private static SabrStartWarmer sWarmer;

    private NextVideoWarmer() {
    }

    /**
     * Once a video till #stop
     *
     * @param formatInfo the video's, fetched ahead
     * @param wantedVideo what the video is played in at most (e.g. the settings' format), null for not known
     * @param playingAudio the format of the video before it, null for not known
     * @param wantedAudio the settings' format: which copy is played, e.g. DRC, null for the one before it
     */
    public static synchronized void warm(MediaItemFormatInfo formatInfo, @Nullable Format wantedVideo, @Nullable Format playingAudio,
                                         @Nullable Format wantedAudio) {
        String videoId = formatInfo.getVideoId();

        if (videoId == null || videoId.equals(sVideoId) || formatInfo.isLive() || formatInfo.isUnplayable()
                || !formatInfo.containsSabrFormats() || formatInfo.containsDashFormats()) {
            return;
        }

        stop();
        sVideoId = videoId;

        // Its manifest takes a while to make on a slow box, and a video plays
        RxHelper.runAsync(() -> {
            try {
                start(videoId, formatInfo, wantedVideo, playingAudio, wantedAudio);
            } catch (RuntimeException e) { // only a head start: the video's own open says what's wrong with it
                Log.e(TAG, "Can't warm the next video: %s", e.getMessage());
            }
        });
    }

    /**
     * It starts, with requests of its own, or another video does
     */
    public static synchronized void stop() {
        sVideoId = null;

        if (sWarmer != null) {
            sWarmer.release();
            sWarmer = null;
        }
    }

    /**
     * The server's hold of a web client's stream begins with its first request: that's sent now, for formats that came ahead of the
     * video's start (see SabrHeldStart). Not signed in only: it holds no other (4 of 4,396 starts of TV's streams were asked to wait 2 s
     * or more, by servers that failed). A small answer or none: also for a card the focus rests on, unlike #warm.
     *
     * @param client the formats' (see VideoLoaderController#getClientName), e.g. WEB
     */
    public static void askHeldStart(MediaItemFormatInfo formatInfo, @Nullable String client) {
        if (client == null || !(client.startsWith("WEB") || client.equals("MWEB")) || formatInfo.isSignedIn() || formatInfo.isLive()
                || formatInfo.isUnplayable() || !formatInfo.containsSabrFormats() || formatInfo.containsDashFormats()) {
            return;
        }

        RxHelper.runAsync(() -> {
            try {
                SabrManifest manifest = new SabrManifestParser().parse(formatInfo);
                List<Format> video = getFormats(manifest, C.TRACK_TYPE_VIDEO);
                List<Format> audio = getFormats(manifest, C.TRACK_TYPE_AUDIO);
                // Any of each: the hold is the stream's, not a format's
                SabrHeldStart.ask(manifest, ExoMediaSourceFactory.buildSabrAheadDataSourceFactory(), !video.isEmpty() ? video.get(0) : null,
                        !audio.isEmpty() ? audio.get(0) : null);
            } catch (RuntimeException e) { // only a head start, as above
                Log.e(TAG, "Can't ask for the held start: %s", e.getMessage());
            }
        });
    }

    private static void start(String videoId, MediaItemFormatInfo formatInfo, @Nullable Format wantedVideo, @Nullable Format playingAudio,
                              @Nullable Format wantedAudio) {
        SabrManifest manifest = new SabrManifestParser().parse(formatInfo);
        Format video = findVideo(getFormats(manifest, C.TRACK_TYPE_VIDEO), wantedVideo);
        Format audio = findAudio(getFormats(manifest, C.TRACK_TYPE_AUDIO), playingAudio, wantedAudio);

        if (video == null && audio == null) {
            return;
        }

        synchronized (NextVideoWarmer.class) {
            if (!videoId.equals(sVideoId)) {
                return; // stopped meanwhile
            }

            Log.d(TAG, "The beginning of the next video is fetched into its servers' caches: %s, video %s, audio %s", videoId,
                    video != null ? video.id : null, audio != null ? audio.id : null);
            sWarmer = SabrStartWarmer.start(manifest, new SabrDirectUrlFetcher(videoId),
                    ExoMediaSourceFactory.buildSabrWarmingDataSourceFactory(), video, audio);
        }
    }

    private static List<Format> getFormats(SabrManifest manifest, int trackType) {
        List<Format> result = new ArrayList<>();

        for (int i = 0; i < manifest.getPeriodCount(); i++) {
            for (AdaptationSet adaptationSet : manifest.getPeriod(i).adaptationSets) {
                if (adaptationSet.type != trackType) {
                    continue;
                }

                for (Representation representation : adaptationSet.representations) {
                    result.add(representation.format);
                }
            }
        }

        return result;
    }

    /**
     * The biggest within the wanted one's bounds, of its codec when there is one, as the player selects (see
     * TrackSelectorManager#findBestMatch)
     */
    @VisibleForTesting
    @Nullable
    static Format findVideo(List<Format> formats, @Nullable Format wanted) {
        if (wanted == null) {
            return null;
        }

        MediaTrack origin = toTrack(TrackSelectorManager.RENDERER_INDEX_VIDEO, wanted);
        MediaTrack result = null;

        for (Format format : formats) {
            MediaTrack track = toTrack(TrackSelectorManager.RENDERER_INDEX_VIDEO, format);

            if (TrackSelectorUtil.isUnwantedVariant(wanted, format) || origin.inBounds(track) < 0) {
                continue;
            }

            boolean isCodec = MediaTrack.codecEquals(track, origin);
            boolean isResultCodec = MediaTrack.codecEquals(result, origin);

            if (result == null || (isCodec != isResultCodec ? isCodec : track.compare(result) > 0)) {
                result = track;
            }
        }

        return result != null ? result.format : null;
    }

    /**
     * The same itag as the video's before, of the same language when it has it, else of the first one listed: its copy that suits the
     * wanted format the most (original, DRC or voice boost, see MediaTrack#preferByVariant)
     */
    @VisibleForTesting
    @Nullable
    static Format findAudio(List<Format> formats, @Nullable Format playing, @Nullable Format wanted) {
        if (playing == null || playing.id == null) {
            return null;
        }

        MediaTrack origin = toTrack(TrackSelectorManager.RENDERER_INDEX_AUDIO, wanted != null ? wanted : playing);
        MediaTrack result = null;

        for (Format format : formats) {
            if (!TrackSelectorUtil.isSameITag(playing, format) || TrackSelectorUtil.isUnwantedVariant(origin.format, format)) {
                continue;
            }

            MediaTrack track = toTrack(TrackSelectorManager.RENDERER_INDEX_AUDIO, format);

            if (result == null) {
                result = track;
                continue;
            }

            if (!Helpers.equals(format.language, result.format.language)) {
                if (playing.language != null && playing.language.equals(format.language)) {
                    result = track;
                }
            } else if (!MediaTrack.preferByVariant(origin, track, result)) { // the one before doesn't suit as well
                result = track;
            }
        }

        return result != null ? result.format : null;
    }

    private static MediaTrack toTrack(int rendererIndex, Format format) {
        MediaTrack result = MediaTrack.forRendererIndex(rendererIndex);
        result.format = format;

        return result;
    }
}
