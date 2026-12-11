package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.app.Activity;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * What the comments button does between a new video and its metadata
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CommentsControllerTest {
    private Activity mActivity;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    }

    /**
     * The next video's metadata is still loading: the button waits for it, rather than opening the comments of the previous one.
     * Once it came, the button goes by its keys (here a video with its comments turned off).
     */
    @Test
    public void newVideo_waitsForItsMetadata() {
        CommentsController controller = new CommentsController(mActivity, metadata("previousKey", null));

        controller.onNewVideo(video("next"));
        controller.onButtonClicked(R.id.action_chat, PlayerUI.BUTTON_ON);

        assertEquals(mActivity.getString(R.string.wait_data_loading), ShadowToast.getTextOfLatestToast());

        controller.onMetadata(metadata(null, null));
        controller.onButtonClicked(R.id.action_chat, PlayerUI.BUTTON_ON);

        assertEquals(mActivity.getString(R.string.comments_disabled), ShadowToast.getTextOfLatestToast());
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    private static MediaItemMetadata metadata(String commentsKey, String liveChatKey) {
        Map<String, Object> values = new HashMap<>();
        values.put("getCommentsKey", commentsKey);
        values.put("getLiveChatKey", liveChatKey);

        return stub(MediaItemMetadata.class, values);
    }

    /**
     * By method name; the defaults (false, 0, null) for the others
     */
    private static <T> T stub(Class<T> type, Map<String, Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (values.containsKey(method.getName())) {
                return values.get(method.getName());
            }

            Class<?> returned = method.getReturnType();

            if (returned == boolean.class) {
                return false;
            } else if (returned == int.class) {
                return 0;
            } else if (returned == long.class) {
                return 0L;
            } else if (returned == float.class) {
                return 0f;
            }

            return null;
        }));
    }
}
