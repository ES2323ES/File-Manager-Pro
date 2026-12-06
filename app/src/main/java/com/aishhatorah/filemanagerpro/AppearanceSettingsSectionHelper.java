package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * מחלקה משותפת לבניית אזור "מראה וערכת נושא" כולל ערכות נושא, צבע דגש,
 * בחירת גופן מובנה או אישי (.ttf/.otf), קנה מידה, שקיפות זכוכית ותמונת רקע.
 * משמשת גם את מסך ההגדרות וגם את מסך ההתקנה והפתיחה הראשונית.
 */
public final class AppearanceSettingsSectionHelper {

    public interface AppearanceCallbacks {
        void onFullRefreshNeeded();
        void onBackdropUpdatedOnly();
        void onLaunchWallpaperPicker();
        void onLaunchCustomFontPicker();
    }

    private AppearanceSettingsSectionHelper() {
    }

    public static void populate(
            Activity activity,
            LinearLayout box,
            View rootBackdropTarget,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark,
            int dangerColor,
            AppearanceCallbacks cb
    ) {
        if (activity == null || box == null) return;

        TextView tvThemeSub = new TextView(activity);
        tvThemeSub.setText("ערכה פעילה: " + ThemeHelper.getThemeNameHe(theme));
        tvThemeSub.setTextColor(textSecondary);
        tvThemeSub.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvThemeSub.setPadding(0, dp(activity, 4), 0, dp(activity, 10));
        ThemeHelper.applySmartRtlText(tvThemeSub);
        box.addView(tvThemeSub);

        int[] themeIds = {
                PrefsManager.THEME_LIGHT,
                PrefsManager.THEME_SLATE,
                PrefsManager.THEME_DARK,
                PrefsManager.THEME_AMOLED,
                PrefsManager.THEME_OCEAN,
                PrefsManager.THEME_FOREST,
                PrefsManager.THEME_NEON,
                PrefsManager.THEME_ROSE,
                PrefsManager.THEME_PURPLE,
                PrefsManager.THEME_AMBER,
                PrefsManager.THEME_TEAL,
                PrefsManager.THEME_SYSTEM
        };
        float screenWidthDp = activity.getResources().getDisplayMetrics().widthPixels
                / Math.max(1f, activity.getResources().getDisplayMetrics().density);
        int themeCols = screenWidthDp >= 560f ? 4 : (screenWidthDp < 300f ? 2 : 3);
        for (int rowStart = 0; rowStart < themeIds.length; rowStart += themeCols) {
            LinearLayout tRow = new LinearLayout(activity);
            tRow.setOrientation(LinearLayout.HORIZONTAL);
            tRow.setWeightSum((float) themeCols);
            int end = Math.min(themeIds.length, rowStart + themeCols);
            for (int i = rowStart; i < rowStart + themeCols; i++) {
                if (i >= end) {
                    View spacer = new View(activity);
                    LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(activity, 68), 1f);
                    sLp.setMargins(dp(activity, 4), 0, dp(activity, 4), 0);
                    tRow.addView(spacer, sLp);
                    continue;
                }
                final int tId = themeIds[i];
                View cardItem = createEqualThemeCard(
                        activity,
                        tId,
                        ThemeHelper.getThemeNameHe(tId),
                        theme == tId,
                        accent,
                        divider,
                        dark,
                        () -> {
                            PrefsManager.setThemeMode(activity, tId);
                            PrefsManager.setCustomAccentColor(activity, 0);
                            ThemeHelper.invalidateSystemPaletteCache();
                            if (cb != null) cb.onFullRefreshNeeded();
                        });
                tRow.addView(cardItem);
            }
            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (rowStart > 0) trLp.topMargin = dp(activity, 8);
            box.addView(tRow, trLp);
        }

        // צבע דגש
        TextView tvAccentLabel = new TextView(activity);
        tvAccentLabel.setText("צבע דגש");
        tvAccentLabel.setTextColor(textPrimary);
        tvAccentLabel.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvAccentLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvAccentLabel.setPadding(0, dp(activity, 16), 0, dp(activity, 10));
        ThemeHelper.applySmartRtlText(tvAccentLabel);
        box.addView(tvAccentLabel);

        int currentCustomAccent = PrefsManager.getCustomAccentColor(activity);
        int[] swatches = {
                0,
                Color.parseColor("#1D4ED8"),
                Color.parseColor("#0284C7"),
                Color.parseColor("#0891B2"),
                Color.parseColor("#0D9488"),
                Color.parseColor("#059669"),
                Color.parseColor("#16A34A"),
                Color.parseColor("#65A30D"),
                Color.parseColor("#D97706"),
                Color.parseColor("#EA580C"),
                Color.parseColor("#DC2626"),
                Color.parseColor("#E11D48"),
                Color.parseColor("#DB2777"),
                Color.parseColor("#9333EA"),
                Color.parseColor("#7C3AED"),
                Color.parseColor("#4F46E5")
        };
        int swatchCols = 8;
        int dotSizeDp = screenWidthDp < 330f ? 21 : (screenWidthDp < 360f ? 24 : 27);
        int dotMarginDp = screenWidthDp < 360f ? 3 : 4;
        for (int rowStart = 0; rowStart < swatches.length; rowStart += swatchCols) {
            LinearLayout swatchRow = new LinearLayout(activity);
            swatchRow.setOrientation(LinearLayout.HORIZONTAL);
            swatchRow.setGravity(Gravity.CENTER);
            int end = Math.min(swatches.length, rowStart + swatchCols);
            for (int i = rowStart; i < end; i++) {
                final int swColor = swatches[i];
                View dot = new View(activity);
                int sz = dp(activity, dotSizeDp);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(sz, sz);
                dlp.setMargins(dp(activity, dotMarginDp), 0, dp(activity, dotMarginDp), 0);
                dot.setLayoutParams(dlp);
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.OVAL);
                gd.setColor(swColor == 0 ? ThemeHelper.getThemePreviewAccentColor(activity, theme) : swColor);
                boolean sel = currentCustomAccent == swColor;
                gd.setStroke(sel ? dp(activity, 3) : dp(activity, 1), sel ? textPrimary : divider);
                dot.setBackground(gd);
                dot.setOnClickListener(v -> {
                    PrefsManager.setCustomAccentColor(activity, swColor);
                    Toast.makeText(activity, swColor == 0 ? "חזר לצבע ברירת המחדל של הערכה" : "צבע הדגש עודכן", Toast.LENGTH_SHORT).show();
                    if (cb != null) cb.onFullRefreshNeeded();
                });
                swatchRow.addView(dot);
            }
            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (rowStart > 0) srLp.topMargin = dp(activity, 9);
            box.addView(swatchRow, srLp);
        }

        // בחירת גופן (פונט) מובנה או אישי
        addRowDivider(activity, box, divider, 16, 4);
        TextView tvFontHeader = new TextView(activity);
        tvFontHeader.setText(activity.getString(R.string.settings_font_header));
        tvFontHeader.setTextColor(textPrimary);
        tvFontHeader.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvFontHeader.setTypeface(Typeface.DEFAULT_BOLD);
        tvFontHeader.setPadding(0, dp(activity, 6), 0, dp(activity, 2));
        ThemeHelper.applySmartRtlText(tvFontHeader);
        box.addView(tvFontHeader);

        TextView tvFontSub = new TextView(activity);
        tvFontSub.setText(activity.getString(R.string.settings_font_pick_sub));
        tvFontSub.setTextColor(textSecondary);
        tvFontSub.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
        tvFontSub.setPadding(0, 0, 0, dp(activity, 10));
        ThemeHelper.applySmartRtlText(tvFontSub);
        box.addView(tvFontSub);

        String activeFontKey = PrefsManager.getAppFontKey(activity);
        List<FontManager.FontOption> fontOptions = FontManager.getBuiltInOptions();
        int fontCols = screenWidthDp >= 560f ? 3 : 2;
        for (int rowStart = 0; rowStart < fontOptions.size(); rowStart += fontCols) {
            LinearLayout fRow = new LinearLayout(activity);
            fRow.setOrientation(LinearLayout.HORIZONTAL);
            fRow.setWeightSum((float) fontCols);
            int end = Math.min(fontOptions.size(), rowStart + fontCols);
            for (int i = rowStart; i < rowStart + fontCols; i++) {
                if (i >= end) {
                    View spacer = new View(activity);
                    LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(activity, 64), 1f);
                    sLp.setMargins(dp(activity, 4), 0, dp(activity, 4), 0);
                    fRow.addView(spacer, sLp);
                    continue;
                }
                final FontManager.FontOption opt = fontOptions.get(i);
                boolean isSel = opt.key.equals(activeFontKey);
                fRow.addView(createFontOptionCard(activity, opt, isSel, accent, textPrimary, textSecondary, divider, dark, () -> {
                    PrefsManager.setAppFontKey(activity, opt.key);
                    FontManager.invalidateCache();
                    Toast.makeText(activity,
                            activity.getString(R.string.settings_font_applied, opt.shortNameHe),
                            Toast.LENGTH_SHORT).show();
                    if (cb != null) cb.onFullRefreshNeeded();
                }));
            }
            LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (rowStart > 0) frLp.topMargin = dp(activity, 8);
            box.addView(fRow, frLp);
        }

        boolean isCustomFontActive = FontManager.KEY_CUSTOM.equals(activeFontKey)
                && !PrefsManager.getCustomFontPath(activity).isEmpty()
                && new File(PrefsManager.getCustomFontPath(activity)).exists();
        String customFontSub = isCustomFontActive
                ? activity.getString(R.string.settings_font_custom_prefix, FontManager.getActiveFontDisplayName(activity).replaceFirst("^מותאם אישית:\\s*", ""))
                : activity.getString(R.string.settings_font_picker_title);
        LinearLayout customFontRow = createFontActionRow(
                activity,
                activity.getString(R.string.settings_font_pick_custom),
                customFontSub,
                isCustomFontActive,
                accent,
                textPrimary,
                textSecondary,
                divider,
                dark,
                () -> {
                    if (cb != null) cb.onLaunchCustomFontPicker();
                }
        );
        LinearLayout.LayoutParams cfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cfLp.topMargin = dp(activity, 10);
        box.addView(customFontRow, cfLp);

        // גודל תצוגה
        addRowDivider(activity, box, divider, 14, 4);
        float currentScale = PrefsManager.getUiScale(activity);
        LinearLayout scaleHeaderRow = new LinearLayout(activity);
        scaleHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        scaleHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        scaleHeaderRow.setPadding(0, dp(activity, 8), 0, dp(activity, 4));

        TextView tvScaleLabel = new TextView(activity);
        tvScaleLabel.setText(String.format(Locale.US, "גודל תצוגה: %.0f%%", currentScale * 100f));
        tvScaleLabel.setTextColor(textPrimary);
        tvScaleLabel.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvScaleLabel.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvScaleLabel);
        scaleHeaderRow.addView(tvScaleLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final SeekBar sbScale = new SeekBar(activity);
        boolean isScaleDefault = Math.abs(currentScale - 1.05f) < 0.015f;
        final ImageButton btnResetScale = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_reset, isScaleDefault ? textSecondary : accent,
                activity.getString(R.string.setting_display_size_reset), 32, 6, null);
        btnResetScale.setAlpha(isScaleDefault ? 0.5f : 1.0f);
        btnResetScale.setOnClickListener(v -> {
            PrefsManager.setUiScale(activity, 1.05f);
            sbScale.setProgress(20);
            tvScaleLabel.setText("גודל תצוגה: 105%");
            btnResetScale.setColorFilter(textSecondary);
            btnResetScale.setAlpha(0.5f);
            Toast.makeText(activity, activity.getString(R.string.setting_display_size_reset_toast), Toast.LENGTH_SHORT).show();
        });
        scaleHeaderRow.addView(btnResetScale);
        box.addView(scaleHeaderRow);

        ThemeHelper.applySeekBarTint(sbScale, accent);
        sbScale.setMax(40);
        sbScale.setProgress(Math.max(0, Math.min(40, Math.round((currentScale - 0.85f) * 100f))));
        sbScale.setPadding(sbScale.getPaddingLeft(), dp(activity, 4), sbScale.getPaddingRight(), dp(activity, 8));
        sbScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float val = 0.85f + (progress / 100f);
                tvScaleLabel.setText(String.format(Locale.US, "גודל תצוגה: %.0f%%", val * 100f));
                boolean defNow = Math.abs(val - 1.05f) < 0.015f;
                btnResetScale.setColorFilter(defNow ? textSecondary : accent);
                btnResetScale.setAlpha(defNow ? 0.5f : 1.0f);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                float val = 0.85f + (seekBar.getProgress() / 100f);
                PrefsManager.setUiScale(activity, val);
                Toast.makeText(activity,
                        String.format(Locale.US, "גודל תצוגה נשמר: %.0f%%", val * 100f),
                        Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(sbScale);

        addSwitchRow(activity, box, theme,
                "הפחתת אנימציות",
                "קיצור וביטול של מעברים ואנימציות בממשק",
                PrefsManager.isReduceAnimations(activity),
                textPrimary, textSecondary, divider,
                checked -> PrefsManager.setReduceAnimations(activity, checked));

        // עוצמת שקיפות זכוכית (3 דרגות)
        addRowDivider(activity, box, divider, 2, 4);
        TextView tvGlassTitle = new TextView(activity);
        tvGlassTitle.setText(activity.getString(R.string.setting_glass_opacity_title));
        tvGlassTitle.setTextColor(textPrimary);
        tvGlassTitle.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvGlassTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvGlassTitle.setPadding(0, dp(activity, 6), 0, dp(activity, 6));
        ThemeHelper.applySmartRtlText(tvGlassTitle);
        box.addView(tvGlassTitle);

        LinearLayout glassRow = new LinearLayout(activity);
        glassRow.setOrientation(LinearLayout.HORIZONTAL);
        glassRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        glassRow.setBaselineAligned(false);
        glassRow.setWeightSum(3f);
        int curGlassLevel = PrefsManager.getGlassOpacityLevel(activity);
        int[] glassLevels = {
                PrefsManager.GLASS_OPACITY_SOFT,
                PrefsManager.GLASS_OPACITY_BALANCED,
                PrefsManager.GLASS_OPACITY_OPAQUE
        };
        int[] glassLabels = {
                R.string.setting_glass_opacity_soft,
                R.string.setting_glass_opacity_balanced,
                R.string.setting_glass_opacity_opaque
        };
        int equalMinH = dp(activity, 52);
        for (int i = 0; i < 3; i++) {
            final int gLvl = glassLevels[i];
            boolean activeLvl = curGlassLevel == gLvl;
            Button btnLvl = ThemedDialogHelper.createThemedButton(
                    activity, activity.getString(glassLabels[i]), theme, activeLvl, false);
            btnLvl.setTextSize(ThemeHelper.spScaled(activity, 12f));
            btnLvl.setMinHeight(equalMinH);
            btnLvl.setMinimumHeight(equalMinH);
            btnLvl.setGravity(Gravity.CENTER);
            btnLvl.setMaxLines(2);
            btnLvl.setPadding(dp(activity, 6), dp(activity, 6), dp(activity, 6), dp(activity, 6));
            LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i < 2) gLp.setMarginEnd(dp(activity, 6));
            btnLvl.setLayoutParams(gLp);
            btnLvl.setOnClickListener(v -> {
                PrefsManager.setGlassOpacityLevel(activity, gLvl);
                if (cb != null) cb.onFullRefreshNeeded();
            });
            glassRow.addView(btnLvl);
        }
        LinearLayout.LayoutParams glassRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glassRowLp.bottomMargin = dp(activity, 6);
        box.addView(glassRow, glassRowLp);

        // תמונת רקע וטשטוש
        addRowDivider(activity, box, divider, 4, 6);
        TextView tvWallTitle = new TextView(activity);
        tvWallTitle.setText("תמונת רקע וטשטוש");
        tvWallTitle.setTextColor(accent);
        tvWallTitle.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvWallTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvWallTitle.setPadding(0, dp(activity, 6), 0, dp(activity, 4));
        ThemeHelper.applySmartRtlText(tvWallTitle);
        box.addView(tvWallTitle);

        boolean hasWall = ThemeHelper.hasWallpaper(activity);
        addActionListRow(activity, box,
                hasWall ? "החלפת תמונת רקע" : "בחירת תמונת רקע",
                hasWall ? "תמונת רקע אישית פעילה ברקע האפליקציה" : "בחר תמונה מהגלריה לרקע שקוף ומטושטש",
                R.drawable.ic_wallpaper,
                accent, textPrimary, textSecondary, true,
                v -> {
                    if (cb != null) cb.onLaunchWallpaperPicker();
                });

        if (hasWall) {
            addActionListRow(activity, box,
                    "הסרת תמונת רקע",
                    "חזרה לרקע ערכת הנושא בלבד",
                    R.drawable.ic_delete,
                    dangerColor, dangerColor, textSecondary, false,
                    v -> {
                        String path = PrefsManager.getHomeWallpaperPath(activity);
                        if (path != null && !path.isEmpty()) {
                            try {
                                new File(path).delete();
                            } catch (Throwable ignored) {
                            }
                        }
                        PrefsManager.setHomeWallpaperPath(activity, null);
                        ThemeHelper.invalidateWallpaperCache();
                        Toast.makeText(activity, "תמונת הרקע הוסרה", Toast.LENGTH_SHORT).show();
                        if (cb != null) cb.onFullRefreshNeeded();
                    });
        }

        addRowDivider(activity, box, divider, 4, 6);
        int curBlur = PrefsManager.getWallpaperBlurRadius(activity);
        LinearLayout blurHeaderRow = new LinearLayout(activity);
        blurHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        blurHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        blurHeaderRow.setPadding(0, dp(activity, 6), 0, dp(activity, 4));

        TextView tvBlurLabel = new TextView(activity);
        tvBlurLabel.setText("עוצמת טשטוש רקע: " + (curBlur == 0 ? "0%" : Math.round((curBlur / 28f) * 100f) + "%"));
        tvBlurLabel.setTextColor(textPrimary);
        tvBlurLabel.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvBlurLabel.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvBlurLabel);
        blurHeaderRow.addView(tvBlurLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        boolean isBlurDefault = (curBlur == PrefsManager.DEFAULT_WALLPAPER_BLUR);
        final SeekBar sbBlur = new SeekBar(activity);
        final ImageButton btnResetBlur = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_reset, isBlurDefault ? textSecondary : accent,
                "איפוס טשטוש", 32, 6, null);
        btnResetBlur.setAlpha(isBlurDefault ? 0.5f : 1.0f);
        btnResetBlur.setOnClickListener(v -> {
            PrefsManager.setWallpaperBlurRadius(activity, PrefsManager.DEFAULT_WALLPAPER_BLUR);
            ThemeHelper.invalidateWallpaperCache();
            if (rootBackdropTarget != null) {
                ThemeHelper.applyWallpaperBackdrop(activity, rootBackdropTarget, theme);
            }
            sbBlur.setProgress(PrefsManager.DEFAULT_WALLPAPER_BLUR);
            tvBlurLabel.setText("עוצמת טשטוש רקע: " + Math.round((PrefsManager.DEFAULT_WALLPAPER_BLUR / 28f) * 100f) + "%");
            btnResetBlur.setColorFilter(textSecondary);
            btnResetBlur.setAlpha(0.5f);
            Toast.makeText(activity, "הטשטוש אופס לברירת המחדל", Toast.LENGTH_SHORT).show();
            if (cb != null) cb.onBackdropUpdatedOnly();
        });
        blurHeaderRow.addView(btnResetBlur);
        box.addView(blurHeaderRow);

        ThemeHelper.applySeekBarTint(sbBlur, accent);
        sbBlur.setMax(28);
        sbBlur.setProgress(curBlur);
        sbBlur.setPadding(sbBlur.getPaddingLeft(), dp(activity, 4), sbBlur.getPaddingRight(), dp(activity, 4));
        sbBlur.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvBlurLabel.setText("עוצמת טשטוש רקע: " + (progress == 0 ? "0%" : Math.round((progress / 28f) * 100f) + "%"));
                boolean defNow = (progress == PrefsManager.DEFAULT_WALLPAPER_BLUR);
                btnResetBlur.setColorFilter(defNow ? textSecondary : accent);
                btnResetBlur.setAlpha(defNow ? 0.5f : 1.0f);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                PrefsManager.setWallpaperBlurRadius(activity, seekBar.getProgress());
                ThemeHelper.invalidateWallpaperCache();
                if (rootBackdropTarget != null) {
                    ThemeHelper.applyWallpaperBackdrop(activity, rootBackdropTarget, theme);
                }
                if (cb != null) cb.onBackdropUpdatedOnly();
            }
        });
        box.addView(sbBlur);
    }

    public static Intent buildFontPickerIntent(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "font/ttf",
                "font/otf",
                "application/x-font-ttf",
                "application/x-font-opentype",
                "application/font-sfnt",
                "application/octet-stream"
        });
        return Intent.createChooser(intent, activity.getString(R.string.settings_font_picker_title));
    }

    private static View createFontOptionCard(
            Activity activity,
            FontManager.FontOption opt,
            boolean active,
            int accent,
            int textPrimary,
            int textSecondary,
            int divider,
            boolean dark,
            Runnable onClick
    ) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        card.setPadding(dp(activity, 10), dp(activity, 9), dp(activity, 10), dp(activity, 9));
        card.setForeground(createSelectableRipple(activity));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(activity, 14));
        cardBg.setColor(active
                ? ColorUtils.setAlphaComponent(accent, dark ? 48 : 26)
                : ColorUtils.setAlphaComponent(textPrimary, dark ? 14 : 8));
        cardBg.setStroke(dp(activity, active ? 2 : 1),
                active ? accent : ColorUtils.setAlphaComponent(divider, 160));
        card.setBackground(cardBg);

        Typeface sampleTf = FontManager.getBaseTypefaceForOption(activity, opt.key);

        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setTag(FontManager.TAG_KEEP_FONT);
        tvTitle.setTypeface(Typeface.create(sampleTf, Typeface.BOLD));
        tvTitle.setText(opt.shortNameHe);
        tvTitle.setTextColor(active ? accent : textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvTitle.setTextDirection(View.TEXT_DIRECTION_RTL);
        topRow.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (active) {
            ImageView ivCheck = new ImageView(activity);
            ivCheck.setImageResource(R.drawable.ic_check);
            ivCheck.setColorFilter(accent);
            topRow.addView(ivCheck, new LinearLayout.LayoutParams(dp(activity, 16), dp(activity, 16)));
        }
        card.addView(topRow);

        TextView tvPreview = new TextView(activity);
        tvPreview.setTag(FontManager.TAG_KEEP_FONT);
        tvPreview.setTypeface(sampleTf);
        tvPreview.setText("אבגד  •  Abc 123");
        tvPreview.setTextColor(textSecondary);
        tvPreview.setTextSize(ThemeHelper.spScaled(activity, 11.2f));
        tvPreview.setSingleLine(true);
        tvPreview.setEllipsize(TextUtils.TruncateAt.END);
        tvPreview.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = dp(activity, 3);
        card.addView(tvPreview, pLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(activity, 64), 1f);
        lp.setMargins(dp(activity, 4), 0, dp(activity, 4), 0);
        card.setLayoutParams(lp);
        card.setOnClickListener(v -> onClick.run());
        return card;
    }

    private static LinearLayout createFontActionRow(
            Activity activity,
            String title,
            String subtitle,
            boolean active,
            int accent,
            int textPrimary,
            int textSecondary,
            int divider,
            boolean dark,
            Runnable onClick
    ) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        row.setForeground(createSelectableRipple(activity));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 14));
        bg.setColor(active
                ? ColorUtils.setAlphaComponent(accent, dark ? 44 : 24)
                : ColorUtils.setAlphaComponent(accent, dark ? 22 : 12));
        bg.setStroke(Math.max(1, dp(activity, active ? 2 : 1)),
                ColorUtils.setAlphaComponent(active ? accent : divider, active ? 220 : 140));
        row.setBackground(bg);

        ImageView iv = new ImageView(activity);
        iv.setImageResource(R.drawable.ic_file_font);
        iv.setColorFilter(accent);
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20));
        ivLp.setMarginEnd(dp(activity, 10));
        row.addView(iv, ivLp);

        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(activity);
        tvT.setText(ThemeHelper.formatBidiRtlText(title));
        tvT.setTextColor(active ? accent : textPrimary);
        tvT.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvT);
        col.addView(tvT);

        TextView tvS = new TextView(activity);
        tvS.setText(ThemeHelper.formatBidiRtlText(subtitle));
        tvS.setTextColor(textSecondary);
        tvS.setTextSize(ThemeHelper.spScaled(activity, 11.2f));
        ThemeHelper.applySmartRtlText(tvS);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(activity, 2);
        col.addView(tvS, sLp);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chev = new ImageView(activity);
        chev.setImageResource(active ? R.drawable.ic_check : R.drawable.ic_chevron_left);
        chev.setColorFilter(active ? accent : textSecondary);
        row.addView(chev, new LinearLayout.LayoutParams(dp(activity, 18), dp(activity, 18)));

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private static View createEqualThemeCard(
            Activity activity,
            int themeId,
            String label,
            boolean active,
            int activeAccent,
            int divider,
            boolean dark,
            Runnable onClick
    ) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8));

        int previewBg = ThemeHelper.getBgColor(activity, themeId);
        int previewAccent = ThemeHelper.getThemePreviewAccentColor(activity, themeId);
        boolean previewDark = ThemeHelper.isDarkSurface(activity, themeId);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(activity, 14));
        cardBg.setColor(active
                ? ColorUtils.setAlphaComponent(activeAccent, dark ? 52 : 28)
                : ColorUtils.setAlphaComponent(previewBg, 220));
        cardBg.setStroke(dp(activity, active ? 2 : 1), active ? activeAccent : ColorUtils.setAlphaComponent(divider, 180));
        card.setBackground(cardBg);

        LinearLayout swatchRow = new LinearLayout(activity);
        swatchRow.setOrientation(LinearLayout.HORIZONTAL);
        swatchRow.setGravity(Gravity.CENTER);

        View dotPrimary = new View(activity);
        GradientDrawable d1 = new GradientDrawable();
        d1.setShape(GradientDrawable.OVAL);
        d1.setColor(previewBg);
        d1.setStroke(dp(activity, 1), previewDark ? Color.argb(120, 255, 255, 255) : Color.argb(90, 15, 23, 42));
        dotPrimary.setBackground(d1);
        LinearLayout.LayoutParams lpD1 = new LinearLayout.LayoutParams(dp(activity, 16), dp(activity, 16));
        lpD1.setMarginEnd(dp(activity, 4));
        swatchRow.addView(dotPrimary, lpD1);

        View dotAccent = new View(activity);
        GradientDrawable d2 = new GradientDrawable();
        d2.setShape(GradientDrawable.OVAL);
        d2.setColor(previewAccent);
        dotAccent.setBackground(d2);
        swatchRow.addView(dotAccent, new LinearLayout.LayoutParams(dp(activity, 16), dp(activity, 16)));

        card.addView(swatchRow);

        TextView tvName = new TextView(activity);
        tvName.setText(label);
        tvName.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setSingleLine(true);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setGravity(Gravity.CENTER);
        tvName.setTextColor(active ? ThemeHelper.getPrimaryTextColor(activity, PrefsManager.getThemeMode(activity))
                : ThemeHelper.getPrimaryTextColor(activity, themeId));
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = dp(activity, 6);
        card.addView(tvName, nameLp);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(0, dp(activity, 68), 1f);
        cardLp.setMargins(dp(activity, 4), 0, dp(activity, 4), 0);
        card.setLayoutParams(cardLp);
        card.setOnClickListener(v -> onClick.run());
        return card;
    }

    private interface SwitchCallback {
        void onChanged(boolean checked);
    }

    private static void addRowDivider(Activity activity, LinearLayout parent, int dividerColor, int topMarginDp, int bottomMarginDp) {
        View line = new View(activity);
        line.setBackgroundColor(ColorUtils.setAlphaComponent(dividerColor, 85));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(activity, 1)));
        lp.topMargin = dp(activity, topMarginDp);
        lp.bottomMargin = dp(activity, bottomMarginDp);
        parent.addView(line, lp);
    }

    private static void addSwitchRow(
            Activity activity,
            LinearLayout parent,
            int theme,
            String title,
            String subtitle,
            boolean initial,
            int textPrimary,
            int textSecondary,
            int dividerColor,
            SwitchCallback cb
    ) {
        if (parent.getChildCount() > 0) {
            addRowDivider(activity, parent, dividerColor, 2, 2);
        }
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 2), dp(activity, 13), dp(activity, 2), dp(activity, 13));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(activity);
        tvT.setText(ThemeHelper.formatBidiRtlText(title));
        tvT.setTextColor(textPrimary);
        tvT.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvT);
        textCol.addView(tvT);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvS = new TextView(activity);
            tvS.setText(ThemeHelper.formatBidiRtlText(subtitle));
            tvS.setTextColor(textSecondary);
            tvS.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
            ThemeHelper.applySmartRtlText(tvS);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 2);
            textCol.addView(tvS, sLp);
        }

        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginEnd(dp(activity, 12));
        row.addView(textCol, tLp);

        MaterialSwitch sw = ThemeHelper.createThemedSwitch(activity, theme);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> cb.onChanged(isChecked));
        row.addView(sw);

        row.setOnClickListener(v -> sw.toggle());
        parent.addView(row);
    }

    private static void addActionListRow(
            Activity activity,
            LinearLayout parent,
            String title,
            String subtitle,
            int iconRes,
            int iconTint,
            int titleColor,
            int subtitleColor,
            boolean showTrailingChevron,
            View.OnClickListener listener
    ) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 2), dp(activity, 12), dp(activity, 2), dp(activity, 12));
        row.setForeground(createSelectableRipple(activity));

        ImageView ivLeading = new ImageView(activity);
        ivLeading.setImageResource(iconRes);
        ivLeading.setColorFilter(iconTint);
        LinearLayout.LayoutParams leadLp = new LinearLayout.LayoutParams(dp(activity, 20), dp(activity, 20));
        leadLp.setMarginEnd(dp(activity, 12));
        row.addView(ivLeading, leadLp);

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(titleColor);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(activity);
            tvSub.setText(ThemeHelper.formatBidiRtlText(subtitle));
            tvSub.setTextColor(subtitleColor);
            tvSub.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
            ThemeHelper.applySmartRtlText(tvSub);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 2);
            textCol.addView(tvSub, sLp);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (showTrailingChevron) {
            ImageView ivTail = new ImageView(activity);
            ivTail.setImageResource(R.drawable.ic_chevron_left);
            ivTail.setColorFilter(subtitleColor);
            row.addView(ivTail, new LinearLayout.LayoutParams(dp(activity, 18), dp(activity, 18)));
        }

        row.setOnClickListener(listener);
        parent.addView(row);
    }

    private static Drawable createSelectableRipple(Activity activity) {
        try {
            TypedArray ta = activity.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable d = ta.getDrawable(0);
            ta.recycle();
            return d;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int dp(Activity activity, int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }
}
