package org.cygnusx1.electriceel.baselineprofile;

import android.os.Build;

import androidx.benchmark.macro.ArtMetric;
import androidx.benchmark.macro.BaselineProfileMode;
import androidx.benchmark.macro.CompilationMode;
import androidx.benchmark.macro.FrameTimingMetric;
import androidx.benchmark.macro.Metric;
import androidx.benchmark.macro.StartupMode;
import androidx.benchmark.macro.junit4.MacrobenchmarkRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

import kotlin.Unit;

/**
 * Browse from a cold start, Home's rows and the rail's sections, with no compilation against the baseline profile compiled: the
 * runtime's work on the app's code (JIT compiles, class verification and loading), which the profile does at install instead, and on
 * a real device the frames' times. Not on the emulator: its traces have no RenderThread slices, which frame timing needs.
 *
 *   ANDROID_SERIAL=emulator-5554 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest \
 *       -Pandroid.testInstrumentationRunnerArguments.class=org.cygnusx1.electriceel.baselineprofile.BrowseBenchmark
 */
@RunWith(AndroidJUnit4.class)
public class BrowseBenchmark {
    private static final int ITERATIONS = 5;

    @Rule
    public MacrobenchmarkRule rule = new MacrobenchmarkRule();

    @Test
    public void browseNoCompilation() {
        browse(new CompilationMode.None());
    }

    @Test
    public void browseBaselineProfile() {
        browse(new CompilationMode.Partial(BaselineProfileMode.Require));
    }

    private void browse(CompilationMode compilationMode) {
        rule.measureRepeated(
                AppJourneys.targetPackage(),
                metrics(),
                compilationMode,
                StartupMode.COLD,
                ITERATIONS,
                scope -> {
                    scope.pressHome();
                    return Unit.INSTANCE;
                },
                scope -> {
                    AppJourneys.startToHome(scope);
                    AppJourneys.browse(scope);
                    return Unit.INSTANCE;
                });
    }

    private static List<Metric> metrics() {
        List<Metric> metrics = new ArrayList<>();
        metrics.add(new ArtMetric());

        // The emulator's goldfish (ranchu) hardware
        if (!Build.HARDWARE.equals("ranchu") && !Build.HARDWARE.equals("goldfish")) {
            metrics.add(new FrameTimingMetric());
        }

        return metrics;
    }
}
