package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * A live stream's source begins where the Live stream buffer has it, before its tracks are known: a large buffer is no more than half
 * the stream's own window (see LiveEdge#getBufferMs), not the one of the player, which has the video before it, or none
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LiveStartPlaceTest {
    private static final String LIVE_ID = "jfKfPfyJRdk";
    private static final long WINDOW_MS = 40_000;
    private long mStartMs;

    @Before
    public void setUp() {
        LiveEdge.resetSegmentForTesting();
        VideoStateService.instance(RuntimeEnvironment.getApplication()).clear();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setLiveBufferMs(30_000);
    }

    @After
    public void tearDown() {
        LiveEdge.resetSegmentForTesting();
        VideoStateService.instance(RuntimeEnvironment.getApplication()).clear();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setLiveBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void halfItsWindowBehind_playerWithoutOne() {
        assertEquals(WINDOW_MS / 2, open(-1), 6_000);
    }

    @Test
    public void halfItsWindowBehind_playerWithTheOneBefore() {
        assertEquals(WINDOW_MS / 2, open(100_000), 6_000);
    }

    /**
     * @return where its source begins, -1 for nowhere told
     */
    private long open(long playerDurationMs) {
        mStartMs = -1;
        PlaybackView player = (PlaybackView) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setStartPositionMs")) {
                        mStartMs = (long) args[0];
                    }

                    Class<?> type = method.getReturnType();
                    return type == long.class ? (method.getName().equals("getDurationMs") ? playerDurationMs : 0L)
                            : type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == float.class ? (Object) 1f : null;
                });
        Video live = new Video();
        live.videoId = LIVE_ID;
        live.isLive = true;
        live.startTimeMs = System.currentTimeMillis() - WINDOW_MS;
        VideoStateController controller = new VideoStateController() {
            {
                setAltContext(RuntimeEnvironment.getApplication());
            }

            @Override
            public PlaybackView getPlayer() {
                return player;
            }

            @Override
            public Video getVideo() {
                return live;
            }
        };
        controller.onInit();
        controller.setLiveSegmentDurationUs(LIVE_ID, 5_000_000);
        controller.onSourceChanged(live);

        return mStartMs;
    }
}
