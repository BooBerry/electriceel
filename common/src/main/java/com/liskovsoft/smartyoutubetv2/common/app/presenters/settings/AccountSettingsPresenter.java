package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

import com.liskovsoft.googleapi.oauth2.impl.GoogleSignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.GoogleSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.VRSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.WebSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.GlideIconFetcher;
import com.liskovsoft.smartyoutubetv2.common.utils.PasswordDialog;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.websignin.WebSignInService;

import java.util.ArrayList;
import java.util.List;

public class AccountSettingsPresenter extends BasePresenter<Void> {
    private static final String TAG = AccountSettingsPresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static AccountSettingsPresenter sInstance;
    private final MediaServiceManager mMediaServiceManager;

    public AccountSettingsPresenter(Context context) {
        super(context);
        mMediaServiceManager = MediaServiceManager.instance();
    }

    public static AccountSettingsPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new AccountSettingsPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public void unhold() {
        sInstance = null;
    }

    public void show() {
        mMediaServiceManager.loadAccounts(this::fetchImagesAndShowDialog);
    }

    private void fetchImagesAndShowDialog(List<Account> accounts) {
        GlideIconFetcher.fetchDrawables(getContext(),
                Helpers.map(accounts, Account::getAvatarImageUrl),
                icons -> createAndShowDialog(accounts, icons));
    }

    private void createAndShowDialog(List<Account> accounts, List<Drawable> icons) {
        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(getContext());

        appendSelectAccountSection(accounts, icons, settingsPresenter);
        appendSignInButton(settingsPresenter);
        appendSignOutSection(accounts, icons, settingsPresenter);
        appendVrSignInButton(settingsPresenter);
        appendWebSignInButton(settingsPresenter);
        appendDriveSignInButton(getContext(), settingsPresenter);
        appendProtectAccountWithPassword(settingsPresenter);
        appendCopySettingsSection(accounts, icons, settingsPresenter);
        appendSelectAccountOnBoot(settingsPresenter);

        Account account = getSignInService().getSelectedAccount();
        int accountIndex = accounts != null ? accounts.indexOf(account) : -1;
        CharSequence accountIcon = accountIndex != -1 ? Utils.icon(icons.get(accountIndex)) : null;
        settingsPresenter.showDialog(account != null ? TextUtils.concat(accountIcon, " ", account.getName())
                : getContext().getString(R.string.settings_accounts), this::unhold);
    }

    private void appendSelectAccountSection(List<Account> accounts, List<Drawable> icons, AppDialogPresenter settingsPresenter) {
        if (accounts == null || accounts.isEmpty()) {
            return;
        }

        List<OptionItem> optionItems = new ArrayList<>();
        // None is the choice only without an account selected: its list's value is the account's name otherwise
        boolean isAccountSelected = false;

        for (Account account : accounts) {
            isAccountSelected |= account.isSelected();
        }

        optionItems.add(UiOptionItem.from(
                getContext().getString(R.string.dialog_account_none), optionItem -> {
                    AccountSelectionPresenter.instance(getContext()).selectAccount(null);
                    settingsPresenter.closeDialog();
                }, !isAccountSelected
        ));

        CharSequence accountName = " (" + getContext().getString(R.string.dialog_account_none) + ")";

        int index = -1;

        for (Account account : accounts) {
            index++;
            CharSequence icon = Utils.icon(icons.get(index));
            optionItems.add(UiOptionItem.from(
                    TextUtils.concat(icon, " ", getFullName(account)), option -> {
                        AccountSelectionPresenter.instance(getContext()).selectAccount(account);
                        settingsPresenter.closeDialog();
                    }, account.isSelected()
            ));

            if (account.isSelected()) {
                accountName = " (" + getSimpleName(account) + ")";
            }
        }

        String categoryTitle = getContext().getString(R.string.dialog_account_list);
        settingsPresenter.appendRadioCategory(categoryTitle, optionItems);
    }

    private void appendSignOutSection(List<Account> accounts, List<Drawable> icons, AppDialogPresenter settingsPresenter) {
        if (accounts == null || accounts.isEmpty()) {
            return;
        }

        List<OptionItem> optionItems = new ArrayList<>();

        int index = -1;

        for (Account account : accounts) {
            index++;
            CharSequence icon = Utils.icon(icons.get(index));
            optionItems.add(UiOptionItem.from(
                    TextUtils.concat(icon, " ", getFullName(account)), option ->
                        AppDialogUtil.showConfirmationDialog(
                                getContext(), getContext().getString(R.string.dialog_remove_account), () -> {
                                    removeAccount(account);
                                    settingsPresenter.closeDialog();
                                    MessageHelpers.showMessage(getContext(), R.string.msg_done);
                                })
            ));
        }

        settingsPresenter.appendStringsCategory(getContext().getString(R.string.dialog_remove_account), optionItems);
    }

    /**
     * The account in use signed in to the YouTube VR app, or not (see SignInService#vrSignInObserve): the ANDROID_VR clients go with its
     * sign-in, as they refuse the TV one's. Greyed out with no account in use: there's none to sign in.
     */
    private void appendVrSignInButton(AppDialogPresenter settingsPresenter) {
        Account account = getSignInService().getSelectedAccount();
        String title = getContext().getString(R.string.vr_sign_in);

        OptionItem item = UiOptionItem.from(account != null && account.isVrSignedIn() ? getContext().getString(R.string.vr_signed_in, title)
                : title, option -> {
            if (account == null) {
                return;
            }

            if (account.isVrSignedIn()) {
                AppDialogUtil.showConfirmationDialog(getContext(), getContext().getString(R.string.vr_sign_out), () -> {
                    getSignInService().removeVrSignIn(account);
                    settingsPresenter.closeDialog();
                    MessageHelpers.showMessage(getContext(), R.string.msg_done);
                });
            } else {
                settingsPresenter.closeDialog();
                VRSignInPresenter.instance(getContext()).start(account, () -> MessageHelpers.showMessage(getContext(), R.string.msg_done));
            }
        });
        item.setEnabled(account != null);

        settingsPresenter.appendSingleButton(item);
    }

    /**
     * The account in use signed in on YouTube's website, or not (see WebSignInService): Hype goes with that sign-in, as only the website and
     * the phone apps have it. Greyed out with no account in use: there's none to sign in.
     */
    private void appendWebSignInButton(AppDialogPresenter settingsPresenter) {
        Account account = getSignInService().getSelectedAccount();
        boolean isSignedIn = WebSignInService.isSignedIn(account);
        String title = getContext().getString(R.string.web_sign_in);

        OptionItem item = UiOptionItem.from(isSignedIn ? getContext().getString(R.string.web_signed_in, title) : title, option -> {
            if (account == null) {
                return;
            }

            if (isSignedIn) {
                AppDialogUtil.showConfirmationDialog(getContext(), getContext().getString(R.string.web_sign_out), () -> {
                    WebSignInService.signOut(account);
                    settingsPresenter.closeDialog();
                    MessageHelpers.showMessage(getContext(), R.string.msg_done);
                });
            } else {
                settingsPresenter.closeDialog();
                WebSignInPresenter.instance(getContext()).start(account, () -> MessageHelpers.showMessage(getContext(), R.string.msg_done));
            }
        });
        item.setEnabled(account != null);

        settingsPresenter.appendSingleButton(item);
    }

    /**
     * The account in use signed in to Google Drive, or not (see GoogleSignInPresenter): its backups and screenshots go to its own Drive,
     * not to another member of the household's. Greyed out with no account in use: there's none to sign in. Here, as the VR sign-in, and
     * with the Google Drive backup.
     */
    public static void appendDriveSignInButton(Context context, SettingsRows rows) {
        Account account = MediaServiceManager.instance().getSelectedAccount();
        String title = context.getString(R.string.drive_sign_in);

        OptionItem item = UiOptionItem.from(account != null && account.isDriveSignedIn() ? context.getString(R.string.drive_signed_in, title)
                : title, option -> {
            if (account == null) {
                return;
            }

            if (account.isDriveSignedIn()) {
                AppDialogUtil.showConfirmationDialog(context, context.getString(R.string.drive_sign_out), () -> {
                    GoogleSignInService.instance().removeAccount(account);
                    AppDialogPresenter.instance(context).closeDialog();
                    MessageHelpers.showMessage(context, R.string.msg_done);
                });
            } else {
                AppDialogPresenter.instance(context).closeDialog();
                GoogleSignInPresenter.instance(context).start(() -> MessageHelpers.showMessage(context, R.string.msg_done));
            }
        });
        item.setEnabled(account != null);

        rows.appendSingleButton(item);
    }

    private void appendSignInButton(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleButton(UiOptionItem.from(
                getContext().getString(R.string.dialog_add_account), option -> YTSignInPresenter.instance(getContext()).start()));
    }

    private void appendSelectAccountOnBoot(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.select_account_on_boot), optionItem -> {
            AccountsData.instance(getContext()).selectAccountOnBoot(optionItem.isSelected());
        }, AccountsData.instance(getContext()).isSelectAccountOnBootEnabled()));
    }

    private void appendProtectAccountWithPassword(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.protect_account_with_password), optionItem -> {
            if (optionItem.isSelected()) {
                showAddPasswordDialog(settingsPresenter);
            } else {
                showRemovePasswordDialog(settingsPresenter);
            }
        }, AccountsData.instance(getContext()).getAccountPassword() != null));
    }

    /**
     * Into the selected account (or none) from another one
     */
    private void appendCopySettingsSection(List<Account> accounts, List<Drawable> icons, AppDialogPresenter settingsPresenter) {
        if (accounts == null) {
            return;
        }

        List<OptionItem> optionItems = new ArrayList<>();

        int index = -1;

        for (Account account : accounts) {
            index++;

            if (account.isSelected()) {
                continue;
            }

            CharSequence icon = Utils.icon(icons.get(index));
            optionItems.add(UiOptionItem.from(
                    TextUtils.concat(icon, " ", getFullName(account)), option ->
                        AppDialogUtil.showConfirmationDialog(
                                getContext(), getContext().getString(R.string.copy_settings_from_account_confirm, getSimpleName(account)), () -> {
                                    AppPrefs.instance(getContext()).copyProfileData(account);
                                    BrowsePresenter.instance(getContext()).updateSections();
                                    settingsPresenter.closeDialog();
                                    MessageHelpers.showMessage(getContext(), R.string.msg_done);
                                })
            ));
        }

        if (optionItems.isEmpty()) {
            return;
        }

        settingsPresenter.appendStringsCategory(getContext().getString(R.string.copy_settings_from_account), optionItems);
    }

    private String getFullName(Account account) {
        String format;

        if (account.getEmail() != null) {
            format = String.format("%s (%s)", account.getName(), account.getEmail());
        } else {
            format = account.getName();
        }

        return format;
    }

    private String getSimpleName(Account account) {
        return account.getName() != null ? account.getName() : account.getEmail();
    }

    private void removeAccount(Account account) {
        getSignInService().removeAccount(account);
        BrowsePresenter.instance(getContext()).refresh(false);
    }

    private void showAddPasswordDialog(AppDialogPresenter settingsPresenter) {
        settingsPresenter.closeDialog();
        PasswordDialog.showNew(
                getContext(),
                getContext().getString(R.string.enter_account_password),
                newValue -> {
                    AccountsData.instance(getContext()).setAccountPassword(newValue);
                    BrowsePresenter.instance(getContext()).updateSections();
                    //onSuccess.run();
                    return true;
                });
    }

    private void showRemovePasswordDialog(AppDialogPresenter settingsPresenter) {
        String password = AccountsData.instance(getContext()).getAccountPassword();

        if (password == null) {
            return;
        }

        settingsPresenter.closeDialog();
        PasswordDialog.showCheck(
                getContext(),
                getContext().getString(R.string.enter_account_password),
                password,
                newValue -> {
                    if (Utils.passwordMatch(password, newValue)) {
                        AccountsData.instance(getContext()).setAccountPassword(null);
                        BrowsePresenter.instance(getContext()).updateSections();
                        //onSuccess.run();
                        return true;
                    }
                    return false;
                });
    }

    public void showCheckPasswordDialog() {
        String password = AccountsData.instance(getContext()).getAccountPassword();

        if (password == null) {
            return;
        }

        PasswordDialog.showCheck(
                getContext(),
                getContext().getString(R.string.enter_account_password),
                password,
                newValue -> {
                    if (Utils.passwordMatch(password, newValue)) {
                        AccountsData.instance(getContext()).setPasswordAccepted(true);
                        BrowsePresenter.instance(getContext()).updateSections();
                        //onSuccess.run();
                        return true;
                    }
                    return false;
                });
    }
}
