package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.graphics.Color;

import com.liskovsoft.smartyoutubetv2.common.prefs.CustomTheme.Palette;
import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CustomThemeTest {
    @Before
    public void setUp() {
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setProfileData(MainUIData.MAIN_UI_DATA, null);
        MainUIData.resetInstanceForTesting();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setProfileData(MainUIData.MAIN_UI_DATA, null);
        MainUIData.resetInstanceForTesting();
    }
    @Test
    public void encodeDecodeRoundTripsCompactCode() {
        CustomTheme theme = new CustomTheme(
                true,
                new int[] {0xFF5865F2, 0xFFEB459E, 0xFF2ECC71},
                215f,
                75);

        String code = theme.encode();
        assertEquals("L:5865F2,EB459E,2ECC71@215%75", code);

        CustomTheme decoded = CustomTheme.decode(code);
        assertNotNull(decoded);
        assertTrue(decoded.light);
        assertArrayEquals(theme.colors, decoded.colors);
        assertEquals(215f, decoded.angle, 0.01f);
        assertEquals(75, decoded.intensity);
    }

    @Test
    public void decodeAcceptsHexListShortHexUrlAndCssGradient() {
        CustomTheme hexOnly = CustomTheme.decode("#5865F2, #EB459E");
        assertNotNull(hexOnly);
        assertFalse(hexOnly.light);
        assertArrayEquals(new int[] {0xFF5865F2, 0xFFEB459E}, hexOnly.colors);
        assertEquals(CustomTheme.DEFAULT_ANGLE, hexOnly.angle, 0.01f);
        assertEquals(CustomTheme.DEFAULT_INTENSITY, hexOnly.intensity);

        CustomTheme shortHex = CustomTheme.decode("L:#f0a@45%20");
        assertNotNull(shortHex);
        assertTrue(shortHex.light);
        assertArrayEquals(new int[] {0xFFFF00AA}, shortHex.colors);
        assertEquals(45f, shortHex.angle, 0.01f);
        assertEquals(20, shortHex.intensity);

        CustomTheme css = CustomTheme.decode("linear-gradient(180deg, #48288C, #DB7F4B)");
        assertNotNull(css);
        assertArrayEquals(new int[] {0xFF48288C, 0xFFDB7F4B}, css.colors);
        assertEquals(180f, css.angle, 0.01f);

        CustomTheme url = CustomTheme.decode("https://example.com/editor?theme=light&colors=%231c0b19,%234ea699&gradientAngle=90&intensity=80");
        assertNotNull(url);
        assertTrue(url.light);
        assertArrayEquals(new int[] {0xFF1C0B19, 0xFF4EA699}, url.colors);
        assertEquals(90f, url.angle, 0.01f);
        assertEquals(80, url.intensity);
    }

    @Test
    public void decodeRejectsInvalidInputsAndCapsAtFiveStops() {
        assertNull(CustomTheme.decode(null));
        assertNull(CustomTheme.decode(""));
        assertNull(CustomTheme.decode("not a theme"));
        assertNull(CustomTheme.decode("D:ZZZZZZ@90%50"));

        CustomTheme capped = CustomTheme.decode("D:111111,222222,333333,444444,555555,666666@750%150");
        assertNotNull(capped);
        assertEquals(CustomTheme.MAX_STOPS, capped.colors.length);
        assertEquals(30f, capped.angle, 0.01f);
        assertEquals(100, capped.intensity);
    }

    @Test
    public void singleColorThemeDuplicatesStopsForGradientRendering() {
        CustomTheme single = new CustomTheme(false, new int[] {0xFF5865F2}, 90f, 50);
        GradientTheme gradient = single.toGradientTheme(0);
        assertArrayEquals(new int[] {0xFF5865F2, 0xFF5865F2}, gradient.colors);
        assertArrayEquals(new float[] {0f, 1f}, gradient.positions, 0.001f);
    }

    @Test
    public void scrimIntensityMatchesDiscordAtMidpointAndZeroAtMaxLight() {
        CustomTheme darkMid = new CustomTheme(false, new int[] {0xFF5865F2}, 135f, 50);
        assertEquals(0.64f, darkMid.getScrimOpacity(0f), 0.001f);

        CustomTheme lightMid = new CustomTheme(true, new int[] {0xFFEFAAB3}, 135f, 50);
        assertEquals(0.76f, lightMid.getScrimOpacity(0f), 0.001f);

        CustomTheme lightFull = new CustomTheme(true, new int[] {0xFFEFAAB3}, 135f, 100);
        assertEquals(0f, lightFull.getScrimOpacity(0f), 0.001f);
    }

    @Test
    public void paletteDerivesDistinctDarkAndLightColors() {
        Palette dark = new CustomTheme(false, new int[] {0xFF48288C, 0xFFDB7F4B}, 141f, 50).palette();
        Palette light = new CustomTheme(true, new int[] {0xFFEFAAB3, 0xFFA6DAA2}, 38f, 50).palette();

        assertTrue(Color.red(dark.background) < 40 && Color.green(dark.background) < 40 && Color.blue(dark.background) < 40);
        assertTrue(Color.red(light.background) > 200 && Color.green(light.background) > 200 && Color.blue(light.background) > 200);
        assertEquals(0xFF000000, dark.accent & 0xFF000000);
        assertEquals(0xFF000000, light.accent & 0xFF000000);
    }

    @Test
    public void mainUiDataPersistsCustomThemeCode() {
        MainUIData.resetInstanceForTesting();
        MainUIData ui = MainUIData.instance(RuntimeEnvironment.getApplication());
        assertFalse(ui.hasCustomTheme());

        assertTrue(ui.applyCustomThemeCode("L:FF9A9E,FAD0C4@45%85"));
        ShadowLooper.shadowMainLooper().idle();
        assertTrue(ui.hasCustomTheme());
        assertEquals(CustomTheme.CUSTOM_SCHEME_ID, ui.getColorScheme().id);
        assertEquals("L:FF9A9E,FAD0C4@45%85", ui.getCustomTheme().encode());

        MainUIData.resetInstanceForTesting();
        MainUIData reloaded = MainUIData.instance(RuntimeEnvironment.getApplication());
        assertTrue(reloaded.hasCustomTheme());
        assertEquals(CustomTheme.CUSTOM_SCHEME_ID, reloaded.getColorScheme().id);
        assertEquals("L:FF9A9E,FAD0C4@45%85", reloaded.getCustomTheme().encode());
    }

    @Test
    public void surpriseMeGeneratesValidHarmoniousThemePreservingMode() {
        Random rng = new Random(42L);
        for (boolean light : new boolean[] {false, true}) {
            CustomTheme random = CustomTheme.surpriseMe(light, rng);
            assertEquals(light, random.light);
            assertTrue(random.colors.length >= 2 && random.colors.length <= 4);
            assertEquals(0, Math.round(random.angle) % 15);
            assertTrue(random.intensity >= 35 && random.intensity <= 85);

            CustomTheme roundTrip = CustomTheme.decode(random.encode());
            assertNotNull(roundTrip);
            assertArrayEquals(random.colors, roundTrip.colors);
        }
    }
}
