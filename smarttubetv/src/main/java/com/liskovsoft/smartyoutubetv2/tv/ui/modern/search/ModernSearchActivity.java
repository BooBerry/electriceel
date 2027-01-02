package com.liskovsoft.smartyoutubetv2.tv.ui.modern.search;

import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.FrameLayout;

import com.liskovsoft.smartyoutubetv2.common.misc.KeyTrace;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

public class ModernSearchActivity extends LeanbackActivity {
    private static final String FRAGMENT_TAG = "modern_search";
    private ModernSearchFragment mFragment;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout container = new FrameLayout(this);
        container.setId(R.id.modern_browse_container);
        setContentView(container);

        mFragment = (ModernSearchFragment) getSupportFragmentManager().findFragmentByTag(FRAGMENT_TAG);

        if (mFragment == null) {
            mFragment = new ModernSearchFragment();
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.modern_browse_container, mFragment, FRAGMENT_TAG)
                    .commitNow();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP
                && mFragment != null && mFragment.onUpKey()) {
            wakeOnKey(event);
            KeyTrace.onTaken(this, event);
            return true;
        }

        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        // From the results or the suggestions, back to the search field first (see ModernSearchFragment.onBackPressed)
        if (mFragment != null && mFragment.onBackPressed()) {
            return;
        }

        super.onBackPressed();
    }

    @Override
    protected void initTheme() {
        setTheme(R.style.Theme_Modern);
        ModernColorScheme.apply(this);
    }

    @Override
    protected boolean isSearchScreen() {
        return true;
    }

    @Override
    public void finishReally() {
        super.finishReally();
        mFragment.onFinish();
    }
}
