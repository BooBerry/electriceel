package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.leanback.widget.Presenter;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.HdrBadges;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Card options > Badges on videos: YouTube's badges as chips on the cards ("New", "4K"), on by default. Off, none, the rest as before
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernCardBadgesTest {
    private static final String D = " " + Video.TERTIARY_TEXT_DELIM + " ";

    private FrameLayout mParent;

    @After
    public void tearDown() {
        MainUIData.instance(RuntimeEnvironment.getApplication()).setCardBadgesEnabled(true);
    }

    @Test
    public void onByDefault_aChipEach() {
        ModernVideoCard card = bind(video(Arrays.asList("New", "4K"), "World of Drives" + D + "1.2M views" + D + "2 days ago"));

        assertEquals(Arrays.asList("New", "4K"), chips(card));
        assertEquals("World of Drives", text(card, R.id.modern_card_line1));
        assertEquals("1.2M views" + D + "2 days ago", text(card, R.id.modern_card_line2));
    }

    @Test
    public void off_noChips_theLinesAsBefore() {
        setEnabled(false);

        ModernVideoCard card = bind(video(Arrays.asList("New", "4K"), "World of Drives" + D + "1.2M views" + D + "2 days ago"));

        assertEquals(Collections.emptyList(), chips(card));
        assertEquals("World of Drives", text(card, R.id.modern_card_line1));
        assertEquals("1.2M views" + D + "2 days ago", text(card, R.id.modern_card_line2));
    }

    /**
     * A badge in the subtitle (the older parser): not in the lines either
     */
    @Test
    public void off_aLeadingBadge_inNoLine() {
        String subtitle = "4K" + D + "World of Drives" + D + "1.2M views" + D + "2 days ago";
        assertEquals(Collections.singletonList("4K"), chips(bind(video(null, subtitle))));

        setEnabled(false);
        ModernVideoCard card = bind(video(null, subtitle));

        assertEquals(Collections.emptyList(), chips(card));
        assertEquals("World of Drives", text(card, R.id.modern_card_line1));
        assertEquals("1.2M views" + D + "2 days ago", text(card, R.id.modern_card_line2));
    }

    /**
     * Only badges under the channel: their line goes too
     */
    @Test
    public void off_badgesOnly_noSecondLine() {
        Video video = video(Collections.singletonList("New"), "World of Drives");
        assertEquals(View.VISIBLE, bind(video).findViewById(R.id.modern_card_line2_container).getVisibility());

        setEnabled(false);

        assertEquals(View.GONE, bind(video).findViewById(R.id.modern_card_line2_container).getVisibility());
    }

    /**
     * A card used again for another video, the setting changed for the screen made again (see ModernCardPresenter)
     */
    @Test
    public void aCardBoundAgain_asItsPresenterSays() {
        ModernVideoCard card = bind(video(Arrays.asList("New", "4K"), "World of Drives" + D + "1.2M views"));
        assertEquals(2, chips(card).size());

        card.setBadgesShown(false);
        card.bind(video(Collections.singletonList("CC"), "Another channel" + D + "5K views"));
        assertEquals(Collections.emptyList(), chips(card));

        card.setBadgesShown(true);
        card.bind(video(Arrays.asList("New", "4K", "CC"), "World of Drives" + D + "1.2M views"));
        assertEquals(Arrays.asList("New", "4K", "CC"), chips(card));
    }

    /**
     * Told while the card was off the screen, as the row's cached cards are: the chip is there once it's back, without a bind
     */
    @Test
    public void toldHdrWhileDetached_theChipOnceBack() throws Exception {
        MainUIData.instance(RuntimeEnvironment.getApplication()).setCardHdrBadgeEnabled(true);
        Display display = ((DisplayManager) RuntimeEnvironment.getApplication().getSystemService(Context.DISPLAY_SERVICE))
                .getDisplay(Display.DEFAULT_DISPLAY);
        Shadows.shadowOf(display).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.05f, Display.HdrCapabilities.HDR_TYPE_HDR10);

        try {
            Video video = video(Collections.singletonList("4K"), "World of Drives" + D + "1.2M views");
            ModernVideoCard card = bind(video);
            mParent.removeAllViews();
            tellHdr("another");
            mParent.addView(card);
            assertEquals(Collections.singletonList("4K"), chips(card));

            mParent.removeAllViews();
            tellHdr(video.videoId);
            assertEquals(Collections.singletonList("4K"), chips(card));

            mParent.addView(card);
            assertEquals(Arrays.asList("4K", "HDR"), chips(card));

            // Used again for another video
            mParent.removeAllViews();
            card.bind(video(Collections.singletonList("New"), "Another channel" + D + "5K views"));
            mParent.addView(card);
            assertEquals(Collections.singletonList("New"), chips(card));
        } finally {
            MainUIData.instance(RuntimeEnvironment.getApplication()).setCardHdrBadgeEnabled(false);
            hdrBadges("reset").invoke(null);
        }
    }

    /**
     * The box moved to an SDR TV and back while the card was off the screen: its chip follows, YouTube's own badges stay
     */
    @Test
    public void displayChangedWhileDetached_theChipFollows() throws Exception {
        MainUIData.instance(RuntimeEnvironment.getApplication()).setCardHdrBadgeEnabled(true);
        setHdrDisplay(true);

        try {
            Video video = video(Collections.singletonList("4K"), "5K views");
            video.aiMarkList = AiSListFilterData.LIST_BLOCKLIST;
            tellHdr(video.videoId);
            ModernVideoCard card = bind(video);
            CharSequence line2 = ((TextView) card.findViewById(R.id.modern_card_line2)).getText().toString();
            assertEquals(Arrays.asList("4K", "HDR"), chips(card));
            assertTrue(line2.toString(), line2.toString().endsWith("5K views") && line2.length() > "5K views".length());

            for (boolean isHdr : new boolean[] {false, true}) {
                mParent.removeAllViews();
                setHdrDisplay(isHdr);
                mParent.addView(card);
                assertEquals(isHdr ? Arrays.asList("4K", "HDR") : Collections.singletonList("4K"), chips(card));
                assertEquals("With its marker", line2, ((TextView) card.findViewById(R.id.modern_card_line2)).getText().toString());
            }
        } finally {
            MainUIData.instance(RuntimeEnvironment.getApplication()).setCardHdrBadgeEnabled(false);
            hdrBadges("reset").invoke(null);
        }
    }

    private static void setHdrDisplay(boolean isHdr) {
        Display display = ((DisplayManager) RuntimeEnvironment.getApplication().getSystemService(Context.DISPLAY_SERVICE))
                .getDisplay(Display.DEFAULT_DISPLAY);
        Shadows.shadowOf(display).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.05f,
                isHdr ? new int[] {Display.HdrCapabilities.HDR_TYPE_HDR10} : new int[0]);
    }

    private static void tellHdr(String videoId) throws Exception {
        hdrBadges("onTold", Context.class, String.class, boolean.class).invoke(null, null, videoId, true);
    }

    private static Method hdrBadges(String name, Class<?>... types) throws Exception {
        Method method = HdrBadges.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }

    private void setEnabled(boolean enabled) {
        MainUIData.instance(RuntimeEnvironment.getApplication()).setCardBadgesEnabled(enabled);
    }

    /**
     * As a screen of the modern skin binds it: a presenter of its own, which reads the setting
     */
    private ModernVideoCard bind(Video video) {
        if (mParent == null) {
            Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
            mParent = new FrameLayout(new ContextThemeWrapper(activity, R.style.Theme_Modern));
            activity.setContentView(mParent);
        }

        ModernCardPresenter presenter = new ModernCardPresenter();
        Presenter.ViewHolder holder = presenter.onCreateViewHolder(mParent);
        presenter.onBindViewHolder(holder, video);
        mParent.removeAllViews();
        mParent.addView(holder.view);
        ShadowLooper.idleMainLooper();
        return (ModernVideoCard) holder.view;
    }

    private static Video video(List<String> badges, String subtitle) {
        Video video = new Video();
        video.videoId = "video" + subtitle.hashCode();
        video.title = "Driving Through Saguaro National Park";
        video.secondTitle = subtitle;
        video.descBadges = badges;
        return video;
    }

    private static List<String> chips(ModernVideoCard card) {
        ViewGroup line2 = card.findViewById(R.id.modern_card_line2_container);
        List<String> chips = new ArrayList<>();

        for (int i = 0; i < line2.getChildCount(); i++) {
            View child = line2.getChildAt(i);
            if (child.getId() != R.id.modern_card_line2 && child.getVisibility() == View.VISIBLE) {
                chips.add(((TextView) child).getText().toString());
            }
        }

        return chips;
    }

    private static String text(ModernVideoCard card, int id) {
        TextView view = card.findViewById(id);
        return view.getVisibility() == View.VISIBLE ? view.getText().toString() : null;
    }
}
