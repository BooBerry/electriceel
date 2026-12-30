package com.liskovsoft.smartyoutubetv2.tv.ui.playback;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.liskovsoft.mediaserviceinterfaces.data.InfoCardItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.ChatReceiverImpl;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.chat.LiveChatView;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.infocard.InfoCardView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Proxy;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * What the player shows in its corners: the clocks, the info card and the live chat, on the side the video's title isn't on (the left in
 * a right-to-left language), none over another
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-xhdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PlayerCornersTest {
    private static final int WIDTH = 1920;
    private Locale mLocale;
    private View mRoot;
    private ViewGroup mCorner;
    private InfoCardView mInfoCard;
    private LiveChatView mChat;

    @Before
    public void setUp() {
        mLocale = Locale.getDefault();
    }

    @After
    public void tearDown() {
        Locale.setDefault(mLocale);
    }

    @Test
    public void clocks_topRight() {
        create("");

        assertEquals(WIDTH, mCorner.getRight());
        assertEquals(0, mCorner.getTop());
        assertSameEnd(false);
    }

    @Test
    public void clocks_topLeftInArabic() {
        create("+ar");

        assertEquals(0, mCorner.getLeft());
        assertEquals(0, mCorner.getTop());
        assertSameEnd(true);
    }

    @Test
    public void infoCard_mirrored() {
        create("");
        View card = showInfoCard();
        int margin = WIDTH - card.getRight();
        int top = card.getTop();
        assertEquals(mCorner.getBottom(), top);

        create("+ar");
        card = showInfoCard();
        assertEquals(margin, card.getLeft());
        assertEquals(top, card.getTop());
    }

    /**
     * The chat's oldest message isn't under the clocks
     */
    @Test
    public void chat_belowTheClocks() {
        for (String language : new String[] {"", "+ar"}) {
            create(language);
            View wrapper = (View) mChat.getParent();

            assertEquals(language.isEmpty() ? WIDTH : wrapper.getWidth(), wrapper.getRight());
            assertEquals(mCorner.getBottom(), mChat.getTop());
            assertEquals(wrapper.getHeight(), mChat.getBottom());

            showClocks(View.GONE);
            assertEquals(0, mChat.getTop());
        }
    }

    /**
     * On the other side, chosen by the user: nothing is there
     */
    @Test
    public void chatOnTheOtherSide_fromTheTop() {
        create("");
        PlayerTweaksData data = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());

        try {
            data.setChatPlacedLeft(true);
            mChat.setChatReceiver(new ChatReceiverImpl()); // opened: moved there
            showClocks(View.GONE);
            showClocks(View.VISIBLE);

            assertEquals(0, mChat.getTop());
        } finally {
            data.setChatPlacedLeft(false);
        }
    }

    private void create(String language) {
        RuntimeEnvironment.setQualifiers(language.isEmpty() ? "+en-ldltr" : language + "-ldrtl");
        Locale.setDefault(new Locale(language.isEmpty() ? "en" : language.substring(1)));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Modern_Player);
        FrameLayout parent = new FrameLayout(activity);
        activity.setContentView(parent);
        mRoot = LayoutInflater.from(activity).inflate(R.layout.lb_playback_fragment, parent, false);
        parent.addView(mRoot, new FrameLayout.LayoutParams(WIDTH, 1080));
        mCorner = mRoot.findViewById(R.id.player_overlay_wrapper);
        mInfoCard = mRoot.findViewById(R.id.info_card);
        mInfoCard.setCornerView(mCorner);
        mInfoCard.setVisibility(View.VISIBLE);
        mChat = mRoot.findViewById(R.id.live_chat);
        mChat.setCornerView(mCorner);
        mChat.setVisibility(View.VISIBLE);
        showClocks(View.VISIBLE);
    }

    private void showClocks(int visibility) {
        TextView clock = mRoot.findViewById(R.id.global_time);
        TextView ending = mRoot.findViewById(R.id.global_ending_time);
        clock.setVisibility(visibility);
        ending.setVisibility(visibility);
        // After they're shown: they set their own text then
        clock.setText("11:03 AM");
        ending.setText("12:15");
        shadowOf(Looper.getMainLooper()).idle();
    }

    /**
     * Both lines at the edge of the screen, as wide as they are
     */
    private void assertSameEnd(boolean isLeft) {
        // The box of the clock and the date (fork)
        View clock = (View) mRoot.findViewById(R.id.global_time).getParent();
        View ending = mRoot.findViewById(R.id.global_ending_time);

        assertTrue(clock.getWidth() > 0 && ending.getWidth() > 0);

        if (isLeft) {
            assertEquals(mCorner.getPaddingLeft(), clock.getLeft());
            assertEquals(clock.getLeft(), ending.getLeft());
        } else {
            assertEquals(mCorner.getWidth() - mCorner.getPaddingRight(), clock.getRight());
            assertEquals(clock.getRight(), ending.getRight());
        }
    }

    private View showInfoCard() {
        mInfoCard.setItem((InfoCardItem) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] {InfoCardItem.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getTeaser":
                    return "Teaser";
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return 1;
                case "getType":
                    return InfoCardItem.TYPE_VIDEO;
                default:
                    return null;
            }
        }));
        shadowOf(Looper.getMainLooper()).idle();

        return mInfoCard.getChildAt(0);
    }
}
