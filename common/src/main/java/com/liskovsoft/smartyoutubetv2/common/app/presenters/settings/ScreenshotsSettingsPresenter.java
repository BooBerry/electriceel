package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;

import androidx.annotation.Nullable;

import com.liskovsoft.googleapi.oauth2.impl.GoogleSignInService;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.GoogleSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.prefs.ScreenshotsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase;
import com.liskovsoft.smartyoutubetv2.common.screenshots.PicturesFolder;
import com.liskovsoft.smartyoutubetv2.common.screenshots.Screenshots;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import io.reactivex.disposables.Disposable;

/**
 * Settings → System → Screenshots: where a screenshot goes (Back and Up at once, on any screen, see ScreenshotChord), the screenshots
 * in Pictures to upload, and the uploads, as QR codes of their links to open on a phone.
 */
public class ScreenshotsSettingsPresenter extends BasePresenter<Void> {
    /**
     * Of the panel and of the dialogs opened over it
     */
    private static final int SCREENSHOTS_ID = 155;
    private static Disposable sListAction;
    private static Disposable sDeleteAction;
    /**
     * Of the Uploads list shown last: held, as the data holds its listener weakly (see onUploadsChanged)
     */
    @SuppressLint("StaticFieldLeak")
    private static ScreenshotsSettingsPresenter sUploadsPresenter;
    private final ScreenshotsData mData;
    private final DataChangeBase.OnDataChange mOnUploadsChanged = this::onUploadsChanged;
    /**
     * The Uploads list shown, and the links in it
     */
    @Nullable
    private OptionCategory mShownUploads;
    @Nullable
    private List<String> mShownLinks;

    private ScreenshotsSettingsPresenter(Context context) {
        super(context);
        mData = ScreenshotsData.instance(context);
    }

    public static ScreenshotsSettingsPresenter instance(Context context) {
        return new ScreenshotsSettingsPresenter(context);
    }

    public void show() {
        show(false);
    }

    /**
     * @param replace built again after a delete: in place of the dialogs shown
     */
    private void show(boolean replace) {
        Context context = getContext();

        if (context == null) {
            return;
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        appendRows(dialog);
        dialog.enableReplace(replace);
        dialog.setId(SCREENSHOTS_ID);

        if (replace) {
            // Built again: titled as the System card opens it, "System - Screenshots" (see SettingsCardsFragment)
            dialog.setTitlePrefix(context.getString(R.string.settings_system));
            dialog.enableNestedTitles(true);
        }

        dialog.showDialog(context.getString(R.string.screenshots));

        if (replace) {
            // Only this panel
            dialog.setTitlePrefix(null);
            dialog.enableNestedTitles(false);
        }
    }

    /**
     * The rows of the panel, from an instance that isn't held (see SettingsPanel)
     */
    public static void appendRows(Context context, SettingsRows rows) {
        new ScreenshotsSettingsPresenter(context).appendRows(rows);
    }

    private void appendRows(SettingsRows rows) {
        appendDestination(rows);
        appendUploadButton(rows);
        // Last: there only with uploads, it moves no other row
        appendUploadsButton(rows);
    }

    private void appendDestination(SettingsRows rows) {
        Context context = getContext();
        List<OptionItem> options = new ArrayList<>();
        boolean isImgurAvailable = Screenshots.isImgurAvailable(context);
        int destination = mData.getDestination();

        if (destination == ScreenshotsData.DESTINATION_IMGUR && !isImgurAvailable) {
            // Saved to Pictures meanwhile (see Screenshots#deliver)
            destination = ScreenshotsData.DESTINATION_PICTURES;
        }

        // Local: on this device. Remote: a service, the user copies it on from there.
        options.add(newLabel(context.getString(R.string.screenshots_local)));
        options.add(UiOptionItem.from(context.getString(R.string.screenshots_pictures),
                context.getString(R.string.screenshots_pictures_desc, PicturesFolder.getPath(context)),
                option -> mData.setDestination(ScreenshotsData.DESTINATION_PICTURES),
                destination == ScreenshotsData.DESTINATION_PICTURES));
        // After a line, as the sections of Home rows (see MainUISettingsPresenter#appendHomeRowsSection)
        OptionItem separator = UiOptionItem.from("");
        separator.setSeparator(true);
        options.add(separator);
        options.add(newLabel(context.getString(R.string.screenshots_remote)));
        options.add(UiOptionItem.from(context.getString(R.string.screenshots_google_drive),
                context.getString(R.string.screenshots_google_drive_desc, Screenshots.getDrivePath(context)),
                option -> {
                    mData.setDestination(ScreenshotsData.DESTINATION_GOOGLE_DRIVE);

                    // Signed in now rather than at the first screenshot
                    if (!GoogleSignInService.instance().isSigned()) {
                        GoogleSignInPresenter.instance(context).start();
                    }
                },
                destination == ScreenshotsData.DESTINATION_GOOGLE_DRIVE));

        if (isImgurAvailable) {
            options.add(UiOptionItem.from(context.getString(R.string.screenshots_imgur), context.getString(R.string.screenshots_imgur_desc),
                    option -> mData.setDestination(ScreenshotsData.DESTINATION_IMGUR),
                    destination == ScreenshotsData.DESTINATION_IMGUR));
        }

        rows.appendRadioCategory(context.getString(R.string.screenshots_save_to), options);
    }

    /**
     * The title of the choices below it: no radio button, never focused or chosen
     */
    private static OptionItem newLabel(String title) {
        OptionItem label = UiOptionItem.from(title);
        label.setLabel(true);
        return label;
    }

    private void appendUploadButton(SettingsRows rows) {
        Context context = getContext();

        rows.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(context.getString(R.string.screenshots_upload),
                context.getString(R.string.screenshots_upload_desc, PicturesFolder.getPath(context)),
                option -> showShots())));
    }

    private void appendUploadsButton(SettingsRows rows) {
        Context context = getContext();

        if (mData.getUploads().isEmpty()) {
            return;
        }

        rows.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(context.getString(R.string.screenshots_uploads),
                context.getString(R.string.screenshots_uploads_desc),
                option -> showUploads())));
    }

    /**
     * The screenshots in Pictures. Android 7-9 asks for the storage permission first.
     */
    private void showShots() {
        Context context = getContext();

        if (context == null) {
            return;
        }

        if (!PicturesFolder.needsPermission(context)) {
            loadShots();
            return;
        }

        MotherActivity activity = Screenshots.findActivity(context);

        if (activity == null) {
            return;
        }

        activity.addOnPermissions((requestCode, permissions, grantResults) -> {
            if (requestCode == PermissionHelpers.REQUEST_EXTERNAL_STORAGE && grantResults.length >= 1
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                loadShots();
            }
        });
        PermissionHelpers.verifyStoragePermissions(activity);
    }

    private void loadShots() {
        Context context = getContext();

        if (context == null || RxHelper.isAnyActionRunning(sListAction)) {
            return;
        }

        Context appContext = context.getApplicationContext();

        sListAction = RxHelper.execute(RxHelper.fromCallable(() -> PicturesFolder.list(appContext)), this::showShotList,
                error -> MessageHelpers.showLongMessage(appContext, ErrorMessages.describe(error)));
    }

    private void showShotList(List<PicturesFolder.Shot> shots) {
        Context context = getContext();

        if (context == null) {
            return;
        }

        if (shots.isEmpty()) {
            MessageHelpers.showLongMessage(context, context.getString(R.string.screenshots_none, PicturesFolder.getPath(context)));
            return;
        }

        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        List<OptionItem> items = new ArrayList<>();

        for (PicturesFolder.Shot shot : shots) {
            items.add(UiOptionItem.menu(UiOptionItem.from(shot.name, format.format(new Date(shot.timeMs)), option -> showShot(shot))));
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        dialog.appendStringsCategory(context.getString(R.string.screenshots_upload), items);
        dialog.setId(SCREENSHOTS_ID);
        dialog.showDialog(context.getString(R.string.screenshots_upload));
    }

    /**
     * Upload it, or delete it
     */
    private void showShot(PicturesFolder.Shot shot) {
        Context context = getContext();

        if (context == null) {
            return;
        }

        List<OptionItem> items = new ArrayList<>();
        items.add(UiOptionItem.from(context.getString(R.string.screenshots_upload_to,
                Screenshots.getServiceName(context, ScreenshotsData.DESTINATION_GOOGLE_DRIVE)),
                option -> upload(shot, ScreenshotsData.DESTINATION_GOOGLE_DRIVE)));

        if (Screenshots.isImgurAvailable(context)) {
            items.add(UiOptionItem.from(context.getString(R.string.screenshots_upload_to,
                    Screenshots.getServiceName(context, ScreenshotsData.DESTINATION_IMGUR)),
                    option -> upload(shot, ScreenshotsData.DESTINATION_IMGUR)));
        }

        items.add(UiOptionItem.from(context.getString(R.string.screenshots_delete),
                option -> confirm(context, context.getString(R.string.screenshots_delete_confirm, shot.name), () -> deleteShot(shot))));

        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        dialog.appendStringsCategory(shot.name, items);
        dialog.setId(SCREENSHOTS_ID);
        dialog.showDialog(shot.name);
    }

    private void upload(PicturesFolder.Shot shot, int service) {
        Context context = getContext();

        if (context == null) {
            return;
        }

        Screenshots.upload(context, shot, service, upload -> {
            // Its QR code over the dialogs it came from, not over whatever the user went on to meanwhile: the message said the link
            if (isShown()) {
                // Over the screenshot's own dialog, already titled with its name: "<name> - Imgur"
                showUpload(upload, Screenshots.getServiceName(context, upload.service));
            }
        });
    }

    /**
     * The panel or a dialog opened over it is on the screen: an answer that comes later (an upload, a delete) shows there, and opens
     * nothing once the user has left
     */
    private boolean isShown() {
        Context context = getContext();

        if (context == null) {
            return false;
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(context);

        return dialog.isDialogShown() && dialog.getId() == SCREENSHOTS_ID;
    }

    private void deleteShot(PicturesFolder.Shot shot) {
        Context context = getContext();

        if (context == null || RxHelper.isAnyActionRunning(sDeleteAction)) {
            return;
        }

        Context appContext = context.getApplicationContext();

        sDeleteAction = RxHelper.execute(RxHelper.fromCallable(() -> {
                    PicturesFolder.delete(appContext, shot);
                    return true;
                }),
                deleted -> {
                    MessageHelpers.showMessage(appContext, R.string.msg_done);

                    // Back on the panel: the list shown has it still
                    if (isShown()) {
                        show(true);
                    }
                },
                error -> MessageHelpers.showLongMessage(appContext, appContext.getString(R.string.screenshot_delete_failed,
                        ErrorMessages.describe(error))));
    }

    private void showUploads() {
        Context context = getContext();

        if (context == null) {
            return;
        }

        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        List<ScreenshotsData.Upload> uploads = mData.getUploads();
        List<OptionItem> items = new ArrayList<>();

        for (ScreenshotsData.Upload upload : uploads) {
            // The link too: the message of the upload is gone long before anyone could type it
            String description = Screenshots.getServiceName(context, upload.service) + ", " + format.format(new Date(upload.timeMs))
                    + "\n" + upload.link;
            items.add(UiOptionItem.menu(UiOptionItem.from(upload.name, description, option -> showUpload(upload, upload.name))));
        }

        OptionCategory category = OptionCategory.stringList(context.getString(R.string.screenshots_uploads), items);
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        dialog.appendCategory(category);
        dialog.setId(SCREENSHOTS_ID);
        dialog.showDialog(context.getString(R.string.screenshots_uploads));

        mShownUploads = category;
        mShownLinks = linksOf(uploads);

        if (sUploadsPresenter != this) {
            if (sUploadsPresenter != null) {
                mData.removeOnChange(sUploadsPresenter.mOnUploadsChanged);
            }

            sUploadsPresenter = this;
            mData.setOnChange(mOnUploadsChanged);
        }
    }

    /**
     * An upload made while the Uploads list is on top (e.g. a screenshot taken on it, see Screenshots#take) shows in it at once. Built
     * again over the panel built again: Back goes to the panel as before. Going back and opening it again would title it after
     * itself, "Uploads - Uploads": the back stack is popped after the next list opens.
     */
    private void onUploadsChanged() {
        Context context = getContext();

        if (context == null || mShownUploads == null || !AppDialogPresenter.instance(context).isListShown(mShownUploads)) {
            return;
        }

        List<ScreenshotsData.Upload> uploads = mData.getUploads();

        if (linksOf(uploads).equals(mShownLinks)) {
            return;
        }

        show(true);

        // None left: the panel has no Uploads row then
        if (!uploads.isEmpty()) {
            showUploads();
        }
    }

    private static List<String> linksOf(List<ScreenshotsData.Upload> uploads) {
        List<String> links = new ArrayList<>();

        for (ScreenshotsData.Upload upload : uploads) {
            links.add(upload.link);
        }

        return links;
    }

    /**
     * The QR code of its link, to open it on a phone and pass it on from there, and the link to copy. An Imgur upload can be deleted
     * from Imgur; a Google Drive one is deleted in Drive, and only taken off the list here.
     *
     * @param title its name in the list of uploads, the service's right after an upload (see upload)
     */
    private void showUpload(ScreenshotsData.Upload upload, String title) {
        Context context = getContext();

        if (context == null) {
            return;
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(context);
        // The link is the code's title too: read and typed on a computer
        dialog.appendQrCode(context.getString(R.string.screenshots_link_qr) + "\n" + upload.link, upload.link);
        // To paste into another app on this device
        dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.screenshots_copy_link),
                option -> copyLink(context, upload.link)));

        if (upload.deleteHash != null) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.screenshots_delete_from,
                    Screenshots.getServiceName(context, upload.service)),
                    option -> confirm(context, context.getString(R.string.screenshots_delete_confirm, upload.name),
                            () -> Screenshots.deleteFromImgur(context, upload, () -> onUploadRemoved(context)))));
        } else {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.screenshots_remove_from_list),
                    option -> {
                        mData.removeUpload(upload.link);
                        onUploadRemoved(context);
                    }));
        }

        // The picture in the panel, not opened as a row of its own
        dialog.enableExpandable(false);
        dialog.setId(SCREENSHOTS_ID);
        dialog.showDialog(title);
    }

    private static void copyLink(Context context, String link) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);

        if (clipboard == null) {
            return;
        }

        clipboard.setPrimaryClip(ClipData.newPlainText("screenshot_link", link));
        MessageHelpers.showMessage(context, context.getString(R.string.screenshots_link_copied, link));
    }

    /**
     * One of the panel's dialogs too: the dialog shown keeps the id of the last one opened after Back (see
     * AppDialogPresenter#getId), so without it the answer to a delete found the panel gone (see isShown) and left the list of a
     * deleted screenshot on the screen
     */
    private static void confirm(Context context, String title, Runnable onConfirm) {
        AppDialogPresenter.instance(context).setId(SCREENSHOTS_ID);
        AppDialogUtil.showConfirmationDialog(context, title, onConfirm);
    }

    private void onUploadRemoved(@Nullable Context context) {
        if (context != null) {
            MessageHelpers.showMessage(context, R.string.msg_done);
        }

        // Back on the panel: the lists shown have it still
        if (isShown()) {
            show(true);
        }
    }
}
