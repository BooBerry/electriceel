package com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks;

import android.app.Activity;
import android.app.Application;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * A live stream has no end: the controls show how far behind live it plays instead of the ending time. In the modern skin a "•"
 * between it and the total time on its right.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class LiveBehindTimeTest {
    private PlaybackTransportRowPresenter.ViewHolder mHolder;
    private TextView mEndingTime;

    @Test
    public void live_endingTime_behindLive() {
        open(true, false);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        play(600_000, 595_000);

        assertEquals("Behind live: 0:05 •", text());
    }

    @Test
    public void live_both_behindLive() {
        open(true, true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        play(600_000, 595_000);

        assertEquals("Behind live: 0:05 •", text());
    }

    @Test
    public void live_remaining_behindLive() {
        open(false, true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        play(600_000, 595_000);

        assertEquals("Behind live: 0:05 •", text());
    }

    @Test
    public void liveToldLate_theLabelChanges() {
        open(true, false);
        play(600_000, 595_000);
        assertTrue(text().startsWith("Ends at"));

        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);

        assertEquals("Behind live: 0:05 •", text());
    }

    @Test
    public void liveEnded_theEndingTimeAgain() {
        open(true, false);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        play(600_000, 595_000);

        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_NONE);

        assertTrue(text().startsWith("Ends at"));
    }

    @Test
    public void video_remaining() {
        open(false, true);
        play(600_000, 595_000);

        assertEquals("Remaining: 0:05 •", text());
    }

    @Test
    public void video_both_separatedFromTheTotalTime() {
        open(true, true);
        play(600_000, 595_000);

        assertTrue(text(), text().matches("Ends at .+ • Remaining: 0:05 •"));
    }

    /**
     * Classic: the ending time on a line of its own, above "0:05 / 10:00"
     */
    @Test
    public void classic_noSeparator() {
        open(false, true, false);
        play(600_000, 595_000);

        assertEquals("Remaining: 0:05", text());
    }

    @Test
    public void live_neitherShown_hidden() {
        open(false, false);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        play(600_000, 595_000);

        assertEquals(View.GONE, mEndingTime.getVisibility());
    }

    private void play(long totalMs, long positionMs) {
        mHolder.setTotalTime(totalMs);
        mHolder.setCurrentPosition(positionMs);
        mHolder.setEndingTime(positionMs);
    }

    private String text() {
        assertEquals(View.VISIBLE, mEndingTime.getVisibility());
        return mEndingTime.getText().toString();
    }

    private void open(boolean endingTime, boolean remainingTime) {
        open(endingTime, remainingTime, true);
    }

    private void open(boolean endingTime, boolean remainingTime, boolean modern) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerData playerData = PlayerData.instance(activity);
        playerData.setEndingTimeEnabled(endingTime);
        playerData.setRemainingTimeEnabled(remainingTime);

        ContextThemeWrapper themed = new ContextThemeWrapper(activity, modern ? R.style.Theme_Modern_Player : R.style.App_Theme_Leanback_Player);
        FrameLayout parent = new FrameLayout(themed);
        activity.setContentView(parent);

        PlaybackTransportRowPresenter presenter = new PlaybackTransportRowPresenter();
        if (modern) {
            presenter.setLayouts(R.layout.modern_playback_transport_row, R.layout.modern_control_bar);
        }
        mHolder = (PlaybackTransportRowPresenter.ViewHolder) presenter.createRowViewHolder(parent);
        parent.addView(mHolder.view);
        mEndingTime = mHolder.view.findViewById(R.id.ending_time);
    }
}
