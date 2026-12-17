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
 * A video opened by a link from a cold start, till it plays, with no compilation against the baseline profile compiled: the player
 * screen's first frame and the runtime's work on the app's code. The time to playing is the app's own, in logcat: "VideoStart: Video
 * start <n> ms" (see VideoStarts). Each round from the data of a fresh install: no cached answers, the same start every round.
 *
 *   ANDROID_SERIAL=<device> ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest \
 *       -Pandroid.testInstrumentationRunnerArguments.class=org.cygnusx1.electriceel.baselineprofile.PlaybackBenchmark
 */
@RunWith(AndroidJUnit4.class)
public class PlaybackBenchmark {
    private static final int ITERATIONS = 5;

    @Rule
    public MacrobenchmarkRule rule = new MacrobenchmarkRule();

    @Test
    public void playbackNoCompilation() {
        playback(new CompilationMode.None());
    }

    @Test
    public void playbackBaselineProfile() {
        playback(new CompilationMode.Partial(BaselineProfileMode.Require));
    }

    private void playback(CompilationMode compilationMode) {
        rule.measureRepeated(
                AppJourneys.targetPackage(),
                Arrays.asList(new StartupTimingMetric(), new ArtMetric()),
                compilationMode,
                StartupMode.COLD,
                ITERATIONS,
                scope -> {
                    AppJourneys.clearData(scope);
                    scope.pressHome();
                    return Unit.INSTANCE;
                },
                scope -> {
                    AppJourneys.playVideo(scope);
                    return Unit.INSTANCE;
                });
    }
}
