package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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

    /**
     * A short hex color that's all digits is a color, not the intensity: the #hex,#hex the dialog's hint offers
     */
    @Test
    public void decodeKeepsAllDigitShortHexAsColor() {
        CustomTheme twoShort = CustomTheme.decode("#fff,#000");
        assertNotNull(twoShort);
        assertArrayEquals(new int[] {0xFFFFFFFF, 0xFF000000}, twoShort.colors);
        assertEquals(CustomTheme.DEFAULT_INTENSITY, twoShort.intensity);

        CustomTheme mixed = CustomTheme.decode("#5865F2, #123");
        assertNotNull(mixed);
        assertArrayEquals(new int[] {0xFF5865F2, 0xFF112233}, mixed.colors);
        assertEquals(CustomTheme.DEFAULT_INTENSITY, mixed.intensity);

        CustomTheme withIntensity = CustomTheme.decode("#fff,#000@90%30");
        assertNotNull(withIntensity);
        assertArrayEquals(new int[] {0xFFFFFFFF, 0xFF000000}, withIntensity.colors);
        assertEquals(90f, withIntensity.angle, 0.01f);
        assertEquals(30, withIntensity.intensity);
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

    /**
     * At 50%, each layer's scrim is the presets' (ModernColorScheme.Layer), exactly: behind the screens (0.64 black, 0.76 white)
     * and the side menu (0.56 black, 0.4875 white). Elsewhere, moved as the one behind the screens is.
     */
    @Test
    public void scrimIsThePresetsAtMidpointMovedByTheIntensity() {
        CustomTheme darkMid = new CustomTheme(false, new int[] {0xFF5865F2}, 135f, 50);
        assertEquals(0.64f, darkMid.getScrimOpacity(0.64f), 0f);
        assertEquals(0.56f, darkMid.getScrimOpacity(0.56f), 0f);

        CustomTheme lightMid = new CustomTheme(true, new int[] {0xFFEFAAB3}, 135f, 50);
        assertEquals(0.76f, lightMid.getScrimOpacity(0.76f), 0f);
        assertEquals(0.4875f, lightMid.getScrimOpacity(0.4875f), 0f);
        assertEquals(0.9f, lightMid.getScrimOpacity(0.9f), 0f);

        // 30%: 0.724 black behind the screens, 0.084 more than at 50%
        CustomTheme darkLow = new CustomTheme(false, new int[] {0xFF5865F2}, 135f, 30);
        assertEquals(0.724f, darkLow.getScrimOpacity(0.64f), 0.001f);
        assertEquals(0.644f, darkLow.getScrimOpacity(0.56f), 0.001f);

        // 100% light: the bare gradient
        CustomTheme lightFull = new CustomTheme(true, new int[] {0xFFEFAAB3}, 135f, 100);
        assertEquals(0f, lightFull.getScrimOpacity(0.76f), 0.001f);
        assertEquals(0f, lightFull.getScrimOpacity(0.4875f), 0.001f);
    }

    /**
     * A scheme in its code: its angle to 2 decimals, its stops those of its colors, the theme decoded the one encoded, in the
     * scheme's colors
     */
    @Test
    public void codeKeepsTheStopsAndTheAngleOfEachScheme() {
        GradientTheme sunset = GradientThemes.find(20);
        CustomTheme sunsetTheme = new CustomTheme(sunset.light, sunset.colors, sunset.positions, sunset.angle, 50);
        assertEquals("D:48288C,DB7F4B@141.68%50", sunsetTheme.encode());

        for (GradientTheme scheme : GradientThemes.getAll()) {
            CustomTheme theme = new CustomTheme(scheme.light, scheme.colors, scheme.positions, scheme.angle,
                    CustomTheme.DEFAULT_INTENSITY);
            String code = theme.encode();
            CustomTheme decoded = CustomTheme.decode(code);

            assertNotNull(code, decoded);
            assertEquals(code, theme, decoded);
            assertEquals(code, scheme.angle, decoded.angle, 0f);
            assertArrayEquals(code, scheme.positions, decoded.toGradientTheme(0).positions, 0.0001f);
            assertSame(code, scheme, decoded.preset());
        }
    }

    /**
     * A code without stops has the scheme's in a scheme's colors (as one saved before they were kept), else they're spread evenly;
     * the code has them when they're not those
     */
    @Test
    public void codeHasTheStopsThatAreNotItsColors() {
        GradientTheme sunset = GradientThemes.find(20);

        CustomTheme saved = CustomTheme.decode("D:48288C,DB7F4B@142%50");
        assertNotNull(saved);
        assertArrayEquals(sunset.positions, saved.positions, 0f);
        assertSame(sunset, saved.preset());

        // Recolored: its stops in its code
        CustomTheme recolored = saved.withColors(new int[] {0xFF48288C, 0xFFDB7F4C});
        assertEquals("D:48288C:27.57,DB7F4C:71.25@142%50", recolored.encode());
        assertEquals(recolored, CustomTheme.decode(recolored.encode()));

        // In Sunset's colors spread evenly: written, or they'd be Sunset's
        CustomTheme even = new CustomTheme(false, sunset.colors, 90f, 50);
        assertEquals("D:48288C:0,DB7F4B:100@90%50", even.encode());
        assertEquals(even, CustomTheme.decode(even.encode()));

        // Of the other tone: not Sunset's
        CustomTheme light = CustomTheme.decode("L:48288C,DB7F4B@142%50");
        assertNotNull(light);
        assertNull(light.positions);
    }

    /**
     * Electric Blue Gradient is the custom theme it was made from (Electric Blue's shelf, background and accent): that theme is
     * the scheme now, and its code stays the one saved
     */
    @Test
    public void electricBlueGradientIsTheCustomThemeItWasMadeFrom() {
        GradientTheme scheme = GradientThemes.find(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE_GRADIENT);
        assertNotNull(scheme);
        assertFalse(scheme.light);
        assertEquals(135f, scheme.angle, 0f);
        assertArrayEquals(new int[] {0xFF060F30, 0xFF0B2862, 0xFF025DEE}, scheme.colors);
        assertArrayEquals(new float[] {0f, 0.5f, 1f}, scheme.positions, 0f);

        CustomTheme saved = CustomTheme.decode("D:060F30,0B2862,025DEE@135%50");
        assertNotNull(saved);
        assertSame(scheme, saved.preset());
        assertEquals("D:060F30,0B2862,025DEE@135%50", saved.encode());
    }

    /**
     * The stops stay while there are as many colors, are spread evenly again when there are more or fewer; spread evenly, the
     * code has none
     */
    @Test
    public void stopsStayWhileThereAreAsManyColors() {
        CustomTheme theme = new CustomTheme(false, new int[] {0xFF48288C, 0xFFDB7F4B}, new float[] {0.2757f, 0.7125f}, 141.68f, 50);
        assertArrayEquals(new float[] {0.2757f, 0.7125f}, theme.withColors(new int[] {0xFF112233, 0xFF445566}).positions, 0f);
        assertArrayEquals(new float[] {0.2757f, 0.7125f}, theme.withAngle(90f).withIntensity(70).withLight(true).positions, 0f);
        assertNull(theme.withColors(new int[] {0xFF112233, 0xFF445566, 0xFF778899}).positions);
        assertNull(theme.withColors(new int[] {0xFF112233}).positions);

        CustomTheme even = new CustomTheme(false, new int[] {0xFF112233, 0xFF445566, 0xFF778899}, new float[] {0f, 0.5f, 1f}, 90f, 50);
        assertNull(even.positions);
        assertEquals("D:112233,445566,778899@90%50", even.encode());

        // Where the gradient takes them: from 0 to 1, none before the one before it
        CustomTheme unordered = CustomTheme.decode("D:112233:60,445566:20,778899:150");
        assertNotNull(unordered);
        assertArrayEquals(new float[] {0.6f, 0.6f, 1f}, unordered.positions, 0.0001f);

        // A stop for each color, or none
        CustomTheme partial = CustomTheme.decode("D:112233:10,445566");
        assertNotNull(partial);
        assertNull(partial.positions);
    }

    /**
     * In a scheme's colors and tone, the scheme (its picture too, whatever the angle and intensity); recolored or of the other
     * tone, none
     */
    @Test
    public void themeInASchemesColorsIsTheScheme() {
        GradientTheme moon = GradientThemes.find(35);
        CustomTheme theme = new CustomTheme(false, moon.colors, 90f, 80);
        assertSame(moon, theme.preset());
        assertEquals(moon.imageResId, theme.toGradientTheme(0).imageResId);

        assertNull(theme.withLight(true).preset());
        assertEquals(0, theme.withLight(true).toGradientTheme(0).imageResId);
        assertNull(theme.withColors(new int[] {0xFF8C909C, 0xFF2E3039}).preset());
        assertSame(moon, theme.withLight(true).withLight(false).preset());
    }

    /**
     * Flat: its background, side menu and accent as they are, nothing else in its code (DF/LF); turned into a gradient, the same
     * colors; a flat code without its 3 colors, or with stops, is no code
     */
    @Test
    public void flatThemeCodes() {
        CustomTheme electricBlue = CustomTheme.flat(false, new int[] {0xFF131313, 0xFF0B2862, 0xFF025DEE}, 135f, 50);
        assertEquals("DF:131313,0B2862,025DEE", electricBlue.encode());
        assertEquals(electricBlue, CustomTheme.decode(electricBlue.encode()));
        assertEquals("LF:131313,0B2862,025DEE", electricBlue.withLight(true).encode());
        assertNull(electricBlue.preset());
        assertArrayEquals(new int[] {0xFF131313, 0xFF131313}, electricBlue.toGradientTheme(0).colors);

        CustomTheme gradient = electricBlue.withFlat(false, electricBlue.colors);
        assertFalse(gradient.flat);
        assertNotEquals(electricBlue, gradient);
        assertEquals("D:131313,0B2862,025DEE@135%50", gradient.encode());

        CustomTheme light = CustomTheme.decode("lf:fff,eee,123456");
        assertNotNull(light);
        assertTrue(light.flat);
        assertTrue(light.light);
        assertNull(CustomTheme.decode("DF:131313,0B2862"));
        assertNull(CustomTheme.decode("DF:131313:10,0B2862:50,025DEE:90"));

        // A color starting with DF is a color, not the mode
        CustomTheme notFlat = CustomTheme.decode("DFDFDF,000000");
        assertNotNull(notFlat);
        assertFalse(notFlat.flat);
    }

    @Test
    public void themesWithTheSameLookAreEqual() {
        CustomTheme theme = new CustomTheme(true, new int[] {0xFF5865F2, 0xFFEB459E}, new float[] {0.1f, 0.8f}, 45f, 60);
        assertEquals(theme, new CustomTheme(true, new int[] {0xFF5865F2, 0xFFEB459E}, new float[] {0.1f, 0.8f}, 405f, 60));
        assertEquals(theme.hashCode(), new CustomTheme(true, new int[] {0xFF5865F2, 0xFFEB459E}, new float[] {0.1f, 0.8f}, 45f, 60).hashCode());
        assertNotEquals(theme, theme.withLight(false));
        assertNotEquals(theme, theme.withIntensity(61));
        assertNotEquals(theme, theme.withAngle(46f));
        assertNotEquals(theme, theme.withColors(new int[] {0xFF5865F2, 0xFFEB459F}));
        assertNotEquals(theme, new CustomTheme(true, new int[] {0xFF5865F2, 0xFFEB459E}, 45f, 60));
    }

    /**
     * The colors are picked by the hues of the gradient's ends (see modern_schemes_custom.xml): a dark theme's background from
     * the darker end, its accent and rail from the lighter one; a light theme the other way round; a grey end takes the other
     * end's hue, grey ends none
     */
    @Test
    public void hueStepsFollowTheEndsOfTheGradient() {
        // #48288C: 259.2 degrees, #DB7F4B (the lighter): 21.7
        CustomTheme dark = new CustomTheme(false, new int[] {0xFF48288C, 0xFFDB7F4B}, 141f, 50);
        assertEquals(26, dark.backgroundHueStep());
        assertEquals(2, dark.accentHueStep());
        assertEquals(0xFFDB7F4B, dark.brandStop());

        // #EFAAB3: 352.2 degrees (35, the step of 350), #A6DAA2 (the lighter): 115.7
        CustomTheme light = new CustomTheme(true, new int[] {0xFFEFAAB3, 0xFFA6DAA2}, 38f, 50);
        assertEquals(12, light.backgroundHueStep());
        assertEquals(35, light.accentHueStep());
        assertEquals(0xFFA6DAA2, light.brandStop());

        CustomTheme grey = new CustomTheme(false, new int[] {0xFF808080, 0xFF202020}, 90f, 50);
        assertEquals(CustomTheme.GREY, grey.backgroundHueStep());
        assertEquals(CustomTheme.GREY, grey.accentHueStep());

        // #2ECC71: 145.4 degrees, for the grey darker end too
        CustomTheme oneGrey = new CustomTheme(false, new int[] {0xFF202020, 0xFF2ECC71}, 90f, 50);
        assertEquals(15, oneGrey.backgroundHueStep());
        assertEquals(15, oneGrey.accentHueStep());

        // A light theme whose lighter end is white: #3A7CA1 (201.6 degrees) for all, the rail too
        CustomTheme whiteEnd = new CustomTheme(true, new int[] {0xFFFFFFFF, 0xFF3A7CA1}, 90f, 50);
        assertEquals(20, whiteEnd.backgroundHueStep());
        assertEquals(20, whiteEnd.accentHueStep());
        assertEquals(0xFF3A7CA1, whiteEnd.brandStop());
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
            assertTrue(random.intensity >= 35 && random.intensity <= 50);

            CustomTheme roundTrip = CustomTheme.decode(random.encode());
            assertNotNull(roundTrip);
            assertArrayEquals(random.colors, roundTrip.colors);
        }
    }

    /**
     * Surprise Me never makes a theme its text can't be read on: over each of its colors, under the thinnest scrim text is drawn
     * on (the side menu's, ModernColorScheme.Layer.HIGHER: the presets' 0.56 black, 0.4875 white at 50%), the text keeps 4.5:1
     * and the secondary text 3:1
     */
    @Test
    public void surpriseMeKeepsTheTextReadable() {
        Random rng = new Random(7L);

        for (int round = 0; round < 500; round++) {
            boolean light = round % 2 == 0;
            CustomTheme random = CustomTheme.surpriseMe(light, rng);
            int scrim = ColorUtils.setAlphaComponent(light ? Color.WHITE : Color.BLACK,
                    Math.round(255 * random.getScrimOpacity(light ? 0.4875f : 0.56f)));
            int primary = light ? 0xFF0F0F0F : 0xFFF1F1F1;
            int secondary = light ? 0xFF525252 : 0xFFAAAAAA;

            for (int color : random.colors) {
                int background = ColorUtils.compositeColors(scrim, color);
                String name = random.encode() + " at " + String.format("#%06X", color & 0xFFFFFF);
                assertTrue(name, ColorUtils.calculateContrast(primary, background) >= 4.5);
                assertTrue(name, ColorUtils.calculateContrast(secondary, background) >= 3);
            }
        }
    }
}
