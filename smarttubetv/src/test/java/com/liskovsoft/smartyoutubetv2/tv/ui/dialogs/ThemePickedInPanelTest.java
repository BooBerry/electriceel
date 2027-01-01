package com.liskovsoft.smartyoutubetv2.tv.ui.dialogs;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.Checkable;

import androidx.leanback.widget.VerticalGridView;
import androidx.test.platform.app.InstrumentationRegistry;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SettingsCardsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.MainUISettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.settingscards.SettingsCardsActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A theme picked in the side panel of the classic skin (Settings - User interface - Theme): the panel and the settings cards
 * behind it are all in it at once, drawn as if they were opened in it, nothing moved
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-xhdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
// The screens are drawn to compare their colors
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ThemePickedInPanelTest {
    private static final int TEAL = 0;
    private static final int DARK_GREY = 1;
    private static final int RED = 2;
    private static final int TEAL_OLED = 4;
    private static final int BLACK_MONOCHROME = 47;
    private static final int ELECTRIC_BLUE = 8;
    private static final int[] SCHEMES = {RED, ELECTRIC_BLUE, TEAL, TEAL_OLED, BLACK_MONOCHROME, DARK_GREY};
    private static final int FOCUSED_CARD = 2;

    private ActivityController<SettingsCardsActivity> mCardsController;
    private ActivityController<AppDialogActivity> mPanelController;
    private SettingsCardsActivity mCards;
    private AppDialogActivity mPanel;
    private int mSkinId;
    private ColorScheme mColorScheme;

    @Before
    public void setUp() {
        // A remote: the rows and cards take the focus
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        mSkinId = getData().getSkinId();
        mColorScheme = getData().getColorScheme();
        getData().setSkinId(MainUIData.SKIN_CLASSIC);
        setScheme(DARK_GREY);
        open();
        // The edges of an icon are drawn a bit differently in the first screen that has it in a theme
        draw(mCards);
        reopen();
    }

    @After
    public void tearDown() {
        close();
        getData().setSkinId(mSkinId);
        getData().setColorScheme(mColorScheme);
    }

    @Test
    public void panelIsAllInThePickedTheme() {
        for (int scheme : SCHEMES) {
            pick(scheme);
            Bitmap picked = draw(mPanel);
            assertRow(scheme);

            reopen();
            assertRow(scheme);
            assertDrawnAs("The panel in the scheme " + scheme, draw(mPanel), picked);
        }
    }

    @Test
    public void cardsBehindThePanelAreAllInThePickedTheme() {
        for (int scheme : SCHEMES) {
            // The icons (see setUp)
            pick(scheme);
            draw(mCards);
        }

        for (int scheme : SCHEMES) {
            pick(scheme);
            assertEquals(View.VISIBLE, mCards.findViewById(android.R.id.content).getVisibility());
            Bitmap picked = draw(mCards);
            assertCard();

            reopen();
            assertCard();
            assertDrawnAs("The cards in the scheme " + scheme, draw(mCards), picked);
        }
    }

    /**
     * The one in use picked again after another: its colors are back too
     */
    @Test
    public void themePickedBackIsShownAgain() {
        Bitmap panel = draw(mPanel);
        Bitmap cards = draw(mCards);

        pick(RED);
        assertFalse(draw(mPanel).sameAs(panel));
        assertFalse(draw(mCards).sameAs(cards));

        pick(DARK_GREY);
        assertDrawnAs("The panel", panel, draw(mPanel));
        assertDrawnAs("The cards", cards, draw(mCards));
    }

    /**
     * Closed: the cards are up to date, neither recreated nor replaced, the same card focused. Stopped and started again (e.g. a
     * card's own screen opened): the background is the new one's, not the one the screen was made with.
     */
    @Test
    public void cardsStayOnceThePanelIsClosed() {
        SettingsCardsActivity cards = mCards;
        pick(ELECTRIC_BLUE);
        Bitmap behind = draw(cards);

        mPanel.finish();
        mPanelController.pause();
        mCardsController.resume();
        idle();

        assertFalse(cards.isFinishing());
        assertNull(shadowOf(cards).getNextStartedActivity());
        assertCard();
        assertDrawnAs("The panel closed", behind, draw(cards));

        mCardsController.pause().stop();
        mCardsController.start().resume();
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);

        assertDrawnAs("Started again", behind, draw(cards));
    }

    private void assertRow(int schemeId) {
        VerticalGridView list = mPanel.findViewById(android.R.id.list);
        int position = findRow(schemeId);

        assertEquals(position, list.getSelectedPosition());
        assertTrue("The focus is on the row picked", list.findViewHolderForAdapterPosition(position).itemView.hasFocus());

        for (int i = 0; i < list.getChildCount(); i++) {
            Checkable button = list.getChildAt(i).findViewById(R.id.button);
            assertEquals(list.getChildAdapterPosition(list.getChildAt(i)) == position, button.isChecked());
        }
    }

    private void assertCard() {
        VerticalGridView grid = mCards.findViewById(R.id.browse_grid);

        assertEquals(FOCUSED_CARD, grid.getSelectedPosition());
        assertTrue("The focus is on the card", grid.findViewHolderForAdapterPosition(FOCUSED_CARD).itemView.hasFocus());
    }

    private static void assertDrawnAs(String message, Bitmap expected, Bitmap actual) {
        assertTrue(message, expected.sameAs(actual));
    }

    private void reopen() {
        close();
        open();
    }

    private void open() {
        List<SettingsItem> items = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            items.add(new SettingsItem("Card " + i, () -> {}));
        }
        SettingsCardsPresenter cards = SettingsCardsPresenter.instance(getContext());
        cards.showPath(List.of(new SettingsCardsPresenter.Cards() {
            @Override
            public String getTitle(Context context) {
                return "User interface";
            }

            @Override
            public List<SettingsItem> getItems(Context context) {
                return items;
            }
        }), List.of(), FOCUSED_CARD);
        mCardsController = Robolectric.buildActivity(SettingsCardsActivity.class).setup();
        mCards = mCardsController.get();
        idle();

        ColorScheme scheme = getData().getColorScheme();
        AppDialogPresenter.instance(mCards).setFocusedItemMatcher((category, item) -> item.getSwatchId() == scheme.id);
        MainUISettingsPresenter.instance(mCards).showColors();
        mCardsController.pause();
        mPanelController = Robolectric.buildActivity(AppDialogActivity.class).setup();
        mPanel = mPanelController.get();
        idle();
    }

    private void close() {
        mPanelController.close();
        mCardsController.close();
        idle();
    }

    private void pick(int schemeId) {
        VerticalGridView list = mPanel.findViewById(android.R.id.list);
        int position = findRow(schemeId);
        list.setSelectedPosition(position);
        idle();
        list.findViewHolderForAdapterPosition(position).itemView.performClick();
        idle();
        assertEquals(schemeId, getData().getColorScheme().id);
    }

    private int findRow(int schemeId) {
        int row = 0;
        for (ColorScheme scheme : getData().getColorSchemes()) {
            if (scheme.isModernOnly() && !scheme.equals(getData().getColorScheme())) {
                continue;
            }
            if (scheme.id == schemeId) {
                return row;
            }
            row++;
        }
        throw new IllegalArgumentException("No scheme " + schemeId);
    }

    private static Bitmap draw(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static void setScheme(int schemeId) {
        for (ColorScheme scheme : getData().getColorSchemes()) {
            if (scheme.id == schemeId) {
                getData().setColorScheme(scheme);
                return;
            }
        }
        throw new IllegalArgumentException("No scheme " + schemeId);
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static MainUIData getData() {
        return MainUIData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
