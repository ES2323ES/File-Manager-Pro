package com.aishhatorah.filemanagerpro;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import com.aishhatorah.filemanagerpro.settings.HomeOrderDragAdapter;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * מסך הגדרות מתקדם בעיצוב זכוכית מודרני עם אקורדיונים נפתחים, תתי-רשימות מוטמעות,
 * בחירת רקע וטשטוש, מחוות מפורטות, סידור קטגוריות מסך הבית בגרירה ומיון ברירת מחדל.
 */
public class SettingsActivity extends AppCompatActivity {

    private static final int REQ_PICK_WALLPAPER = 4102;
    private static final int REQ_PICK_FONT = 4103;

    private static final String SEC_APPEARANCE = "appearance";
    private static final String SEC_MEDIA = "media";
    private static final String SEC_HOME_LAYOUT = "home_layout";
    private static final String SEC_DISPLAY_SORT = "display_sort";
    private static final String SEC_DEFAULTS = "defaults";
    private static final String SEC_STORAGE = "storage";
    private static final String SEC_UPDATES = "updates";

    private FrameLayout rootFrameContainer;
    private NestedScrollView activeScroll;
    private LinearLayout rootLayout;
    private LinearLayout bodyLayout;
    private LinearLayout settingsTopBar;
    private ImageButton settingsBtnBack;
    private TextView appearanceSummaryTv;
    private int savedScrollY = 0;

    private final List<View> groupHeaderDots = new ArrayList<>();
    private final List<TextView> groupHeaderTitles = new ArrayList<>();
    private final List<AccordionRef> accordionRefs = new ArrayList<>();
    private final List<MaterialSwitch> trackedSwitches = new ArrayList<>();
    private final List<ImageView> trackedAccentIcons = new ArrayList<>();

    private int snapTheme = -1;
    private int snapCustomAccent = 0;
    private float snapUiScale = 1.0f;
    private String snapWallpaper = "";
    private int snapWallpaperBlur = 0;
    private boolean snapShowHidden = false;
    private String snapFontKey = "";
    private int snapGlassOpacity = -1;
    private boolean snapGrid = false;
    private int snapDefaultsCount = -1;
    private int snapTrashCount = -1;

    private static final class AccordionRef {
        final String key;
        final LinearLayout card;
        final GradientDrawable badgeBg;
        final ImageView ivIcon;
        final ImageView ivChevron;
        final TextView tvSub;

        AccordionRef(String key, LinearLayout card, GradientDrawable badgeBg, ImageView ivIcon, ImageView ivChevron, TextView tvSub) {
            this.key = key;
            this.card = card;
            this.badgeBg = badgeBg;
            this.ivIcon = ivIcon;
            this.ivChevron = ivChevron;
            this.tvSub = tvSub;
        }
    }

    private final Set<String> expandedSections = new HashSet<>();
    private boolean nestedGesturesExpanded = false;
    private boolean nestedSortExpanded = false;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rootFrameContainer = new FrameLayout(this);
        setContentView(rootFrameContainer);
        renderSettingsUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ThemeHelper.invalidateSystemPaletteCache();
        if (hasSettingsSnapshotChanged()) {
            renderSettingsUi();
        }
    }

    private void captureSettingsSnapshot() {
        snapTheme = PrefsManager.getThemeMode(this);
        snapCustomAccent = PrefsManager.getCustomAccentColor(this);
        snapUiScale = PrefsManager.getUiScale(this);
        snapWallpaper = PrefsManager.getHomeWallpaperPath(this);
        snapWallpaperBlur = PrefsManager.getWallpaperBlurRadius(this);
        snapShowHidden = PrefsManager.isShowHidden(this);
        snapFontKey = FontManager.getActiveFontDisplayName(this);
        snapGlassOpacity = PrefsManager.getGlassOpacityLevel(this);
        snapGrid = PrefsManager.isGridLayout(this);
        snapDefaultsCount = PrefsManager.getAllDefaultOpenActions(this).size();
        snapTrashCount = RecycleBinManager.getTrashItemCount(this);
    }

    private boolean hasSettingsSnapshotChanged() {
        return PrefsManager.getThemeMode(this) != snapTheme
                || PrefsManager.getCustomAccentColor(this) != snapCustomAccent
                || Math.abs(PrefsManager.getUiScale(this) - snapUiScale) > 0.005f
                || !TextUtils.equals(PrefsManager.getHomeWallpaperPath(this), snapWallpaper)
                || PrefsManager.getWallpaperBlurRadius(this) != snapWallpaperBlur
                || PrefsManager.isShowHidden(this) != snapShowHidden
                || !TextUtils.equals(FontManager.getActiveFontDisplayName(this), snapFontKey)
                || PrefsManager.getGlassOpacityLevel(this) != snapGlassOpacity
                || PrefsManager.isGridLayout(this) != snapGrid
                || PrefsManager.getAllDefaultOpenActions(this).size() != snapDefaultsCount
                || RecycleBinManager.getTrashItemCount(this) != snapTrashCount;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bgExecutor.shutdownNow();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_PICK_WALLPAPER) {
            savePickedWallpaper(data.getData());
        } else if (requestCode == REQ_PICK_FONT) {
            savePickedCustomFont(data.getData());
        }
    }

    private void savePickedCustomFont(Uri uri) {
        bgExecutor.execute(() -> {
            String importedName = FontManager.copyAndValidateCustomFont(this, uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (importedName != null) {
                    Toast.makeText(this,
                            getString(R.string.settings_font_applied, importedName),
                            Toast.LENGTH_SHORT).show();
                    renderSettingsUi();
                    FontManager.applyToActivity(this);
                } else {
                    Toast.makeText(this,
                            getString(R.string.settings_font_invalid),
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void launchCustomFontPicker() {
        try {
            startActivityForResult(AppearanceSettingsSectionHelper.buildFontPickerIntent(this), REQ_PICK_FONT);
        } catch (Throwable t) {
            Toast.makeText(this, getString(R.string.cutter_err_no_picker), Toast.LENGTH_SHORT).show();
        }
    }

    private void savePickedWallpaper(Uri uri) {
        bgExecutor.execute(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is == null) return;
                    BitmapFactory.decodeStream(is, null, bounds);
                }
                int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
                int sample = 1;
                while (maxDim / sample > 1600) {
                    sample *= 2;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp;
                try (InputStream is2 = getContentResolver().openInputStream(uri)) {
                    if (is2 == null) return;
                    bmp = BitmapFactory.decodeStream(is2, null, opts);
                }
                if (bmp == null) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this, "לא ניתן לקרוא את התמונה שנבחרה", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }
                File dest = new File(getFilesDir(), "home_wallpaper.jpg");
                try (FileOutputStream fos = new FileOutputStream(dest, false)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                }
                bmp.recycle();
                ThemeHelper.invalidateWallpaperCache();
                PrefsManager.setHomeWallpaperPath(this, dest.getAbsolutePath());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "תמונת הרקע עודכנה לדף הבית ולתיקיות", Toast.LENGTH_SHORT).show();
                    renderSettingsUi();
                });
            } catch (Throwable t) {
                AppLogger.error(this, "SettingsWallpaper", "Failed to save wallpaper", t);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, "שגיאה בשמירת תמונת הרקע", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void launchWallpaperPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, "בחר תמונת רקע"), REQ_PICK_WALLPAPER);
        } catch (Throwable t) {
            Toast.makeText(this, "לא נמצא בורר תמונות במכשיר", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void beginSmoothTransition() {
        if (bodyLayout != null && !PrefsManager.isReduceAnimations(this)) {
            AutoTransition t = new AutoTransition();
            t.setDuration(220L);
            TransitionManager.beginDelayedTransition(bodyLayout, t);
        }
    }

    private Drawable createSelectableRipple() {
        try {
            TypedArray ta = obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable d = ta.getDrawable(0);
            ta.recycle();
            return d;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void renderSettingsUi() {
        groupHeaderDots.clear();
        groupHeaderTitles.clear();
        accordionRefs.clear();
        trackedSwitches.clear();
        trackedAccentIcons.clear();
        settingsTopBar = null;
        settingsBtnBack = null;
        appearanceSummaryTv = null;

        if (activeScroll != null) {
            savedScrollY = activeScroll.getScrollY();
        }
        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);

        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);
        int divider = ThemeHelper.getDividerColor(this, theme);
        boolean dark = ThemeHelper.isDarkSurface(this, theme);
        int dangerColor = dark ? Color.parseColor("#F87171") : Color.parseColor("#DC2626");

        LinearLayout root = new LinearLayout(this);
        rootLayout = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        // כותרת עליונה מעוגלת כלפי מעלה (קומפקטית במסכים נמוכים לרוחב)
        boolean compactLand = ThemeHelper.isCompactLandscape(this);
        boolean smallScr = ThemeHelper.isSmallScreen(this);
        LinearLayout topBar = new LinearLayout(this);
        settingsTopBar = topBar;
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(10), dp(compactLand ? 5 : 8), dp(14), dp(compactLand ? 6 : 10));
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, "חזרה", compactLand ? 36 : 40, 8, v -> {
                    finish();
                    ThemeHelper.overrideCloseTransition(this);
                });
        settingsBtnBack = btnBack;
        topBar.addView(btnBack);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(getString(R.string.settings_title));
        tvTitle.setTextSize(ThemeHelper.spScaled(this, compactLand ? 16f : 17.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(textPrimary);
        ThemeHelper.applySmartRtlText(tvTitle);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpTitle.setMarginStart(dp(6));
        topBar.addView(tvTitle, lpTitle);
        root.addView(topBar);

        NestedScrollView scroll = new NestedScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        activeScroll = scroll;

        android.widget.FrameLayout scrollHost = new android.widget.FrameLayout(this);
        LinearLayout body = new LinearLayout(this);
        bodyLayout = body;
        body.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(smallScr ? 10 : 14);
        body.setPadding(hPad, dp(compactLand ? 10 : 14), hPad, dp(28));

        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels / Math.max(1f, getResources().getDisplayMetrics().density));
        int bodyWidth = widthDp > 700 ? dp(680) : ViewGroup.LayoutParams.MATCH_PARENT;
        android.widget.FrameLayout.LayoutParams bodyLp = new android.widget.FrameLayout.LayoutParams(
                bodyWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL);
        scrollHost.addView(body, bodyLp);

        // קבוצה 1: עיצוב ומסך הבית
        addSettingsGroupHeader(body, "עיצוב ומסך הבית", accent, true);

        LinearLayout appearanceBox = createAccordionSection(
                body,
                SEC_APPEARANCE,
                "מראה וערכת נושא",
                "ערכה (" + ThemeHelper.getThemeNameHe(theme) + "), גופן (" + FontManager.getActiveFontDisplayName(this) + "), צבע דגש ורקע",
                R.drawable.ic_wallpaper,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        if (!accordionRefs.isEmpty()) {
            appearanceSummaryTv = accordionRefs.get(accordionRefs.size() - 1).tvSub;
        }
        populateAppearanceSection(appearanceBox, root, theme, textPrimary, textSecondary, accent, divider, dark, dangerColor);

        LinearLayout homeOrderBox = createAccordionSection(
                body,
                SEC_HOME_LAYOUT,
                "סידור קטגוריות במסך הבית",
                "שמות קטגוריות, סידור בגרירה ידנית והסתרת קטגוריות מהבית",
                R.drawable.ic_drag_handle,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        populateHomeLayoutSection(homeOrderBox, theme, textPrimary, textSecondary, accent, divider);

        // קבוצה 2: תצוגה ופתיחת קבצים
        addSettingsGroupHeader(body, "תצוגה ופתיחת קבצים", accent, false);

        LinearLayout displayBox = createAccordionSection(
                body,
                SEC_DISPLAY_SORT,
                "תצוגה ומיון",
                "רשת או רשימה, הצגת קבצים מוסתרים, גיבוי .bak, קיצור מהיר ומיון",
                R.drawable.ic_sort,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        populateDisplaySortSection(displayBox, theme, textPrimary, textSecondary, accent, divider, dark);

        Map<String, String> savedDefaults = PrefsManager.getAllDefaultOpenActions(this);
        String defSub = savedDefaults.isEmpty()
                ? "לא הוגדרו סיומות קבצים קבועות"
                : savedDefaults.size() + " סיומות מוגדרות לפתיחה קבועה";
        LinearLayout defaultsBox = createAccordionSection(
                body,
                SEC_DEFAULTS,
                "אפליקציות ברירת מחדל",
                defSub,
                R.drawable.ic_apps,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        populateDefaultsSection(defaultsBox, savedDefaults, theme, textPrimary, textSecondary, accent, divider, dark);

        // קבוצה 3: מדיה ומחוות
        addSettingsGroupHeader(body, "מדיה ונגנים", accent, false);

        LinearLayout mediaBox = createAccordionSection(
                body,
                SEC_MEDIA,
                "מדיה ומחוות",
                "נגנים מובנים, פירוט מחוות מגע וניווט מבועת המוזיקה",
                R.drawable.ic_play,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        populateMediaSection(mediaBox, theme, textPrimary, textSecondary, accent, divider, dark);

        // קבוצה 4: אחסון ומערכת
        addSettingsGroupHeader(body, "אחסון ומערכת", accent, false);



        // 7. אחסון וסל מיחזור
        LinearLayout storageBox = createAccordionSection(
                body,
                SEC_STORAGE,
                "אחסון וסל מיחזור",
                "ניתוח אחסון, התרעת תפוסה, סל מיחזור וניקוי מטמון",
                R.drawable.ic_analyzer,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        populateStorageSection(storageBox, theme, textPrimary, textSecondary, accent, divider, dangerColor);

        // הרשאות גישה (מוצג אוטומטית רק אם חסרה הרשאה)
        boolean allFilesGranted = StorageUtils.hasAllStoragePermissions(this);
        boolean notifGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;

        if (!allFilesGranted || !notifGranted) {
            LinearLayout permsCard = createSectionCard(theme);
            TextView tvPermHead = new TextView(this);
            tvPermHead.setText("הרשאות גישה נדרשות");
            tvPermHead.setTextColor(Color.parseColor("#D97706"));
            tvPermHead.setTextSize(ThemeHelper.spScaled(this, 13.5f));
            tvPermHead.setTypeface(Typeface.DEFAULT_BOLD);
            tvPermHead.setPadding(0, 0, 0, dp(6));
            permsCard.addView(tvPermHead);

            if (!allFilesGranted) {
                addActionListRow(permsCard,
                        "אישור גישה לכל הקבצים",
                        "נדרש לקריאה וניהול מלא של הקבצים במכשיר",
                        R.drawable.ic_lock,
                        accent, textPrimary, textSecondary, divider, true,
                        v -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:" + getPackageName())));
                            } else {
                                openAppSystemSettings();
                            }
                        });
            }
            if (!notifGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addActionListRow(permsCard,
                        "אישור התראות",
                        "נדרש להצגת פקדי נגן המוזיקה והתרעות העתקה",
                        R.drawable.ic_info,
                        accent, textPrimary, textSecondary, divider, true,
                        v -> androidx.core.app.ActivityCompat.requestPermissions(
                                this,
                                new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                                2044
                        ));
            }
            body.addView(permsCard);
        }

        // 8. עדכונים ואבחון / אבחון ואיפוס
        LinearLayout updatesBox = createAccordionSection(
                body,
                SEC_UPDATES,
                BuildConfig.KOSHER ? "אבחון ואיפוס" : "עדכונים ואבחון",
                BuildConfig.KOSHER
                        ? "מסך פתיחה, יומן תקלות ואיפוס כל ההגדרות"
                        : "עדכוני גרסה, יומן תקלות ואיפוס כל ההגדרות",
                R.drawable.ic_info,
                theme, textPrimary, textSecondary, accent, divider, dark
        );
        populateUpdatesSection(updatesBox, theme, textPrimary, textSecondary, accent, divider, dangerColor);

        scroll.addView(scrollHost);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (rootFrameContainer != null) {
            rootFrameContainer.removeAllViews();
            rootFrameContainer.addView(root, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            setContentView(root);
        }
        FontManager.applyToActivity(this);
        captureSettingsSnapshot();
        final int targetScroll = savedScrollY;
        if (targetScroll > 0) {
            scroll.post(() -> scroll.scrollTo(0, targetScroll));
        }
    }

    private void addSettingsGroupHeader(LinearLayout body, String title, int accent, boolean first) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = first ? dp(2) : dp(8);
        rLp.bottomMargin = dp(7);
        rLp.setMarginStart(dp(6));
        rLp.setMarginEnd(dp(6));
        row.setLayoutParams(rLp);

        View dot = new View(this);
        GradientDrawable dBg = new GradientDrawable();
        dBg.setShape(GradientDrawable.OVAL);
        dBg.setColor(accent);
        dot.setBackground(dBg);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(6), dp(6));
        dLp.setMarginEnd(dp(8));
        row.addView(dot, dLp);
        groupHeaderDots.add(dot);

        TextView tv = new TextView(this);
        tv.setText(ThemeHelper.formatBidiRtlText(title));
        tv.setTextColor(accent);
        tv.setTextSize(ThemeHelper.spScaled(this, 12.2f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tv);
        row.addView(tv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        groupHeaderTitles.add(tv);
        body.addView(row);
    }

    private LinearLayout createAccordionSection(
            LinearLayout parent,
            String sectionKey,
            String title,
            String summary,
            int iconRes,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark
    ) {
        boolean expanded = expandedSections.contains(sectionKey);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 18f, true, expanded));
        card.setElevation(dp(dark ? (expanded ? 3 : 1) : (expanded ? 4 : 2)));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(10);
        card.setLayoutParams(cardLp);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        boolean smallScr = ThemeHelper.isSmallScreen(this);
        header.setPadding(dp(smallScr ? 12 : 16), dp(smallScr ? 12 : 14), dp(smallScr ? 12 : 16), dp(smallScr ? 12 : 14));
        header.setForeground(createSelectableRipple());

        // אייקון מרובע מעוגל עם שקיפות עדינה
        LinearLayout iconBadge = new LinearLayout(this);
        iconBadge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(11));
        badgeBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 42 : 24));
        badgeBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, dark ? 64 : 38));
        iconBadge.setBackground(badgeBg);
        ImageView ivIcon = new ImageView(this);
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(accent);
        int icSz = dp(smallScr ? 18 : 20);
        iconBadge.addView(ivIcon, new LinearLayout.LayoutParams(icSz, icSz));
        int badgeSz = dp(smallScr ? 34 : 38);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(badgeSz, badgeSz);
        badgeLp.setMarginEnd(dp(12));
        header.addView(iconBadge, badgeLp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(this);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, smallScr ? 14.5f : 15.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(ThemeHelper.formatBidiRtlText(summary));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(ThemeHelper.spScaled(this, smallScr ? 11.2f : 12f));
        tvSub.setMaxLines(2);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        tvSub.setLineSpacing(0f, 1.15f);
        ThemeHelper.applySmartRtlText(tvSub);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        textCol.addView(tvSub, subLp);

        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginEnd(dp(10));
        header.addView(textCol, textLp);

        ImageView ivChevron = new ImageView(this);
        ivChevron.setImageResource(R.drawable.ic_chevron_left);
        ivChevron.setColorFilter(expanded ? accent : textSecondary);
        ivChevron.setRotation(expanded ? -90f : 0f);
        header.addView(ivChevron, new LinearLayout.LayoutParams(dp(22), dp(22)));

        card.addView(header);

        LinearLayout contentWrapper = new LinearLayout(this);
        contentWrapper.setOrientation(LinearLayout.VERTICAL);
        contentWrapper.setVisibility(expanded ? View.VISIBLE : View.GONE);

        View topDiv = new View(this);
        topDiv.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 95));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.setMargins(dp(16), 0, dp(16), dp(4));
        contentWrapper.addView(topDiv, divLp);

        LinearLayout innerBox = new LinearLayout(this);
        innerBox.setOrientation(LinearLayout.VERTICAL);
        innerBox.setPadding(dp(smallScr ? 12 : 16), dp(6), dp(smallScr ? 12 : 16), dp(14));
        contentWrapper.addView(innerBox);

        card.addView(contentWrapper);
        accordionRefs.add(new AccordionRef(sectionKey, card, badgeBg, ivIcon, ivChevron, tvSub));

        header.setOnClickListener(v -> {
            beginSmoothTransition();
            boolean nowExpanded;
            if (expandedSections.contains(sectionKey)) {
                expandedSections.remove(sectionKey);
                nowExpanded = false;
            } else {
                expandedSections.add(sectionKey);
                nowExpanded = true;
            }
            int curTheme = PrefsManager.getThemeMode(this);
            int curAccent = ThemeHelper.getAccentColor(this, curTheme);
            boolean curDark = ThemeHelper.isDarkSurface(this, curTheme);
            contentWrapper.setVisibility(nowExpanded ? View.VISIBLE : View.GONE);
            card.setBackground(ThemeHelper.createGlassCardBackground(this, curTheme, 18f, true, nowExpanded));
            card.setElevation(dp(curDark ? (nowExpanded ? 3 : 1) : (nowExpanded ? 4 : 2)));
            ivChevron.setColorFilter(nowExpanded ? curAccent : ThemeHelper.getSecondaryTextColor(this, curTheme));
            if (!PrefsManager.isReduceAnimations(this)) {
                ivChevron.animate().rotation(nowExpanded ? -90f : 0f).setDuration(200L).start();
            } else {
                ivChevron.setRotation(nowExpanded ? -90f : 0f);
            }
        });

        parent.addView(card);
        return innerBox;
    }

    private void applyThemeWithCircularReveal(View anchorView) {
        if (PrefsManager.isReduceAnimations(this)
                || rootFrameContainer == null
                || rootLayout == null
                || rootLayout.getWidth() <= 0
                || rootLayout.getHeight() <= 0
                || anchorView == null
                || !anchorView.isAttachedToWindow()) {
            renderSettingsUi();
            return;
        }
        try {
            int w = rootLayout.getWidth();
            int h = rootLayout.getHeight();
            Bitmap oldBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(oldBmp);
            rootLayout.draw(c);

            int[] anchorLoc = new int[2];
            anchorView.getLocationInWindow(anchorLoc);
            int[] containerLoc = new int[2];
            rootFrameContainer.getLocationInWindow(containerLoc);
            final int cx = Math.max(0, Math.min(w, anchorLoc[0] - containerLoc[0] + (anchorView.getWidth() / 2)));
            final int cy = Math.max(0, Math.min(h, anchorLoc[1] - containerLoc[1] + (anchorView.getHeight() / 2)));

            renderSettingsUi();

            final LinearLayout newRoot = rootLayout;
            if (newRoot == null) {
                oldBmp.recycle();
                return;
            }
            final ImageView overlay = new ImageView(this);
            overlay.setScaleType(ImageView.ScaleType.FIT_XY);
            overlay.setImageBitmap(oldBmp);
            rootFrameContainer.addView(overlay, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            newRoot.setVisibility(View.INVISIBLE);
            newRoot.post(() -> {
                if (isFinishing() || isDestroyed() || !newRoot.isAttachedToWindow()) {
                    rootFrameContainer.removeView(overlay);
                    oldBmp.recycle();
                    return;
                }
                try {
                    double maxR = Math.hypot(
                            Math.max(cx, Math.max(0, newRoot.getWidth() - cx)),
                            Math.max(cy, Math.max(0, newRoot.getHeight() - cy)));
                    newRoot.setVisibility(View.VISIBLE);
                    Animator reveal = ViewAnimationUtils.createCircularReveal(newRoot, cx, cy, 0f, (float) maxR);
                    reveal.setDuration(340L);
                    reveal.addListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            rootFrameContainer.removeView(overlay);
                            if (!oldBmp.isRecycled()) oldBmp.recycle();
                        }

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            rootFrameContainer.removeView(overlay);
                            if (!oldBmp.isRecycled()) oldBmp.recycle();
                        }
                    });
                    reveal.start();
                } catch (Throwable ignored) {
                    newRoot.setVisibility(View.VISIBLE);
                    rootFrameContainer.removeView(overlay);
                    if (!oldBmp.isRecycled()) oldBmp.recycle();
                }
            });
        } catch (Throwable ignored) {
            renderSettingsUi();
        }
    }

    private void applyAccentChangeInPlace() {
        int curTheme = PrefsManager.getThemeMode(this);
        int newAccent = ThemeHelper.getAccentColor(this, curTheme);
        boolean curDark = ThemeHelper.isDarkSurface(this, curTheme);
        if (settingsBtnBack != null) {
            settingsBtnBack.setColorFilter(newAccent);
        }
        for (View dot : groupHeaderDots) {
            if (dot.getBackground() instanceof GradientDrawable) {
                ((GradientDrawable) dot.getBackground()).setColor(newAccent);
            }
        }
        for (TextView tv : groupHeaderTitles) {
            tv.setTextColor(newAccent);
        }
        for (AccordionRef ref : accordionRefs) {
            boolean isExpanded = expandedSections.contains(ref.key);
            ref.card.setBackground(ThemeHelper.createGlassCardBackground(
                    this, curTheme, 18f, true, isExpanded));
            ref.badgeBg.setColor(ColorUtils.setAlphaComponent(newAccent, curDark ? 42 : 24));
            ref.badgeBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(newAccent, curDark ? 64 : 38));
            ref.ivIcon.setColorFilter(newAccent);
            if (isExpanded) {
                ref.ivChevron.setColorFilter(newAccent);
            }
        }
        for (MaterialSwitch sw : trackedSwitches) {
            ThemeHelper.applyMaterialSwitchTint(this, sw, curTheme);
        }
        for (ImageView iv : trackedAccentIcons) {
            iv.setColorFilter(newAccent);
        }
        captureSettingsSnapshot();
    }

    private void applyGlassOpacityInPlace() {
        int curTheme = PrefsManager.getThemeMode(this);
        if (settingsTopBar != null) {
            ThemeHelper.applyCurvedHeaderStyle(this, settingsTopBar, curTheme);
        }
        for (AccordionRef ref : accordionRefs) {
            ref.card.setBackground(ThemeHelper.createGlassCardBackground(
                    this, curTheme, 18f, true, expandedSections.contains(ref.key)));
        }
        captureSettingsSnapshot();
    }

    private void applyFontChangeInPlace() {
        FontManager.applyToActivity(this);
        int curTheme = PrefsManager.getThemeMode(this);
        if (appearanceSummaryTv != null) {
            appearanceSummaryTv.setText(ThemeHelper.formatBidiRtlText(
                    "ערכה (" + ThemeHelper.getThemeNameHe(curTheme)
                            + "), גופן (" + FontManager.getActiveFontDisplayName(this)
                            + "), צבע דגש ורקע"));
        }
        captureSettingsSnapshot();
    }

    private void populateAppearanceSection(
            LinearLayout box,
            LinearLayout rootBackdropTarget,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark,
            int dangerColor
    ) {
        AppearanceSettingsSectionHelper.populate(
                this,
                box,
                rootBackdropTarget,
                theme,
                textPrimary,
                textSecondary,
                accent,
                divider,
                dark,
                dangerColor,
                new AppearanceSettingsSectionHelper.AppearanceCallbacks() {
                    @Override
                    public void onFullRefreshNeeded() {
                        renderSettingsUi();
                    }

                    @Override
                    public void onThemeChanged(View anchorView) {
                        applyThemeWithCircularReveal(anchorView);
                    }

                    @Override
                    public void onAccentChanged() {
                        applyAccentChangeInPlace();
                    }

                    @Override
                    public void onGlassOpacityChanged() {
                        applyGlassOpacityInPlace();
                    }

                    @Override
                    public void onFontChanged() {
                        applyFontChangeInPlace();
                    }

                    @Override
                    public void onBackdropUpdatedOnly() {
                        captureSettingsSnapshot();
                    }

                    @Override
                    public void onLaunchWallpaperPicker() {
                        launchWallpaperPicker();
                    }

                    @Override
                    public void onLaunchCustomFontPicker() {
                        launchCustomFontPicker();
                    }
                }
        );
    }

    private void populateMediaSection(
            LinearLayout box,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark
    ) {
        if (!BuildConfig.KOSHER) {
            addSwitchRow(box,
                    "נגן וידאו מובנה",
                    "",
                    PrefsManager.isUseInternalVideoPlayer(this),
                    textPrimary, textSecondary,
                    checked -> PrefsManager.setUseInternalVideoPlayer(this, checked));
        }

        addSwitchRow(box,
                "מציג תמונות מובנה",
                "",
                PrefsManager.isUseInternalImageViewer(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setUseInternalImageViewer(this, checked));

        addSwitchRow(box,
                "נגן שמע מובנה",
                "",
                PrefsManager.isUseInternalAudioPlayer(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setUseInternalAudioPlayer(this, checked));

        // מצב מחוות: מתרחב לתת-רשימה עם פירוט כל המחווה בנפרד (ללא מתג ראשי)
        addRowDivider(box, divider, 2, 2);
        LinearLayout gestureHeaderRow = new LinearLayout(this);
        gestureHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        gestureHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        gestureHeaderRow.setPadding(dp(2), dp(13), dp(2), dp(13));
        gestureHeaderRow.setForeground(createSelectableRipple());

        LinearLayout gTextCol = new LinearLayout(this);
        gTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvGestureTitle = new TextView(this);
        tvGestureTitle.setText("מצב מחוות");
        tvGestureTitle.setTextColor(textPrimary);
        tvGestureTitle.setTextSize(ThemeHelper.spScaled(this, 14f));
        tvGestureTitle.setTypeface(Typeface.DEFAULT_BOLD);
        gTextCol.addView(tvGestureTitle);

        TextView tvGestureCount = new TextView(this);
        tvGestureCount.setText(buildActiveGestureCountLabel());
        tvGestureCount.setTextColor(textSecondary);
        tvGestureCount.setTextSize(ThemeHelper.spScaled(this, 12f));
        gTextCol.addView(tvGestureCount);
        gestureHeaderRow.addView(gTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ivGestureChevron = new ImageView(this);
        ivGestureChevron.setImageResource(R.drawable.ic_chevron_left);
        ivGestureChevron.setColorFilter(nestedGesturesExpanded ? accent : textSecondary);
        ivGestureChevron.setRotation(nestedGesturesExpanded ? -90f : 0f);
        gestureHeaderRow.addView(ivGestureChevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        box.addView(gestureHeaderRow);

        LinearLayout gestureSubBox = new LinearLayout(this);
        gestureSubBox.setOrientation(LinearLayout.VERTICAL);
        gestureSubBox.setVisibility(nestedGesturesExpanded ? View.VISIBLE : View.GONE);
        GradientDrawable subBg = new GradientDrawable();
        subBg.setCornerRadius(dp(14));
        subBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 22 : 12));
        subBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(divider, 95));
        gestureSubBox.setBackground(subBg);
        gestureSubBox.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams subBoxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subBoxLp.bottomMargin = dp(8);
        gestureSubBox.setLayoutParams(subBoxLp);

        Runnable refreshGestureCount = () -> tvGestureCount.setText(buildActiveGestureCountLabel());

        addSwitchRow(gestureSubBox, "מעבר בין תמונות בלחיצה", "",
                PrefsManager.isGestureImageTapNav(this), textPrimary, textSecondary, c -> {
                    PrefsManager.setGestureImageTapNav(this, c);
                    refreshGestureCount.run();
                });
        addSwitchRow(gestureSubBox, "מעבר בין תמונות בהחלקה", "",
                PrefsManager.isGestureImageSwipeNav(this), textPrimary, textSecondary, c -> {
                    PrefsManager.setGestureImageSwipeNav(this, c);
                    refreshGestureCount.run();
                });
        addSwitchRow(gestureSubBox,
                BuildConfig.KOSHER ? "הגדלה בצביטה (תמונות)" : "הגדלה בצביטה (תמונות ווידאו)",
                "",
                PrefsManager.isGesturePinchZoom(this), textPrimary, textSecondary, c -> {
                    PrefsManager.setGesturePinchZoom(this, c);
                    refreshGestureCount.run();
                });
        if (!BuildConfig.KOSHER) {
            addSwitchRow(gestureSubBox, "הרצה וקפיצה בהחלקה בווידאו", "",
                    PrefsManager.isGestureVideoSeekSwipe(this), textPrimary, textSecondary, c -> {
                        PrefsManager.setGestureVideoSeekSwipe(this, c);
                        refreshGestureCount.run();
                    });
            addSwitchRow(gestureSubBox, "עוצמת שמע ובהירות בהחלקה", "",
                    PrefsManager.isGestureVideoVolumeBrightness(this), textPrimary, textSecondary, c -> {
                        PrefsManager.setGestureVideoVolumeBrightness(this, c);
                        refreshGestureCount.run();
                    });
            addSwitchRow(gestureSubBox, "האצה ל-2x בלחיצה ארוכה", "",
                    PrefsManager.isGestureVideoHold2x(this), textPrimary, textSecondary, c -> {
                        PrefsManager.setGestureVideoHold2x(this, c);
                        refreshGestureCount.run();
                    });
        }
        addSwitchRow(gestureSubBox, "דפדוף בהחלקה ב-PDF", "",
                PrefsManager.isGesturePdfSwipe(this), textPrimary, textSecondary, c -> {
                    PrefsManager.setGesturePdfSwipe(this, c);
                    refreshGestureCount.run();
                });

        box.addView(gestureSubBox);

        gestureHeaderRow.setOnClickListener(v -> {
            beginSmoothTransition();
            nestedGesturesExpanded = !nestedGesturesExpanded;
            gestureSubBox.setVisibility(nestedGesturesExpanded ? View.VISIBLE : View.GONE);
            int curTheme = PrefsManager.getThemeMode(this);
            int curAccent = ThemeHelper.getAccentColor(this, curTheme);
            ivGestureChevron.setColorFilter(nestedGesturesExpanded
                    ? curAccent : ThemeHelper.getSecondaryTextColor(this, curTheme));
            if (!PrefsManager.isReduceAnimations(this)) {
                ivGestureChevron.animate().rotation(nestedGesturesExpanded ? -90f : 0f).setDuration(190L).start();
            } else {
                ivGestureChevron.setRotation(nestedGesturesExpanded ? -90f : 0f);
            }
        });

        addSwitchRow(box,
                "חזרה מבועת המוזיקה לתיקיית השיר",
                "כאשר כבוי — יציאה מהנגן חוזרת תמיד למסך הקודם",
                PrefsManager.isMiniBarReturnToSongFolder(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setMiniBarReturnToSongFolder(this, checked));
    }

    private String buildActiveGestureCountLabel() {
        int active = 0;
        if (PrefsManager.isGestureImageTapNav(this)) active++;
        if (PrefsManager.isGestureImageSwipeNav(this)) active++;
        if (PrefsManager.isGesturePinchZoom(this)) active++;
        if (!BuildConfig.KOSHER) {
            if (PrefsManager.isGestureVideoSeekSwipe(this)) active++;
            if (PrefsManager.isGestureVideoVolumeBrightness(this)) active++;
            if (PrefsManager.isGestureVideoHold2x(this)) active++;
        }
        if (PrefsManager.isGesturePdfSwipe(this)) active++;
        int total = BuildConfig.KOSHER ? 4 : 7;
        return active + " מתוך " + total + " מחוות פעילות";
    }

    private void populateHomeLayoutSection(
            LinearLayout box,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider
    ) {
        addSwitchRow(box,
                "שמות קטגוריות במסך הבית",
                "הצגת שמות הקטגוריות מתחת לאייקונים בדף הבית",
                PrefsManager.isShowHomeCategoryLabels(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setShowHomeCategoryLabels(this, checked));

        addRowDivider(box, divider, 4, 6);

        TextView tvHint = new TextView(this);
        tvHint.setText("גרור את ידית האחיזה לשינוי הסדר. כל פריט מתחת לקו האדום מוסתר מהבית.");
        tvHint.setTextColor(textSecondary);
        tvHint.setTextSize(ThemeHelper.spScaled(this, 12f));
        tvHint.setPadding(0, dp(2), 0, dp(8));
        box.addView(tvHint);

        RecyclerView rvOrder = new RecyclerView(this);
        rvOrder.setNestedScrollingEnabled(false);
        rvOrder.setFocusable(false);
        final HomeOrderDragAdapter dragAdapter = HomeOrderDragAdapter.attachToRecyclerView(
                rvOrder, this, theme, true, null);
        box.addView(rvOrder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addRowDivider(box, divider, 6, 2);
        addActionListRow(box,
                "איפוס סדר ברירת מחדל",
                "החזרת כל הקטגוריות לסדר המקורי",
                R.drawable.ic_reset,
                accent, accent, textSecondary, divider, false,
                v -> {
                    beginSmoothTransition();
                    dragAdapter.resetToDefault();
                    Toast.makeText(this, "סדר הקטגוריות אופס לברירת המחדל", Toast.LENGTH_SHORT).show();
                });
    }

    private void populateDisplaySortSection(
            LinearLayout box,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark
    ) {
        // בורר תצוגת רשימה / רשת נקי בסגנון זכוכית
        boolean isGrid = PrefsManager.isGridLayout(this);
        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable segWrapBg = new GradientDrawable();
        segWrapBg.setCornerRadius(dp(12));
        segWrapBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 22 : 12));
        segWrapBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(divider, 90));
        segWrap.setBackground(segWrapBg);
        segWrap.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(6);
        segLp.bottomMargin = dp(8);
        segWrap.setLayoutParams(segLp);

        segWrap.addView(createSegmentedItem("תצוגת רשימה", !isGrid, accent, textPrimary, () -> {
            PrefsManager.setGeneralGridLayoutAndSyncNonMedia(this, false);
            renderSettingsUi();
        }));
        segWrap.addView(createSegmentedItem("תצוגת רשת", isGrid, accent, textPrimary, () -> {
            PrefsManager.setGeneralGridLayoutAndSyncNonMedia(this, true);
            renderSettingsUi();
        }));
        box.addView(segWrap);

        addSwitchRow(box,
                getString(R.string.setting_show_hidden_files),
                "",
                PrefsManager.isShowHidden(this),
                textPrimary, textSecondary,
                checked -> {
                    PrefsManager.setShowHidden(this, checked);
                    FileScanCache.invalidate();
                });

        addSwitchRow(box,
                "תצוגה מקדימה לקבצים",
                "",
                PrefsManager.isShowThumbnails(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setShowThumbnails(this, checked));

        addSwitchRow(box,
                "תמונה ממוזערת לתיקייה",
                "הצגת תמונה ממוזערת על תיקיות שמע, תמונות ווידאו",
                PrefsManager.isShowFolderThumbnails(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setShowFolderThumbnails(this, checked));

        addSwitchRow(box,
                "חישוב גודל תיקיות",
                "הצגת נפח התיקייה במקום מספר הפריטים",
                PrefsManager.isShowFolderSizes(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setShowFolderSizes(this, checked));

        addSwitchRow(box,
                "קיצור לתיקייה האחרונה",
                "שמירת כרטיס גישה מהירה לתיקייה האחרונה שנפתחה",
                PrefsManager.isQuickAccessEnabled(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setQuickAccessEnabled(this, checked));

        addSwitchRow(box,
                "גיבוי .bak אוטומטי",
                "שמירת עותק גיבוי אוטומטי לפני שמירת שינויים בקבצים",
                PrefsManager.isCreateBackupOnSave(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setCreateBackupOnSave(this, checked));

        // מיון ברירת מחדל כתת-רשימה מוטמעת
        addRowDivider(box, divider, 2, 2);
        LinearLayout sortHeaderRow = new LinearLayout(this);
        sortHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        sortHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        sortHeaderRow.setPadding(dp(2), dp(13), dp(2), dp(13));
        sortHeaderRow.setForeground(createSelectableRipple());

        LinearLayout sTextCol = new LinearLayout(this);
        sTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvSortTitle = new TextView(this);
        tvSortTitle.setText("מיון ברירת מחדל");
        tvSortTitle.setTextColor(textPrimary);
        tvSortTitle.setTextSize(ThemeHelper.spScaled(this, 14f));
        tvSortTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sTextCol.addView(tvSortTitle);

        TextView tvSortCurrent = new TextView(this);
        tvSortCurrent.setText(friendlySortSummary());
        tvSortCurrent.setTextColor(textSecondary);
        tvSortCurrent.setTextSize(ThemeHelper.spScaled(this, 12f));
        sTextCol.addView(tvSortCurrent);
        sortHeaderRow.addView(sTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ivSortChevron = new ImageView(this);
        ivSortChevron.setImageResource(R.drawable.ic_chevron_left);
        ivSortChevron.setColorFilter(nestedSortExpanded ? accent : textSecondary);
        ivSortChevron.setRotation(nestedSortExpanded ? -90f : 0f);
        sortHeaderRow.addView(ivSortChevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
        box.addView(sortHeaderRow);

        LinearLayout sortSubBox = new LinearLayout(this);
        sortSubBox.setOrientation(LinearLayout.VERTICAL);
        sortSubBox.setVisibility(nestedSortExpanded ? View.VISIBLE : View.GONE);
        GradientDrawable sSubBg = new GradientDrawable();
        sSubBg.setCornerRadius(dp(14));
        sSubBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 22 : 12));
        sSubBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(divider, 95));
        sortSubBox.setBackground(sSubBg);
        sortSubBox.setPadding(dp(12), dp(6), dp(12), dp(6));

        rebuildInlineSortOptions(sortSubBox, tvSortCurrent, textPrimary, textSecondary, accent, divider);
        box.addView(sortSubBox);

        sortHeaderRow.setOnClickListener(v -> {
            beginSmoothTransition();
            nestedSortExpanded = !nestedSortExpanded;
            sortSubBox.setVisibility(nestedSortExpanded ? View.VISIBLE : View.GONE);
            ivSortChevron.setColorFilter(nestedSortExpanded ? accent : textSecondary);
            if (!PrefsManager.isReduceAnimations(this)) {
                ivSortChevron.animate().rotation(nestedSortExpanded ? -90f : 0f).setDuration(190L).start();
            } else {
                ivSortChevron.setRotation(nestedSortExpanded ? -90f : 0f);
            }
        });
    }

    private void rebuildInlineSortOptions(
            LinearLayout sortSubBox,
            TextView tvSortCurrent,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider
    ) {
        sortSubBox.removeAllViews();
        int curMode = PrefsManager.getSortMode(this);
        final int[] modeValues = {
                PrefsManager.SORT_NAME,
                PrefsManager.SORT_CREATED,
                PrefsManager.SORT_DATE,
                PrefsManager.SORT_SIZE,
                PrefsManager.SORT_TYPE
        };
        final String[] modeLabels = {
                "לפי שם (מספרים ועברית תחילה)",
                "לפי תאריך יצירה",
                "לפי תאריך שינוי",
                "לפי משקל קובץ",
                "לפי סוג קובץ"
        };

        for (int i = 0; i < modeValues.length; i++) {
            final int modeVal = modeValues[i];
            final String label = modeLabels[i];
            if (i > 0) {
                addRowDivider(sortSubBox, divider, 0, 0);
            }
            boolean selected = (curMode == modeVal);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(11), dp(4), dp(11));
            row.setForeground(createSelectableRipple());

            TextView tv = new TextView(this);
            tv.setText(label);
            tv.setTextColor(selected ? accent : textPrimary);
            tv.setTextSize(ThemeHelper.spScaled(this, 13f));
            tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (selected) {
                ImageView ivCheck = new ImageView(this);
                ivCheck.setImageResource(R.drawable.ic_check);
                ivCheck.setColorFilter(accent);
                row.addView(ivCheck, new LinearLayout.LayoutParams(dp(18), dp(18)));
            }

            row.setOnClickListener(v -> {
                PrefsManager.setSortMode(this, modeVal);
                tvSortCurrent.setText(friendlySortSummary());
                rebuildInlineSortOptions(sortSubBox, tvSortCurrent, textPrimary, textSecondary, accent, divider);
            });
            sortSubBox.addView(row);
        }

        addRowDivider(sortSubBox, divider, 4, 4);
        boolean asc = PrefsManager.isSortAscending(this);
        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        dirRow.setGravity(Gravity.CENTER_VERTICAL);
        dirRow.setPadding(dp(4), dp(11), dp(4), dp(11));
        dirRow.setForeground(createSelectableRipple());

        LinearLayout dTextCol = new LinearLayout(this);
        dTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvDirTitle = new TextView(this);
        tvDirTitle.setText("סדר המיון");
        tvDirTitle.setTextColor(textPrimary);
        tvDirTitle.setTextSize(ThemeHelper.spScaled(this, 13f));
        tvDirTitle.setTypeface(Typeface.DEFAULT_BOLD);
        dTextCol.addView(tvDirTitle);

        TextView tvDirValue = new TextView(this);
        tvDirValue.setText(asc ? "עולה (א-ת / מהקטן לגדול)" : "יורד (ת-א / מהגדול והחדש)");
        tvDirValue.setTextColor(accent);
        tvDirValue.setTextSize(ThemeHelper.spScaled(this, 12f));
        dTextCol.addView(tvDirValue);
        dirRow.addView(dTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ivDirIcon = new ImageView(this);
        ivDirIcon.setImageResource(asc ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
        ivDirIcon.setColorFilter(accent);
        dirRow.addView(ivDirIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));

        dirRow.setOnClickListener(v -> {
            PrefsManager.setSortAscending(this, !asc);
            tvSortCurrent.setText(friendlySortSummary());
            rebuildInlineSortOptions(sortSubBox, tvSortCurrent, textPrimary, textSecondary, accent, divider);
        });
        sortSubBox.addView(dirRow);
    }

    private View createSegmentedItem(String label, boolean active, int accent, int textPrimary, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(ThemeHelper.spScaled(this, 13f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(active ? ThemeHelper.getOnAccentTextColor(accent) : textPrimary);
        tv.setPadding(dp(8), dp(10), dp(8), dp(10));

        if (active) {
            GradientDrawable activeBg = new GradientDrawable();
            activeBg.setCornerRadius(dp(9));
            activeBg.setColor(accent);
            tv.setBackground(activeBg);
        } else {
            tv.setForeground(createSelectableRipple());
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void populateDefaultsSection(
            LinearLayout box,
            Map<String, String> savedDefaults,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark
    ) {
        if (savedDefaults.isEmpty()) {
            TextView tvDefInfo = new TextView(this);
            tvDefInfo.setText("לא הוגדרו סיומות קבצים קבועות.");
            tvDefInfo.setTextColor(textSecondary);
            tvDefInfo.setTextSize(ThemeHelper.spScaled(this, 13f));
            tvDefInfo.setPadding(dp(2), dp(8), dp(2), dp(4));
            box.addView(tvDefInfo);
            return;
        }

        List<String> sortedExts = new ArrayList<>(savedDefaults.keySet());
        Collections.sort(sortedExts);
        for (int idx = 0; idx < sortedExts.size(); idx++) {
            if (idx > 0) {
                addRowDivider(box, divider, 0, 0);
            }
            final String ext = sortedExts.get(idx);
            final String actName = friendlyActionName(savedDefaults.get(ext));
            LinearLayout defRow = new LinearLayout(this);
            defRow.setOrientation(LinearLayout.HORIZONTAL);
            defRow.setGravity(Gravity.CENTER_VERTICAL);
            defRow.setPadding(dp(2), dp(11), dp(2), dp(11));

            TextView tvItem = new TextView(this);
            tvItem.setText(ThemeHelper.formatBidiRtlText(ext + "  •  " + actName));
            tvItem.setTextColor(textPrimary);
            tvItem.setTextSize(ThemeHelper.spScaled(this, 13.5f));
            tvItem.setTypeface(Typeface.DEFAULT_BOLD);
            ThemeHelper.applySmartRtlText(tvItem);
            defRow.addView(tvItem, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageButton btnRemoveDef = ThemeHelper.createBorderlessSvgButton(
                    this, R.drawable.ic_close, dangerOrMutedTint(dark), "הסר", 30, 6, v -> {
                        PrefsManager.setDefaultOpenAction(this, ext, null);
                        Toast.makeText(this, "הוסרה ברירת המחדל לסיומת " + ext, Toast.LENGTH_SHORT).show();
                        renderSettingsUi();
                    });
            defRow.addView(btnRemoveDef);
            box.addView(defRow);
        }

        if (sortedExts.size() > 1) {
            addRowDivider(box, divider, 2, 2);
            addActionListRow(box,
                    "איפוס כל ברירות המחדל",
                    "מחיקת כל ההעדפות השמורות לסיומות קבצים",
                    R.drawable.ic_reset,
                    accent, accent, textSecondary, divider, false,
                    v -> {
                        PrefsManager.clearAllDefaultOpenActions(this);
                        Toast.makeText(this, "כל ברירות המחדל אופסו", Toast.LENGTH_SHORT).show();
                        renderSettingsUi();
                    });
        }
    }

    private void populateStorageSection(
            LinearLayout box,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            int dangerColor
    ) {
        addActionListRow(box,
                "ניתוח אחסון",
                "סקירת נפח לפי קטגוריות, קבצים גדולים ותיקיות",
                R.drawable.ic_analyzer,
                accent, textPrimary, textSecondary, divider, true,
                v -> {
                    startActivity(new Intent(this, StorageAnalyzerActivity.class));
                    ThemeHelper.overrideOpenTransition(this);
                });

        addSwitchRow(box,
                "התרעת 96% תפוסה",
                "",
                PrefsManager.isAlert96Enabled(this),
                textPrimary, textSecondary,
                checked -> {
                    PrefsManager.setAlert96Enabled(this, checked);
                    if (checked) StorageUtils.checkAndNotify96Threshold(this);
                });

        addSwitchRow(box,
                "העברה לסל המיחזור",
                "",
                PrefsManager.isUseRecycleBin(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setUseRecycleBin(this, checked));

        addSwitchRow(box,
                "אישור לפני מחיקה",
                "",
                PrefsManager.isConfirmDelete(this),
                textPrimary, textSecondary,
                checked -> PrefsManager.setConfirmDelete(this, checked));

        int trashCount = RecycleBinManager.getTrashItemCount(this);
        String trashSize = StorageUtils.formatSize(RecycleBinManager.getTrashTotalBytes(this));
        addRowDivider(box, divider, 2, 2);
        addActionListRow(box,
                "ריקון סל המיחזור",
                trashCount + " פריטים  •  " + trashSize,
                R.drawable.ic_recycle_bin,
                dangerColor, dangerColor, textSecondary, divider, false,
                v -> confirmEmptyRecycleBinTwoStep());

        addRowDivider(box, divider, 2, 2);
        addActionListRow(box,
                "ניקוי מטמון זמני",
                "פינוי תמונות ממוזערות וקבצים זמניים",
                R.drawable.ic_delete,
                textSecondary, textPrimary, textSecondary, divider, true,
                v -> clearTemporaryCaches());

        addRowDivider(box, divider, 2, 2);
        addActionListRow(box,
                getString(R.string.settings_usb_default_title),
                getString(R.string.settings_usb_default_sub),
                R.drawable.ic_usb_otg,
                accent, textPrimary, textSecondary, divider, false,
                v -> Toast.makeText(this, R.string.settings_usb_default_sub, Toast.LENGTH_LONG).show());
    }

    private void populateUpdatesSection(
            LinearLayout box,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            int dangerColor
    ) {
        if (!BuildConfig.KOSHER) {
            addSwitchRow(box,
                    "בדיקת עדכונים אוטומטית",
                    "",
                    PrefsManager.isAutoCheckUpdates(this),
                    textPrimary, textSecondary,
                    checked -> PrefsManager.setAutoCheckUpdates(this, checked));

            addRowDivider(box, divider, 2, 2);
            addSwitchRow(box,
                    getString(R.string.settings_strict_github_certs),
                    getString(R.string.settings_strict_github_certs_sub),
                    PrefsManager.isStrictGitHubSystemCertsOnly(this),
                    textPrimary, textSecondary,
                    checked -> PrefsManager.setStrictGitHubSystemCertsOnly(this, checked));

            addRowDivider(box, divider, 2, 2);
            addActionListRow(box,
                    "בדיקת עדכון כעת",
                    "גרסה מותקנת: " + BuildConfig.VERSION_NAME,
                    R.drawable.ic_info,
                    accent, textPrimary, textSecondary, divider, true,
                    v -> UpdateChecker.checkForUpdates(this, true));

            addRowDivider(box, divider, 2, 2);
        }
        addActionListRow(box,
                getString(R.string.settings_replay_onboarding),
                getString(R.string.settings_replay_onboarding_sub),
                R.drawable.ic_info,
                accent, textPrimary, textSecondary, divider, true,
                v -> FirstLaunchOnboardingActivity.launchReplay(this));

        addRowDivider(box, divider, 2, 2);
        addActionListRow(box,
                "יומן אבחון ותקלות",
                "צפייה בלוגים ושיתוף דוח טכני",
                R.drawable.ic_bug_report,
                textSecondary, textPrimary, textSecondary, divider, true,
                v -> {
                    startActivity(new Intent(this, DiagnosticsActivity.class));
                    ThemeHelper.overrideOpenTransition(this);
                });

        addRowDivider(box, divider, 2, 2);
        addActionListRow(box,
                "איפוס הגדרות",
                "החזרת כל העדפות האפליקציה לברירת המחדל",
                R.drawable.ic_reset,
                dangerColor, dangerColor, textSecondary, divider, false,
                v -> confirmResetSettingsTwoStep());
    }

    private void addActionListRow(
            LinearLayout parent,
            String title,
            String subtitle,
            int iconRes,
            int iconTint,
            int titleColor,
            int subtitleColor,
            int divider,
            boolean showTrailingChevron,
            View.OnClickListener listener
    ) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(12), dp(2), dp(12));
        row.setForeground(createSelectableRipple());

        ImageView ivLeading = new ImageView(this);
        ivLeading.setImageResource(iconRes);
        ivLeading.setColorFilter(iconTint);
        int curAccent = ThemeHelper.getAccentColor(this, PrefsManager.getThemeMode(this));
        if (iconTint == curAccent) {
            trackedAccentIcons.add(ivLeading);
        }
        LinearLayout.LayoutParams leadLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        leadLp.setMarginEnd(dp(12));
        row.addView(ivLeading, leadLp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvTitle = new TextView(this);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(titleColor);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(ThemeHelper.formatBidiRtlText(subtitle));
            tvSub.setTextColor(subtitleColor);
            tvSub.setTextSize(ThemeHelper.spScaled(this, 11.5f));
            ThemeHelper.applySmartRtlText(tvSub);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(2);
            textCol.addView(tvSub, sLp);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (showTrailingChevron) {
            ImageView ivTail = new ImageView(this);
            ivTail.setImageResource(R.drawable.ic_chevron_left);
            ivTail.setColorFilter(subtitleColor);
            row.addView(ivTail, new LinearLayout.LayoutParams(dp(18), dp(18)));
        }

        row.setOnClickListener(listener);
        parent.addView(row);
    }

    private int dangerOrMutedTint(boolean dark) {
        return dark ? Color.parseColor("#F87171") : Color.parseColor("#DC2626");
    }

    private String friendlySortSummary() {
        int mode = PrefsManager.getSortMode(this);
        String name;
        if (mode == PrefsManager.SORT_SIZE) name = "משקל";
        else if (mode == PrefsManager.SORT_DATE) name = "שינוי";
        else if (mode == PrefsManager.SORT_TYPE) name = "סוג";
        else if (mode == PrefsManager.SORT_CREATED) name = "יצירה";
        else name = "שם";
        return name + " • " + (PrefsManager.isSortAscending(this) ? "עולה" : "יורד");
    }

    private void clearTemporaryCaches() {
        FileThumbnailLoader.clearMemoryCache();
        ThemeHelper.invalidateWallpaperCache();
        FileScanCache.invalidate();
        bgExecutor.execute(() -> {
            long freed = deleteDirContentsSafe(getCacheDir()) + deleteDirContentsSafe(getExternalCacheDir());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(
                        this,
                        freed > 0
                                ? "נוקה מטמון זמני (" + StorageUtils.formatSize(freed) + ")"
                                : "המטמון הזמני כבר נקי",
                        Toast.LENGTH_SHORT
                ).show();
            });
        });
    }

    private static long deleteDirContentsSafe(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return 0L;
        long bytes = 0L;
        File[] children = dir.listFiles();
        if (children == null) return 0L;
        for (File f : children) {
            if (f.isDirectory()) {
                bytes += deleteDirContentsSafe(f);
                try {
                    Files.deleteIfExists(f.toPath());
                } catch (IOException ignored) {
                }
            } else {
                long len = f.length();
                try {
                    if (Files.deleteIfExists(f.toPath())) {
                        bytes += len;
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return bytes;
    }

    private String friendlyActionName(String action) {
        if (FileOpenWithHelper.ACTION_INTERNAL_CODE.equals(action)) return "עורך טקסט וקוד מובנה";
        if (FileOpenWithHelper.ACTION_INTERNAL_IMAGE.equals(action)) return "מציג תמונות מובנה";
        if (FileOpenWithHelper.ACTION_INTERNAL_AUDIO.equals(action)) return "נגן שמע מובנה";
        if (FileOpenWithHelper.ACTION_INTERNAL_VIDEO.equals(action)) return "נגן וידאו מובנה";
        if (FileOpenWithHelper.ACTION_INTERNAL_FONT.equals(action)) return "מציג גופנים מובנה";
        if (FileOpenWithHelper.ACTION_INTERNAL_CONTACTS.equals(action)) return "מציג ועורך אנשי קשר";
        if (FileOpenWithHelper.ACTION_INTERNAL_ARCHIVE.equals(action)) return "מנהל ארכיונים מובנה";
        if (FileOpenWithHelper.ACTION_SYSTEM_APP.equals(action)) return "אפליקציית מערכת חיצונית";
        return action == null ? "" : action;
    }

    private void confirmEmptyRecycleBinTwoStep() {
        ThemedDialogHelper.showCustomDialog(
                this,
                "ריקון סל המיחזור",
                "האם ברצונך לרוקן את סל המיחזור?",
                null,
                "המשך",
                () -> ThemedDialogHelper.showCustomDialog(
                        this,
                        "אישור נוסף למחיקה לצמיתות",
                        "שים לב: כל הקבצים בסל המיחזור יימחקו לצמיתות ולא ניתן יהיה לשחזרם. לאשר ריקון סופי?",
                        null,
                        "כן, רוקן לצמיתות",
                        () -> {
                            int deleted = RecycleBinManager.emptyTrash(this);
                            Toast.makeText(this, "רוקנו לצמיתות " + deleted + " פריטים מסל המיחזור", Toast.LENGTH_SHORT).show();
                            renderSettingsUi();
                        },
                        "חזור",
                        null,
                        true
                ),
                "חזור",
                null,
                false
        );
    }

    private void confirmResetSettingsTwoStep() {
        ThemedDialogHelper.showCustomDialog(
                this,
                "איפוס הגדרות לברירת מחדל",
                "האם ברצונך לאפס את הגדרות האפליקציה?",
                null,
                "המשך",
                () -> ThemedDialogHelper.showCustomDialog(
                        this,
                        "אישור נוסף לאיפוס הגדרות",
                        "כל ההעדפות האישיות (ערכת נושא, תצוגה ומיון) יוחזרו לברירת המחדל. לאשר איפוס?",
                        null,
                        "כן, אפס הגדרות",
                        () -> {
                            PrefsManager.resetAll(this);
                            ThemeHelper.invalidateWallpaperCache();
                            expandedSections.clear();
                            nestedGesturesExpanded = false;
                            nestedSortExpanded = false;
                            Toast.makeText(this, "כל ההגדרות אופסו לברירת המחדל", Toast.LENGTH_SHORT).show();
                            renderSettingsUi();
                        },
                        "חזור",
                        null,
                        true
                ),
                "חזור",
                null,
                false
        );
    }

    private LinearLayout createSectionCard(int theme) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(8), dp(16), dp(8));
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 18f, true, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private interface SwitchCallback {
        void onChanged(boolean checked);
    }

    private void addRowDivider(LinearLayout parent, int dividerColor, int topMarginDp, int bottomMarginDp) {
        View line = new View(this);
        line.setBackgroundColor(ColorUtils.setAlphaComponent(dividerColor, 85));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(topMarginDp);
        lp.bottomMargin = dp(bottomMarginDp);
        parent.addView(line, lp);
    }

    private void addSwitchRow(LinearLayout parent, String title, String subtitle, boolean initial,
                              int textPrimary, int textSecondary, SwitchCallback cb) {
        int theme = PrefsManager.getThemeMode(this);
        if (parent.getChildCount() > 0) {
            addRowDivider(parent, ThemeHelper.getDividerColor(this, theme), 2, 2);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(13), dp(2), dp(13));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvT = new TextView(this);
        tvT.setText(ThemeHelper.formatBidiRtlText(title));
        tvT.setTextColor(textPrimary);
        tvT.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvT);
        textCol.addView(tvT);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvS = new TextView(this);
            tvS.setText(ThemeHelper.formatBidiRtlText(subtitle));
            tvS.setTextColor(textSecondary);
            tvS.setTextSize(ThemeHelper.spScaled(this, 11.5f));
            ThemeHelper.applySmartRtlText(tvS);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(2);
            textCol.addView(tvS, sLp);
        }

        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginEnd(dp(12));
        row.addView(textCol, tLp);

        MaterialSwitch sw = ThemeHelper.createThemedSwitch(this, theme);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> cb.onChanged(isChecked));
        trackedSwitches.add(sw);
        row.addView(sw);

        row.setOnClickListener(v -> sw.toggle());
        parent.addView(row);
    }

    private void openAppSystemSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
        ThemeHelper.overrideOpenTransition(this);
    }

    @Override
    public void finish() {
        super.finish();
        ThemeHelper.overrideCloseTransition(this);
    }
}
