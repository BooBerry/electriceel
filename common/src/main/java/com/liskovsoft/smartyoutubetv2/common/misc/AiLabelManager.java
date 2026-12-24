package com.liskovsoft.smartyoutubetv2.common.misc;

import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Observable;
import io.reactivex.subjects.BehaviorSubject;

/**
 * Finds the videos YouTube labels as made with AI, for the YouTube's AI label list of AI filtering
 * (see AiSListFilterData.LIST_YOUTUBE_LABEL). Unlike AiSList's lists the label is the video's own, not its channel's.<br/>
 * No card and no feed tells it, only the video's own data. So it's looked up before the cards are shown (see HiddenVideoResolver) or,
 * when that takes long, after (see AiSListLookups), a request per video sent without the account, in the sections the list applies to
 * (see AiSListManager.isLabelEnabled).
 * A video that's opened tells it too (see {@link #onMetadata}), whatever the list is set to.<br/>
 * It's kept on disk by the video id and looked up once. A label added or taken off later is found when the video is opened.
 */
public class AiLabelManager {
    private static final String TAG = AiLabelManager.class.getSimpleName();
    private static final String VIDEOS_FILE = "ailabel/videos.tsv";
    private static final String LABELLED = "1";
    private static final String NOT_LABELLED = "0";
    private static final int MAX_VIDEOS = 10_000; // every card of the sections the list applies to
    private static final long SAVE_DELAY_MS = 10_000;
    @SuppressLint("StaticFieldLeak")
    private static AiLabelManager sInstance;
    private final File mVideosFile;
    private Lookup mLookup;
    // Video id -> YouTube labels it as made with AI. Access order, so the least recently seen video is dropped first.
    private final Map<String, Boolean> mIsLabelledById = new LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_VIDEOS;
        }
    };
    // The videos saved on disk are known
    private final BehaviorSubject<Boolean> mRestored = BehaviorSubject.create();
    private final Runnable mSaveVideos = () -> RxHelper.runAsync(this::saveVideos);

    interface Lookup {
        /**
         * @return video id -> YouTube labels it as made with AI. The failed videos are left out.
         */
        Observable<Map<String, Boolean>> getLabels(List<String> videoIds);
    }

    private AiLabelManager(Context context) {
        mLookup = YouTubeServiceManager.instance().getMediaItemService()::getAiLabelsObserve;
        mVideosFile = new File(FileHelpers.getFilesDir(context), VIDEOS_FILE);
        RxHelper.runAsync(this::restoreVideos);
    }

    /**
     * Synchronized: the groups are resolved off the main thread (see HiddenVideoResolver) and built on it (see VideoGroup)
     */
    public static synchronized AiLabelManager instance(Context context) {
        if (sInstance == null) {
            sInstance = new AiLabelManager(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * A video card the list reads (see VideoGroup): chapters aren't filtered, and the other cards have no video
     */
    public static boolean isCandidate(Video video) {
        return video != null && video.videoId != null && !video.isChapter;
    }

    /**
     * Completes once the videos are known (see AiSListLookups).
     * A failed lookup doesn't hold the cards back: they're shown unmarked, and it's tried again with the next ones.
     */
    public Observable<Boolean> resolve(Collection<String> videoIds) {
        if (videoIds == null || videoIds.isEmpty()) {
            return Observable.just(true);
        }

        return mRestored.take(1).concatMap(restored -> {
            List<String> unknownIds = getUnknownVideoIds(videoIds);

            if (unknownIds.isEmpty()) {
                return Observable.just(true);
            }

            return mLookup.getLabels(unknownIds)
                    .map(labels -> {
                        onResolved(labels);
                        return true;
                    })
                    // Show the cards rather than nothing
                    .onErrorReturn(error -> {
                        Log.e(TAG, "Can't find the AI labels: %s", error.getMessage());
                        return true;
                    });
        });
    }

    private List<String> getUnknownVideoIds(Collection<String> videoIds) {
        Set<String> result = new LinkedHashSet<>();

        synchronized (mIsLabelledById) {
            for (String videoId : videoIds) {
                if (videoId != null && !mIsLabelledById.containsKey(videoId)) {
                    result.add(videoId);
                }
            }
        }

        return new ArrayList<>(result);
    }

    private void onResolved(Map<String, Boolean> labels) {
        if (labels == null || labels.isEmpty()) {
            return;
        }

        synchronized (mIsLabelledById) {
            for (Map.Entry<String, Boolean> entry : labels.entrySet()) {
                // An opened video is told for sure (see onMetadata): a lookup that ran meanwhile doesn't replace it
                if (entry.getValue() != null && !mIsLabelledById.containsKey(entry.getKey())) {
                    mIsLabelledById.put(entry.getKey(), entry.getValue());
                }
            }
        }

        Utils.postDelayed(mSaveVideos, SAVE_DELAY_MS);
    }

    /**
     * The video that was opened says whether it's labelled, in every language (see MediaItemMetadata.isAiLabelled).
     * Replaces what a lookup found, e.g. a label added since.
     */
    public void onMetadata(MediaItemMetadata metadata) {
        String videoId = metadata != null ? metadata.getVideoId() : null;

        if (videoId == null) {
            return;
        }

        boolean isLabelled = metadata.isAiLabelled();

        synchronized (mIsLabelledById) {
            Boolean known = mIsLabelledById.put(videoId, isLabelled);

            if (known != null && known == isLabelled) {
                return;
            }
        }

        Utils.postDelayed(mSaveVideos, SAVE_DELAY_MS);
    }

    /**
     * A lookup or the opened video found YouTube labels it as made with AI (see resolve and onMetadata)
     */
    public boolean isLabelled(String videoId) {
        if (videoId == null) {
            return false;
        }

        synchronized (mIsLabelledById) {
            return Boolean.TRUE.equals(mIsLabelledById.get(videoId));
        }
    }

    /**
     * Looks up with the given one from now on and forgets the videos
     */
    void resetForTesting(Lookup lookup) {
        mLookup = lookup;

        synchronized (mIsLabelledById) {
            mIsLabelledById.clear();
        }

        mRestored.onNext(true);
    }

    File getVideosFileForTesting() {
        return mVideosFile;
    }

    void saveVideosForTesting() {
        saveVideos();
    }

    void restoreVideosForTesting() {
        synchronized (mIsLabelledById) {
            mIsLabelledById.clear();
        }

        restoreVideos();
    }

    int getVideoCountForTesting() {
        synchronized (mIsLabelledById) {
            return mIsLabelledById.size();
        }
    }

    private void restoreVideos() {
        Map<String, Boolean> restored = new LinkedHashMap<>();

        try {
            String content = FileHelpers.getFileContents(mVideosFile);

            for (String line : content != null ? content.split("\n") : new String[0]) {
                // Video id, YouTube labels it
                String[] fields = line.split("\t", -1);

                if (fields.length == 2 && !fields[0].isEmpty() && (LABELLED.equals(fields[1]) || NOT_LABELLED.equals(fields[1]))) {
                    restored.put(fields[0], LABELLED.equals(fields[1]));
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't read %s: %s", mVideosFile, e.getMessage());
        }

        // Always emitted, on the main thread like the lookups: the cards wait for it
        Utils.post(() -> {
            synchronized (mIsLabelledById) {
                // The ones found this session meanwhile are the newer, and the most recently seen
                Map<String, Boolean> foundSince = new LinkedHashMap<>(mIsLabelledById);
                mIsLabelledById.clear();
                mIsLabelledById.putAll(restored);
                mIsLabelledById.putAll(foundSince);
            }

            mRestored.onNext(true);
        });
    }

    private void saveVideos() {
        StringBuilder content = new StringBuilder();

        synchronized (mIsLabelledById) {
            for (Map.Entry<String, Boolean> entry : mIsLabelledById.entrySet()) {
                if (entry.getValue() == null || entry.getKey().contains("\t") || entry.getKey().contains("\n")) {
                    continue;
                }

                content.append(entry.getKey()).append('\t').append(entry.getValue() ? LABELLED : NOT_LABELLED).append('\n');
            }
        }

        File parent = mVideosFile.getParentFile();

        if (parent != null && (parent.exists() || parent.mkdirs())) {
            FileHelpers.stringToFile(content.toString(), mVideosFile);
        }
    }
}
