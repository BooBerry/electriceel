package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.app.Activity;
import android.app.Application;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.core.widget.TextViewCompat;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes;
import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The page of the color schemes (Settings - User interface - Theme): the scheme of the focused tile is behind the page before
 * it's picked, and the whole page is in its tone, the search bar too (#165)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernDialogPageViewTest {
    private static final String DARK = "Dark scheme";
    private static final String LIGHT = "Light scheme";

    private ModernDialogPageView mPage;

    /**
     * The page in a dark scheme, as ModernDialogActivity shows it: a tile of a dark scheme, the one in use, and one of a light
     */
    @Before
    public void setUp() {
        showPage(0);
    }

    /**
     * @param schemeResId the overlay of the scheme in use, 0 for the default look
     */
    private void showPage(int schemeResId) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Preferences);
        if (schemeResId != 0) {
            activity.getTheme().applyStyle(schemeResId, true);
        }
        mPage = new ModernDialogPageView(activity, null);
        activity.setContentView(mPage);

        List<OptionItem> schemes = new ArrayList<>();
        schemes.add(scheme(DARK, false, true));
        schemes.add(scheme(LIGHT, true, false));
        List<OptionCategory> categories = new ArrayList<>();
        categories.add(OptionCategory.radioList("Theme", schemes));
        mPage.show(categories, "Theme", true, false, false, 0);
        idle();
    }

    @Test
    public void searchBarIsInTheToneOfTheSchemePreviewed() {
        assertBar("As the page opens", false);

        focus(LIGHT);
        assertBar("A light scheme previewed", true);

        focus(DARK);
        assertBar("A dark scheme previewed after it", false);
    }

    /**
     * Up from the tiles: the bar has the focus, over the scheme in use again
     */
    @Test
    public void searchBarIsInTheToneOfTheSchemeInUseOnceThePreviewEnds() {
        focus(LIGHT);
        assertBar("A light scheme previewed", true);

        tile(LIGHT).dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));
        idle();

        assertTrue("The field has the focus", mPage.findViewById(R.id.settings_search_field).hasFocus());
        assertBar("The preview over", false);
    }

    /**
     * The colors of the focused scheme in words, in the tone of the page, gone with its name once the tiles are left (#285)
     */
    @Test
    public void focusedSchemeIsDescribedUntilThePreviewEnds() {
        TextView title = mPage.findViewById(R.id.modern_dialog_page_title);
        TextView description = mPage.findViewById(R.id.modern_dialog_page_swatch_description);

        focus(DARK);
        assertEquals(description(DARK), description.getText().toString());
        assertEquals(View.VISIBLE, description.getVisibility());
        assertEquals(color(R.color.modern_text_secondary), description.getCurrentTextColor());

        focus(LIGHT);
        assertEquals(LIGHT, title.getText().toString());
        assertEquals(description(LIGHT), description.getText().toString());
        assertEquals(color(R.color.modern_text_secondary_light), description.getCurrentTextColor());

        tile(LIGHT).dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));
        idle();
        assertEquals("Theme", title.getText().toString());
        assertEquals(View.GONE, description.getVisibility());
    }

    /**
     * The check of the scheme picked is on a circle in the accent: white, it was hardly seen on a light one
     */
    @Test
    public void checkOfTheSchemePickedShowsOnItsAccent() {
        assertCheck("Default, red", Color.WHITE);

        showPage(R.style.ThemeOverlay_Modern_Scheme_Black);
        assertCheck("Black, red", Color.WHITE);

        showPage(R.style.ThemeOverlay_Modern_Scheme_Black_Monochrome);
        assertCheck("Black (monochrome), light grey", color(R.color.modern_on_light));

        showPage(R.style.ThemeOverlay_Modern_Scheme_Monochrome);
        assertCheck("Dark Grey (monochrome), light grey", color(R.color.modern_on_light));
    }

    /**
     * A page is a dialog shown, as a side panel is, until another screen is over it. Not counted as one, what's loaded and
     * then opened over it (e.g. the releases of Settings - Updates - Release notes) was dropped without a word.
     */
    @Test
    public void pageIsADialogShownWhileItsScreenIsInFront() {
        AppDialogPresenter presenter = AppDialogPresenter.instance(mPage.getContext());
        presenter.setView(mPage);

        assertTrue("A page", presenter.isPage());
        assertTrue("Shown", presenter.isDialogShown());

        // As ModernDialogActivity.onPause
        mPage.setPaused(true);
        assertFalse("Under another screen", presenter.isDialogShown());

        mPage.setPaused(false);
        assertTrue("In front again", presenter.isDialogShown());
    }

    private void assertCheck(String message, int color) {
        ViewGroup picked = (ViewGroup) tile(DARK);
        ImageView check = null;

        for (int i = 0; i < picked.getChildCount(); i++) {
            if (picked.getChildAt(i) instanceof ImageView) {
                check = (ImageView) picked.getChildAt(i);
            }
        }

        assertNotNull(message, check);
        assertEquals(message + ": shown", View.VISIBLE, check.getVisibility());
        assertEquals(message, color, ImageViewCompat.getImageTintList(check).getDefaultColor());
    }

    /**
     * The field and the history button: the text, the hint, the pill behind them and their icons
     */
    private void assertBar(String message, boolean light) {
        EditText field = mPage.findViewById(R.id.settings_search_field);
        ImageView history = mPage.findViewById(R.id.settings_search_history_button);
        int pill = light ? R.drawable.settings_search_field_light : R.drawable.settings_search_field;

        assertEquals(message + ": text", color(light ? R.color.modern_on_light : R.color.white), field.getCurrentTextColor());
        assertEquals(message + ": hint", color(light ? R.color.modern_on_light_50 : R.color.white_50), field.getCurrentHintTextColor());
        assertEquals(message + ": field", pill, shadowOf(field.getBackground()).getCreatedFromResId());
        assertEquals(message + ": history button", pill, shadowOf(history.getBackground()).getCreatedFromResId());
        assertIconTint(message + ": search icon", light, TextViewCompat.getCompoundDrawableTintList(field));
        assertIconTint(message + ": history icon", light, ImageViewCompat.getImageTintList(history));
    }

    /**
     * None in the dark tone: the icons' own color (settings_search_icon)
     */
    private void assertIconTint(String message, boolean light, ColorStateList tint) {
        if (!light) {
            assertNull(message, tint);
            return;
        }

        assertNotNull(message, tint);
        assertEquals(message, color(R.color.modern_icon_inactive_light), tint.getDefaultColor());
    }

    private int color(int resId) {
        return ContextCompat.getColor(mPage.getContext(), resId);
    }

    private void focus(String name) {
        assertTrue(name + " takes the focus", tile(name).requestFocus());
        idle();
    }

    private View tile(String name) {
        ViewGroup tiles = mPage.findViewById(R.id.modern_dialog_page_options);

        for (int i = 0; i < tiles.getChildCount(); i++) {
            if (TextUtils.equals(name, tiles.getChildAt(i).getContentDescription())) {
                return tiles.getChildAt(i);
            }
        }

        throw new AssertionError("No tile of " + name + " among " + tiles.getChildCount());
    }

    /**
     * A choice of the list of color schemes, as MainUISettingsPresenter makes them: a gradient scheme of that tone, its tile
     */
    private static OptionItem scheme(String name, boolean light, boolean inUse) {
        OptionItem item = UiOptionItem.from(name, description(name), option -> { }, inUse);

        for (GradientTheme theme : GradientThemes.getAll()) {
            // Not a picture (Moon): a gradient only
            if (theme.light == light && theme.imageResId == 0) {
                item.setSwatchId(theme.id);
                return item;
            }
        }

        throw new AssertionError("No " + (light ? "light" : "dark") + " gradient scheme");
    }

    private static String description(String name) {
        return "The colors of " + name;
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }
}
