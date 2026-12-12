package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A list greyed out while none of the items its first option requires is chosen, as in the side panel: Auto's codec preference
 * while Auto isn't the preset (see AppDialogUtil.requireAutoPreset)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernRequiredListTest {
    private static final String PRESETS = "Video presets";
    private static final String CODECS = "Auto: codec preference";

    private ModernDialogPageView mPage;
    private OptionItem mAuto;
    private OptionItem mDefault;
    private int mCodecPicks;

    @Test
    public void autoChosen_codecsShown() {
        open(true);

        assertEnabled(true);
    }

    @Test
    public void anotherPresetChosen_codecsGreyed_notOpened() {
        open(false);

        assertEnabled(false);
        row(CODECS).performClick();
        idle();
        // Still the page of both rows
        row(PRESETS);
    }

    @Test
    public void anotherPresetPicked_codecsGreyedBack() {
        open(true);

        pick(mDefault);

        assertEnabled(false);
    }

    @Test
    public void autoPicked_codecsShownBack() {
        open(false);

        pick(mAuto);

        assertEnabled(true);
    }

    private void pick(OptionItem preset) {
        row(PRESETS).performClick();
        idle();
        row(preset.getTitle().toString()).performClick();
        idle();

        // Still the list: back to the page of both rows
        if (findRow(CODECS) == null) {
            mPage.onBackKey(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
            idle();
        }
    }

    private void assertEnabled(boolean enabled) {
        assertEquals(CODECS + (enabled ? " shown" : " greyed"), enabled, row(CODECS).getAlpha() == 1f);
    }

    private void open(boolean isAuto) {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Preferences);
        mPage = new ModernDialogPageView(activity, null);
        activity.setContentView(mPage);

        mAuto = UiOptionItem.from("Auto", option -> { }, isAuto);
        mDefault = UiOptionItem.from("Default", option -> { }, !isAuto);
        List<OptionItem> codecs = new ArrayList<>();

        for (String title : new String[] {"VP9, AVC", "AVC, VP9"}) {
            OptionItem codec = UiOptionItem.from(title, option -> mCodecPicks++, codecs.isEmpty());
            codec.setRequired(mAuto);
            codecs.add(codec);
        }

        List<OptionCategory> categories = new ArrayList<>();
        categories.add(OptionCategory.radioList(PRESETS, Arrays.asList(mAuto, mDefault)));
        categories.add(OptionCategory.radioList(CODECS, codecs));
        mPage.show(categories, "Video", true, false, false, 0);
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
