package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.BackgroundWork;

public class RemoteControlWorker extends Worker {
    private static final String TAG = RemoteControlWorker.class.getSimpleName();

    public RemoteControlWorker(
            @NonNull Context context,
            @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        // Told while it runs, with a crash or the process's last state (see BackgroundWork)
        return BackgroundWork.run(getApplicationContext(), "RemoteControlWorker", this::initListener);
    }

    private Result initListener() {
        Log.d(TAG, "Doing some work...");

        PlaybackPresenter.instance(getApplicationContext()); // init RemoteControlListener

        return Result.success();
    }
}
