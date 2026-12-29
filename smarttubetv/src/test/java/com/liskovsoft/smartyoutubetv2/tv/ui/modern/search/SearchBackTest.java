package com.liskovsoft.smartyoutubetv2.tv.ui.modern.search;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Back on the search page: from the results and the suggestions to the search field, from the field, the mic or the filters out of
 * the page (see ModernSearchFragment.onBackPressed)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SearchBackTest {
    private View mField;
    private View mMic;
    private LinearLayout mSuggestions;
    private View mSuggestion;
    private FrameLayout mResults;
    private View mCard;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        FrameLayout page = new FrameLayout(context);

        // As modern_search: the mic and the field in the box on top, the suggestions below, then the results
        LinearLayout box = new LinearLayout(context);
        mMic = new View(context);
        mField = new EditText(context);
        box.addView(mMic);
        box.addView(mField);
        page.addView(box);

        mSuggestions = new LinearLayout(context);
        mSuggestion = new View(context);
        mSuggestions.addView(mSuggestion);
        page.addView(mSuggestions);

        // A card in a shelf, a few levels into the results
        mResults = new FrameLayout(context);
        FrameLayout shelf = new FrameLayout(context);
        mCard = new View(context);
        shelf.addView(mCard);
        mResults.addView(shelf);
        page.addView(mResults);
    }

    @Test
    public void cardOfTheResultsGoesBackToTheField() {
        assertTrue(ModernSearchFragment.isBackToField(mCard, mResults, mSuggestions));
    }

    @Test
    public void suggestionGoesBackToTheField() {
        assertTrue(ModernSearchFragment.isBackToField(mSuggestion, mResults, mSuggestions));
    }

    @Test
    public void fieldLeavesThePage() {
        assertFalse(ModernSearchFragment.isBackToField(mField, mResults, mSuggestions));
    }

    @Test
    public void micLeavesThePage() {
        assertFalse(ModernSearchFragment.isBackToField(mMic, mResults, mSuggestions));
    }

    @Test
    public void nothingFocusedLeavesThePage() {
        assertFalse(ModernSearchFragment.isBackToField(null, mResults, mSuggestions));
    }
}
