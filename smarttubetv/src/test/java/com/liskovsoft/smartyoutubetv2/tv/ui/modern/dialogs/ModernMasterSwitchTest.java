package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The auto frame rate's list: its switch, and the options that need it, "Fix FPS" on by default
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernMasterSwitchTest {
    private static final String AFR = "Auto frame rate";
    private static final String FIX_FPS = "Fix FPS";

    private ModernDialogPageView mPage;

    @Test
    public void switchOff_listOpensOnIt_summaryIsOff() {
        open(false, true);

        assertTrue(dump(mPage, ""), hasText(mPage, mPage.getContext().getString(R.string.modern_off)));
        row(AFR).performClick();
        idle();
        assertTrue(row(AFR).hasFocus());
        assertFalse(row(FIX_FPS).hasFocus());
    }

    /**
     * Without a switch the others need: on the first one on, as before
     */
    @Test
    public void noSwitch_listOpensOnTheFirstOneOn() {
        open(false, false);

        assertTrue(dump(mPage, ""), hasText(mPage, FIX_FPS));
        row(AFR).performClick();
        idle();
        assertTrue(row(FIX_FPS).hasFocus());
    }

    private void open(boolean isEnabled, boolean isRequired) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Preferences);
        mPage = new ModernDialogPageView(activity, null);
        activity.setContentView(mPage);

        OptionItem master = UiOptionItem.from(AFR, option -> { }, isEnabled);
        OptionItem resolution = UiOptionItem.from("Resolution", option -> { }, false);
        OptionItem fps = UiOptionItem.from(FIX_FPS, option -> { }, true);

        if (isRequired) {
            resolution.setRequired(master);
            fps.setRequired(master);
        }

        List<OptionCategory> categories = new ArrayList<>();
        categories.add(OptionCategory.toggleList(AFR, Arrays.asList(master, resolution, fps)));
        categories.add(OptionCategory.radioList("Pause", Arrays.asList(UiOptionItem.from("Never", option -> { }, true))));
        mPage.show(categories, AFR, true, false, false, 0);
        idle();
    }

    private View row(String title) {
        View row = findRow(title);
        assertTrue("A row of " + title + " in " + dump(mPage, ""), row != null);
        return row;
    }

    /**
     * A row of the page's lists (the categories, and the options of the one opened)
     */
    private View findRow(String title) {
        return findRow(mPage, title);
    }

    private static View findRow(View view, String title) {
        if (!(view instanceof ViewGroup)) {
            return null;
        }

        ViewGroup group = (ViewGroup) view;
        boolean isList = group instanceof androidx.recyclerview.widget.RecyclerView;

        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);

            if (isList && hasText(child, title)) {
                return child;
            }

            View row = findRow(child, title);

            if (row != null) {
                return row;
            }
        }

        return null;
    }

    private static boolean hasText(View view, String text) {
        if (view instanceof TextView) {
            return TextUtils.equals(text, ((TextView) view).getText());
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;

            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasText(group.getChildAt(i), text)) {
                    return true;
                }
            }
        }

        return false;
    }

    private static String dump(View view, String indent) {
        StringBuilder b = new StringBuilder(indent + view.getClass().getSimpleName() + " " + view.getWidth() + "x" + view.getHeight()
                + (view instanceof TextView ? " '" + ((TextView) view).getText() + "'" : "") + "\n");
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                b.append(dump(((ViewGroup) view).getChildAt(i), indent + " "));
            }
        }
        return b.toString();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }
}
