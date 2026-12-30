package com.liskovsoft.smartyoutubetv2.tv.ui.modern.channel;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The fade over the channel's art is dark behind the channel's name: on the right in a right-to-left language, the exact mirror of the
 * left-to-right one (#293)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
// The fade is drawn to read its pixels
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ModernChannelScrimTest {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final int DEFAULT = R.style.ThemeOverlay_Modern_Scheme;
    private static final int OLED = R.style.ThemeOverlay_Modern_Scheme_Oled;
    // Of the rounding of the colors, the two gradients being drawn from opposite sides
    private static final int ROUNDING = 2;

    private View mRoot;

    @Test
    public void darkBehindTheName() {
        assertDarkBehindTheName("en", DEFAULT, false);
        assertDarkBehindTheName("en", OLED, false);
    }

    @Test
    public void darkBehindTheNameInHebrew() {
        assertDarkBehindTheName("iw", DEFAULT, true);
        assertDarkBehindTheName("iw", OLED, true);
    }

    @Test
    public void darkBehindTheNameInArabic() {
        assertDarkBehindTheName("ar", DEFAULT, true);
        assertDarkBehindTheName("ar", OLED, true);
    }

    @Test
    public void rightToLeftFadeIsTheMirrorOfTheLeftToRightOne() {
        assertMirrored(DEFAULT);
        assertMirrored(OLED);
    }

    private void assertDarkBehindTheName(String language, int scheme, boolean isRight) {
        show(language, scheme);
        int name = nameCenter();
        assertEquals("The name is on the right in " + language, isRight, name > WIDTH / 2);

        // The top row: the bottom fade isn't there yet
        int[] pixels = drawScrim();
        int behindName = Color.red(pixels[name]);
        int across = Color.red(pixels[WIDTH - 1 - name]);
        assertTrue("Dark behind the name in " + language + ": " + behindName + ", across: " + across, behindName < across);

        int nameEdge = Color.red(pixels[isRight ? WIDTH - 1 : 0]);
        int otherEdge = Color.red(pixels[isRight ? 0 : WIDTH - 1]);
        assertTrue("The edge at the name is covered in " + language + ": " + nameEdge, nameEdge < 0x20);
        assertTrue("The other edge is clear in " + language + ": " + otherEdge, otherEdge > 0xF0);
    }

    private void assertMirrored(int scheme) {
        show("en", scheme);
        int[] leftToRight = drawScrim();
        show("iw", scheme);
        int[] rightToLeft = drawScrim();

        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int expected = Color.red(leftToRight[y * WIDTH + x]);
                int actual = Color.red(rightToLeft[y * WIDTH + WIDTH - 1 - x]);

                if (Math.abs(expected - actual) > ROUNDING) {
                    assertEquals("The mirror of " + x + "," + y, expected, actual);
                }
            }
        }
    }

    /**
     * The channel screen in that language and color scheme, as ModernChannelActivity themes it
     */
    private void show(String language, int scheme) {
        RuntimeEnvironment.setQualifiers("en".equals(language) ? "+en-ldltr" : "+" + language + "-ldrtl");
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern);
        activity.getTheme().applyStyle(scheme, true);
        FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        mRoot = LayoutInflater.from(activity).inflate(R.layout.modern_channel, parent, false);
        ((TextView) mRoot.findViewById(R.id.modern_channel_name)).setText("Channel");
        parent.addView(mRoot, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        shadowOf(Looper.getMainLooper()).idle();
    }

    private int nameCenter() {
        View name = mRoot.findViewById(R.id.modern_channel_name);
        assertTrue("The name is laid out", name.getWidth() > 0);
        // Not offsetDescendantRectToMyCoords: it counts the scroll of the name's own text, a million pixels in a right-to-left line
        int[] nameLocation = new int[2];
        int[] rootLocation = new int[2];
        name.getLocationInWindow(nameLocation);
        mRoot.getLocationInWindow(rootLocation);

        return nameLocation[0] - rootLocation[0] + name.getWidth() / 2;
    }

    /**
     * The fade over white art: the darker the pixel, the more of the art it covers
     */
    private int[] drawScrim() {
        View scrim = mRoot.findViewById(R.id.modern_channel_scrim);
        assertEquals("The fade covers the screen", WIDTH, scrim.getWidth());
        assertEquals("The fade covers the screen", HEIGHT, scrim.getHeight());

        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        scrim.draw(canvas);
        int[] pixels = new int[WIDTH * HEIGHT];
        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        bitmap.recycle();

        return pixels;
    }
}
