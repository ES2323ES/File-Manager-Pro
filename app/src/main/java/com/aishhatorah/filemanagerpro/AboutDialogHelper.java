package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.text.TextUtils;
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

/**
 * מסך אודות בעיצוב זכוכית מודרני עם הילה רכה ללוגו וכרטיסיות פעולה צפות ומוגבהות.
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
        root.setClipChildren(false);
        root.setClipToPadding(false);
        float d = activity.getResources().getDisplayMetrics().density;
        int hPad = Math.round((compact ? 14 : 18) * d);
        int vPad = Math.round((compact ? 10 : 14) * d);
        root.setPadding(hPad, vPad, hPad, Math.round((compact ? 14 : 18) * d));
        root.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(scroll)
                .create();

        // שורת כותרת עליונה: לוגו האפליקציה בתוך הילה שקופה ממורכזת וכפתור סגירה בפינה
        FrameLayout headerOverlay = new FrameLayout(activity);
        headerOverlay.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int haloPx = ThemeHelper.dpScaled(activity, compact ? 64 : 74);
        int logoPx = ThemeHelper.dpScaled(activity, compact ? 46 : 54);
        FrameLayout logoHalo = new FrameLayout(activity);
        GradientDrawable haloBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{
                        ColorUtils.setAlphaComponent(accent, dark ? 54 : 36),
                        ColorUtils.setAlphaComponent(accent, dark ? 16 : 12)
                });
        haloBg.setShape(GradientDrawable.OVAL);
        haloBg.setStroke(Math.max(1, Math.round(1.2f * d)), ColorUtils.setAlphaComponent(accent, dark ? 110 : 85));
        logoHalo.setBackground(haloBg);
        logoHalo.setElevation(4f * d);

        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.ic_app_logo);
        logoHalo.addView(logo, new FrameLayout.LayoutParams(logoPx, logoPx, Gravity.CENTER));

        FrameLayout.LayoutParams haloLp = new FrameLayout.LayoutParams(
                haloPx, haloPx, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        haloLp.topMargin = Math.round(4 * d);
        haloLp.bottomMargin = Math.round(4 * d);
        headerOverlay.addView(logoHalo, haloLp);

        ImageButton btnCloseIcon = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_close, textSecondary, "סגור", 36, 7, v -> dialog.dismiss());
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                ThemeHelper.dpScaled(activity, 36), ThemeHelper.dpScaled(activity, 36),
                Gravity.TOP | Gravity.END);
        headerOverlay.addView(btnCloseIcon, closeLp);
        root.addView(headerOverlay);

        TextView tvAppNameVersion = new TextView(activity);
        tvAppNameVersion.setText(ThemeHelper.formatBidiRtlText(
                "גרסה v" + BuildConfig.VERSION_NAME + "  •  File Manager Pro"));
        tvAppNameVersion.setTextDirection(View.TEXT_DIRECTION_RTL);
        tvAppNameVersion.setTextColor(accent);
        tvAppNameVersion.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.5f : 14.5f));
        tvAppNameVersion.setTypeface(Typeface.DEFAULT_BOLD);
        tvAppNameVersion.setGravity(Gravity.CENTER);
        tvAppNameVersion.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvAppNameVersion.setPadding(0, Math.round(4 * d), 0, Math.round(3 * d));
        root.addView(tvAppNameVersion, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("מנהל קבצים מתקדם ומהיר לאנדרואיד");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 14.5f : 15.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        tvTitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvTitle.setPadding(0, 0, 0, Math.round((compact ? 8 : 12) * d));
        root.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // משבצת פיתוח והנדסה צפה מזכוכית
        LinearLayout creditCard = new LinearLayout(activity);
        creditCard.setOrientation(LinearLayout.VERTICAL);
        creditCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        creditCard.setGravity(Gravity.CENTER);
        int cPad = Math.round((compact ? 10 : 13) * d);
        creditCard.setPadding(cPad, cPad, cPad, cPad);
        creditCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 16f, false, true));
        creditCard.setElevation(4.5f * d);

        TextView tvDevLine = new TextView(activity);
        tvDevLine.setText("פיתוח והנדסה: @אש התורה");
        tvDevLine.setTextColor(textPrimary);
        tvDevLine.setTextSize(ThemeHelper.spScaled(activity, compact ? 14f : 15f));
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
        linksLp.topMargin = Math.round(7 * d);
        linksRow.setLayoutParams(linksLp);

        int linkBlue = dark ? Color.parseColor("#60A5FA") : Color.parseColor("#1D4ED8");

        TextView tvMitmachimLink = buildPillLink(activity, "במתמחים טופ", linkBlue, d, v ->
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(activity.getString(R.string.mitmachim_url)))));
        linksRow.addView(tvMitmachimLink);

        View spacer = new View(activity);
        linksRow.addView(spacer, new LinearLayout.LayoutParams(Math.round(10 * d), 1));

        TextView tvOgenPlayLink = buildPillLink(activity, "בעוגן פליי", linkBlue, d, v ->
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(activity.getString(R.string.ogenplay_url)))));
        linksRow.addView(tvOgenPlayLink);

        creditCard.addView(linksRow);

        LinearLayout.LayoutParams creditLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        creditLp.bottomMargin = Math.round((compact ? 10 : 14) * d);
        root.addView(creditCard, creditLp);

        // כפתורי כרטיסייה צפים עם צל עדין, אייקון SVG, כותרת משנה וחץ מוביל
        root.addView(buildFloatingActionCard(
                activity, theme, R.drawable.ic_downloads,
                "בדיקת עדכונים והתקנה אוטומטית",
                "חיפוש גרסה חדשה והתקנה ישירה",
                true, accent, ThemeHelper.getOnAccentTextColor(accent),
                ColorUtils.setAlphaComponent(ThemeHelper.getOnAccentTextColor(accent), 210),
                v -> UpdateChecker.checkForUpdates(activity, true)));

        root.addView(buildFloatingActionCard(
                activity, theme, R.drawable.ic_documents,
                "יומן שינויים",
                "כל החידושים והשיפורים בגרסאות האחרונות",
                false, accent, textPrimary, textSecondary,
                v -> ChangelogDialogHelper.show(activity)));

        root.addView(buildFloatingActionCard(
                activity, theme, R.drawable.ic_info,
                "מדריך למשתמש",
                "הסבר מפורט על הכלים, הקיצורים והמחוות",
                false, accent, textPrimary, textSecondary,
                v -> {
                    activity.startActivity(new Intent(activity, UserGuideActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                }));

        root.addView(buildFloatingActionCard(
                activity, theme, R.drawable.ic_bug_report,
                "יומן שגיאות ודיווח תקלות",
                "צפייה בלוגים, ייצוא לקובץ ושליחת דיווח",
                false, dark ? Color.parseColor("#FB7185") : Color.parseColor("#E11D48"),
                textPrimary, textSecondary,
                v -> {
                    activity.startActivity(new Intent(activity, DiagnosticsActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                }));

        scroll.addView(root);
        dialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, dialog);
    }

    private static TextView buildPillLink(Activity activity, String text, int color, float d, View.OnClickListener l) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setClickable(true);
        tv.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(999f);
        bg.setColor(ColorUtils.setAlphaComponent(color, 22));
        bg.setStroke(Math.max(1, Math.round(d)), ColorUtils.setAlphaComponent(color, 70));
        tv.setBackground(bg);
        tv.setPadding(Math.round(12 * d), Math.round(5 * d), Math.round(12 * d), Math.round(5 * d));
        tv.setOnClickListener(l);
        return tv;
    }

    private static LinearLayout buildFloatingActionCard(
            Activity activity,
            int theme,
            int iconRes,
            String title,
            String subtitle,
            boolean primaryAccent,
            int tintColor,
            int fgTitle,
            int fgSub,
            View.OnClickListener listener
    ) {
        float d = activity.getResources().getDisplayMetrics().density;
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        boolean compact = ThemeHelper.isCompactLandscape(activity) || ThemeHelper.isSmallScreen(activity);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);

        GradientDrawable baseBg = new GradientDrawable();
        baseBg.setCornerRadius(Math.round(16 * d));
        if (primaryAccent) {
            int endColor = ColorUtils.blendARGB(tintColor, dark ? Color.BLACK : Color.WHITE, 0.14f);
            baseBg.setOrientation(GradientDrawable.Orientation.RIGHT_LEFT);
            baseBg.setColors(new int[]{tintColor, endColor});
            baseBg.setStroke(Math.max(1, Math.round(1.1f * d)), ColorUtils.setAlphaComponent(Color.WHITE, 105));
            card.setElevation(7f * d);
        } else {
            int surface = ThemeHelper.getGlassCardFillColor(activity, theme, true);
            baseBg.setColor(ColorUtils.blendARGB(surface, tintColor, dark ? 0.10f : 0.05f));
            baseBg.setStroke(Math.max(1, Math.round(1.1f * d)),
                    ColorUtils.setAlphaComponent(tintColor, dark ? 115 : 85));
            card.setElevation(4.5f * d);
        }

        Drawable finalBg = baseBg;
        try {
            TypedArray ta = activity.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable ripple = ta.getDrawable(0);
            ta.recycle();
            if (ripple != null) {
                finalBg = new LayerDrawable(new Drawable[]{baseBg, ripple});
            }
        } catch (Throwable ignored) {
        }
        card.setBackground(finalBg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Math.round(3 * d);
        lp.rightMargin = Math.round(3 * d);
        lp.bottomMargin = Math.round((compact ? 8 : 10) * d);
        card.setLayoutParams(lp);
        int padH = Math.round((compact ? 11 : 13) * d);
        int padV = Math.round((compact ? 9 : 11) * d);
        card.setPadding(padH, padV, padH, padV);

        // אייקון מוביל בתוך תג מעוגל
        int badgeSz = ThemeHelper.dpScaled(activity, compact ? 34 : 38);
        FrameLayout badge = new FrameLayout(activity);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(Math.round(11 * d));
        if (primaryAccent) {
            badgeBg.setColor(ColorUtils.setAlphaComponent(fgTitle, 38));
        } else {
            badgeBg.setColor(ColorUtils.setAlphaComponent(tintColor, dark ? 44 : 26));
        }
        badge.setBackground(badgeBg);

        ImageView ivIcon = new ImageView(activity);
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(primaryAccent ? fgTitle : tintColor);
        int icSz = ThemeHelper.dpScaled(activity, compact ? 18 : 20);
        badge.addView(ivIcon, new FrameLayout.LayoutParams(icSz, icSz, Gravity.CENTER));
        card.addView(badge, new LinearLayout.LayoutParams(badgeSz, badgeSz));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(Math.round(11 * d));
        tLp.setMarginEnd(Math.round(6 * d));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(fgTitle);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 13f : 13.8f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        tvSub.setText(ThemeHelper.formatBidiRtlText(subtitle));
        tvSub.setTextColor(fgSub);
        tvSub.setTextSize(ThemeHelper.spScaled(activity, compact ? 11f : 11.6f));
        tvSub.setMaxLines(1);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvSub);
        textCol.addView(tvSub);
        card.addView(textCol, tLp);

        ImageView ivArrow = new ImageView(activity);
        ivArrow.setImageResource(R.drawable.ic_chevron_left);
        ivArrow.setColorFilter(primaryAccent ? fgTitle : ColorUtils.setAlphaComponent(tintColor, 190));
        int arrowSz = ThemeHelper.dpScaled(activity, 18);
        card.addView(ivArrow, new LinearLayout.LayoutParams(arrowSz, arrowSz));

        card.setOnClickListener(listener);
        return card;
    }
}
