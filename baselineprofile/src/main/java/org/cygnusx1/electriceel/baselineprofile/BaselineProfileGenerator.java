package org.cygnusx1.electriceel.baselineprofile;

import androidx.benchmark.macro.junit4.BaselineProfileRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import kotlin.Unit;

/**
 * Makes the app's baseline profile: the classes and methods run by the start, Browse, a search and a video's start, which Android then
 * compiles at install rather than as the app runs them. The result goes to smarttubetv/src/main/generated/baselineProfiles:
 *
 *   ANDROID_SERIAL=emulator-5554 ./gradlew :smarttubetv:generateBaselineProfile
 */
@RunWith(AndroidJUnit4.class)
public class BaselineProfileGenerator {
    @Rule
    public BaselineProfileRule rule = new BaselineProfileRule();

    @Test
    public void generate() {
        rule.collect(AppJourneys.targetPackage(), scope -> {
            AppJourneys.clearData(scope);
            AppJourneys.startToHome(scope);
            AppJourneys.browse(scope);
            AppJourneys.search(scope);
            AppJourneys.playVideo(scope);
            return Unit.INSTANCE;
        });
    }
}
