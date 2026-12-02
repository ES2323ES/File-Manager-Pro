package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * מסך אודות נקי ומינימליסטי עם כפתור סגירה עליון (X), אזור כותרת קבוע ו-5 כרטיסיות בודדות בסגנון ההגדרות.
 */
public class AboutDialogHelper {

    public static void show(Activity activity) {
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        boolean compact = ThemeHelper.isCompactLandscape(activity) || ThemeHelper.isSmallScreen(activity);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        float d = activity.getResources().getDisplayMetrics().density;
        int hPad = Math.round((compact ? 14 : 18) * d);
        int vPad = Math.round((compact ? 10 : 14) * d);
        root.setPadding(hPad, vPad, hPad, Math.round((compact ? 12 : 16) * d));
        root.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(scroll)
                .create();
        dialog.setCanceledOnTouchOutside(true);

        // שורת כפתור X עליונה מעל אזור הכותרת הקבוע
        FrameLayout headerTopFrame = new FrameLayout(activity);
        headerTopFrame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ImageButton btnCloseTop = ThemeHelper.createBorderlessSvgButton(
                activity,
                R.drawable.ic_close,
                textSecondary,
                activity.getString(R.string.btn_close),
                compact ? 32 : 36,
                7,
                v -> dialog.dismiss()
        );
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                ThemeHelper.dpScaled(activity, compact ? 32 : 36),
                ThemeHelper.dpScaled(activity, compact ? 32 : 36),
                Gravity.TOP | Gravity.END
        );
        headerTopFrame.addView(btnCloseTop, closeLp);

        int logoPx = ThemeHelper.dpScaled(activity, compact ? 48 : 54);
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.ic_app_logo);
        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(logoPx, logoPx, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        logoLp.topMargin = Math.round(4 * d);
        headerTopFrame.addView(logo, logoLp);

        LinearLayout.LayoutParams hdrFrameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrFrameLp.bottomMargin = Math.round(6 * d);
        root.addView(headerTopFrame, hdrFrameLp);

        TextView tvAppNameVersion = new TextView(activity);
        tvAppNameVersion.setText(ThemeHelper.formatBidiRtlText(
                activity.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME));
        tvAppNameVersion.setTextDirection(View.TEXT_DIRECTION_RTL);
        tvAppNameVersion.setTextColor(accent);
        tvAppNameVersion.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.8f : 14.8f));
        tvAppNameVersion.setTypeface(Typeface.DEFAULT_BOLD);
        tvAppNameVersion.setGravity(Gravity.CENTER);
        tvAppNameVersion.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvAppNameVersion.setPadding(0, 0, 0, Math.round(3 * d));
        root.addView(tvAppNameVersion, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_subtitle)));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 14f : 15f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        tvTitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvTitle.setPadding(0, 0, 0, Math.round((compact ? 8 : 10) * d));
        root.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // כרטיס פיתוח וקישורים בקומפקטיות קבועה
        LinearLayout creditCard = new LinearLayout(activity);
        creditCard.setOrientation(LinearLayout.VERTICAL);
        creditCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        creditCard.setGravity(Gravity.CENTER);
        int cPad = Math.round((compact ? 9 : 11) * d);
        creditCard.setPadding(cPad, cPad, cPad, cPad);
        creditCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 14f, true, false));

        TextView tvDevLine = new TextView(activity);
        tvDevLine.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_dev_prefix)));
        tvDevLine.setTextColor(textPrimary);
        tvDevLine.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.5f : 14.2f));
        tvDevLine.setTypeface(Typeface.DEFAULT_BOLD);
        tvDevLine.setGravity(Gravity.CENTER);
        tvDevLine.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        creditCard.addView(tvDevLine, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout linksRow = new LinearLayout(activity);
        linksRow.setOrientation(LinearLayout.HORIZONTAL);
        linksRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        linksRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams linksLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        linksLp.topMargin = Math.round(4 * d);
        linksRow.setLayoutParams(linksLp);

        int linkColor = dark ? Color.parseColor("#60A5FA") : Color.parseColor("#1D4ED8");

        linksRow.addView(buildLinkText(activity, activity.getString(R.string.about_link_mitmachim), linkColor, d, v ->
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(activity.getString(R.string.mitmachim_url))))));

        TextView dotSep = new TextView(activity);
        dotSep.setText("  •  ");
        dotSep.setTextColor(textSecondary);
        dotSep.setTextSize(ThemeHelper.spScaled(activity, 13f));
        linksRow.addView(dotSep);

        linksRow.addView(buildLinkText(activity, activity.getString(R.string.about_link_ogenplay), linkColor, d, v ->
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(activity.getString(R.string.ogenplay_url))))));

        creditCard.addView(linksRow);

        LinearLayout.LayoutParams creditLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        creditLp.bottomMargin = Math.round((compact ? 10 : 12) * d);
        root.addView(creditCard, creditLp);

        // 5 כרטיסיות נפרדות בסגנון ההגדרות (שורה נקייה ללא תיאור, בצבעי האפליקציה המכובדים)
        addActionCard(root, activity, theme, R.drawable.ic_downloads,
                activity.getString(R.string.about_check_updates),
                accent, textPrimary, textSecondary, d, compact,
                v -> UpdateChecker.checkForUpdates(activity, true));

        addActionCard(root, activity, theme, R.drawable.ic_documents,
                activity.getString(R.string.about_changelog),
                accent, textPrimary, textSecondary, d, compact,
                v -> ChangelogDialogHelper.show(activity));

        addActionCard(root, activity, theme, R.drawable.ic_info,
                activity.getString(R.string.about_user_guide),
                accent, textPrimary, textSecondary, d, compact,
                v -> {
                    activity.startActivity(new Intent(activity, UserGuideActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                });

        addActionCard(root, activity, theme, R.drawable.ic_lock,
                activity.getString(R.string.about_license),
                accent, textPrimary, textSecondary, d, compact,
                v -> showLicenseDialog(activity));

        addActionCard(root, activity, theme, R.drawable.ic_bug_report,
                activity.getString(R.string.about_errors_report),
                accent, textPrimary, textSecondary, d, compact,
                v -> {
                    activity.startActivity(new Intent(activity, DiagnosticsActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                });

        scroll.addView(root);
        dialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, dialog);
    }

    public static void showLicenseDialog(Activity activity) {
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = ThemeHelper.dpScaled(activity, 4);
        body.setPadding(pad, pad, pad, pad);

        TextView tvNotice = new TextView(activity);
        tvNotice.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_license_english_hint)));
        tvNotice.setTextColor(accent);
        tvNotice.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvNotice.setTypeface(Typeface.DEFAULT_BOLD);
        tvNotice.setPadding(0, 0, 0, ThemeHelper.dpScaled(activity, 10));
        ThemeHelper.applySmartRtlText(tvNotice);
        body.addView(tvNotice);

        TextView tvBody = new TextView(activity);
        tvBody.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_license_text)));
        tvBody.setTextColor(textPrimary);
        tvBody.setTextSize(ThemeHelper.spScaled(activity, 13.2f));
        tvBody.setLineSpacing(ThemeHelper.dpScaled(activity, 2), 1.2f);
        ThemeHelper.applySmartRtlText(tvBody);
        body.addView(tvBody);

        scroll.addView(body);
        ThemedDialogHelper.showCustomDialog(
                activity,
                activity.getString(R.string.about_license_title),
                null,
                scroll,
                activity.getString(R.string.btn_close),
                null,
                activity.getString(R.string.about_license_btn_english),
                () -> showEnglishLicenseDialog(activity, textSecondary),
                false
        );
    }

    private static void showEnglishLicenseDialog(Activity activity, int textSecondary) {
        String englishText = loadBundledEnglishLicense(activity);
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);

        ScrollView scroll = new ScrollView(activity);
        TextView tv = new TextView(activity);
        tv.setText(englishText);
        tv.setTextColor(textPrimary);
        tv.setTextSize(ThemeHelper.spScaled(activity, 12.2f));
        tv.setTextDirection(View.TEXT_DIRECTION_LTR);
        tv.setGravity(Gravity.LEFT);
        tv.setLineSpacing(ThemeHelper.dpScaled(activity, 2), 1.15f);
        int p = ThemeHelper.dpScaled(activity, 4);
        tv.setPadding(p, p, p, p);
        scroll.addView(tv);

        ThemedDialogHelper.showCustomDialog(
                activity,
                "LICENSE (Governing English Text)",
                null,
                scroll,
                activity.getString(R.string.btn_close),
                null,
                null,
                null,
                false
        );
    }

    private static String loadBundledEnglishLicense(Activity activity) {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                activity.getAssets().open("LICENSE"), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            String out = sb.toString().trim();
            if (!out.isEmpty()) return out;
        } catch (Throwable ignored) {
        }
        return "Personal / Non-Commercial Use License (PolyForm Noncommercial 1.0.0 aligned)\n"
                + "Copyright (c) 2026 @אש התורה (ES2323ES) - File Manager Pro\n\n"
                + "Permission is granted for personal, private, non-commercial use only. "
                + "Commercial use requires prior explicit written permission from the copyright holder.";
    }

    private static TextView buildLinkText(Activity activity, String label, int color, float d, View.OnClickListener listener) {
        TextView tv = new TextView(activity);
        SpannableString ss = new SpannableString(label);
        ss.setSpan(new UnderlineSpan(), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setText(ss);
        tv.setTextColor(color);
        tv.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(Math.round(6 * d), Math.round(4 * d), Math.round(6 * d), Math.round(4 * d));
        tv.setOnClickListener(listener);
        return tv;
    }

    private static void addActionCard(
            LinearLayout parent,
            Activity activity,
            int theme,
            int iconRes,
            String title,
            int iconColor,
            int fgTitle,
            int fgSub,
            float d,
            boolean compact,
            View.OnClickListener listener
    ) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);
        int padH = Math.round((compact ? 12 : 14) * d);
        int padV = Math.round((compact ? 10 : 12) * d);
        card.setPadding(padH, padV, padH, padV);
        card.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 13f, true, false));

        try {
            TypedArray ta = activity.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable ripple = ta.getDrawable(0);
            ta.recycle();
            if (ripple != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                card.setForeground(ripple);
            }
        } catch (Throwable ignored) {
        }

        ImageView ivIcon = new ImageView(activity);
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(iconColor);
        int icSz = ThemeHelper.dpScaled(activity, compact ? 19 : 21);
        card.addView(ivIcon, new LinearLayout.LayoutParams(icSz, icSz));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(fgTitle);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.6f : 14.3f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvTitle);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(Math.round(11 * d));
        tLp.setMarginEnd(Math.round(6 * d));
        card.addView(tvTitle, tLp);

        ImageView ivArrow = new ImageView(activity);
        ivArrow.setImageResource(R.drawable.ic_chevron_left);
        ivArrow.setColorFilter(ColorUtils.setAlphaComponent(fgSub, 175));
        int arrowSz = ThemeHelper.dpScaled(activity, 17);
        card.addView(ivArrow, new LinearLayout.LayoutParams(arrowSz, arrowSz));

        card.setOnClickListener(listener);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = Math.round((compact ? 6 : 8) * d);
        parent.addView(card, cardLp);
    }
}
