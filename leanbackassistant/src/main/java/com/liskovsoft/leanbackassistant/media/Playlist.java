/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package com.liskovsoft.leanbackassistant.media;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.tvprovider.media.tv.TvContractCompat;

import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.leanbackassistant.media.ClipService.GroupCallback;
import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Playlist {
    private final String mName;
    private final String mDescription;
    private final String mVideoUri;
    private final String mBgImage;
    private final String mTitle;
    private final String mPlaylistId;
    private List<Clip> mClips;
    private boolean mChannelPublished;
    private long mChannelId = -1;
    private static final String DELIM = ",";
    private String mChannelKey;
    private String mProgramsKey;
    private String mPlaylistUrl;
    private int mLogoResId = -1;
    @Nullable
    private String mAccountId;
    private final GroupCallback mCallback;
    private final boolean mIsDefault;
    private boolean mIsShownEmpty;
    private static final int MIN_PLAYLIST_SIZE = 40;
    private static final int MAX_NEXT_PAGES = 3;

    public Playlist(String name, String playlistId, GroupCallback callback) {
        this(name, playlistId, callback, false);
    }

    public Playlist(String name, String playlistId, GroupCallback callback, boolean isDefault) {
        this(name, Collections.emptyList(), playlistId, callback, isDefault);
    }

    public Playlist(String name, List<Clip> clips, String playlistId, GroupCallback callback, boolean isDefault) {
        mName = name;
        mTitle = "playlist title";
        mDescription = "playlist description";
        mVideoUri = "dsf";
        mBgImage = "asdf";
        mClips = clips;
        mPlaylistId = playlistId;
        mCallback = callback;
        mIsDefault = isDefault;
    }

    public String getName() {
        return mName;
    }

    /**
     * @return empty when there are none, null when they can't be loaded
     */
    public List<Clip> getClips() {
        if (mClips == null || mClips.isEmpty()) {
            mClips = createClips();
        }

        return mClips;
    }

    public String getDescription() {
        return mDescription;
    }

    public String getPlaylistId() {
        return mPlaylistId;
    }

    /**
     * Google TV fix: no dialog to set-up the channels.
     */
    public boolean isDefault() {
        return mIsDefault;
    }

    /**
     * The user empties it (e.g. a playlist): its channel is emptied too. Any other is never empty for long: its channel keeps the videos
     * it has.
     */
    public boolean isShownEmpty() {
        return mIsShownEmpty;
    }

    public void setShownEmpty(boolean isShownEmpty) {
        mIsShownEmpty = isShownEmpty;
    }

    public boolean isChannelPublished() {
        return mChannelPublished;
    }

    public void setIsPublished(boolean channelPublished) {
        mChannelPublished = channelPublished;
    }

    public void setPublishedId(long id) {
        mChannelPublished = true;
        mChannelId = id;
    }

    public long getPublishedId() {
        return mChannelId;
    }

    public String toString() {
        return "Playlist { mName = '" + mName + "' mDescription = '" + mDescription
                + "' mVideoUri = '" + mVideoUri + "' mBgImage = '" + mBgImage + "' mTitle = '"
                + mTitle + "' mList = '" + mClips + "' mId = '" + mPlaylistId
                + "' mChannelPublished" + mChannelPublished + "'";
    }

    public String getPublishedClipsIds() {
        StringBuilder result = new StringBuilder();

        if (mClips != null) {
            for (Clip c : mClips) {
                long programId = c.getProgramId();

                if (programId == -1) { // not published
                    continue;
                }

                if (result.length() == 0) {
                    result.append(programId);
                } else {
                    result.append(DELIM);
                    result.append(programId);
                }

            }
        }

        return result.toString();
    }

    private static List<Long> parseClipIds(String clipsIds) {
        List<Long> result = new ArrayList<>();

        if (clipsIds != null && !clipsIds.isEmpty()) {
            String[] split = clipsIds.split(DELIM);

            for (String id : split) {
                result.add(Long.parseLong(id));
            }
        }

        return result;
    }

    public void restoreClipsIds(String clipsIds) {
        if (clipsIds != null && mClips != null) {
            List<Long> ids = parseClipIds(clipsIds);
            for (int i = 0; i < ids.size(); i++) {
                if (mClips.size() > i) { // avoid index of bound exception
                    Clip clip = mClips.get(i);
                    clip.setProgramId(ids.get(i));
                }
            }
        }
    }

    private List<Clip> createClips() {
        if (mCallback == null) {
            return null;
        }

        ServiceManager service = YouTubeServiceManager.instance();
        ContentService contentService = service.getContentService();
        List<MediaItem> mediaItems = getMediaItems(contentService, mCallback.call(contentService));

        return mediaItems != null ? convertToClips(mediaItems) : null;
    }

    /**
     * Of the group and its next pages, till there are MIN_PLAYLIST_SIZE
     *
     * @return empty when the group has none, null when that isn't known: it can't be loaded, or a next page can't
     */
    @Nullable
    @VisibleForTesting
    static List<MediaItem> getMediaItems(ContentService contentService, @Nullable MediaGroup group) {
        if (group == null) {
            return null;
        }

        List<MediaItem> result = new ArrayList<>();
        MediaGroup page = group;
        addMediaItems(result, page);

        for (int i = 0; i < MAX_NEXT_PAGES && result.size() < MIN_PLAYLIST_SIZE && page.getNextPageKey() != null; i++) {
            MediaGroup nextPage = contentService.continueGroup(page);

            if (nextPage == null) {
                break;
            }

            page = nextPage;
            addMediaItems(result, page);
        }

        // Fix duplicated items inside ATV channels???
        Helpers.removeDuplicates(result);

        return result.isEmpty() && page.getNextPageKey() != null ? null : result;
    }

    private static void addMediaItems(List<MediaItem> result, MediaGroup page) {
        List<MediaItem> mediaItems = page.getMediaItems();

        if (mediaItems != null) {
            result.addAll(mediaItems);
        }
    }

    @SuppressWarnings("RestrictedApi")
    private List<Clip> convertToClips(List<MediaItem> videos) {
        if (videos != null) {
            List<Clip> clips = new ArrayList<>();
            long timeMs = System.currentTimeMillis();

            for (MediaItem v : videos) {
                if (v == null) {
                    continue;
                }

                Clip clip = new Clip(
                        v.getTitle(),
                        Helpers.toString(v.getSecondTitle()),
                        v.getDurationMs(),
                        v.getBackgroundImageUrl(),
                        WidescreenThumbnail.of(v.getCardImageUrl()), // published as 16:9 (see below)
                        ServiceHelper.videoIdToFullUrl(v.getVideoId()),
                        null,
                        false,
                        v.isLive(),
                        null,
                        Integer.toString(v.getId()),
                        null,
                        TvContractCompat.PreviewProgramColumns.ASPECT_RATIO_16_9);
                clip.setProgress(ClipProgress.from(v, timeMs));
                clips.add(clip);
            }

            return clips;
        }

        return null;
    }

    public void setChannelKey(String key) {
        mChannelKey = key;
    }

    public String getChannelKey() {
        return mChannelKey;
    }

    public void setProgramsKey(String key) {
        mProgramsKey = key;
    }

    public String getProgramsKey() {
        return mProgramsKey;
    }

    public String getPlaylistUrl() {
        return mPlaylistUrl;
    }

    public void setPlaylistUrl(String url) {
        mPlaylistUrl = url;
    }

    /**
     * Whose channel it is (see AccountChannels.getId): its cards are opened as the account. Null for no one's (the recommendations).
     */
    @Nullable
    public String getAccountId() {
        return mAccountId;
    }

    public void setAccountId(@Nullable String accountId) {
        mAccountId = accountId;
    }

    public int getLogoResId() {
        return mLogoResId;
    }

    public void setLogoResId(int resId) {
        mLogoResId = resId;
    }
}
