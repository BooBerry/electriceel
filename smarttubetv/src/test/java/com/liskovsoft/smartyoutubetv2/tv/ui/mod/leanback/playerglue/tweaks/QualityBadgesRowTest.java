package com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.leanback.media.PlayerAdapter;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ControlButtonPresenterSelector;
import androidx.leanback.widget.PlaybackControlsRow;
import androidx.leanback.widget.PlaybackRowPresenter;

import com.liskovsoft.smartyoutubetv2.common.misc.SkinTraits;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.presenter.DetailsDescriptionPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.playback.ModernVideoPlayerGlue;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.other.VideoPlayerGlue;
import com.liskovsoft.smartyoutubetv2.tv.ui.skin.HybridSkin;
import com.liskovsoft.smartyoutubetv2.tv.ui.skin.ModernSkin;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The badges of the tracks played: a chip each under the title and info, in the Modern skin's player only
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class QualityBadgesRowTest {
    private static final List<String> BADGES_4K = Arrays.asList("4K", "HDR", "60 FPS", "VP9", "OPUS");

    private Activity mActivity;
    private ContextThemeWrapper mThemed;
    private PlaybackTransportRowPresenter mPresenter;
    private PlaybackTransportRowPresenter.ViewHolder mHolder;

    @After
    public void tearDown() {
        Skins.setProvider(null);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerBadgesEnabled(true);
    }

    /**
     * Right under the info line, the chapter's title under them (see MaxControlsVideoPlayerGlue#setSeekPreviewTitle)
     */
    @Test
    public void modern_aChipEachUnderTheTitleAndInfo_inTheirOrder_theChapterUnderThem() {
        open(true, true);
        TextView chapter = mHolder.view.findViewById(androidx.leanback.R.id.lb_details_description_body);
        chapter.setText("Lost Day 1");
        chapter.setVisibility(View.VISIBLE);

        mHolder.setQualityBadges(BADGES_4K);
        layout();

        ViewGroup row = badgesRow();
        assertEquals(View.VISIBLE, row.getVisibility());
        assertEquals(BADGES_4K, texts(row));

        View info = mHolder.view.findViewById(androidx.leanback.R.id.lb_details_description_subtitle);
        assertTrue("the title and info laid out", info.getHeight() > 0);
        assertSame("with the title and info", info.getParent(), row.getParent());
        assertTrue("under the info", row.getTop() >= info.getBottom());
        assertTrue("above the chapter", chapter.getTop() >= row.getBottom());
        assertEquals("at their start", info.getLeft(), row.getLeft());
        assertTrue("the chips side by side", row.getChildAt(1).getLeft() >= row.getChildAt(0).getRight());
    }

    @Test
    public void modern_theChipsAreSeeThroughAsTheButtons_theirTextAsTheInfos() {
        open(true, true);

        mHolder.setQualityBadges(BADGES_4K);

        TextView chip = (TextView) badgesRow().getChildAt(0);
        Drawable button = ContextCompat.getDrawable(mThemed, R.drawable.modern_player_button_bg).getCurrent();
        int buttonFill = ((GradientDrawable) button).getColor().getDefaultColor();
        int chipFill = ((GradientDrawable) chip.getBackground()).getColor().getDefaultColor();

        assertEquals("the unfocused buttons' fill", buttonFill, chipFill);
        assertTrue("see-through", ((chipFill >>> 24) & 0xFF) < 0xFF && ((chipFill >>> 24) & 0xFF) > 0);
        assertEquals("the info's color", ContextCompat.getColor(mActivity, R.color.modern_text_primary), chip.getCurrentTextColor());
        assertTrue("not focusable: the controls' focus stays where it is", !chip.isFocusable() && !badgesRow().isFocusable());
    }

    @Test
    public void modern_anotherTrackReplacesTheBadges() {
        open(true, true);
        mHolder.setQualityBadges(BADGES_4K);

        mHolder.setQualityBadges(Arrays.asList("1080p", "30 FPS", "AVC", "MP4A"));

        assertEquals(Arrays.asList("1080p", "30 FPS", "AVC", "MP4A"), texts(badgesRow()));
    }

    @Test
    public void modern_sameBadgesReuseExistingViews() {
        open(true, true);
        mHolder.setQualityBadges(BADGES_4K);
        View firstChip = badgesRow().getChildAt(0);

        mHolder.setQualityBadges(new ArrayList<>(BADGES_4K));

        assertSame("unchanged badges must not re-inflate views", firstChip, badgesRow().getChildAt(0));

        // Toggling visibility off and back on still updates properly
        mHolder.setQualityBadgesShown(false);
        mHolder.setQualityBadges(BADGES_4K);
        assertEquals(View.GONE, badgesRow().getVisibility());

        mHolder.setQualityBadgesShown(true);
        mHolder.setQualityBadges(BADGES_4K);
        assertEquals(View.VISIBLE, badgesRow().getVisibility());
        assertEquals(BADGES_4K, texts(badgesRow()));
    }

    @Test
    public void modern_noBadges_noRow() {
        open(true, true);

        assertEquals("as opened", View.GONE, badgesRow().getVisibility());

        mHolder.setQualityBadges(BADGES_4K);
        mHolder.setQualityBadges(Collections.emptyList());
        assertEquals("between two videos", View.GONE, badgesRow().getVisibility());
        assertEquals(0, badgesRow().getChildCount());

        mHolder.setQualityBadges(BADGES_4K);
        mHolder.setQualityBadges(null);
        assertEquals(View.GONE, badgesRow().getVisibility());
        assertEquals(0, badgesRow().getChildCount());
    }

    @Test
    public void notShown_noRow() {
        open(true, false);

        mHolder.setQualityBadges(BADGES_4K);

        assertEquals(View.GONE, badgesRow().getVisibility());
        assertEquals(0, badgesRow().getChildCount());
    }

    @Test
    public void classic_noRow() {
        open(false, true);

        mHolder.setQualityBadges(BADGES_4K);

        assertNull(mHolder.view.findViewById(R.id.quality_badges));
    }

    @Test
    public void theModernSkinsPlayerShowsThem() {
        skin(MainUIData.SKIN_MODERN);
        openWithModernGlue();

        mHolder.setQualityBadges(BADGES_4K);

        assertEquals(View.VISIBLE, badgesRow().getVisibility());
        assertEquals(BADGES_4K, texts(badgesRow()));
    }

    /**
     * The player's title and info (see MaxControlsVideoPlayerGlue#onCreateRowPresenter) as wide as their text, not as the chips under
     * them: the lines fill their parent, which wraps its content
     */
    @Test
    public void theModernSkinsPlayer_theTitleWhole_notAsNarrowAsTheChips() {
        skin(MainUIData.SKIN_MODERN);
        ModernVideoPlayerGlue glue = openWithModernGlue();
        glue.setTitle(new String(new char[4]).replace("\0", "A Lost Hiker Pitched His Tent and Waited for Help "));
        glue.setSubtitle("Explore With Jeven Dovey");
        mPresenter.mDescriptionPresenter.onBindViewHolder(mHolder.getDescriptionViewHolder(), glue);

        mHolder.setQualityBadges(BADGES_4K);
        layout();

        TextView title = mHolder.view.findViewById(androidx.leanback.R.id.lb_details_description_title);
        float titleWidth = title.getPaint().measureText(title.getText().toString());
        ViewGroup row = badgesRow();
        assertTrue("wider than the chips", titleWidth > row.getChildAt(row.getChildCount() - 1).getRight());
        assertTrue("the title whole: " + title.getWidth() + " for " + titleWidth, title.getWidth() >= titleWidth);
    }

    @Test
    public void theModernSkinsPlayer_withTheSettingOff_doesnt() {
        skin(MainUIData.SKIN_MODERN);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerBadgesEnabled(false);
        openWithModernGlue();

        mHolder.setQualityBadges(BADGES_4K);

        assertEquals("Show options > Badges in the player", View.GONE, badgesRow().getVisibility());
    }

    @Test
    public void theHybridSkinsPlayerDoesnt() {
        skin(MainUIData.SKIN_HYBRID);
        openWithModernGlue();

        mHolder.setQualityBadges(BADGES_4K);

        assertEquals("the same player as the Modern skin's", View.GONE, badgesRow().getVisibility());
    }

    /**
     * As the player tells it (see ExoPlayerController#onTracksChanged): before its controls row is bound (a video opened with the
     * controls hidden), or after
     */
    @Test
    public void thePlayerGivesItsRowTheBadges_toldBeforeOrAfterItsBound() {
        skin(MainUIData.SKIN_MODERN);
        ModernVideoPlayerGlue glue = openWithModernGlue();

        glue.setQualityBadges(BADGES_4K);
        PlaybackControlsRow row = new PlaybackControlsRow(glue);
        row.setPrimaryActionsAdapter(new ArrayObjectAdapter(new ControlButtonPresenterSelector()));
        row.setSecondaryActionsAdapter(new ArrayObjectAdapter(new ControlButtonPresenterSelector()));
        mPresenter.onBindViewHolder(mHolder, row);
        assertEquals("told before", BADGES_4K, texts(badgesRow()));

        glue.setQualityBadges(Arrays.asList("1080p", "30 FPS", "AVC", "MP4A"));
        assertEquals("told after", Arrays.asList("1080p", "30 FPS", "AVC", "MP4A"), texts(badgesRow()));

        glue.setQualityBadges(Collections.emptyList());
        assertEquals("none between two videos", View.GONE, badgesRow().getVisibility());
    }

    /**
     * The row of the player's controls, as the skin's player shows it, with a title and info
     */
    private void open(boolean modern, boolean badgesShown) {
        PlaybackTransportRowPresenter presenter = new PlaybackTransportRowPresenter();

        if (modern) {
            presenter.setLayouts(R.layout.modern_playback_transport_row, R.layout.modern_control_bar);
        }

        presenter.setQualityBadgesShown(badgesShown);
        open(presenter, modern);
    }

    /**
     * As the Modern and Hybrid skins' player makes its row (see ModernVideoPlayerGlue#onCreateRowPresenter)
     */
    private ModernVideoPlayerGlue openWithModernGlue() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        PlayerAdapter adapter = new PlayerAdapter() {
            @Override
            public void play() {
            }

            @Override
            public void pause() {
            }
        };
        PlaybackRowPresenter[] presenter = new PlaybackRowPresenter[1];
        // Every action does nothing
        VideoPlayerGlue.OnActionClickedListener actions = (VideoPlayerGlue.OnActionClickedListener) Proxy.newProxyInstance(
                VideoPlayerGlue.OnActionClickedListener.class.getClassLoader(), new Class<?>[] {VideoPlayerGlue.OnActionClickedListener.class},
                (proxy, method, args) -> null);
        ModernVideoPlayerGlue glue = new ModernVideoPlayerGlue(mActivity, adapter, actions) {
            {
                presenter[0] = onCreateRowPresenter();
            }
        };
        open((PlaybackTransportRowPresenter) presenter[0], true);
        return glue;
    }

    private void open(PlaybackTransportRowPresenter presenter, boolean modern) {
        if (mActivity == null) {
            mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        }

        mThemed = new ContextThemeWrapper(mActivity, modern ? R.style.Theme_Modern_Player : R.style.App_Theme_Leanback_Player);
        FrameLayout parent = new FrameLayout(mThemed);
        mActivity.setContentView(parent);

        // The player's own, else a video's
        if (presenter.mDescriptionPresenter == null) {
            presenter.setDescriptionPresenter(new DetailsDescriptionPresenter());
        }

        mPresenter = presenter;
        mHolder = (PlaybackTransportRowPresenter.ViewHolder) presenter.createRowViewHolder(parent);
        parent.addView(mHolder.view);
        ((TextView) mHolder.view.findViewById(androidx.leanback.R.id.lb_details_description_title)).setText("Driving Through Saguaro National Park");
        ((TextView) mHolder.view.findViewById(androidx.leanback.R.id.lb_details_description_subtitle)).setText("World of Drives");
        layout();
    }

    private static void skin(int skinId) {
        SkinTraits traits = skinId == MainUIData.SKIN_MODERN ? new ModernSkin() : skinId == MainUIData.SKIN_HYBRID ? new HybridSkin()
                : SkinTraits.CLASSIC;
        Skins.setProvider((Skins.Provider) Proxy.newProxyInstance(Skins.Provider.class.getClassLoader(), new Class<?>[] {Skins.Provider.class},
                (proxy, method, args) -> {
                    Class<?> type = method.getReturnType();
                    return method.getName().equals("getTraits") ? traits
                            : type == int.class ? (Object) skinId : type == boolean.class ? (Object) false : null;
                }));
    }

    private ViewGroup badgesRow() {
        return mHolder.view.findViewById(R.id.quality_badges);
    }

    private static List<String> texts(ViewGroup row) {
        List<String> texts = new ArrayList<>();

        for (int i = 0; i < row.getChildCount(); i++) {
            texts.add(((TextView) row.getChildAt(i)).getText().toString());
        }

        return texts;
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
    }
}
