package org.cygnusx1.electriceel.baselineprofile;

import androidx.benchmark.macro.ArtMetric;
import androidx.benchmark.macro.BaselineProfileMode;
import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.StartupMode;
import androidx.benchmark.macro.StartupTimingMetric;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

import kotlin.Unit;

/**
 * The cold start with no compilation (a fresh install before Android's background dexopt) against the start with the baseline
 * profile compiled: the time to the first frame, and the runtime's work on the app's code (JIT compiles, class verification), which
 * the profile does at install instead.
 *
 *   ANDROID_SERIAL=emulator-5554 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
 */
@RunWith(AndroidJUnit4.class)
public class StartupBenchmark {
    private static final int ITERATIONS = 10;

    @Rule
    public MacrobenchmarkRule rule = new MacrobenchmarkRule();

    @Test
    public void startupNoCompilation() {
        startup(new CompilationMode.None());
    }

    @Test
    public void startupBaselineProfile() {
        startup(new CompilationMode.Partial(BaselineProfileMode.Require));
    }

    private void startup(CompilationMode compilationMode) {
        rule.measureRepeated(
                AppJourneys.targetPackage(),
                Arrays.asList(new StartupTimingMetric(), new ArtMetric()),
                compilationMode,
                StartupMode.COLD,
                ITERATIONS,
                scope -> {
                    scope.pressHome();
                    return Unit.INSTANCE;
                },
                scope -> {
                    AppJourneys.startToHome(scope);
                    return Unit.INSTANCE;
                });
    }
}
