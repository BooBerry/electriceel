package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.SabrDirectUrls;
import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.List;

/**
 * The direct URLs of a SABR video's formats, asked of VISIONOS once they're needed (see SabrCacheWarmer and
 * MediaItemService#getDirectFormatsObserve). Of a session it refuses (5 of 30 on 2026-12-23: the file's beginning was given and the rest
 * answered with HTTP 403), another is asked for once.
 */
public final class SabrDirectUrlFetcher implements SabrDirectUrls {
    private static final String TAG = SabrDirectUrlFetcher.class.getSimpleName();
    private static final int MAX_FETCHES = 3;
    private final String mVideoId;
    private final Source mSource;
    private int mFetches;
    @Nullable
    private List<MediaFormat> mFormats;

    @VisibleForTesting
    interface Source {
        /**
         * Waits for the answer
         */
        List<MediaFormat> getFormats(String videoId);
    }

    public SabrDirectUrlFetcher(String videoId) {
        this(videoId, id -> YouTubeServiceManager.instance().getMediaItemService().getDirectFormatsObserve(id).blockingFirst());
    }

    @VisibleForTesting
    SabrDirectUrlFetcher(String videoId, Source source) {
        mVideoId = videoId;
        mSource = source;
    }

    /**
     * The threads that ask meanwhile wait for the one answer
     */
    @Nullable
    @Override
    public synchronized String getUrl(int itag, long lastModified, @Nullable String xtags) {
        if (mFormats == null && mFetches < MAX_FETCHES) {
            mFetches++;

            try {
                mFormats = mSource.getFormats(mVideoId);
            } catch (RuntimeException e) {
                Log.e(TAG, "No direct URLs of %s: %s", mVideoId, e.getMessage());
            }
        }

        MediaFormat format = findFormat(itag, lastModified, xtags);

        return format != null ? format.getUrl() : null;
    }

    @Override
    public synchronized long getInitBytes(int itag, long lastModified, @Nullable String xtags) {
        MediaFormat format = findFormat(itag, lastModified, xtags);
        // E.g. "220-10874", after the init segment's "0-219"
        String[] range = format != null && format.getIndex() != null ? format.getIndex().split("-") : null;
        long end = range != null && range.length == 2 ? Helpers.parseLong(range[1]) : -1;

        return end > 0 ? end + 1 : -1;
    }

    @Nullable
    private MediaFormat findFormat(int itag, long lastModified, @Nullable String xtags) {
        if (mFormats == null) {
            return null;
        }

        for (MediaFormat format : mFormats) {
            if (format.getUrl() != null && String.valueOf(itag).equals(format.getITag())
                    && String.valueOf(lastModified).equals(format.getLmt()) && isSame(xtags, format.getXtags())) {
                return format;
            }
        }

        return null;
    }

    @Override
    public synchronized void onRefused(String url) {
        if (mFormats == null) {
            return;
        }

        for (MediaFormat format : mFormats) {
            if (Helpers.equals(url, format.getUrl())) {
                mFormats = null; // not another's, got meanwhile
                return;
            }
        }
    }

    private static boolean isSame(@Nullable String xtags, @Nullable String other) {
        return (xtags != null ? xtags : "").equals(other != null ? other : "");
    }
}
