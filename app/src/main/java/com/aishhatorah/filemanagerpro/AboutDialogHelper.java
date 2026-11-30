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
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

/**
 * מסך אודות נקי, מאוזן ונוח לקריאה עם שורת מדריך ורשיון שימוש (לשימוש אישי בלבד).
 */
public class AboutDialogHelper {

    public static void show(Activity activity) {
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        int divider = ThemeHelper.getDividerColor(activity, theme);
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
        int vPad = Math.round((compact ? 12 : 16) * d);
        root.setPadding(hPad, vPad, hPad, Math.round((compact ? 12 : 14) * d));
        root.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(scroll)
                .create();

        // לוגו נקי במרכז ללא מסגרות מוגזמות
        int logoPx = ThemeHelper.dpScaled(activity, compact ? 48 : 56);
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.ic_app_logo);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(logoPx, logoPx);
        logoLp.topMargin = Math.round(2 * d);
        logoLp.bottomMargin = Math.round(6 * d);
        root.addView(logo, logoLp);

        TextView tvAppNameVersion = new TextView(activity);
        tvAppNameVersion.setText(ThemeHelper.formatBidiRtlText(
                "גרסה v" + BuildConfig.VERSION_NAME + "  •  File Manager Pro"));
        tvAppNameVersion.setTextDirection(View.TEXT_DIRECTION_RTL);
        tvAppNameVersion.setTextColor(accent);
        tvAppNameVersion.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.5f : 14.5f));
        tvAppNameVersion.setTypeface(Typeface.DEFAULT_BOLD);
        tvAppNameVersion.setGravity(Gravity.CENTER);
        tvAppNameVersion.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvAppNameVersion.setPadding(0, 0, 0, Math.round(3 * d));
        root.addView(tvAppNameVersion, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("מנהל קבצים מתקדם ומהיר לאנדרואיד");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 14.5f : 15.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        tvTitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tvTitle.setPadding(0, 0, 0, Math.round((compact ? 8 : 10) * d));
        root.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // כרטיס פיתוח וקישורים מסודר ופשוט
        LinearLayout creditCard = new LinearLayout(activity);
        creditCard.setOrientation(LinearLayout.VERTICAL);
        creditCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        creditCard.setGravity(Gravity.CENTER);
        int cPad = Math.round((compact ? 10 : 12) * d);
        creditCard.setPadding(cPad, cPad, cPad, cPad);
        creditCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 14f, true, false));

        TextView tvDevLine = new TextView(activity);
        tvDevLine.setText("פיתוח והנדסה: @אש התורה");
        tvDevLine.setTextColor(textPrimary);
        tvDevLine.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.8f : 14.5f));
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
        linksLp.topMargin = Math.round(5 * d);
        linksRow.setLayoutParams(linksLp);

        int linkColor = dark ? Color.parseColor("#60A5FA") : Color.parseColor("#1D4ED8");

        linksRow.addView(buildLinkText(activity, "במתמחים טופ", linkColor, d, v ->
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(activity.getString(R.string.mitmachim_url))))));

        TextView dotSep = new TextView(activity);
        dotSep.setText("  •  ");
        dotSep.setTextColor(textSecondary);
        dotSep.setTextSize(ThemeHelper.spScaled(activity, 13f));
        linksRow.addView(dotSep);

        linksRow.addView(buildLinkText(activity, "בעוגן פליי", linkColor, d, v ->
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(activity.getString(R.string.ogenplay_url))))));

        creditCard.addView(linksRow);

        LinearLayout.LayoutParams creditLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        creditLp.bottomMargin = Math.round((compact ? 10 : 12) * d);
        root.addView(creditCard, creditLp);

        // רשימת אפשרויות נקייה בתוך כרטיסייה אחת רגילה ומסודרת
        LinearLayout menuCard = new LinearLayout(activity);
        menuCard.setOrientation(LinearLayout.VERTICAL);
        menuCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        menuCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 14f, true, false));

        menuCard.addView(buildActionRow(
                activity, R.drawable.ic_downloads,
                "בדיקת עדכונים והתקנה אוטומטית",
                "חיפוש גרסה חדשה והתקנה ישירה",
                accent, textPrimary, textSecondary, d, compact,
                v -> UpdateChecker.checkForUpdates(activity, true)));

        addRowDivider(menuCard, divider, d);

        menuCard.addView(buildActionRow(
                activity, R.drawable.ic_documents,
                "יומן שינויים",
                "כל החידושים והתיקונים בגרסאות האפליקציה",
                accent, textPrimary, textSecondary, d, compact,
                v -> ChangelogDialogHelper.show(activity)));

        addRowDivider(menuCard, divider, d);

        menuCard.addView(buildActionRow(
                activity, R.drawable.ic_info,
                "מדריך ורשיון שימוש",
                "מדריך הכלים המלא ותנאי השימוש האישי באפליקציה",
                accent, textPrimary, textSecondary, d, compact,
                v -> {
                    activity.startActivity(new Intent(activity, UserGuideActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                }));

        addRowDivider(menuCard, divider, d);

        menuCard.addView(buildActionRow(
                activity, R.drawable.ic_bug_report,
                "יומן שגיאות ודיווח תקלות",
                "צפייה בלוגים, ייצוא לקובץ ושליחת דיווח",
                dark ? Color.parseColor("#FB7185") : Color.parseColor("#E11D48"),
                textPrimary, textSecondary, d, compact,
                v -> {
                    activity.startActivity(new Intent(activity, DiagnosticsActivity.class));
                    ThemeHelper.overrideOpenTransition(activity);
                }));

        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        menuLp.bottomMargin = Math.round((compact ? 10 : 12) * d);
        root.addView(menuCard, menuLp);

        Button btnClose = ThemedDialogHelper.createThemedButton(activity, "סגור", theme, true, false);
        btnClose.setOnClickListener(v -> dialog.dismiss());
        root.addView(btnClose, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(root);
        dialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, dialog);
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

    private static LinearLayout buildActionRow(
            Activity activity,
            int iconRes,
            String title,
            String subtitle,
            int iconColor,
            int fgTitle,
            int fgSub,
            float d,
            boolean compact,
            View.OnClickListener listener
    ) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        int padH = Math.round((compact ? 12 : 14) * d);
        int padV = Math.round((compact ? 9 : 11) * d);
        row.setPadding(padH, padV, padH, padV);

        try {
            TypedArray ta = activity.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable ripple = ta.getDrawable(0);
            ta.recycle();
            if (ripple != null) {
                row.setBackground(ripple);
            }
        } catch (Throwable ignored) {
        }

        ImageView ivIcon = new ImageView(activity);
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(iconColor);
        int icSz = ThemeHelper.dpScaled(activity, compact ? 20 : 22);
        row.addView(ivIcon, new LinearLayout.LayoutParams(icSz, icSz));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(Math.round(12 * d));
        tLp.setMarginEnd(Math.round(6 * d));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(fgTitle);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 13.5f : 14.2f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        tvSub.setText(ThemeHelper.formatBidiRtlText(subtitle));
        tvSub.setTextColor(fgSub);
        tvSub.setTextSize(ThemeHelper.spScaled(activity, compact ? 11.2f : 11.8f));
        tvSub.setMaxLines(1);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvSub);
        textCol.addView(tvSub);
        row.addView(textCol, tLp);

        ImageView ivArrow = new ImageView(activity);
        ivArrow.setImageResource(R.drawable.ic_chevron_left);
        ivArrow.setColorFilter(ColorUtils.setAlphaComponent(fgSub, 175));
        int arrowSz = ThemeHelper.dpScaled(activity, 18);
        row.addView(ivArrow, new LinearLayout.LayoutParams(arrowSz, arrowSz));

        row.setOnClickListener(listener);
        return row;
    }

    private static void addRowDivider(LinearLayout parent, int dividerColor, float d) {
        View div = new View(parent.getContext());
        div.setBackgroundColor(ColorUtils.setAlphaComponent(dividerColor, 110));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(0.75f * d)));
        lp.setMarginStart(Math.round(44 * d));
        lp.setMarginEnd(Math.round(12 * d));
        parent.addView(div, lp);
    }
}
