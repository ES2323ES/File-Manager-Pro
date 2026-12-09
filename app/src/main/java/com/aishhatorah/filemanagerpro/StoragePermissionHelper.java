package com.aishhatorah.filemanagerpro;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * סעיף 7: בדיקת הרשאות "גישה לכל הקבצים" מרוכזת שרצה ב-onResume בכל מסך שזקוק לה:
 * - בהפעלה הראשונה: מסך היכרות חוסם (DialogScaffold) עם הסבר ברור ושקיפות פרטיות אופליין.
 * - בסירוב: מצב מוגבל מפורש עם באנר קבוע שאינו נעלם ("חלק מהפעולות מוגבלות — אשר גישה לכל הקבצים").
 * - ב-Android 10 ומטה: בקשת READ/WRITE_EXTERNAL_STORAGE מתאימה.
 */
public final class StoragePermissionHelper {

    public static final int REQ_LEGACY_STORAGE_PERMS = 1091;
    public static final int REQ_AUX_MEDIA_PERMS = 1092;
    private static final String BANNER_TAG = "storage_restricted_warning_banner";

    private static WeakReference<AlertDialog> activeDialogRef = new WeakReference<>(null);
    private static WeakReference<Activity> activeDialogActivityRef = new WeakReference<>(null);

    private StoragePermissionHelper() {
    }

    public static boolean hasFullStorageAccess(Context context) {
        return StorageUtils.hasAllStoragePermissions(context);
    }

    public static List<String> getMissingOnboardingRuntimePermissions(Context context) {
        List<String> perms = new ArrayList<>();
        if (context == null) return perms;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_IMAGES);
            }
            if (!BuildConfig.KOSHER
                    && ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_VIDEO);
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_AUDIO);
            }
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q
                    && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.READ_CONTACTS);
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.WRITE_CONTACTS);
        }
        return perms;
    }

    public static boolean requestOnboardingRuntimePermissions(Activity activity, int reqCode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        List<String> perms = getMissingOnboardingRuntimePermissions(activity);
        if (perms.isEmpty()) {
            return false;
        }
        ActivityCompat.requestPermissions(activity, perms.toArray(new String[0]), reqCode);
        return true;
    }

    public static void requestAuxiliaryMediaAndNotifications(Activity activity, int reqCode) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_IMAGES)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_IMAGES);
            }
            if (!BuildConfig.KOSHER
                    && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_VIDEO)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_VIDEO);
            }
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_AUDIO);
            }
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        } else {
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q
                    && ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        if (!perms.isEmpty()) {
            ActivityCompat.requestPermissions(activity, perms.toArray(new String[0]), reqCode);
        }
    }

    /**
     * קריאה מרוכזת מתוך onResume() בכל Activity הזקוקה לגישה לקבצים.
     *
     * @param activity          ה-Activity הפעיל
     * @param bannerHost        מארח להצגת הבאנר הקבוע במצב מוגבל (למשל LinearLayout ראשי); null ב-Translucent router
     * @param bannerInsertIndex אינדקס ההכנסה של הבאנר ב-bannerHost
     * @param onAccessRestored  קריאה חוזרת כשמתגלה שההרשאה אושרה לאחר חזרה מההגדרות
     */
    public static void onActivityResumed(
            Activity activity,
            ViewGroup bannerHost,
            int bannerInsertIndex,
            Runnable onAccessRestored
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        if (hasFullStorageAccess(activity)) {
            boolean wasRestricted = PrefsManager.isStorageRestrictedMode(activity)
                    || !PrefsManager.isStorageOnboardingHandled(activity);
            PrefsManager.setStorageOnboardingHandled(activity, true);
            PrefsManager.setStorageRestrictedMode(activity, false);
            dismissActiveDialogIfOwnedBy(activity);
            hideRestrictedBanner(bannerHost);
            if (wasRestricted && onAccessRestored != null) {
                onAccessRestored.run();
            }
            return;
        }

        // אין הרשאה מלאה:
        if (!PrefsManager.isStorageOnboardingHandled(activity)) {
            showBlockingOnboardingDialog(activity, bannerHost, bannerInsertIndex);
        } else {
            PrefsManager.setStorageRestrictedMode(activity, true);
            attachOrUpdateRestrictedBanner(activity, bannerHost, bannerInsertIndex);
        }
    }

    public static void onRequestPermissionsResult(
            Activity activity,
            ViewGroup bannerHost,
            int bannerInsertIndex,
            int requestCode,
            Runnable onAccessGranted
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (requestCode != REQ_LEGACY_STORAGE_PERMS && requestCode != REQ_AUX_MEDIA_PERMS) return;

        if (hasFullStorageAccess(activity)) {
            PrefsManager.setStorageOnboardingHandled(activity, true);
            PrefsManager.setStorageRestrictedMode(activity, false);
            dismissActiveDialogIfOwnedBy(activity);
            hideRestrictedBanner(bannerHost);
            if (onAccessGranted != null) {
                onAccessGranted.run();
            }
        } else if (PrefsManager.isStorageOnboardingHandled(activity)) {
            attachOrUpdateRestrictedBanner(activity, bannerHost, bannerInsertIndex);
        }
    }

    public static void requestStoragePermissionFromUserAction(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
                return;
            } catch (Throwable ignored) {
            }
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                return;
            } catch (Throwable ignored) {
            }
            openAppDetailsSettings(activity);
        } else {
            boolean needRead = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED;
            boolean needWrite = ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED;
            List<String> perms = new ArrayList<>();
            if (needRead) perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            if (needWrite) perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);

            if (!perms.isEmpty()) {
                boolean canShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                        activity, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        || ActivityCompat.shouldShowRequestPermissionRationale(
                        activity, Manifest.permission.READ_EXTERNAL_STORAGE);
                if (PrefsManager.isStorageOnboardingHandled(activity) && !canShowRationale) {
                    openAppDetailsSettings(activity);
                } else {
                    ActivityCompat.requestPermissions(
                            activity, perms.toArray(new String[0]), REQ_LEGACY_STORAGE_PERMS);
                }
            }
        }
    }

    private static void openAppDetailsSettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
        } catch (Throwable ignored) {
            Toast.makeText(activity, activity.getString(R.string.perm_settings_unavailable), Toast.LENGTH_LONG).show();
        }
    }

    private static void showBlockingOnboardingDialog(
            Activity activity,
            ViewGroup bannerHost,
            int bannerInsertIndex
    ) {
        AlertDialog existing = activeDialogRef.get();
        Activity existingAct = activeDialogActivityRef.get();
        if (existing != null && existing.isShowing() && existingAct == activity) {
            return;
        }
        if (existing != null && existing.isShowing()) {
            try {
                existing.dismiss();
            } catch (Throwable ignored) {
            }
        }

        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        int success = ThemeHelper.getSuccessColor(activity, theme);
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(0, Math.round(4 * d), 0, Math.round(8 * d));

        ImageView ivShield = new ImageView(activity);
        ivShield.setImageResource(R.drawable.ic_shield_lock);
        ivShield.setColorFilter(Color.WHITE);
        int badgeSize = Math.round(52 * d);
        int iconPad = Math.round(12 * d);
        ivShield.setPadding(iconPad, iconPad, iconPad, iconPad);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(16 * d);
        badgeBg.setColor(accent);
        ivShield.setBackground(badgeBg);
        header.addView(ivShield, new LinearLayout.LayoutParams(badgeSize, badgeSize));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(activity.getString(R.string.perm_onboarding_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, 17.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        ThemeHelper.applySmartRtlText(tvTitle);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = Math.round(10 * d);
        header.addView(tvTitle, tLp);

        TextView tvSub = new TextView(activity);
        tvSub.setText(activity.getString(R.string.perm_onboarding_subtitle));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvSub.setGravity(Gravity.CENTER);
        ThemeHelper.applySmartRtlText(tvSub);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Math.round(3 * d);
        header.addView(tvSub, sLp);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // כרטיס הסבר נחיצות ההרשאה (מותאם לאנדרואיד 11+ מול 10 ומטה)
        LinearLayout whyCard = buildInfoCard(
                activity, theme, accent,
                activity.getString(R.string.perm_onboarding_why_title),
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        ? activity.getString(R.string.perm_onboarding_why_all_files)
                        : activity.getString(R.string.perm_onboarding_why_legacy)
        );
        body.addView(whyCard);

        // כרטיס שקיפות פרטיות אופליין (AGENTS.md)
        LinearLayout privacyCard = buildInfoCard(
                activity, theme, success,
                activity.getString(R.string.perm_onboarding_privacy_title),
                activity.getString(R.string.perm_onboarding_privacy_body)
        );
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = Math.round(10 * d);
        body.addView(privacyCard, pLp);

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        String grantLabel = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? activity.getString(R.string.perm_btn_grant_all_files)
                : activity.getString(R.string.perm_btn_grant_legacy);
        Button btnGrant = ThemedDialogHelper.createThemedButton(activity, grantLabel, theme, true, false);
        btnGrant.setMinimumHeight(Math.round(48 * d));
        btnGrant.setOnClickListener(v -> requestStoragePermissionFromUserAction(activity));
        footer.addView(btnGrant, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button btnLimited = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.perm_btn_limited_mode), theme, false, false);
        btnLimited.setMinimumHeight(Math.round(48 * d));
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.topMargin = Math.round(8 * d);
        footer.addView(btnLimited, lLp);

        AlertDialog dialog = DialogScaffold.create(activity)
                .setCustomHeader(header)
                .setBody(body)
                .setFooter(footer)
                .setCanceledOnTouchOutside(false)
                .setAllowLandscapeTwoColumn(true)
                .show();
        if (dialog != null) {
            dialog.setCancelable(false);
            btnLimited.setOnClickListener(v -> {
                PrefsManager.setStorageOnboardingHandled(activity, true);
                PrefsManager.setStorageRestrictedMode(activity, true);
                try {
                    dialog.dismiss();
                } catch (Throwable ignored) {
                }
                attachOrUpdateRestrictedBanner(activity, bannerHost, bannerInsertIndex);
                if (activity instanceof ExternalFileRouterActivity) {
                    ((ExternalFileRouterActivity) activity).onRestrictedModeChosenFromOnboarding();
                }
            });
            activeDialogRef = new WeakReference<>(dialog);
            activeDialogActivityRef = new WeakReference<>(activity);
        }
    }

    private static LinearLayout buildInfoCard(
            Activity activity, int theme, int titleColor, String title, String message
    ) {
        float d = activity.getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 16f, true, false));
        int pad = Math.round(13 * d);
        card.setPadding(pad, pad, pad, pad);

        TextView tvH = new TextView(activity);
        tvH.setText(title);
        tvH.setTextColor(titleColor);
        tvH.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvH.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvH);
        card.addView(tvH);

        TextView tvB = new TextView(activity);
        tvB.setText(ThemeHelper.formatBidiRtlText(message));
        tvB.setTextColor(ThemeHelper.getPrimaryTextColor(activity, theme));
        tvB.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvB.setLineSpacing(0f, 1.25f);
        ThemeHelper.applySmartRtlText(tvB);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = Math.round(5 * d);
        card.addView(tvB, bLp);

        return card;
    }

    public static void attachOrUpdateRestrictedBanner(Activity activity, ViewGroup host, int insertIndex) {
        if (activity == null || host == null) return;
        View existing = host.findViewWithTag(BANNER_TAG);
        if (hasFullStorageAccess(activity)) {
            if (existing != null) existing.setVisibility(View.GONE);
            return;
        }

        int theme = PrefsManager.getThemeMode(activity);
        int danger = ThemeHelper.getDangerColor(activity, theme);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout banner;
        if (existing instanceof LinearLayout) {
            banner = (LinearLayout) existing;
            banner.removeAllViews();
        } else {
            banner = new LinearLayout(activity);
            banner.setTag(BANNER_TAG);
            banner.setOrientation(LinearLayout.HORIZONTAL);
            banner.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            banner.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int marginH = Math.round(10 * d);
            lp.setMargins(marginH, Math.round(6 * d), marginH, Math.round(4 * d));
            int safeIndex = Math.max(0, Math.min(insertIndex, host.getChildCount()));
            host.addView(banner, safeIndex, lp);
        }
        banner.setVisibility(View.VISIBLE);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(14 * d);
        bg.setColor(ColorUtils.setAlphaComponent(danger, dark ? 44 : 24));
        bg.setStroke(Math.max(1, Math.round(1.2f * d)), ColorUtils.setAlphaComponent(danger, dark ? 170 : 140));
        banner.setBackground(bg);
        banner.setPadding(Math.round(12 * d), Math.round(8 * d), Math.round(12 * d), Math.round(8 * d));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_shield_lock);
        icon.setColorFilter(danger);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(Math.round(20 * d), Math.round(20 * d));
        iLp.setMarginEnd(Math.round(8 * d));
        banner.addView(icon, iLp);

        TextView tvMsg = new TextView(activity);
        tvMsg.setText(activity.getString(R.string.perm_limited_banner_text));
        tvMsg.setTextColor(textPrimary);
        tvMsg.setTextSize(ThemeHelper.spScaled(activity, 12f));
        tvMsg.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvMsg);
        banner.addView(tvMsg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnGrant = new Button(activity);
        btnGrant.setText(activity.getString(R.string.perm_limited_banner_btn));
        btnGrant.setAllCaps(false);
        btnGrant.setTextColor(Color.WHITE);
        btnGrant.setTextSize(ThemeHelper.spScaled(activity, 12f));
        btnGrant.setTypeface(Typeface.DEFAULT_BOLD);
        btnGrant.setMinWidth(Math.round(56 * d));
        btnGrant.setMinHeight(Math.round(36 * d));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(10 * d);
        btnBg.setColor(danger);
        btnGrant.setBackground(btnBg);
        btnGrant.setPadding(Math.round(12 * d), Math.round(4 * d), Math.round(12 * d), Math.round(4 * d));
        btnGrant.setOnClickListener(v -> requestStoragePermissionFromUserAction(activity));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMarginStart(Math.round(8 * d));
        banner.addView(btnGrant, bLp);
    }

    private static void hideRestrictedBanner(ViewGroup host) {
        if (host == null) return;
        View existing = host.findViewWithTag(BANNER_TAG);
        if (existing != null) {
            existing.setVisibility(View.GONE);
        }
    }

    private static void dismissActiveDialogIfOwnedBy(Activity activity) {
        AlertDialog dlg = activeDialogRef.get();
        Activity owner = activeDialogActivityRef.get();
        if (dlg != null && dlg.isShowing() && owner == activity) {
            try {
                dlg.dismiss();
            } catch (Throwable ignored) {
            }
            activeDialogRef.clear();
            activeDialogActivityRef.clear();
        }
    }
}
