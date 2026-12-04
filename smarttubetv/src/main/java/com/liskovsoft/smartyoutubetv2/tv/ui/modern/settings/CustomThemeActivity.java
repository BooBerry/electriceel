package com.liskovsoft.smartyoutubetv2.tv.ui.modern.settings;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.widget.TextViewCompat;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.views.CustomThemeView;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.prefs.CustomTheme;
import com.liskovsoft.smartyoutubetv2.common.prefs.CustomTheme.Palette;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme.Layer;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernGradientDrawable;

import java.util.Arrays;
import java.util.Locale;

/**
 * Equibop/Discord-style custom gradient theme editor and shareable theme-code screen.
 */
public class CustomThemeActivity extends LeanbackActivity implements CustomThemeView {
    private static final int[] HUE_SPECTRUM = {
            0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000
    };
    private static final int[] QUICK_PRESETS = {
            0xFF5865F2, 0xFFEB459E, 0xFFED4245, 0xFFE67E22, 0xFFF1C40F,
            0xFF2ECC71, 0xFF1ABC9C, 0xFF3498DB, 0xFF9B59B6, 0xFFFFFFFF, 0xFF18191C
    };

    private CustomTheme mTheme;
    private int mSelectedStop = 0;
    private final float[] mHsv = new float[3];
    private boolean mSyncingControls;

    private View mRoot;
    private View mPanel;
    private View mPreviewFrame;
    private View mPreviewRail;
    private View mPreviewDivider;
    private TextView mPreviewHeading;
    private TextView mPreviewSub;
    private TextView mPreviewRailActive;
    private TextView mPreviewRailItem1;
    private TextView mPreviewRailItem2;
    private TextView mPreviewSearch;
    private View mPreviewCard1;
    private View mPreviewCard2;
    private View mPreviewThumb1;
    private View mPreviewThumb2;
    private View mPreviewProgress;
    private TextView mPreviewCard1Title;
    private TextView mPreviewCard1Sub;
    private TextView mPreviewCard2Title;
    private TextView mPreviewCard2Sub;
    private TextView mCodeBadge;

    private TextView mTitle;
    private TextView mModeDark;
    private TextView mModeLight;
    private TextView mColoursLabel;
    private LinearLayout mStopsRow;
    private TextView mAddStop;
    private TextView mRemoveStop;
    private TextView mHexBtn;
    private ColorPickerBoxView mColorBox;
    private TextView mHueLabel;
    private GradientSliderView mHueSlider;
    private TextView mSatLabel;
    private GradientSliderView mSatSlider;
    private TextView mValLabel;
    private GradientSliderView mValSlider;
    private LinearLayout mPresetsRow;
    private TextView mAngleLabel;
    private GradientSliderView mAngleSlider;
    private TextView mAngleValue;
    private TextView mIntensityLabel;
    private GradientSliderView mIntensitySlider;
    private TextView mIntensityValue;
    private TextView mSurpriseBtn;
    private TextView mEnterCodeBtn;
    private TextView mCopyCodeBtn;
    private TextView mResetBtn;
    private TextView mApplyBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_custom_theme);

        mTheme = MainUIData.instance(this).getCustomTheme();
        bindViews();
        initControls();
        loadSelectedStopIntoEditor();
        renderAll();
    }

    @Override
    protected void initTheme() {
        setTheme(R.style.Theme_Modern);
        ModernColorScheme.apply(this);
    }

    @Override
    protected boolean isRecreatedOnThemeOrLocaleChange() {
        return false;
    }

    private void bindViews() {
        mRoot = findViewById(R.id.custom_theme_root);
        mPanel = findViewById(R.id.custom_theme_panel);
        mPreviewFrame = findViewById(R.id.custom_theme_preview_frame);
        mPreviewRail = findViewById(R.id.custom_theme_preview_rail);
        mPreviewDivider = findViewById(R.id.custom_theme_preview_divider);
        mPreviewHeading = findViewById(R.id.custom_theme_preview_heading);
        mPreviewSub = findViewById(R.id.custom_theme_preview_sub);
        mPreviewRailActive = findViewById(R.id.custom_theme_preview_rail_active);
        mPreviewRailItem1 = findViewById(R.id.custom_theme_preview_rail_item1);
        mPreviewRailItem2 = findViewById(R.id.custom_theme_preview_rail_item2);
        mPreviewSearch = findViewById(R.id.custom_theme_preview_search);
        mPreviewCard1 = findViewById(R.id.custom_theme_preview_card1);
        mPreviewCard2 = findViewById(R.id.custom_theme_preview_card2);
        mPreviewThumb1 = findViewById(R.id.custom_theme_preview_thumb1);
        mPreviewThumb2 = findViewById(R.id.custom_theme_preview_thumb2);
        mPreviewProgress = findViewById(R.id.custom_theme_preview_progress);
        mPreviewCard1Title = findViewById(R.id.custom_theme_preview_card1_title);
        mPreviewCard1Sub = findViewById(R.id.custom_theme_preview_card1_sub);
        mPreviewCard2Title = findViewById(R.id.custom_theme_preview_card2_title);
        mPreviewCard2Sub = findViewById(R.id.custom_theme_preview_card2_sub);
        mCodeBadge = findViewById(R.id.custom_theme_code_badge);

        mTitle = findViewById(R.id.custom_theme_title);
        mModeDark = findViewById(R.id.custom_theme_mode_dark);
        mModeLight = findViewById(R.id.custom_theme_mode_light);
        mColoursLabel = findViewById(R.id.custom_theme_colours_label);
        mStopsRow = findViewById(R.id.custom_theme_stops_row);
        mAddStop = findViewById(R.id.custom_theme_add_stop);
        mRemoveStop = findViewById(R.id.custom_theme_remove_stop);
        mHexBtn = findViewById(R.id.custom_theme_hex_btn);
        mColorBox = findViewById(R.id.custom_theme_color_box);
        mHueLabel = findViewById(R.id.custom_theme_hue_label);
        mHueSlider = findViewById(R.id.custom_theme_hue_slider);
        mSatLabel = findViewById(R.id.custom_theme_sat_label);
        mSatSlider = findViewById(R.id.custom_theme_sat_slider);
        mValLabel = findViewById(R.id.custom_theme_val_label);
        mValSlider = findViewById(R.id.custom_theme_val_slider);
        mPresetsRow = findViewById(R.id.custom_theme_presets_row);
        mAngleLabel = findViewById(R.id.custom_theme_angle_label);
        mAngleSlider = findViewById(R.id.custom_theme_angle_slider);
        mAngleValue = findViewById(R.id.custom_theme_angle_value);
        mIntensityLabel = findViewById(R.id.custom_theme_intensity_label);
        mIntensitySlider = findViewById(R.id.custom_theme_intensity_slider);
        mIntensityValue = findViewById(R.id.custom_theme_intensity_value);
        mSurpriseBtn = findViewById(R.id.custom_theme_surprise_btn);
        mEnterCodeBtn = findViewById(R.id.custom_theme_enter_code_btn);
        mCopyCodeBtn = findViewById(R.id.custom_theme_copy_code_btn);
        mResetBtn = findViewById(R.id.custom_theme_reset_btn);
        mApplyBtn = findViewById(R.id.custom_theme_apply_btn);
    }

    private void initControls() {
        mModeDark.setOnClickListener(v -> {
            mTheme = mTheme.withLight(false);
            renderAll();
        });
        mModeLight.setOnClickListener(v -> {
            mTheme = mTheme.withLight(true);
            renderAll();
        });

        mAddStop.setOnClickListener(v -> addColorStop());
        mRemoveStop.setOnClickListener(v -> removeSelectedStop());
        mHexBtn.setOnClickListener(v -> openHexDialog());

        mHueSlider.setRange(0, 360, 5);
        mHueSlider.setGradientColors(HUE_SPECTRUM);
        mSatSlider.setRange(0, 100, 5);
        mValSlider.setRange(0, 100, 5);
        mAngleSlider.setRange(0, 360, 15);
        mIntensitySlider.setRange(0, 100, 5);

        mColorBox.setOnSatValChangedListener((sat, val) -> {
            mHsv[1] = sat;
            mHsv[2] = val;
            syncColorSliders();
            commitActiveStopColor();
        });

        mHueSlider.setOnValueChangedListener((value, fromUser) -> {
            if (!fromUser || mSyncingControls) {
                return;
            }
            mHsv[0] = value;
            mColorBox.setHsv(mHsv[0], mHsv[1], mHsv[2]);
            updateSatValSliderGradients();
            commitActiveStopColor();
        });
        mSatSlider.setOnValueChangedListener((value, fromUser) -> {
            if (!fromUser || mSyncingControls) {
                return;
            }
            mHsv[1] = value / 100f;
            mColorBox.setHsv(mHsv[0], mHsv[1], mHsv[2]);
            updateSatValSliderGradients();
            commitActiveStopColor();
        });
        mValSlider.setOnValueChangedListener((value, fromUser) -> {
            if (!fromUser || mSyncingControls) {
                return;
            }
            mHsv[2] = value / 100f;
            mColorBox.setHsv(mHsv[0], mHsv[1], mHsv[2]);
            updateSatValSliderGradients();
            commitActiveStopColor();
        });

        mAngleSlider.setOnValueChangedListener((value, fromUser) -> {
            if (!fromUser) {
                return;
            }
            mTheme = mTheme.withAngle(value);
            renderAll();
        });

        mIntensitySlider.setOnValueChangedListener((value, fromUser) -> {
            if (!fromUser) {
                return;
            }
            mTheme = mTheme.withIntensity(value);
            renderAll();
        });

        buildQuickPresetSwatches();

        mSurpriseBtn.setOnClickListener(v -> {
            mTheme = CustomTheme.surpriseMe(mTheme.light);
            mSelectedStop = 0;
            loadSelectedStopIntoEditor();
            renderAll();
        });
        mEnterCodeBtn.setOnClickListener(v -> openCodeDialog());
        mCopyCodeBtn.setOnClickListener(v -> copyCurrentCode());
        mCodeBadge.setFocusable(true);
        mCodeBadge.setFocusableInTouchMode(true);
        mCodeBadge.setOnClickListener(v -> copyCurrentCode());
        mCodeBadge.setOnFocusChangeListener((v, hasFocus) -> renderAll());
        mResetBtn.setOnClickListener(v -> {
            mTheme = CustomTheme.defaultTheme();
            mSelectedStop = 0;
            loadSelectedStopIntoEditor();
            renderAll();
        });
        mApplyBtn.setOnClickListener(v -> applyAndClose());

        View.OnFocusChangeListener refreshOnFocus = (v, hasFocus) -> renderButtonStates();
        for (View button : new View[] {
                mModeDark, mModeLight, mAddStop, mRemoveStop, mHexBtn,
                mSurpriseBtn, mEnterCodeBtn, mCopyCodeBtn, mResetBtn, mApplyBtn
        }) {
            button.setOnFocusChangeListener(refreshOnFocus);
        }

        mApplyBtn.requestFocus();
    }

    private void buildQuickPresetSwatches() {
        mPresetsRow.removeAllViews();
        float dp = getResources().getDisplayMetrics().density;
        int size = Math.round(22 * dp);
        int gap = Math.round(6 * dp);

        for (int color : QUICK_PRESETS) {
            View dot = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(gap);
            dot.setLayoutParams(lp);
            dot.setFocusable(true);
            dot.setFocusableInTouchMode(true);
            dot.setTag(color);
            dot.setOnClickListener(v -> applyStopColor(color));
            dot.setOnFocusChangeListener((v, hasFocus) -> stylePresetDot(v, color, hasFocus));
            stylePresetDot(dot, color, false);
            mPresetsRow.addView(dot);
        }
    }

    private void stylePresetDot(View dot, int color, boolean focused) {
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        int stroke = focused
                ? (mTheme.light ? 0xFF0F0F0F : Color.WHITE)
                : (mTheme.light ? 0x33000000 : 0x33FFFFFF);
        bg.setStroke(Math.round((focused ? 2.5f : 1f) * dp), stroke);
        dot.setBackground(bg);
        float scale = focused ? 1.15f : 1f;
        dot.setScaleX(scale);
        dot.setScaleY(scale);
    }

    private void rebuildStopsRow() {
        float dp = getResources().getDisplayMetrics().density;
        int size = Math.round(28 * dp);
        int gap = Math.round(8 * dp);
        int accent = mTheme.palette().accent;

        if (mStopsRow.getChildCount() != mTheme.colors.length) {
            mStopsRow.removeAllViews();
            for (int i = 0; i < mTheme.colors.length; i++) {
                final int idx = i;
                TextView pill = new TextView(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                lp.setMarginEnd(gap);
                pill.setLayoutParams(lp);
                pill.setFocusable(true);
                pill.setFocusableInTouchMode(true);
                pill.setGravity(Gravity.CENTER);
                pill.setText(String.valueOf(i + 1));
                pill.setTextSize(11);
                pill.setOnClickListener(v -> {
                    mSelectedStop = idx;
                    loadSelectedStopIntoEditor();
                    renderAll();
                });
                pill.setOnFocusChangeListener((v, hasFocus) -> styleStopDot((TextView) v, idx, hasFocus, mTheme.palette().accent));
                mStopsRow.addView(pill);
            }
        }

        for (int i = 0; i < mTheme.colors.length; i++) {
            TextView pill = (TextView) mStopsRow.getChildAt(i);
            pill.setTextColor(ColorUtils.calculateLuminance(mTheme.colors[i]) > 0.45 ? 0xFF0F0F0F : Color.WHITE);
            styleStopDot(pill, i, pill.hasFocus(), accent);
        }

        boolean canAdd = mTheme.colors.length < CustomTheme.MAX_STOPS;
        boolean canRemove = mTheme.colors.length > CustomTheme.MIN_STOPS;
        if (!canAdd && mAddStop.hasFocus()) {
            mRemoveStop.requestFocus();
        }
        if (!canRemove && mRemoveStop.hasFocus()) {
            mAddStop.requestFocus();
        }
        mAddStop.setVisibility(canAdd ? View.VISIBLE : View.GONE);
        mRemoveStop.setVisibility(canRemove ? View.VISIBLE : View.GONE);
    }

    private void styleStopDot(TextView dot, int index, boolean focused, int accent) {
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(mTheme.colors[index]);

        boolean selected = index == mSelectedStop;
        int strokeColor = focused
                ? (mTheme.light ? 0xFF0F0F0F : Color.WHITE)
                : (selected ? accent : (mTheme.light ? 0x33000000 : 0x33FFFFFF));
        float widthDp = (focused || selected) ? 2.5f : 1f;
        bg.setStroke(Math.round(widthDp * dp), strokeColor);
        dot.setBackground(bg);
    }

    private void addColorStop() {
        if (mTheme.colors.length >= CustomTheme.MAX_STOPS) {
            return;
        }
        int[] next = Arrays.copyOf(mTheme.colors, mTheme.colors.length + 1);
        float[] shifted = new float[3];
        Color.colorToHSV(mTheme.colors[mTheme.colors.length - 1], shifted);
        shifted[0] = (shifted[0] + 45f) % 360f;
        next[next.length - 1] = Color.HSVToColor(shifted);
        mTheme = mTheme.withColors(next);
        mSelectedStop = next.length - 1;
        loadSelectedStopIntoEditor();
        renderAll();
    }

    private void removeSelectedStop() {
        if (mTheme.colors.length <= CustomTheme.MIN_STOPS) {
            return;
        }
        int[] next = new int[mTheme.colors.length - 1];
        int out = 0;
        for (int i = 0; i < mTheme.colors.length; i++) {
            if (i != mSelectedStop) {
                next[out++] = mTheme.colors[i];
            }
        }
        mTheme = mTheme.withColors(next);
        mSelectedStop = Math.min(mSelectedStop, next.length - 1);
        loadSelectedStopIntoEditor();
        renderAll();
    }

    private void applyStopColor(int color) {
        Color.colorToHSV(color | 0xFF000000, mHsv);
        syncColorSliders();
        mColorBox.setHsv(mHsv[0], mHsv[1], mHsv[2]);
        commitActiveStopColor();
    }

    private void loadSelectedStopIntoEditor() {
        mSelectedStop = Math.max(0, Math.min(mSelectedStop, mTheme.colors.length - 1));
        Color.colorToHSV(mTheme.colors[mSelectedStop], mHsv);
        syncColorSliders();
        mColorBox.setHsv(mHsv[0], mHsv[1], mHsv[2]);
    }

    private void syncColorSliders() {
        mSyncingControls = true;
        mHueSlider.setValue(Math.round(mHsv[0]));
        mSatSlider.setValue(Math.round(mHsv[1] * 100f));
        mValSlider.setValue(Math.round(mHsv[2] * 100f));
        updateSatValSliderGradients();
        mSyncingControls = false;
    }

    private void updateSatValSliderGradients() {
        int pureHue = Color.HSVToColor(new float[] {mHsv[0], 1f, 1f});
        mSatSlider.setGradientColors(new int[] {Color.WHITE, pureHue});
        int brightTop = Color.HSVToColor(new float[] {mHsv[0], mHsv[1], 1f});
        mValSlider.setGradientColors(new int[] {Color.BLACK, brightTop});
    }

    private void commitActiveStopColor() {
        int[] updated = Arrays.copyOf(mTheme.colors, mTheme.colors.length);
        updated[mSelectedStop] = Color.HSVToColor(mHsv) | 0xFF000000;
        mTheme = mTheme.withColors(updated);
        renderAll();
    }

    private void openHexDialog() {
        String currentHex = String.format(Locale.US, "#%06X", mTheme.colors[mSelectedStop] & 0xFFFFFF);
        SimpleEditDialog.showUrl(this, getString(R.string.custom_theme_hex), "#RRGGBB", currentHex, value -> {
            if (value == null) {
                return true;
            }
            String hex = value.trim();
            if (!hex.startsWith("#")) {
                hex = "#" + hex;
            }
            try {
                int parsed = Color.parseColor(hex);
                applyStopColor(parsed);
                return true;
            } catch (IllegalArgumentException e) {
                MessageHelpers.showMessage(this, R.string.custom_theme_code_invalid);
                return false;
            }
        });
    }

    private void openCodeDialog() {
        SimpleEditDialog.showUrl(this, getString(R.string.custom_theme_enter_code),
                getString(R.string.custom_theme_code_hint), mTheme.encode(), value -> {
                    if (value == null || value.trim().isEmpty()) {
                        return true;
                    }
                    CustomTheme parsed = CustomTheme.decode(value);
                    if (parsed == null) {
                        MessageHelpers.showMessage(this, R.string.custom_theme_code_invalid);
                        return false;
                    }
                    mTheme = parsed;
                    mSelectedStop = 0;
                    loadSelectedStopIntoEditor();
                    renderAll();
                    return true;
                });
    }

    private void copyCurrentCode() {
        String code = mTheme.encode();
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("theme_code", code));
        }
        MessageHelpers.showMessage(this, getString(R.string.custom_theme_code_copied, code));
    }

    private void applyAndClose() {
        MainUIData ui = MainUIData.instance(this);
        ui.setCustomTheme(mTheme);
        for (ColorScheme scheme : ui.getColorSchemes()) {
            if (scheme.id == CustomTheme.CUSTOM_SCHEME_ID) {
                ui.setColorScheme(scheme);
                break;
            }
        }
        MotherActivity.onThemePicked(this);
        finish();
    }

    private void renderAll() {
        boolean light = mTheme.light;
        Palette palette = mTheme.palette();
        float dp = getResources().getDisplayMetrics().density;

        mRoot.setBackground(ModernColorScheme.customLayerDrawable(this, mTheme, Layer.CHAT));

        mPanel.setBackground(ModernColorScheme.customLayerDrawable(this, mTheme, Layer.HIGH));
        ModernGradientDrawable.anchorToWindow(mPanel);

        // Preview card stage
        int borderColor = light ? 0x1F000000 : 0x1F97979F;
        GradientDrawable frameBg = new GradientDrawable();
        frameBg.setCornerRadius(14f * dp);
        frameBg.setColor(light ? 0x33FFFFFF : 0x4D000000);
        frameBg.setStroke(Math.round(1f * dp), borderColor);
        mPreviewFrame.setBackground(frameBg);

        ModernGradientDrawable railBg = ModernColorScheme.customLayerDrawable(this, mTheme, Layer.HIGHER);
        railBg.setBounds(0, 0, Math.max(1, mPreviewRail.getWidth()), Math.max(1, mPreviewRail.getHeight()));
        mPreviewRail.setBackground(railBg);
        ModernGradientDrawable.anchorToWindow(mPreviewRail);

        int primary = ContextCompat.getColor(this, light ? R.color.modern_on_light : R.color.modern_text_primary);
        int secondary = ContextCompat.getColor(this, light ? R.color.modern_text_secondary_light : R.color.modern_text_secondary);
        int surface10 = ContextCompat.getColor(this, light ? R.color.modern_black_10 : R.color.modern_white_10);
        int pillBg = ContextCompat.getColor(this, light ? R.color.modern_on_light : R.color.modern_rail_selected_pill);
        int onPill = ContextCompat.getColor(this, light ? R.color.modern_text_primary : R.color.modern_on_light);

        mPreviewHeading.setTextColor(primary);
        mPreviewSub.setTextColor(secondary);
        mPreviewDivider.setBackgroundColor(borderColor);
        mTitle.setTextColor(primary);
        mColoursLabel.setTextColor(primary);
        mHueLabel.setTextColor(secondary);
        mSatLabel.setTextColor(secondary);
        mValLabel.setTextColor(secondary);
        mAngleLabel.setTextColor(secondary);
        mAngleValue.setTextColor(primary);
        mIntensityLabel.setTextColor(secondary);
        mIntensityValue.setTextColor(primary);

        mPreviewRailActive.setBackground(roundedRect(pillBg, 13f * dp, 0, 0));
        mPreviewRailActive.setTextColor(onPill);
        mPreviewRailItem1.setTextColor(secondary);
        mPreviewRailItem2.setTextColor(secondary);

        mPreviewSearch.setBackground(roundedRect(surface10, 12f * dp, 0, 0));
        mPreviewSearch.setTextColor(secondary);

        mPreviewCard1.setBackground(roundedRect(palette.cardBackground, 8f * dp, Math.round(2f * dp), pillBg));
        mPreviewCard2.setBackground(roundedRect(palette.cardBackground, 8f * dp, 0, 0));
        mPreviewThumb1.setBackground(roundedRect(palette.brand, 6f * dp, 0, 0));
        mPreviewThumb2.setBackground(roundedRect(surface10, 6f * dp, 0, 0));
        mPreviewProgress.setBackgroundColor(palette.accent);
        mPreviewCard1Title.setTextColor(light ? primary : Color.WHITE);
        mPreviewCard1Sub.setTextColor(secondary);
        mPreviewCard2Title.setTextColor(light ? primary : Color.WHITE);
        mPreviewCard2Sub.setTextColor(secondary);

        mCodeBadge.setText(mTheme.encode());
        boolean badgeFocused = mCodeBadge.hasFocus();
        mCodeBadge.setTextColor(badgeFocused ? onPill : primary);
        mCodeBadge.setBackground(roundedRect(badgeFocused ? pillBg : surface10, 8f * dp,
                Math.round((badgeFocused ? 2f : 1f) * dp), badgeFocused ? palette.accent : borderColor));

        mHexBtn.setText(String.format(Locale.US, "#%06X", mTheme.colors[mSelectedStop] & 0xFFFFFF));

        mAngleSlider.setValue(Math.round(mTheme.angle));
        mAngleValue.setText(Math.round(mTheme.angle) + "°");
        mIntensitySlider.setValue(mTheme.intensity);
        mIntensityValue.setText(mTheme.intensity + "%");

        for (GradientSliderView slider : new GradientSliderView[] {
                mHueSlider, mSatSlider, mValSlider, mAngleSlider, mIntensitySlider
        }) {
            slider.setAccentColor(palette.accent);
            slider.setLightMode(light);
        }
        mColorBox.setBorderColor(borderColor);

        for (int i = 0; i < mPresetsRow.getChildCount(); i++) {
            View child = mPresetsRow.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof Integer) {
                stylePresetDot(child, (Integer) tag, child.hasFocus());
            }
        }

        rebuildStopsRow();
        renderButtonStates();
    }

    private void renderButtonStates() {
        boolean light = mTheme.light;
        Palette palette = mTheme.palette();
        float dp = getResources().getDisplayMetrics().density;
        int primary = ContextCompat.getColor(this, light ? R.color.modern_on_light : R.color.modern_text_primary);
        int surface10 = ContextCompat.getColor(this, light ? R.color.modern_black_10 : R.color.modern_white_10);
        int pillBg = ContextCompat.getColor(this, light ? R.color.modern_on_light : R.color.modern_rail_selected_pill);
        int onPill = ContextCompat.getColor(this, light ? R.color.modern_text_primary : R.color.modern_on_light);

        styleTogglePill(mModeDark, !light, mModeDark.hasFocus(), primary, surface10, pillBg, onPill, palette.accent, dp);
        styleTogglePill(mModeLight, light, mModeLight.hasFocus(), primary, surface10, pillBg, onPill, palette.accent, dp);

        for (TextView btn : new TextView[] {mAddStop, mRemoveStop, mHexBtn, mSurpriseBtn, mEnterCodeBtn, mCopyCodeBtn, mResetBtn}) {
            boolean focused = btn.hasFocus();
            int fg = focused ? onPill : primary;
            btn.setBackground(roundedRect(focused ? pillBg : surface10, 8f * dp, 0, 0));
            btn.setTextColor(fg);
            if (btn == mSurpriseBtn) {
                TextViewCompat.setCompoundDrawableTintList(btn, ColorStateList.valueOf(fg));
            }
        }

        boolean applyFocused = mApplyBtn.hasFocus();
        int applyBg = applyFocused ? pillBg : palette.accent;
        int applyText = applyFocused
                ? onPill
                : (ColorUtils.calculateLuminance(palette.accent) > 0.45 ? 0xFF0F0F0F : Color.WHITE);
        mApplyBtn.setBackground(roundedRect(applyBg, 8f * dp, Math.round(2f * dp), applyFocused ? palette.accent : 0));
        mApplyBtn.setTextColor(applyText);
    }

    private static void styleTogglePill(TextView btn, boolean selected, boolean focused,
                                        int primary, int surface10, int pillBg, int onPill, int accent, float dp) {
        int bg = focused ? pillBg : (selected ? accent : surface10);
        int fg = focused ? onPill : (selected
                ? (ColorUtils.calculateLuminance(accent) > 0.45 ? 0xFF0F0F0F : Color.WHITE)
                : primary);
        btn.setBackground(roundedRect(bg, 8f * dp, Math.round((selected || focused) ? 2f * dp : 0), focused ? accent : 0));
        btn.setTextColor(fg);
    }

    private static GradientDrawable roundedRect(int fill, float radius, int strokeWidth, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(radius);
        d.setColor(fill);
        if (strokeWidth > 0 && strokeColor != 0) {
            d.setStroke(strokeWidth, strokeColor);
        }
        return d;
    }
}
