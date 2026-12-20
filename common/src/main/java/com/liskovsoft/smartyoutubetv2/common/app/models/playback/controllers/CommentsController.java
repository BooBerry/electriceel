package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.util.Pair;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.CommentsReceiver;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.CommentsReceiver.Backup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.AbstractCommentsReceiver;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import io.reactivex.disposables.Disposable;

import java.util.List;

public class CommentsController extends BasePlayerController {
    private static final String TAG = CommentsController.class.getSimpleName();
    /**
     * A failed load is asked again after these, then the panel says why (see #loadComments). YouTube's /next refused the app with HTTP
     * 403 for 3.5 min, and the video's metadata loads that went through did on their second and third try, 2 and 5 s later (NBFFQG45
     * DY1kYCNcw7Q, 0NT_XhIu538).
     */
    private static final long[] COMMENTS_RETRY_MS = {2_000, 5_000};
    /**
     * Of an answer with nothing it could read (see ErrorMessages#isEmptyResult)
     */
    private static final String EMPTY_UNREADABLE = "nothing readable";
    private Disposable mCommentsAction;
    /**
     * The next try of a failed load, null for none
     */
    @Nullable
    private Runnable mCommentsRetry;
    /**
     * The panel the load going on (or its next try) is for, null for none: closed, its load is dropped (see #onPanelClosed)
     */
    @Nullable
    private CommentsReceiver mCommentsReceiver;
    /**
     * The video of the load going on, recorded with its play (see Plays#onCommentsAsked): null for none
     */
    @Nullable
    private String mLoadingVideoId;
    private String mLiveChatKey;
    private String mCommentsKey;
    private String mCommentCount;
    private String mTitle;
    private Pair<String, Backup> mBackup;
    /**
     * The metadata of the video playing came (see #onMetadata): till then the keys are of none, and the comments button waits
     */
    private boolean mIsMetadataLoaded;

    public CommentsController() {
    }

    public CommentsController(Context context, MediaItemMetadata metadata) {
        setAltContext(context);
        onInit();
        onMetadata(metadata);
    }

    /**
     * Another video: the keys of the previous one are dropped, or its comments were opened while this one's metadata loaded
     */
    @Override
    public void onNewVideo(Video item) {
        if (item != null && !item.equals(getVideo())) {
            mIsMetadataLoaded = false;
            mLiveChatKey = null;
            mCommentsKey = null;
            mCommentCount = null;
            mTitle = null;
        }
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        mIsMetadataLoaded = true;
        mLiveChatKey = metadata != null && metadata.getLiveChatKey() != null ? metadata.getLiveChatKey() : null;
        mCommentsKey = metadata != null && metadata.getCommentsKey() != null ? metadata.getCommentsKey() : null;
        mCommentCount = metadata != null ? metadata.getCommentCount() : null;
        mTitle = metadata != null ? metadata.getTitle() : null;
        if (mBackup != null && !Helpers.equals(mBackup.first, mCommentsKey)) {
            mBackup = null;
        }
    }

    private void openCommentsDialog() {
        fitVideoIntoDialog();

        disposeActions();

        if (mCommentsKey == null) {
            return;
        }

        final String backupKey = mCommentsKey;

        if (getPlayer() != null) {
            getPlayer().showControls(false);
        }

        String title = getPlayer() != null && getPlayer().getVideo() != null ? getPlayer().getVideo().getTitleFull() : mTitle;

        CommentsReceiver commentsReceiver = new AbstractCommentsReceiver(getContext()) {
            @Override
            public void onLoadMore(CommentGroup commentGroup) {
                if (commentGroup == null) {
                    return;
                }

                loadComments(this, commentGroup.getNextCommentsKey(), Plays.COMMENTS_MORE);
            }

            @Override
            public void onStart() {
                if (mBackup != null && Helpers.equals(mBackup.first, mCommentsKey)) {
                    loadBackup(mBackup.second);
                    return;
                }

                loadComments(this, mCommentsKey, Plays.COMMENTS_OPEN);
            }

            @Override
            public void onCommentClicked(CommentItem commentItem) {
                if (commentItem.isEmpty()) {
                    return;
                }

                CommentsReceiver nestedReceiver = new AbstractCommentsReceiver(getContext()) {
                    @Override
                    public void onLoadMore(CommentGroup commentGroup) {
                        loadComments(this, commentGroup.getNextCommentsKey(), Plays.COMMENTS_MORE);
                    }

                    @Override
                    public void onStart() {
                        loadComments(this, commentItem.getNestedCommentsKey(), Plays.COMMENTS_REPLIES);
                    }

                    @Override
                    public void onCommentLongClicked(CommentItem commentItem) {
                        toggleLike(this, commentItem);
                    }

                    @Override
                    public void onFinish(Backup backup) {
                        super.onFinish(backup);
                        onPanelClosed(this);
                    }
                };

                showDialog(nestedReceiver, title);
            }

            @Override
            public void onCommentLongClicked(CommentItem commentItem) {
                toggleLike(this, commentItem);
            }

            @Override
            public void onFinish(Backup backup) {
                super.onFinish(backup);
                onPanelClosed(this);
                if (Helpers.equals(backupKey, mCommentsKey)) {
                    mBackup = new Pair<>(mCommentsKey, backup);
                }
            }
        };

        showDialog(commentsReceiver, title);
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_chat) {
            // The comments' key comes with the metadata: till then it's told why it isn't there (see SuggestionsController)
            if (!mIsMetadataLoaded) {
                SuggestionsController.showNoMetadataMessage(getContext(), getController(SuggestionsController.class));
                return;
            }

            if (mCommentsKey != null && mLiveChatKey == null) {
                openCommentsDialog();
            }

            if (mCommentsKey == null && mLiveChatKey == null) {
                MessageHelpers.showMessage(getContext(), R.string.comments_disabled);
            }
        }
    }

    @Override
    public void onEngineReleased() {
        disposeActions();
        mBackup = null;
    }

    @Override
    public void onFinish() {
        disposeActions();
    }

    /**
     * The load going on, or the next try of a failed one, is dropped
     */
    private void disposeActions() {
        if (mCommentsRetry != null) {
            Utils.removeCallbacks(mCommentsRetry);
            mCommentsRetry = null;
        }

        if (mLoadingVideoId != null) {
            Plays.onCommentsDone(mLoadingVideoId, Plays.COMMENTS_CANCELLED, -1, null, null);
            mLoadingVideoId = null;
        }

        mCommentsReceiver = null;
        RxHelper.disposeActions(mCommentsAction);
    }

    /**
     * A panel closed: its load is dropped, not another panel's (a comment's replies opened over it)
     */
    private void onPanelClosed(CommentsReceiver receiver) {
        if (mCommentsReceiver == receiver) {
            disposeActions();
        }
    }

    /**
     * @param trigger what asked for it, one of the Plays.COMMENTS_ triggers
     */
    private void loadComments(CommentsReceiver receiver, String commentsKey, String trigger) {
        loadComments(receiver, commentsKey, trigger, 0);
    }

    /**
     * A failed load is asked again (see COMMENTS_RETRY_MS), the panel saying it loads; then the panel says why, e.g. "HTTP 403
     * (www.youtube.com)". It said "Oops! Nothing here" for any failure, the same as for a video with no comments (NBFFQG45).
     *
     * @param failures of the load before this try
     */
    private void loadComments(CommentsReceiver receiver, String commentsKey, String trigger, int failures) {
        // Nothing more to load: the panel asks for more as it's scrolled to the end of the last page, whose next key is null. Asked, it
        // was recorded as an empty load each time, and a load going on was dropped for it.
        if (commentsKey == null) {
            return;
        }

        disposeActions();

        Video video = getVideo();
        String videoId = video != null ? video.videoId : null;
        mCommentsReceiver = receiver;
        mLoadingVideoId = videoId;
        Plays.onCommentsAsked(videoId, failures > 0 ? Plays.COMMENTS_RETRY : trigger);

        mCommentsAction = getCommentsService().getCommentsObserve(commentsKey)
                .subscribe(
                        commentGroup -> {
                            mLoadingVideoId = null;
                            mCommentsReceiver = null;
                            int count = countComments(commentGroup);
                            Plays.onCommentsDone(videoId, count > 0 ? Plays.COMMENTS_OK : Plays.COMMENTS_EMPTY, count,
                                    count > 0 ? null : commentGroup.getEmptyReason(), null);
                            receiver.addCommentGroup(commentGroup);
                        },
                        error -> {
                            mLoadingVideoId = null;
                            // Nothing it could read, and no request of it failed: the panel says there's nothing there
                            boolean isEmpty = ErrorMessages.isEmptyResult(error);
                            String reason = ErrorMessages.describe(error);
                            Log.e(TAG, "Comments not loaded: %s", reason);
                            Plays.onCommentsDone(videoId, isEmpty ? Plays.COMMENTS_EMPTY : Plays.COMMENTS_FAILED, isEmpty ? 0 : -1,
                                    isEmpty ? EMPTY_UNREADABLE : null, isEmpty ? null : reason);

                            if (!isEmpty && failures < COMMENTS_RETRY_MS.length) {
                                mCommentsRetry = () -> loadComments(receiver, commentsKey, trigger, failures + 1);
                                Utils.postDelayed(mCommentsRetry, COMMENTS_RETRY_MS[failures]);
                                return;
                            }

                            mCommentsReceiver = null;
                            receiver.addError(isEmpty ? null : reason);
                        }
                );
    }

    /**
     * Its items that are comments: an item with no text isn't one
     */
    private static int countComments(CommentGroup commentGroup) {
        List<CommentItem> comments = commentGroup.getComments();
        int count = 0;

        if (comments != null) {
            for (CommentItem comment : comments) {
                if (comment != null && comment.getMessage() != null) {
                    count++;
                }
            }
        }

        return count;
    }

    /**
     * The video's title, then the number of its comments on a line of its own (the replies of a comment too)
     */
    private void showDialog(CommentsReceiver receiver, String title) {
        AppDialogPresenter appDialogPresenter = getAppDialogPresenter();

        appDialogPresenter.appendCommentsCategory(title, getCommentCountText(), UiOptionItem.from(title, receiver));
        //appDialogPresenter.enableTransparent(true);
        appDialogPresenter.showDialog();
    }

    /**
     * E.g. "1.1K comments", null when YouTube doesn't tell the number.<br/>
     * YouTube gives it exactly below a thousand ("212") and shortened above ("1.1K"), so a shortened one takes the plural
     * form of a thousand.
     */
    private String getCommentCountText() {
        if (mCommentCount == null || getContext() == null) {
            return null;
        }

        int quantity = Helpers.isInteger(mCommentCount) ? Helpers.parseInt(mCommentCount) : 1_000;

        return getContext().getResources().getQuantityString(R.plurals.comment_count, quantity, mCommentCount);
    }

    private void toggleLike(CommentsReceiver receiver, CommentItem commentItem) {
        MyCommentItem myCommentItem = MyCommentItem.from(commentItem);
        myCommentItem.setLiked(!myCommentItem.isLiked());

        receiver.sync(myCommentItem);

        RxHelper.execute(
                getCommentsService().toggleLikeObserve(commentItem.getNestedCommentsKey()), e -> MessageHelpers.showMessage(getContext(), ErrorMessages.describe(e)));
    }

    private static final class MyCommentItem implements CommentItem {
        private final String mId;
        private final String mMessage;
        private final String mAuthorName;
        private final String mAuthorPhoto;
        private final String mPublishedDate;
        private final String mNestedCommentsKey;
        private boolean mIsLiked;
        private String mLikeCount;
        private final String mReplyCount;
        private final boolean mIsEmpty;

        private MyCommentItem(
                String id, String message, String authorName, String authorPhoto, String publishedDate,
                String nestedCommentsKey, boolean isLiked, String likeCount, String replyCount, boolean isEmpty) {
            mId = id;
            mMessage = message;
            mAuthorName = authorName;
            mAuthorPhoto = authorPhoto;
            mPublishedDate = publishedDate;
            mNestedCommentsKey = nestedCommentsKey;
            mIsLiked = isLiked;
            mLikeCount = likeCount;
            mReplyCount = replyCount;
            mIsEmpty = isEmpty;
        }

        @Override
        public String getId() {
            return mId;
        }

        @Override
        public String getMessage() {
            return mMessage;
        }

        @Override
        public String getAuthorName() {
            return mAuthorName;
        }

        @Override
        public String getAuthorPhoto() {
            return mAuthorPhoto;
        }

        @Override
        public String getPublishedDate() {
            return mPublishedDate;
        }

        @Override
        public String getNestedCommentsKey() {
            return mNestedCommentsKey;
        }

        @Override
        public boolean isLiked() {
            return mIsLiked;
        }

        public void setLiked(boolean isLiked) {
            if (mIsLiked == isLiked) {
                return;
            }

            mIsLiked = isLiked;

            if (mLikeCount == null) {
                mLikeCount = String.valueOf(0);
            }

            if (Helpers.isInteger(getLikeCount())) {
                int likeCount = Helpers.parseInt(getLikeCount());
                int count = isLiked ? ++likeCount : --likeCount;
                mLikeCount = count > 0 ? String.valueOf(count) : null;
            }
        }

        @Override
        public String getLikeCount() {
            return mLikeCount;
        }

        @Override
        public String getReplyCount() {
            return mReplyCount;
        }

        @Override
        public boolean isEmpty() {
            return mIsEmpty;
        }

        public static MyCommentItem from(CommentItem commentItem) {
            return new MyCommentItem(commentItem.getId(), commentItem.getMessage(), commentItem.getAuthorName(),
                    commentItem.getAuthorPhoto(), commentItem.getPublishedDate(), commentItem.getNestedCommentsKey(),
                    commentItem.isLiked(), commentItem.getLikeCount(), commentItem.getReplyCount(), commentItem.isEmpty());
        }
    }
}
