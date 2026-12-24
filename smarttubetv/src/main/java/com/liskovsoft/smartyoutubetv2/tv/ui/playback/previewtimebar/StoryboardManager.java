package com.liskovsoft.smartyoutubetv2.tv.ui.playback.previewtimebar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard.Size;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

import java.util.Map;

public class StoryboardManager {
    private static final String TAG = StoryboardManager.class.getSimpleName();
    private static final long FRAME_DURATION_MS = 10_000;
    /**
     * The sheets of the largest frames have 3x3 of them, a live stream's too, which come in one size only
     */
    private static final int LARGE_FRAMES_COLUMNS = 3;
    private final MediaItemService mMediaItemService;
    private final Context mContext;
    private long mLengthMs;
    private MediaItemStoryboard mStoryboard;
    private Disposable mFormatAction;
    private Disposable mLargeAction;
    private String mVideoId;
    private boolean mIsLargeWanted;
    private boolean mIsLargeAsked;
    private long[] mSeekPositions;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mLoadNextSheet = this::loadNextSheet;
    private final StoryboardSheetQueue<Callback> mSheetQueue = new StoryboardSheetQueue<>();
    // The sheet of the frame asked for last stays in one, while the next ones load in the other
    private final SheetTarget[] mSheetTargets = {new SheetTarget(), new SheetTarget()};

    public interface Callback {
        void onBitmapLoaded(Bitmap bitmap);
    }

    public StoryboardManager(Context context) {
        // A sheet loads one after another: the activity may be gone by then
        mContext = context.getApplicationContext();
        ServiceManager service = YouTubeServiceManager.instance();
        mMediaItemService = service.getMediaItemService();
    }

    public void init(Video video, long lengthMs) {
        mLengthMs = lengthMs;
        mSeekPositions = null;
        mStoryboard = null;
        mVideoId = video != null ? video.videoId : null;
        mIsLargeWanted = false;
        mIsLargeAsked = false;
        clearSheets();

        RxHelper.disposeActions(mFormatAction, mLargeAction);

        if (video == null || video.isUpcoming) {
            return;
        }

        Observable<MediaItemStoryboard> storyboardObserve;

        if (video.mediaItem != null) {
            storyboardObserve = mMediaItemService.getStoryboardObserve(video.mediaItem);
        } else {
            storyboardObserve = mMediaItemService.getStoryboardObserve(video.videoId);
        }

        mFormatAction = storyboardObserve
                .subscribe(
                        storyboard -> {
                            mStoryboard = storyboard;
                            initSeekPositions();
                            loadLargeStoryboard();
                        },
                        error -> Log.e(TAG, "Error obtaining format info: %s", error.getMessage())
                );
    }

    /**
     * Once the video of {@link #init} plays: larger frames in place of the ones it got
     */
    public void initLarge() {
        mIsLargeWanted = true;
        loadLargeStoryboard();
    }

    private void loadLargeStoryboard() {
        // The video's own first: it may have them already (the web client plays it)
        if (!mIsLargeWanted || mIsLargeAsked || mVideoId == null || mStoryboard == null
                || mStoryboard.getGroupSize().getColCount() <= LARGE_FRAMES_COLUMNS) {
            return;
        }

        mIsLargeAsked = true;
        mLargeAction = mMediaItemService.getLargeStoryboardObserve(mVideoId)
                .subscribe(
                        this::setLargeStoryboard,
                        error -> Log.d(TAG, "No larger seek previews: %s", error.getMessage())
                );
    }

    private void setLargeStoryboard(MediaItemStoryboard storyboard) {
        // No duration: a live stream's, of a stream that just ended
        if (mStoryboard == null || storyboard.getGroupSize().getWidth() <= mStoryboard.getGroupSize().getWidth()
                || storyboard.getGroupSize().getDurationEachUs() <= 0) {
            return;
        }

        // A seek may be going on: it keeps its positions, and the frames it waits for come from the new sheets
        Map<Integer, Callback> frames = mSheetQueue.getFrames();
        clearSheets();
        mStoryboard = storyboard;

        if (mSeekPositions == null) {
            initSeekPositions();
            return;
        }

        resetSheetQueue();

        for (Map.Entry<Integer, Callback> frame : frames.entrySet()) {
            getBitmap(frame.getKey(), frame.getValue());
        }
    }

    private void initSeekPositions() {
        if (mLengthMs <= 0 || mStoryboard == null) {
            return;
        }

        long frameDurationMS = getFrameDurationMsAlt();

        if (frameDurationMS <= 100) {
            return;
        }

        int size = (int) (mLengthMs / frameDurationMS);
        mSeekPositions = new long[size];
        for (int i = 0; i < mSeekPositions.length; i++) {
            mSeekPositions[i] = i * (mLengthMs / mSeekPositions.length);
        }

        resetSheetQueue();
    }

    private void resetSheetQueue() {
        mSheetQueue.reset(mSeekPositions.length > 0 ? getSheetNum(mSeekPositions.length - 1) : StoryboardSheetQueue.NONE);
    }

    private long getFrameDurationMs() {
        return FRAME_DURATION_MS;
    }

    private long getFrameDurationMsAlt() {
        if (mStoryboard == null) {
            return -1;
        }

        Size groupSize = mStoryboard.getGroupSize();

        return mStoryboard.getGroupDurationMS() / ((long) groupSize.getRowCount() * groupSize.getColCount());
    }

    public long[] getSeekPositions() {
        if (mSeekPositions == null || mSeekPositions.length < 10) {
            // Preventing from video being skipped fully
            return null;
        }

        return mSeekPositions;
    }

    public void getBitmap(int index, Callback callback) {
        if (mStoryboard == null || mSeekPositions == null || index >= mSeekPositions.length) {
            return;
        }

        int sheetNum = getSheetNum(index);
        mSheetQueue.add(index, sheetNum, callback);

        for (SheetTarget target : mSheetTargets) {
            if (target.isHolding(sheetNum)) {
                showFrames(target.mSheet, mSheetQueue.take(sheetNum));
            }
        }

        loadNextSheet();
    }

    /**
     * The frames that are on the screen now (indexes of {@link #getSeekPositions()}): the other ones asked for aren't loaded anymore
     */
    public void setShownFrames(int first, int last) {
        mSheetQueue.setShownFrames(first, last);
    }

    private int getSheetNum(int index) {
        return (int) (getFrameNum(mSeekPositions[index], mStoryboard.getGroupSize()) / getFramesPerSheet(mStoryboard.getGroupSize()));
    }

    /**
     * @return the number of the position's frame, from the first one of the storyboard on
     */
    @VisibleForTesting
    static long getFrameNum(long positionMs, Size size) {
        // -1 when it isn't known
        return Math.max(size.getStartNum(), 0) + positionMs * 1_000 / size.getDurationEachUs();
    }

    private static int getFramesPerSheet(Size size) {
        return size.getRowCount() * size.getColCount();
    }

    private void clearSheets() {
        mHandler.removeCallbacks(mLoadNextSheet);
        mSheetQueue.reset(StoryboardSheetQueue.NONE);

        for (SheetTarget target : mSheetTargets) {
            Glide.with(mContext).clear(target);
        }
    }

    private void loadNextSheet() {
        if (mStoryboard == null) {
            return;
        }

        int sheetNum = mSheetQueue.start();

        if (sheetNum == StoryboardSheetQueue.NONE) {
            return;
        }

        boolean isFirstInUse = mSheetTargets[0].isHolding(mSheetQueue.getCurrentSheet());
        mSheetTargets[isFirstInUse ? 1 : 0].load(sheetNum, mStoryboard.getGroupUrl(sheetNum));
    }

    /**
     * @param sheet null when it failed
     */
    private void onSheetLoaded(int sheetNum, @Nullable Bitmap sheet) {
        Map<Integer, Callback> frames = mSheetQueue.finish(sheetNum);

        if (sheet != null) {
            showFrames(sheet, frames);
        }

        // Posted: no load can start in Glide's callback
        mHandler.post(mLoadNextSheet);
    }

    private void showFrames(Bitmap sheet, Map<Integer, Callback> frames) {
        Size size = mStoryboard.getGroupSize();

        for (Map.Entry<Integer, Callback> frame : frames.entrySet()) {
            long frameNum = getFrameNum(mSeekPositions[frame.getKey()], size);
            Bitmap bitmap = cropFrame(sheet, (int) (frameNum % getFramesPerSheet(size)), size);

            if (bitmap != null) {
                frame.getValue().onBitmapLoaded(bitmap);
            }
        }
    }

    /**
     * A copy: Glide uses the memory of the sheet again
     *
     * @param frameNum on the sheet
     * @return null when the sheet doesn't have the frame: the last one of a video is cut after its last frame
     */
    @Nullable
    static Bitmap cropFrame(Bitmap sheet, int frameNum, Size size) {
        int x = frameNum % size.getColCount() * size.getWidth();
        int y = frameNum / size.getColCount() * size.getHeight();

        if (x + size.getWidth() > sheet.getWidth() || y + size.getHeight() > sheet.getHeight()) {
            return null;
        }

        Bitmap frame = Bitmap.createBitmap(sheet, x, y, size.getWidth(), size.getHeight());

        // Android's crop to the whole of an immutable bitmap is the bitmap itself
        return frame != sheet ? frame : sheet.copy(Bitmap.Config.ARGB_8888, false);
    }

    /**
     * Holds a sheet till it loads another one. In Glide's caches: a sheet is downloaded once, however many of its frames are shown. It
     * doesn't change at its url, a live stream's neither: that one is there once it has all of its frames.
     */
    private final class SheetTarget extends CustomTarget<Bitmap> {
        private int mSheetNum = StoryboardSheetQueue.NONE;
        private Bitmap mSheet;

        boolean isHolding(int sheetNum) {
            return mSheet != null && mSheetNum == sheetNum;
        }

        void load(int sheetNum, String url) {
            mSheetNum = sheetNum;

            Glide.with(mContext)
                    .asBitmap()
                    .load(url)
                    .disallowHardwareConfig() // the frames are cut out of it
                    .into(this);
        }

        @Override
        public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
            mSheet = resource;
            onSheetLoaded(mSheetNum, resource);
        }

        @Override
        public void onLoadFailed(@Nullable Drawable errorDrawable) {
            onSheetLoaded(mSheetNum, null);
        }

        @Override
        public void onLoadCleared(@Nullable Drawable placeholder) {
            mSheet = null;
        }
    }
}
