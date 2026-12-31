package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.app.Activity;
import android.app.Application;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The chevron of a row that opens a page points the way the page reads: to the left in a right-to-left language (Hebrew,
 * Arabic), as the classic skin's arrow (#289)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernDialogPageRtlTest {
    private static final String LIST = "Video";
    private static final String SWITCH = "Autoplay";

    @Test
    public void chevronPointsLeftInARightToLeftLanguage() {
        Drawable chevron = chevron(View.LAYOUT_DIRECTION_RTL);

        // An auto-mirrored drawable of a right-to-left view is drawn flipped
        assertTrue("The chevron flips in a right-to-left language", chevron.isAutoMirrored());
        assertEquals("The chevron is drawn right to left", View.LAYOUT_DIRECTION_RTL, chevron.getLayoutDirection());
    }

    @Test
    public void chevronPointsRightInALeftToRightLanguage() {
        Drawable chevron = chevron(View.LAYOUT_DIRECTION_LTR);

        assertEquals("The chevron is drawn left to right", View.LAYOUT_DIRECTION_LTR, chevron.getLayoutDirection());
    }

    /**
     * A settings page of a list and a switch (not all menus: rows, not cards), in that direction: the list's row's chevron
     */
    private static Drawable chevron(int layoutDirection) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Preferences);
        ModernDialogPageView page = new ModernDialogPageView(activity, null);
        page.setLayoutDirection(layoutDirection);
        activity.setContentView(page);

        List<OptionItem> qualities = new ArrayList<>();
        qualities.add(UiOptionItem.from("1080p", option -> { }, true));
        qualities.add(UiOptionItem.from("720p", option -> { }, false));
        List<OptionCategory> categories = new ArrayList<>();
        categories.add(OptionCategory.radioList(LIST, qualities));
        categories.add(OptionCategory.singleSwitch(UiOptionItem.from(SWITCH, option -> { }, true)));
        page.show(categories, "Settings", false, false, false, 0);
        shadowOf(Looper.getMainLooper()).idle();

        ImageView indicator = row(page, LIST).findViewById(R.id.modern_dialog_page_row_indicator);
        assertEquals("The list's row shows its chevron", View.VISIBLE, indicator.getVisibility());
        Drawable chevron = indicator.getDrawable();
        assertNotNull("The list's row has a chevron", chevron);

        return chevron;
    }

    private static View row(ModernDialogPageView page, String title) {
        ViewGroup rows = page.findViewById(R.id.modern_dialog_page_options);

        for (int i = 0; i < rows.getChildCount(); i++) {
            TextView rowTitle = rows.getChildAt(i).findViewById(R.id.modern_dialog_page_row_title);

            if (rowTitle != null && TextUtils.equals(title, rowTitle.getText())) {
                return rows.getChildAt(i);
            }
        }

        throw new AssertionError("No row of " + title + " among " + rows.getChildCount());
    }
}
