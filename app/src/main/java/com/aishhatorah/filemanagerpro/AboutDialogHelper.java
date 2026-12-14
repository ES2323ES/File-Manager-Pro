package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * מסך אודות מעוצב בסגנון זכוכית מודרני על גבי {@link DialogScaffold}:
 * כותרת קבועה (כפתור X בפינה השמאלית העליונה, לוגו גדול, שם, תיאור ממורכז בשתי שורות ותגית גרסה),
 * ואזור כרטיסיות גולל (כרטיסיית מפתח ללא קו תחתי, כרטיס בולט ליומן שינויים וכרטיס מקובץ עם מפרידים).
 */
public class AboutDialogHelper {

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        final int theme = PrefsManager.getThemeMode(activity);
        final int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        final int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        final int accent = ThemeHelper.getAccentColor(activity, theme);
        final int divider = ThemeHelper.getDividerColor(activity, theme);
        final boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        final boolean smallScr = ThemeHelper.isSmallScreen(activity);
        final boolean compactLand = ThemeHelper.isCompactLandscape(activity);
        final boolean compact = smallScr || compactLand;
        final float d = activity.getResources().getDisplayMetrics().density;

        // תוכן הכרטיסיות הגולל
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        body.setPadding(0, Math.round(6 * d), 0, Math.round(4 * d));

        // 1. כרטיסיית מפתח (@אש התורה) וקישורי קהילה ללא קו תחתון
        LinearLayout creditCard = new LinearLayout(activity);
        creditCard.setOrientation(LinearLayout.VERTICAL);
        creditCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        creditCard.setGravity(Gravity.CENTER_HORIZONTAL);
        int cPadH = Math.round((compact ? 12 : 16) * d);
        int cPadV = Math.round((compact ? 10 : 12) * d);
        creditCard.setPadding(cPadH, cPadV, cPadH, cPadV);
        creditCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 18f, true, false));
        creditCard.setElevation(Math.round(2 * d));

        TextView tvDevLine = new TextView(activity);
        tvDevLine.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_dev_prefix)));
        tvDevLine.setTextColor(textPrimary);
        tvDevLine.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.5f : 14.5f));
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

        int linkColor = BuildConfig.KOSHER
                ? textSecondary
                : (dark
                ? ColorUtils.blendARGB(accent, Color.parseColor("#60A5FA"), 0.35f)
                : ColorUtils.blendARGB(accent, Color.parseColor("#1D4ED8"), 0.35f));

        linksRow.addView(buildLinkText(activity, activity.getString(R.string.about_link_mitmachim), linkColor, d,
                BuildConfig.KOSHER ? null : () -> openExternalUrl(activity, activity.getString(R.string.mitmachim_url))));

        linksRow.addView(buildDotSeparator(activity, textSecondary, d));

        linksRow.addView(buildLinkText(activity, activity.getString(R.string.about_link_ogenplay), linkColor, d,
                BuildConfig.KOSHER ? null : () -> openExternalUrl(activity, activity.getString(R.string.ogenplay_url))));

        creditCard.addView(linksRow);

        LinearLayout.LayoutParams creditLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        creditLp.bottomMargin = Math.round((compact ? 10 : 12) * d);
        body.addView(creditCard, creditLp);

        // 2. כרטיס מקובץ עבה ונקי עם קווי הפרדה דקים לכל פעולות המידע והתחזוקה
        LinearLayout groupCard = new LinearLayout(activity);
        groupCard.setOrientation(LinearLayout.VERTICAL);
        groupCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        groupCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 18f, true, false));
        groupCard.setElevation(Math.round(2 * d));

        if (!BuildConfig.KOSHER) {
            addAboutCardRow(
                    groupCard, activity, dark,
                    R.drawable.ic_downloads, Color.parseColor("#0D9488"),
                    activity.getString(R.string.about_check_updates),
                    activity.getString(R.string.about_check_updates_sub),
                    textPrimary, textSecondary, d, compact,
                    () -> UpdateChecker.checkForUpdates(activity, true)
            );

            addInsetDivider(groupCard, divider, d, compact);
        }

        addAboutCardRow(
                groupCard, activity, dark,
                R.drawable.ic_documents, accent,
                activity.getString(R.string.about_changelog),
                activity.getString(R.string.about_changelog_sub),
                textPrimary, textSecondary, d, compact,
                () -> ChangelogDialogHelper.show(activity)
        );

        addInsetDivider(groupCard, divider, d, compact);

        addAboutCardRow(
                groupCard, activity, dark,
                R.drawable.ic_info, Color.parseColor("#2563EB"),
                activity.getString(R.string.about_user_guide),
                activity.getString(R.string.about_user_guide_sub),
                textPrimary, textSecondary, d, compact,
                () -> {
                    activity.startActivity(new Intent(activity, UserGuideActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                }
        );

        addInsetDivider(groupCard, divider, d, compact);

        addAboutCardRow(
                groupCard, activity, dark,
                R.drawable.ic_lock, Color.parseColor("#475569"),
                activity.getString(R.string.about_license),
                activity.getString(R.string.about_license_sub),
                textPrimary, textSecondary, d, compact,
                () -> showLicenseDialog(activity)
        );

        addInsetDivider(groupCard, divider, d, compact);

        addAboutCardRow(
                groupCard, activity, dark,
                R.drawable.ic_bug_report, Color.parseColor("#EA580C"),
                activity.getString(R.string.about_errors_report),
                activity.getString(R.string.about_errors_report_sub),
                textPrimary, textSecondary, d, compact,
                () -> {
                    activity.startActivity(new Intent(activity, DiagnosticsActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                }
        );

        body.addView(groupCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (compactLand) {
            DialogScaffold.create(activity)
                    .setCustomHeader(dismissDialog -> buildFixedAboutHeader(
                            activity, theme, textPrimary, textSecondary, accent, divider,
                            dark, compact, true, d, dismissDialog))
                    .setBody(body)
                    .setAllowLandscapeTwoColumn(true)
                    .setMaxWidthsDp(460, 680)
                    .setOuterPaddingDp(compact ? 14 : 18, compact ? 12 : 16, compact ? 14 : 18)
                    .show();
            return;
        }

        // בתצוגה אנכית: סרגל עליון קבוע (כפתור X וכותרת משנית שמופיעה בגלילה) ואייקון אפליקציה שמתקפל ונעלם כלפי מעלה בגלילה
        final int tileBoxPx = ThemeHelper.dpScaled(activity, compact ? 68 : 90);
        final String badgeWord = activity.getString(BuildConfig.KOSHER ? R.string.about_badge_kosher : R.string.about_badge_official);
        final String versionLabel = BuildConfig.VERSION_NAME + "  •  " + badgeWord;

        final TextView tvMiniTitle = new TextView(activity);
        tvMiniTitle.setText(ThemeHelper.formatBidiRtlText(
                activity.getString(R.string.app_name) + "  •  " + BuildConfig.VERSION_NAME));
        tvMiniTitle.setTextColor(textPrimary);
        tvMiniTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 14.5f : 15.5f));
        tvMiniTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvMiniTitle.setMaxLines(1);
        tvMiniTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvMiniTitle.setAlpha(0f);
        ThemeHelper.applySmartRtlText(tvMiniTitle);

        final View stickyHeaderDivider = new View(activity);
        stickyHeaderDivider.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 85));
        stickyHeaderDivider.setAlpha(0f);

        LinearLayout portraitScrollRoot = new LinearLayout(activity);
        portraitScrollRoot.setOrientation(LinearLayout.VERTICAL);
        portraitScrollRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        portraitScrollRoot.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout logoContainer = new FrameLayout(activity);
        logoContainer.setClipChildren(true);
        logoContainer.setClipToPadding(true);

        final ImageView ivLogo = new ImageView(activity);
        ivLogo.setImageResource(R.drawable.ic_app_logo);
        ivLogo.setContentDescription(activity.getString(R.string.app_name));
        logoContainer.addView(ivLogo, new FrameLayout.LayoutParams(
                tileBoxPx, tileBoxPx, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        portraitScrollRoot.addView(logoContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvAppName = new TextView(activity);
        tvAppName.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.app_name)));
        tvAppName.setTextColor(textPrimary);
        tvAppName.setTextSize(ThemeHelper.spScaled(activity, compact ? 18.5f : 22f));
        tvAppName.setTypeface(Typeface.DEFAULT_BOLD);
        tvAppName.setGravity(Gravity.CENTER);
        tvAppName.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Math.round((compact ? 8 : 11) * d);
        portraitScrollRoot.addView(tvAppName, nameLp);

        TextView tvSubtitle = new TextView(activity);
        tvSubtitle.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_subtitle)));
        tvSubtitle.setTextColor(textSecondary);
        tvSubtitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 12.5f : 13.8f));
        tvSubtitle.setGravity(Gravity.CENTER);
        tvSubtitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvSubtitle.setLineSpacing(Math.round(2 * d), 1.12f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Math.round(4 * d);
        portraitScrollRoot.addView(tvSubtitle, subLp);

        TextView tvVersionPill = new TextView(activity);
        tvVersionPill.setText(ThemeHelper.formatBidiRtlText(versionLabel));
        tvVersionPill.setTextColor(accent);
        tvVersionPill.setTextSize(ThemeHelper.spScaled(activity, compact ? 12f : 12.8f));
        tvVersionPill.setTypeface(Typeface.DEFAULT_BOLD);
        tvVersionPill.setGravity(Gravity.CENTER);
        tvVersionPill.setPadding(Math.round(14 * d), Math.round(5 * d), Math.round(14 * d), Math.round(5 * d));

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(999f);
        pillBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 42 : 24));
        pillBg.setStroke(Math.max(1, Math.round(1 * d)), ColorUtils.setAlphaComponent(accent, dark ? 85 : 55));
        tvVersionPill.setBackground(pillBg);

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.topMargin = Math.round((compact ? 7 : 10) * d);
        pillLp.bottomMargin = Math.round((compact ? 8 : 10) * d);
        portraitScrollRoot.addView(tvVersionPill, pillLp);

        View sep = new View(activity);
        sep.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 85));
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * d)));
        sepLp.bottomMargin = Math.round(4 * d);
        portraitScrollRoot.addView(sep, sepLp);

        portraitScrollRoot.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView portraitScroll = new ScrollView(activity);
        portraitScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        portraitScroll.addView(portraitScrollRoot, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final float collapseRange = Math.max(1f, (float) tileBoxPx + Math.round(12 * d));
        final float miniFadeDist = Math.max(1f, (float) Math.round(44 * d));
        portraitScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            float t = Math.max(0f, Math.min(1f, scrollY / collapseRange));
            ivLogo.setPivotX(ivLogo.getWidth() * 0.5f);
            ivLogo.setPivotY(0f);
            float sc = 1f - (0.55f * t);
            ivLogo.setScaleX(sc);
            ivLogo.setScaleY(sc);
            ivLogo.setTranslationY(-t * tileBoxPx * 0.45f);
            ivLogo.setAlpha(Math.max(0f, 1f - (t * 1.25f)));

            float miniT = Math.max(0f, Math.min(1f, (scrollY - collapseRange * 0.75f) / miniFadeDist));
            tvMiniTitle.setAlpha(miniT);
            stickyHeaderDivider.setAlpha(miniT);
        });

        DialogScaffold.create(activity)
                .setCustomHeader(dismissDialog -> {
                    LinearLayout barWrap = new LinearLayout(activity);
                    barWrap.setOrientation(LinearLayout.VERTICAL);
                    barWrap.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

                    LinearLayout topBar = new LinearLayout(activity);
                    topBar.setOrientation(LinearLayout.HORIZONTAL);
                    topBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    topBar.setGravity(Gravity.CENTER_VERTICAL);

                    LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    miniLp.setMarginEnd(Math.round(8 * d));
                    topBar.addView(tvMiniTitle, miniLp);

                    ImageButton btnCloseTop = ThemeHelper.createBorderlessSvgButton(
                            activity,
                            R.drawable.ic_close,
                            textSecondary,
                            activity.getString(R.string.btn_close),
                            compact ? 34 : 38,
                            8,
                            v -> dismissDialog.run()
                    );
                    topBar.addView(btnCloseTop);
                    barWrap.addView(topBar, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    barWrap.addView(stickyHeaderDivider, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * d))));
                    return barWrap;
                })
                .setBody(portraitScroll)
                .setMaxWidthsDp(460, 680)
                .setOuterPaddingDp(compact ? 14 : 18, compact ? 8 : 10, compact ? 14 : 18)
                .show();
    }

    private static View buildFixedAboutHeader(
            Activity activity,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark,
            boolean compact,
            boolean compactLand,
            float d,
            Runnable dismissDialog
    ) {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);

        // שורת כפתור סגירה (X) בפינה השמאלית העליונה + לוגו מוגדל בתוך אריח מעוגל
        FrameLayout topArea = new FrameLayout(activity);
        topArea.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ImageButton btnCloseTop = ThemeHelper.createBorderlessSvgButton(
                activity,
                R.drawable.ic_close,
                textSecondary,
                activity.getString(R.string.btn_close),
                compact ? 34 : 38,
                8,
                v -> dismissDialog.run()
        );
        int closeSize = ThemeHelper.dpScaled(activity, 48);
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                closeSize, closeSize, Gravity.TOP | Gravity.END);
        topArea.addView(btnCloseTop, closeLp);

        int tileBoxDp = compactLand ? 62 : (compact ? 68 : 90);
        int tileBoxPx = ThemeHelper.dpScaled(activity, tileBoxDp);

        ImageView ivLogo = new ImageView(activity);
        ivLogo.setImageResource(R.drawable.ic_app_logo);
        ivLogo.setContentDescription(activity.getString(R.string.app_name));

        FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(
                tileBoxPx, tileBoxPx, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        logoLp.topMargin = Math.round((compact ? 6 : 8) * d);
        topArea.addView(ivLogo, logoLp);

        header.addView(topArea, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvAppName = new TextView(activity);
        tvAppName.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.app_name)));
        tvAppName.setTextColor(textPrimary);
        tvAppName.setTextSize(ThemeHelper.spScaled(activity, compact ? 18.5f : 22f));
        tvAppName.setTypeface(Typeface.DEFAULT_BOLD);
        tvAppName.setGravity(Gravity.CENTER);
        tvAppName.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Math.round((compact ? 8 : 11) * d);
        header.addView(tvAppName, nameLp);

        TextView tvSubtitle = new TextView(activity);
        tvSubtitle.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_subtitle)));
        tvSubtitle.setTextColor(textSecondary);
        tvSubtitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 12.5f : 13.8f));
        tvSubtitle.setGravity(Gravity.CENTER);
        tvSubtitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvSubtitle.setLineSpacing(Math.round(2 * d), 1.12f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Math.round(4 * d);
        header.addView(tvSubtitle, subLp);

        // תגית גרסה (pill) עם מספר הגרסה והמילה "רשמית" או "כשרה"
        TextView tvVersionPill = new TextView(activity);
        String badgeWord = activity.getString(BuildConfig.KOSHER ? R.string.about_badge_kosher : R.string.about_badge_official);
        String versionLabel = BuildConfig.VERSION_NAME + "  •  " + badgeWord;
        tvVersionPill.setText(ThemeHelper.formatBidiRtlText(versionLabel));
        tvVersionPill.setTextColor(accent);
        tvVersionPill.setTextSize(ThemeHelper.spScaled(activity, compact ? 12f : 12.8f));
        tvVersionPill.setTypeface(Typeface.DEFAULT_BOLD);
        tvVersionPill.setGravity(Gravity.CENTER);
        tvVersionPill.setPadding(Math.round(14 * d), Math.round(5 * d), Math.round(14 * d), Math.round(5 * d));

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(999f);
        pillBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 42 : 24));
        pillBg.setStroke(Math.max(1, Math.round(1 * d)), ColorUtils.setAlphaComponent(accent, dark ? 85 : 55));
        tvVersionPill.setBackground(pillBg);

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.topMargin = Math.round((compact ? 7 : 10) * d);
        pillLp.bottomMargin = Math.round((compact ? 8 : 10) * d);
        header.addView(tvVersionPill, pillLp);

        if (!compactLand) {
            View sep = new View(activity);
            sep.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 85));
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * d)));
            sepLp.bottomMargin = Math.round(4 * d);
            header.addView(sep, sepLp);
        }

        return header;
    }

    private static void addAboutCardRow(
            LinearLayout parent,
            Activity activity,
            boolean dark,
            int iconRes,
            int tileBaseColor,
            String title,
            String subtitle,
            int fgTitle,
            int fgSub,
            float d,
            boolean compact,
            Runnable onClick
    ) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        int padH = Math.round((compact ? 12 : 16) * d);
        int padV = Math.round((compact ? 11 : 14) * d);
        row.setPadding(padH, padV, padH, padV);
        row.setMinimumHeight(ThemeHelper.dpScaled(activity, 56));

        try {
            TypedArray ta = activity.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable ripple = ta.getDrawable(0);
            ta.recycle();
            if (ripple != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                row.setForeground(ripple);
            }
        } catch (Throwable ignored) {
        }

        // אייקון וקטורי עדין ברקע שקוף רך שאינו דומה למתג
        int tileSz = ThemeHelper.dpScaled(activity, compact ? 36 : 40);
        FrameLayout iconTile = new FrameLayout(activity);
        GradientDrawable tileBg = new GradientDrawable();
        tileBg.setCornerRadius(999f);
        tileBg.setColor(ColorUtils.setAlphaComponent(tileBaseColor, dark ? 34 : 20));
        iconTile.setBackground(tileBg);

        ImageView ivIcon = new ImageView(activity);
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(tileBaseColor);
        int icSz = ThemeHelper.dpScaled(activity, compact ? 18 : 20);
        iconTile.addView(ivIcon, new FrameLayout.LayoutParams(icSz, icSz, Gravity.CENTER));
        row.addView(iconTile, new LinearLayout.LayoutParams(tileSz, tileSz));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(fgTitle);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 14f : 14.8f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(activity);
            tvSub.setText(ThemeHelper.formatBidiRtlText(subtitle));
            tvSub.setTextColor(fgSub);
            tvSub.setTextSize(ThemeHelper.spScaled(activity, compact ? 11.4f : 12.2f));
            tvSub.setMaxLines(2);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            tvSub.setLineSpacing(0f, 1.12f);
            ThemeHelper.applySmartRtlText(tvSub);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = Math.round(2 * d);
            textCol.addView(tvSub, sLp);
        }

        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(Math.round((compact ? 11 : 13) * d));
        tLp.setMarginEnd(Math.round(8 * d));
        row.addView(textCol, tLp);

        ImageView ivArrow = new ImageView(activity);
        ivArrow.setImageResource(R.drawable.ic_chevron_left);
        ivArrow.setColorFilter(ColorUtils.setAlphaComponent(fgSub, 185));
        int arrowSz = ThemeHelper.dpScaled(activity, 18);
        row.addView(ivArrow, new LinearLayout.LayoutParams(arrowSz, arrowSz));

        row.setOnClickListener(v -> onClick.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addInsetDivider(LinearLayout parent, int dividerColor, float d, boolean compact) {
        View line = new View(parent.getContext());
        line.setBackgroundColor(ColorUtils.setAlphaComponent(dividerColor, 85));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * d)));
        lp.setMarginStart(Math.round((compact ? 58 : 70) * d));
        lp.setMarginEnd(Math.round((compact ? 12 : 16) * d));
        parent.addView(line, lp);
    }

    private static TextView buildDotSeparator(Activity activity, int textSecondary, float d) {
        TextView dotSep = new TextView(activity);
        dotSep.setText("•");
        dotSep.setTextColor(ColorUtils.setAlphaComponent(textSecondary, 165));
        dotSep.setTextSize(ThemeHelper.spScaled(activity, 13f));
        dotSep.setPadding(Math.round(3 * d), 0, Math.round(3 * d), 0);
        return dotSep;
    }

    private static TextView buildLinkText(Activity activity, String label, int color, float d, Runnable onClick) {
        TextView tv = new TextView(activity);
        tv.setText(ThemeHelper.formatBidiRtlText(label));
        tv.setTextColor(color);
        tv.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Math.round(10 * d), Math.round(8 * d), Math.round(10 * d), Math.round(8 * d));
        if (onClick != null) {
            tv.setClickable(true);
            tv.setFocusable(true);
            try {
                TypedArray ta = activity.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless});
                Drawable ripple = ta.getDrawable(0);
                ta.recycle();
                if (ripple != null) tv.setBackground(ripple);
            } catch (Throwable ignored) {
            }
            tv.setOnClickListener(v -> onClick.run());
        } else {
            tv.setClickable(false);
            tv.setFocusable(false);
        }
        ThemeHelper.ensureMinTouchTarget(tv, 48);
        return tv;
    }

    private static void openExternalUrl(Activity activity, String url) {
        if (BuildConfig.KOSHER) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, activity.getString(R.string.diagnostics_no_browser_copied), Toast.LENGTH_SHORT).show();
        }
    }

    public static void showLicenseDialog(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        final int theme = PrefsManager.getThemeMode(activity);
        final int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        final int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        final int accent = ThemeHelper.getAccentColor(activity, theme);
        final int divider = ThemeHelper.getDividerColor(activity, theme);
        final boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        final boolean compact = ThemeHelper.isSmallScreen(activity) || ThemeHelper.isCompactLandscape(activity);
        final float d = activity.getResources().getDisplayMetrics().density;

        final String hebrewText = ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_license_text));
        final String englishText = loadBundledEnglishLicense(activity);

        final LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = Math.round(4 * d);
        body.setPadding(pad, Math.round(6 * d), pad, pad);

        final TextView tvNotice = new TextView(activity);
        tvNotice.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_license_english_hint)));
        tvNotice.setTextColor(accent);
        tvNotice.setTextSize(ThemeHelper.spScaled(activity, 12.4f));
        tvNotice.setTypeface(Typeface.DEFAULT_BOLD);
        tvNotice.setPadding(0, 0, 0, Math.round(10 * d));
        ThemeHelper.applySmartRtlText(tvNotice);
        body.addView(tvNotice);

        final TextView tvBody = new TextView(activity);
        tvBody.setText(hebrewText);
        tvBody.setTextColor(textPrimary);
        tvBody.setTextSize(ThemeHelper.spScaled(activity, 13.2f));
        tvBody.setLineSpacing(Math.round(2 * d), 1.2f);
        ThemeHelper.applySmartRtlText(tvBody);
        body.addView(tvBody, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        DialogScaffold.create(activity)
                .setCustomHeader(dismissDialog -> {
                    LinearLayout headerWrap = new LinearLayout(activity);
                    headerWrap.setOrientation(LinearLayout.VERTICAL);
                    headerWrap.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

                    LinearLayout headerRow = new LinearLayout(activity);
                    headerRow.setOrientation(LinearLayout.HORIZONTAL);
                    headerRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                    headerRow.setGravity(Gravity.CENTER_VERTICAL);
                    headerRow.setPadding(Math.round(2 * d), 0, Math.round(2 * d), Math.round(10 * d));

                    ImageButton btnBackTopLeft = ThemeHelper.createBorderlessSvgButton(
                            activity,
                            R.drawable.ic_arrow_back,
                            accent,
                            activity.getString(R.string.cd_back_to_about),
                            compact ? 34 : 38,
                            8,
                            v -> dismissDialog.run()
                    );
                    btnBackTopLeft.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                    headerRow.addView(btnBackTopLeft);

                    final LinearLayout titleCol = new LinearLayout(activity);
                    titleCol.setOrientation(LinearLayout.VERTICAL);
                    titleCol.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

                    final TextView tvHeader = new TextView(activity);
                    tvHeader.setText(activity.getString(R.string.about_license_short_title));
                    tvHeader.setTextColor(textPrimary);
                    tvHeader.setTextSize(ThemeHelper.spScaled(activity, compact ? 15.5f : 17f));
                    tvHeader.setTypeface(Typeface.DEFAULT_BOLD);
                    tvHeader.setMaxLines(1);
                    tvHeader.setEllipsize(TextUtils.TruncateAt.END);
                    ThemeHelper.applySmartRtlText(tvHeader);
                    titleCol.addView(tvHeader);

                    final TextView tvSub = new TextView(activity);
                    tvSub.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_license_short_sub)));
                    tvSub.setTextColor(textSecondary);
                    tvSub.setTextSize(ThemeHelper.spScaled(activity, compact ? 11.2f : 12f));
                    tvSub.setMaxLines(1);
                    tvSub.setEllipsize(TextUtils.TruncateAt.END);
                    ThemeHelper.applySmartRtlText(tvSub);
                    titleCol.addView(tvSub);

                    // מתג מעוצב למעבר לשפה האנגלית בשורת הכותרת העליונה
                    final LinearLayout langTogglePill = new LinearLayout(activity);
                    langTogglePill.setOrientation(LinearLayout.HORIZONTAL);
                    langTogglePill.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    langTogglePill.setGravity(Gravity.CENTER_VERTICAL);
                    langTogglePill.setPadding(
                            Math.round((compact ? 8 : 10) * d),
                            Math.round(3 * d),
                            Math.round((compact ? 6 : 8) * d),
                            Math.round(3 * d));

                    final GradientDrawable pillBg = new GradientDrawable();
                    pillBg.setCornerRadius(999f);
                    pillBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 24 : 14));
                    pillBg.setStroke(Math.max(1, Math.round(1 * d)),
                            ColorUtils.setAlphaComponent(divider, 140));
                    langTogglePill.setBackground(pillBg);

                    final TextView tvLang = new TextView(activity);
                    tvLang.setText(activity.getString(R.string.about_license_english_toggle));
                    tvLang.setTextColor(textSecondary);
                    tvLang.setTextSize(ThemeHelper.spScaled(activity, compact ? 11.2f : 12f));
                    tvLang.setTypeface(Typeface.DEFAULT_BOLD);
                    LinearLayout.LayoutParams langTxtLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    langTxtLp.setMarginEnd(Math.round(6 * d));
                    langTogglePill.addView(tvLang, langTxtLp);

                    final MaterialSwitch swEnglish = ThemeHelper.createThemedSwitch(activity, theme);
                    swEnglish.setContentDescription(activity.getString(R.string.about_license_btn_english));
                    swEnglish.setScaleX(0.84f);
                    swEnglish.setScaleY(0.84f);
                    langTogglePill.addView(swEnglish);

                    swEnglish.setOnCheckedChangeListener((buttonView, isEnglish) -> {
                        if (!PrefsManager.isReduceAnimations(activity)) {
                            AutoTransition tr = new AutoTransition();
                            tr.setDuration(180L);
                            TransitionManager.beginDelayedTransition(body, tr);
                        }
                        if (isEnglish) {
                            pillBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 44 : 26));
                            pillBg.setStroke(Math.max(1, Math.round(1.2f * d)),
                                    ColorUtils.setAlphaComponent(accent, 145));
                            tvLang.setTextColor(accent);

                            tvHeader.setText(activity.getString(R.string.about_license_english_title));
                            tvSub.setText(activity.getString(R.string.about_license_english_sub));
                            tvNotice.setVisibility(View.GONE);
                            body.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                            tvBody.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                            tvBody.setTextDirection(View.TEXT_DIRECTION_LTR);
                            tvBody.setGravity(Gravity.LEFT);
                            tvBody.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                            tvBody.setTextSize(ThemeHelper.spScaled(activity, 12.2f));
                            tvBody.setLineSpacing(Math.round(2 * d), 1.15f);
                            tvBody.setText(englishText);
                        } else {
                            pillBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 24 : 14));
                            pillBg.setStroke(Math.max(1, Math.round(1 * d)),
                                    ColorUtils.setAlphaComponent(divider, 140));
                            tvLang.setTextColor(textSecondary);

                            tvHeader.setText(activity.getString(R.string.about_license_short_title));
                            tvSub.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.about_license_short_sub)));
                            tvNotice.setVisibility(View.VISIBLE);
                            body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                            tvBody.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                            tvBody.setGravity(Gravity.RIGHT);
                            tvBody.setTextSize(ThemeHelper.spScaled(activity, 13.2f));
                            tvBody.setLineSpacing(Math.round(2 * d), 1.2f);
                            tvBody.setText(hebrewText);
                            ThemeHelper.applySmartRtlText(tvBody);
                        }
                    });
                    langTogglePill.setOnClickListener(v -> swEnglish.toggle());

                    LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    pillLp.setMargins(Math.round(6 * d), 0, Math.round(6 * d), 0);
                    headerRow.addView(langTogglePill, pillLp);

                    LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    titleLp.setMarginStart(Math.round(6 * d));
                    headerRow.addView(titleCol, titleLp);

                    headerWrap.addView(headerRow);

                    View sep = new View(activity);
                    sep.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 90));
                    headerWrap.addView(sep, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(1 * d))));

                    return headerWrap;
                })
                .setBody(body)
                .setMaxWidthsDp(500, 680)
                .show();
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
                + "Copyright (c) 2026 @אש התורה - File Manager Pro\n\n"
                + "Permission is granted for personal, private, non-commercial use only. "
                + "Commercial use requires prior explicit written permission from the copyright holder.";
    }
}
