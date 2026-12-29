package com.liskovsoft.smartyoutubetv2.common.screenshots;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.liskovsoft.googleapi.oauth2.impl.GoogleSignInService;
import com.liskovsoft.googleapi.service.DriveService;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.GoogleSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.prefs.ScreenshotsData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.reactivex.Observable;

/**
 * Screenshots of the app (see ScreenshotChord): what's shown, saved where Settings → System → Screenshots says (see
 * ScreenshotsData): Pictures (the default), Google Drive or Imgur. From either service the user copies it wherever they like (GitHub,
 * Discord, Telegram). An upload that fails is saved to Pictures instead: the screenshot isn't lost.<br/>
 * On the main thread: the PNG is written, and uploaded, in the background.
 */
public final class Screenshots {
    private static final String TAG = Screenshots.class.getSimpleName();
    private static final String CACHE_FOLDER = "screenshots";
    private static final String DRIVE_FOLDER = "Screenshots";
    private static final String DRIVE_FILE_URL = "https://drive.google.com/file/d/%s/view";
    /**
     * A copy left in the cache (e.g. a sign-in to Drive never finished) is deleted after this
     */
    private static final long CACHE_MAX_AGE_MS = 24 * 60 * 60 * 1_000;
    /**
     * The keys again before this, while one is being captured and written, do nothing
     */
    private static final long TAKING_MAX_MS = 10_000;
    private static long sTakingSinceMs;

    /**
     * Of an upload from Settings → System → Screenshots
     */
    public interface OnUploaded {
        void onUploaded(ScreenshotsData.Upload upload);
    }

    private Screenshots() {
    }

    /**
     * What's shown now, from the screenshot keys. One at a time: the keys again while one is being taken do nothing.
     */
    public static void take(MotherActivity activity) {
        long now = SystemClock.elapsedRealtime();

        if (sTakingSinceMs != 0 && now - sTakingSinceMs < TAKING_MAX_MS) {
            return;
        }

        sTakingSinceMs = now;
        Context context = activity.getApplicationContext();

        ScreenCapture.capture((picture, error) -> {
            if (picture == null) {
                sTakingSinceMs = 0;
                MessageHelpers.showLongMessage(context, context.getString(R.string.screenshot_failed, error));
                return;
            }

            String name = newName();

            RxHelper.execute(RxHelper.fromCallable(() -> writePng(context, picture)),
                    png -> {
                        sTakingSinceMs = 0;
                        deliver(activity, context, png, name);
                    },
                    writeError -> {
                        sTakingSinceMs = 0;
                        MessageHelpers.showLongMessage(context, context.getString(R.string.screenshot_failed,
                                ErrorMessages.describe(writeError)));
                    });
        });
    }

    /**
     * A screenshot in Pictures, to the service (DESTINATION_GOOGLE_DRIVE or DESTINATION_IMGUR). It stays in Pictures.
     *
     * @param onUploaded on the main thread, once it's uploaded (not when it fails: the user is told why)
     */
    public static void upload(Context context, PicturesFolder.Shot shot, int service, OnUploaded onUploaded) {
        Context appContext = context.getApplicationContext();
        MotherActivity activity = findActivity(context);

        RxHelper.execute(RxHelper.fromCallable(() -> PicturesFolder.copyToCache(appContext, shot)),
                png -> upload(activity, appContext, png, shot.name, service, false, onUploaded),
                error -> MessageHelpers.showLongMessage(appContext, appContext.getString(R.string.screenshot_upload_failed,
                        getServiceName(appContext, service), ErrorMessages.describe(error))));
    }

    /**
     * Deleted from Imgur with its delete hash, and taken off the list. One Imgur removed already counts as deleted.
     *
     * @param onDeleted on the main thread, once it's deleted
     */
    public static void deleteFromImgur(Context context, ScreenshotsData.Upload upload, Runnable onDeleted) {
        Context appContext = context.getApplicationContext();
        String deleteHash = upload.deleteHash;

        if (deleteHash == null) {
            return;
        }

        RxHelper.execute(RxHelper.fromCallable(() -> {
                    ImgurClient.delete(appContext, deleteHash);
                    return true;
                }),
                deleted -> {
                    ScreenshotsData.instance(appContext).removeUpload(upload.link);
                    onDeleted.run();
                },
                error -> MessageHelpers.showLongMessage(appContext, appContext.getString(R.string.screenshot_delete_failed,
                        ErrorMessages.describe(error))));
    }

    /**
     * Imgur is offered only with the app's client ID (see ImgurClient#isConfigured)
     */
    public static boolean isImgurAvailable(Context context) {
        return ImgurClient.isConfigured(context);
    }

    /**
     * E.g. "Google Drive"
     */
    public static String getServiceName(Context context, int service) {
        switch (service) {
            case ScreenshotsData.DESTINATION_GOOGLE_DRIVE:
                return context.getString(R.string.screenshots_google_drive);
            case ScreenshotsData.DESTINATION_IMGUR:
                return context.getString(R.string.screenshots_imgur);
            default:
                return context.getString(R.string.screenshots_pictures);
        }
    }

    /**
     * Where they go in Drive, as the user sees it, e.g. "Electric Eel/Screenshots"
     */
    public static String getDrivePath(Context context) {
        return PicturesFolder.getFolderName(context) + "/" + DRIVE_FOLDER;
    }

    /**
     * The PNGs written before they're saved or uploaded
     */
    static File getCacheFolder(Context context) {
        File folder = new File(context.getCacheDir(), CACHE_FOLDER);
        folder.mkdirs();
        return folder;
    }

    /**
     * The screen to ask a permission on (Android 7-9's storage) or to sign in to Drive from: the one given, else the one on top
     */
    @Nullable
    public static MotherActivity findActivity(@Nullable Context context) {
        if (context instanceof MotherActivity && isUsable((MotherActivity) context)) {
            return (MotherActivity) context;
        }

        List<MotherActivity> shown = MotherActivity.getShownInstances();

        for (int i = shown.size() - 1; i >= 0; i--) {
            if (isUsable(shown.get(i))) {
                return shown.get(i);
            }
        }

        return null;
    }

    private static boolean isUsable(@Nullable MotherActivity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    /**
     * E.g. "Screenshot_20261217-210405.png", as Android names its own
     */
    private static String newName() {
        return "Screenshot_" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".png";
    }

    @WorkerThread
    private static File writePng(Context context, Bitmap picture) throws IOException {
        try {
            deleteOldCopies(context);
            // A name of its own, not the screenshot's: another taken in the same second would write over this one while it uploads
            File png = File.createTempFile("shot-", ".png", getCacheFolder(context));

            try (OutputStream out = new FileOutputStream(png)) {
                if (!picture.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IOException("Can't write the PNG");
                }
            } catch (IOException e) {
                png.delete();
                throw e;
            }

            return png;
        } finally {
            picture.recycle();
        }
    }

    private static void deleteOldCopies(Context context) {
        File[] files = getCacheFolder(context).listFiles();

        if (files == null) {
            return;
        }

        long now = System.currentTimeMillis();

        for (File file : files) {
            if (now - file.lastModified() > CACHE_MAX_AGE_MS) {
                file.delete();
            }
        }
    }

    private static void deliver(MotherActivity activity, Context context, File png, String name) {
        int destination = ScreenshotsData.instance(context).getDestination();

        if (destination == ScreenshotsData.DESTINATION_IMGUR && !ImgurClient.isConfigured(context)) {
            destination = ScreenshotsData.DESTINATION_PICTURES;
        }

        MotherActivity current = isUsable(activity) ? activity : findActivity(null);

        if (destination == ScreenshotsData.DESTINATION_PICTURES) {
            saveToPictures(current, context, png, name, null);
        } else {
            upload(current, context, png, name, destination, true, null);
        }
    }

    /**
     * @param uploadFailure the service and why the upload it was meant for failed, e.g. "Imgur: HTTP 429 (api.imgur.com)", told after
     *                      where it's saved instead; null for none
     */
    private static void saveToPictures(@Nullable MotherActivity activity, Context context, File png, String name,
                                       @Nullable String uploadFailure) {
        if (!PicturesFolder.needsPermission(context)) {
            saveToPicturesNow(context, png, name, uploadFailure);
            return;
        }

        // Android 7-9: asked first, on a screen that's still there (after an upload failed, the one the keys were pressed on may be
        // gone: a request on it never answers, and the screenshot would be lost without a word)
        activity = isUsable(activity) ? activity : findActivity(null);

        if (activity == null) {
            png.delete();
            MessageHelpers.showLongMessage(context, R.string.screenshot_not_saved_permission);
            return;
        }

        activity.addOnPermissions((requestCode, permissions, grantResults) -> {
            if (requestCode != PermissionHelpers.REQUEST_EXTERNAL_STORAGE) {
                return;
            }

            if (grantResults.length >= 1 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                saveToPicturesNow(context, png, name, uploadFailure);
            } else {
                png.delete();
                MessageHelpers.showLongMessage(context, R.string.screenshot_not_saved_permission);
            }
        });
        PermissionHelpers.verifyStoragePermissions(activity);
    }

    private static void saveToPicturesNow(Context context, File png, String name, @Nullable String uploadFailure) {
        RxHelper.execute(RxHelper.fromCallable(() -> {
                    try {
                        PicturesFolder.save(context, png, name);
                    } finally {
                        png.delete();
                    }
                    return true;
                }),
                saved -> {
                    String path = PicturesFolder.getPath(context);
                    // One sentence after the other, where it is first: with the app in the background, Android 12+ cuts a toast to
                    // two lines, and a third, where it was saved, was cut off
                    MessageHelpers.showLongMessage(context, uploadFailure != null
                            ? context.getString(R.string.screenshot_saved_upload_failed, path, uploadFailure)
                            : context.getString(R.string.screenshot_saved, path));
                },
                error -> MessageHelpers.showLongMessage(context, context.getString(R.string.screenshot_failed,
                        ErrorMessages.describe(error))));
    }

    /**
     * @param isTaken a screenshot just taken: saved to Pictures when the upload fails. Else it's one from Pictures.
     * @param onUploaded null for none
     */
    private static void upload(@Nullable MotherActivity activity, Context context, File png, String name, int service, boolean isTaken,
                               @Nullable OnUploaded onUploaded) {
        String serviceName = getServiceName(context, service);

        if (service == ScreenshotsData.DESTINATION_GOOGLE_DRIVE && !GoogleSignInService.instance().isSigned()) {
            // One just taken goes to Pictures: a sign-in screen over what the user was doing would lose it if they left it, without a
            // word. The sign-in is in Settings → System → Screenshots, as Google Drive is picked. One from Pictures signs in first, on a
            // screen that's still there.
            MotherActivity current = isTaken ? null : isUsable(activity) ? activity : findActivity(null);

            if (current == null) {
                onUploadFailed(activity, context, png, name, isTaken, serviceName, context.getString(R.string.screenshot_not_signed_in));
                return;
            }

            // Uploaded once signed in. Left (e.g. Back on the code): the copy is deleted with the old ones.
            GoogleSignInPresenter.instance(current).start(() -> upload(current, context, png, name, service, isTaken, onUploaded));
            return;
        }

        MessageHelpers.showMessage(context, context.getString(R.string.screenshot_uploading, serviceName));

        Observable<ScreenshotsData.Upload> request = service == ScreenshotsData.DESTINATION_GOOGLE_DRIVE
                ? uploadToDrive(context, png, name) : uploadToImgur(context, png, name);

        RxHelper.execute(request,
                upload -> {
                    png.delete();
                    ScreenshotsData.instance(context).addUpload(upload);
                    MessageHelpers.showLongMessage(context, context.getString(R.string.screenshot_uploaded, serviceName,
                            service == ScreenshotsData.DESTINATION_GOOGLE_DRIVE ? getDrivePath(context) : upload.link));

                    if (onUploaded != null) {
                        onUploaded.onUploaded(upload);
                    }
                },
                error -> {
                    Log.e(TAG, "Can't upload to %s: %s", serviceName, error.getMessage());
                    onUploadFailed(activity, context, png, name, isTaken, serviceName, ErrorMessages.describe(error));
                });
    }

    /**
     * @param reason e.g. "HTTP 429 (api.imgur.com)", "not signed in"
     */
    private static void onUploadFailed(@Nullable MotherActivity activity, Context context, File png, String name, boolean isTaken,
                                       String serviceName, String reason) {
        if (isTaken) {
            saveToPictures(activity, context, png, name, serviceName + ": " + reason);
        } else {
            png.delete();
            MessageHelpers.showLongMessage(context, context.getString(R.string.screenshot_upload_failed, serviceName, reason));
        }
    }

    private static Observable<ScreenshotsData.Upload> uploadToDrive(Context context, File png, String name) {
        Uri path = new Uri.Builder()
                .appendPath(PicturesFolder.getFolderName(context))
                .appendPath(DRIVE_FOLDER)
                .appendPath(name)
                .build();

        return DriveService.uploadNewFile(png, path, PicturesFolder.MIME_TYPE)
                .map(fileId -> new ScreenshotsData.Upload(ScreenshotsData.DESTINATION_GOOGLE_DRIVE, name,
                        String.format(DRIVE_FILE_URL, Uri.encode(fileId)), null, System.currentTimeMillis()));
    }

    private static Observable<ScreenshotsData.Upload> uploadToImgur(Context context, File png, String name) {
        return RxHelper.fromCallable(() -> {
            ImgurClient.Upload upload = ImgurClient.upload(context, png, name);
            return new ScreenshotsData.Upload(ScreenshotsData.DESTINATION_IMGUR, name, upload.link, upload.deleteHash,
                    System.currentTimeMillis());
        });
    }
}
