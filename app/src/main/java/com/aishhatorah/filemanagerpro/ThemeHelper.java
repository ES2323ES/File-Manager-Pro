package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.TouchDelegate;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;

/**
 * מערכת ערכות נושא עם עיצוב זכוכית מודרני, תמונת רקע מטושטשת, כותרות מעוגלות ואייקוני SVG נקיים.
 */
public class ThemeHelper {

    private static volatile String cachedWallKey = "";
    private static volatile Bitmap cachedBlurredWall = null;

    public static void invalidateWallpaperCache() {
        cachedWallKey = "";
        cachedBlurredWall = null;
    }

    public static boolean hasWallpaper(Context context) {
        if (context == null) return false;
        String path = PrefsManager.getHomeWallpaperPath(context);
        if (path == null || path.isEmpty()) return false;
        File f = new File(path);
        return f.exists() && f.isFile() && f.length() > 0;
    }

    private static volatile long cachedSystemPaletteTs = 0L;
    private static volatile boolean cachedSystemPaletteNight = false;
    private static volatile SystemPalette cachedSystemPalette = null;

    private static final class SystemPalette {
        final int bg;
        final int card;
        final int topBar;
        final int accent;
        final int textPrimary;
        final int textSecondary;

        SystemPalette(int bg, int card, int topBar, int accent, int textPrimary, int textSecondary) {
            this.bg = bg;
            this.card = card;
            this.topBar = topBar;
            this.accent = accent;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
        }
    }

    public static void invalidateSystemPaletteCache() {
        cachedSystemPaletteTs = 0L;
        cachedSystemPalette = null;
    }

    private static boolean isUntintedDefaultMonetBlue(int color) {
        int rgb = color & 0x00FFFFFF;
        return rgb == 0x1A73E8 || rgb == 0x1B6EF3 || rgb == 0x0061A4 || rgb == 0x4285F4 || rgb == 0x1E40AF;
    }

    private static int adaptAccentForSurface(int rawColor, boolean night) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(rawColor, hsl);
        if (hsl[1] < 0.14f) {
            hsl[1] = 0.28f;
        } else {
            hsl[1] = Math.min(0.85f, Math.max(0.32f, hsl[1]));
        }
        hsl[2] = night ? Math.max(0.58f, Math.min(0.76f, hsl[2] + 0.12f))
                : Math.max(0.34f, Math.min(0.48f, hsl[2]));
        return ColorUtils.HSLToColor(hsl);
    }

    private static SystemPalette resolveSystemPalette(Context context) {
        boolean night = resolveEffectiveTheme(context, PrefsManager.THEME_SYSTEM) == PrefsManager.THEME_DARK;
        long now = android.os.SystemClock.uptimeMillis();
        SystemPalette snap = cachedSystemPalette;
        if (snap != null && cachedSystemPaletteNight == night && (now - cachedSystemPaletteTs) < 1500L) {
            return snap;
        }

        Integer wallpaperPrimary = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(context.getApplicationContext());
                if (wm != null) {
                    WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                    if (wc != null) {
                        Color p = wc.getPrimaryColor();
                        if (p != null) {
                            int argb = p.toArgb();
                            float[] hsl = new float[3];
                            ColorUtils.colorToHSL(argb, hsl);
                            // אם הצבע הראשי ניטרלי כמעט לגמרי (שחור/לבן), ננסה את המשני אם קיים
                            if (hsl[1] < 0.12f && wc.getSecondaryColor() != null) {
                                Color sec = wc.getSecondaryColor();
                                float[] secHsl = new float[3];
                                ColorUtils.colorToHSL(sec.toArgb(), secHsl);
                                if (secHsl[1] > hsl[1] + 0.08f) {
                                    argb = sec.toArgb();
                                }
                            }
                            wallpaperPrimary = argb;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        int monetAccent = 0;
        int monetBg = 0;
        int monetCard = 0;
        int monetSecText = 0;
        boolean hasMonet = false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                int rawMonet500 = context.getColor(android.R.color.system_accent1_500);
                int rawMonetAccent = context.getColor(night
                        ? android.R.color.system_accent1_300
                        : android.R.color.system_accent1_600);
                int rawNeutralBg = context.getColor(night
                        ? android.R.color.system_neutral1_900
                        : android.R.color.system_neutral1_50);
                int rawNeutralCard = context.getColor(night
                        ? android.R.color.system_neutral1_800
                        : android.R.color.system_neutral1_0);
                int rawNeutralSec = context.getColor(night
                        ? android.R.color.system_neutral2_300
                        : android.R.color.system_neutral2_600);

                // אם יצרן ROM מחזיר כחול ברירת מחדל קשיח למרות שצבע הרקע של המכשיר שונה, נעדיף את צבע הרקע מהטפט
                boolean looksStaticDefault = isUntintedDefaultMonetBlue(rawMonet500)
                        && wallpaperPrimary != null
                        && !isUntintedDefaultMonetBlue(wallpaperPrimary);
                if (!looksStaticDefault && rawMonetAccent != 0) {
                    hasMonet = true;
                    monetAccent = rawMonetAccent;
                    monetBg = rawNeutralBg;
                    monetCard = rawNeutralCard;
                    monetSecText = rawNeutralSec;
                }
            } catch (Throwable ignored) {
            }
        }

        int accent;
        int bg;
        int card;
        int topBar;
        int textPrimary;
        int textSecondary;

        if (hasMonet) {
            accent = monetAccent;
            bg = monetBg;
            card = monetCard;
            topBar = monetCard;
            textPrimary = night ? Color.parseColor("#F1F5F9") : Color.parseColor("#0F172A");
            textSecondary = monetSecText;
        } else if (wallpaperPrimary != null) {
            accent = adaptAccentForSurface(wallpaperPrimary, night);
            int neutralBg = night ? Color.parseColor("#111418") : Color.parseColor("#F5F7FA");
            int neutralCard = night ? Color.parseColor("#1B212A") : Color.parseColor("#FFFFFF");
            bg = ColorUtils.blendARGB(neutralBg, accent, night ? 0.08f : 0.06f);
            card = ColorUtils.blendARGB(neutralCard, accent, night ? 0.07f : 0.03f);
            topBar = ColorUtils.blendARGB(neutralCard, accent, night ? 0.10f : 0.04f);
            textPrimary = night ? Color.parseColor("#F1F5F9") : Color.parseColor("#0F172A");
            textSecondary = ColorUtils.blendARGB(
                    night ? Color.parseColor("#94A3B8") : Color.parseColor("#64748B"),
                    accent,
                    0.18f);
        } else {
            accent = night ? Color.parseColor("#60A5FA") : Color.parseColor("#1E40AF");
            bg = night ? Color.parseColor("#111418") : Color.parseColor("#F5F7FA");
            card = night ? Color.parseColor("#1C222B") : Color.parseColor("#FFFFFF");
            topBar = card;
            textPrimary = night ? Color.parseColor("#F1F5F9") : Color.parseColor("#0F172A");
            textSecondary = night ? Color.parseColor("#94A3B8") : Color.parseColor("#64748B");
        }

        SystemPalette built = new SystemPalette(bg, card, topBar, accent, textPrimary, textSecondary);
        cachedSystemPalette = built;
        cachedSystemPaletteNight = night;
        cachedSystemPaletteTs = now;
        return built;
    }

    public static int resolveEffectiveTheme(Context context, int theme) {
        if (theme != PrefsManager.THEME_SYSTEM) {
            return theme;
        }
        if (context == null) return PrefsManager.THEME_LIGHT;
        int uiMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == Configuration.UI_MODE_NIGHT_YES ? PrefsManager.THEME_DARK : PrefsManager.THEME_LIGHT;
    }

    public static int getBgColor(int theme) {
        return getBgColor(null, theme);
    }

    public static int getBgColor(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveSystemPalette(context).bg;
        }
        if (theme == PrefsManager.THEME_DARK) return Color.parseColor("#111622");
        if (theme == PrefsManager.THEME_NEON) return Color.parseColor("#060B18");
        if (theme == PrefsManager.THEME_AMOLED) return Color.parseColor("#000000");
        if (theme == PrefsManager.THEME_OCEAN) return Color.parseColor("#0A192F");
        if (theme == PrefsManager.THEME_FOREST) return Color.parseColor("#0D1B17");
        if (theme == PrefsManager.THEME_ROSE) return Color.parseColor("#1F0E16");
        if (theme == PrefsManager.THEME_PURPLE) return Color.parseColor("#160F24");
        if (theme == PrefsManager.THEME_AMBER) return Color.parseColor("#1E160B");
        if (theme == PrefsManager.THEME_TEAL) return Color.parseColor("#091C1E");
        if (theme == PrefsManager.THEME_SLATE) return Color.parseColor("#EEF2F6");
        return Color.parseColor("#F5F7FA");
    }

    public static int getCardColor(int theme) {
        return getCardColor(null, theme);
    }

    public static int getCardColor(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveSystemPalette(context).card;
        }
        if (theme == PrefsManager.THEME_DARK) return Color.parseColor("#1B2332");
        if (theme == PrefsManager.THEME_NEON) return Color.parseColor("#0D162B");
        if (theme == PrefsManager.THEME_AMOLED) return Color.parseColor("#0D0D10");
        if (theme == PrefsManager.THEME_OCEAN) return Color.parseColor("#112240");
        if (theme == PrefsManager.THEME_FOREST) return Color.parseColor("#142822");
        if (theme == PrefsManager.THEME_ROSE) return Color.parseColor("#2B1420");
        if (theme == PrefsManager.THEME_PURPLE) return Color.parseColor("#211735");
        if (theme == PrefsManager.THEME_AMBER) return Color.parseColor("#2A2012");
        if (theme == PrefsManager.THEME_TEAL) return Color.parseColor("#102A2D");
        if (theme == PrefsManager.THEME_SLATE) return Color.parseColor("#FFFFFF");
        return Color.parseColor("#FFFFFF");
    }

    public static int getDividerColor(Context context, int theme) {
        boolean isLight = !isDarkSurface(context, theme);
        return isLight ? Color.parseColor("#CBD5E1") : Color.parseColor("#243044");
    }

    public static int getPrimaryTextColor(int theme) {
        if (theme == PrefsManager.THEME_DARK) return Color.parseColor("#F1F5F9");
        if (theme == PrefsManager.THEME_NEON) return Color.parseColor("#E2F8FF");
        if (theme == PrefsManager.THEME_AMOLED) return Color.parseColor("#F4F4F5");
        if (theme == PrefsManager.THEME_OCEAN) return Color.parseColor("#E6F1FF");
        if (theme == PrefsManager.THEME_FOREST) return Color.parseColor("#ECFDF5");
        if (theme == PrefsManager.THEME_ROSE) return Color.parseColor("#FFF1F2");
        if (theme == PrefsManager.THEME_PURPLE) return Color.parseColor("#F5F3FF");
        if (theme == PrefsManager.THEME_AMBER) return Color.parseColor("#FFFBEB");
        if (theme == PrefsManager.THEME_TEAL) return Color.parseColor("#ECFEFF");
        if (theme == PrefsManager.THEME_SLATE) return Color.parseColor("#0F172A");
        return Color.parseColor("#0F172A");
    }

    public static int getPrimaryTextColor(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveSystemPalette(context).textPrimary;
        }
        return getPrimaryTextColor(theme);
    }

    public static int getSecondaryTextColor(int theme) {
        if (theme == PrefsManager.THEME_DARK) return Color.parseColor("#94A3B8");
        if (theme == PrefsManager.THEME_NEON) return Color.parseColor("#7DD3FC");
        if (theme == PrefsManager.THEME_AMOLED) return Color.parseColor("#A1A1AA");
        if (theme == PrefsManager.THEME_OCEAN) return Color.parseColor("#8892B0");
        if (theme == PrefsManager.THEME_FOREST) return Color.parseColor("#86EFAC");
        if (theme == PrefsManager.THEME_ROSE) return Color.parseColor("#FDA4AF");
        if (theme == PrefsManager.THEME_PURPLE) return Color.parseColor("#C4B5FD");
        if (theme == PrefsManager.THEME_AMBER) return Color.parseColor("#FCD34D");
        if (theme == PrefsManager.THEME_TEAL) return Color.parseColor("#67E8F9");
        if (theme == PrefsManager.THEME_SLATE) return Color.parseColor("#475569");
        return Color.parseColor("#64748B");
    }

    public static int getSecondaryTextColor(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveSystemPalette(context).textSecondary;
        }
        return getSecondaryTextColor(theme);
    }

    public static int getAccentColor(int theme) {
        if (theme == PrefsManager.THEME_DARK) return Color.parseColor("#3B82F6");
        if (theme == PrefsManager.THEME_NEON) return Color.parseColor("#22D3EE");
        if (theme == PrefsManager.THEME_AMOLED) return Color.parseColor("#60A5FA");
        if (theme == PrefsManager.THEME_OCEAN) return Color.parseColor("#38BDF8");
        if (theme == PrefsManager.THEME_FOREST) return Color.parseColor("#10B981");
        if (theme == PrefsManager.THEME_ROSE) return Color.parseColor("#F43F5E");
        if (theme == PrefsManager.THEME_PURPLE) return Color.parseColor("#A855F7");
        if (theme == PrefsManager.THEME_AMBER) return Color.parseColor("#F59E0B");
        if (theme == PrefsManager.THEME_TEAL) return Color.parseColor("#14B8A6");
        if (theme == PrefsManager.THEME_SLATE) return Color.parseColor("#334155");
        return Color.parseColor("#1E40AF");
    }

    public static int getThemePreviewAccentColor(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveSystemPalette(context).accent;
        }
        return getAccentColor(theme);
    }

    public static int getAccentColor(Context context, int theme) {
        if (context != null) {
            int custom = PrefsManager.getCustomAccentColor(context);
            if (custom != 0) return custom;
            if (theme == PrefsManager.THEME_SYSTEM) {
                return resolveSystemPalette(context).accent;
            }
        }
        return getAccentColor(theme);
    }

    public static int getTopBarColor(int theme) {
        if (theme == PrefsManager.THEME_DARK) return Color.parseColor("#162033");
        if (theme == PrefsManager.THEME_NEON) return Color.parseColor("#091124");
        if (theme == PrefsManager.THEME_AMOLED) return Color.parseColor("#0A0A0C");
        if (theme == PrefsManager.THEME_OCEAN) return Color.parseColor("#0D213F");
        if (theme == PrefsManager.THEME_FOREST) return Color.parseColor("#112620");
        if (theme == PrefsManager.THEME_ROSE) return Color.parseColor("#29121D");
        if (theme == PrefsManager.THEME_PURPLE) return Color.parseColor("#1E1530");
        if (theme == PrefsManager.THEME_AMBER) return Color.parseColor("#261C0F");
        if (theme == PrefsManager.THEME_TEAL) return Color.parseColor("#0D2427");
        if (theme == PrefsManager.THEME_SLATE) return Color.parseColor("#FFFFFF");
        return Color.parseColor("#FFFFFF");
    }

    public static int getTopBarColor(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveSystemPalette(context).topBar;
        }
        return getTopBarColor(theme);
    }

    public static boolean isDarkSurface(Context context, int theme) {
        if (theme == PrefsManager.THEME_SYSTEM && context != null) {
            return resolveEffectiveTheme(context, theme) == PrefsManager.THEME_DARK;
        }
        return theme != PrefsManager.THEME_LIGHT && theme != PrefsManager.THEME_SLATE;
    }

    public static int getOnAccentTextColor(int accentColor) {
        return ColorUtils.calculateLuminance(accentColor) > 0.48
                ? Color.parseColor("#0F172A")
                : Color.WHITE;
    }

    public static int getDangerColor(Context context, int theme) {
        return isDarkSurface(context, theme)
                ? Color.parseColor("#F87171")
                : Color.parseColor("#DC2626");
    }

    public static int getSuccessColor(Context context, int theme) {
        return isDarkSurface(context, theme)
                ? Color.parseColor("#34D399")
                : Color.parseColor("#059669");
    }

    public static void overrideOpenTransition(Activity activity) {
        if (activity == null) return;
        try {
            if (PrefsManager.isReduceAnimations(activity)) {
                activity.overridePendingTransition(0, 0);
            } else {
                activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void overrideCloseTransition(Activity activity) {
        if (activity == null) return;
        try {
            if (PrefsManager.isReduceAnimations(activity)) {
                activity.overridePendingTransition(0, 0);
            } else {
                activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            }
        } catch (Throwable ignored) {
        }
    }

    public static final int GLASS_ALPHA_READING_WALLPAPER_DARK = 236;
    public static final int GLASS_ALPHA_READING_WALLPAPER_LIGHT = 240;
    public static final int GLASS_ALPHA_READING_NO_WALLPAPER_DARK = 248;
    public static final int GLASS_ALPHA_READING_NO_WALLPAPER_LIGHT = 250;
    public static final int GLASS_ALPHA_NORMAL_WALLPAPER_DARK = 196;
    public static final int GLASS_ALPHA_NORMAL_WALLPAPER_LIGHT = 206;
    public static final int GLASS_ALPHA_NORMAL_NO_WALLPAPER_DARK = 238;
    public static final int GLASS_ALPHA_NORMAL_NO_WALLPAPER_LIGHT = 244;

    public static int getGlassAlpha(Context context, int theme, boolean highOpacityForReading) {
        boolean dark = isDarkSurface(context, theme);
        boolean wall = hasWallpaper(context);
        int base;
        if (highOpacityForReading) {
            base = wall
                    ? (dark ? GLASS_ALPHA_READING_WALLPAPER_DARK : GLASS_ALPHA_READING_WALLPAPER_LIGHT)
                    : (dark ? GLASS_ALPHA_READING_NO_WALLPAPER_DARK : GLASS_ALPHA_READING_NO_WALLPAPER_LIGHT);
        } else if (wall) {
            base = dark ? GLASS_ALPHA_NORMAL_WALLPAPER_DARK : GLASS_ALPHA_NORMAL_WALLPAPER_LIGHT;
        } else {
            base = dark ? GLASS_ALPHA_NORMAL_NO_WALLPAPER_DARK : GLASS_ALPHA_NORMAL_NO_WALLPAPER_LIGHT;
        }
        int level = PrefsManager.getGlassOpacityLevel(context);
        int delta = 0;
        if (level == PrefsManager.GLASS_OPACITY_SOFT) {
            delta = wall ? -14 : -8;
        } else if (level == PrefsManager.GLASS_OPACITY_OPAQUE) {
            delta = wall ? 18 : 10;
        }
        return Math.max(176, Math.min(255, base + delta));
    }

    public static Drawable createCurvedTopBarBackground(Context context, int theme) {
        float d = context != null ? context.getResources().getDisplayMetrics().density : 2f;
        float r = 20f * d;
        GradientDrawable gd = new GradientDrawable();
        int topBase = getTopBarColor(context, theme);
        int color = hasWallpaper(context)
                ? ColorUtils.setAlphaComponent(topBase, getGlassAlpha(context, theme, true))
                : topBase;
        gd.setColor(color);
        gd.setCornerRadii(new float[]{0f, 0f, 0f, 0f, r, r, r, r});
        return gd;
    }

    public static void applyCurvedHeaderStyle(Context context, View topBar, int theme) {
        if (topBar == null) return;
        topBar.setBackground(createCurvedTopBarBackground(context, theme));
        if (context != null) {
            float d = context.getResources().getDisplayMetrics().density;
            topBar.setElevation(6f * d);
        }
    }

    public static int getGlassCardFillColor(Context context, int theme, boolean highOpacityForReading) {
        int baseCard = getCardColor(context, theme);
        int alpha = getGlassAlpha(context, theme, highOpacityForReading);
        return ColorUtils.setAlphaComponent(baseCard, alpha);
    }

    public static GradientDrawable createGlassCardBackground(
            Context context, int theme, float cornerDp, boolean highOpacityForReading, boolean withGlow) {
        float d = context != null ? context.getResources().getDisplayMetrics().density : 2f;
        boolean dark = isDarkSurface(context, theme);
        int accent = getAccentColor(context, theme);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(cornerDp * d);
        gd.setColor(getGlassCardFillColor(context, theme, highOpacityForReading));
        int rimBase = withGlow
                ? ColorUtils.blendARGB(dark ? Color.WHITE : accent, accent, 0.35f)
                : Color.WHITE;
        int rimAlpha = withGlow ? (dark ? 82 : 120) : (dark ? 42 : 175);
        gd.setStroke(Math.max(1, Math.round(1.1f * d)), ColorUtils.setAlphaComponent(rimBase, rimAlpha));
        return gd;
    }

    public static void styleGlassCardView(Context context, CardView cardView, int theme, float cornerDp, boolean withGlow) {
        if (cardView == null) return;
        float d = context != null ? context.getResources().getDisplayMetrics().density : 2f;
        cardView.setRadius(cornerDp * d);
        cardView.setCardBackgroundColor(Color.TRANSPARENT);
        cardView.setCardElevation(0f);
        cardView.setBackground(createGlassCardBackground(context, theme, cornerDp, false, withGlow));
    }

    public static GradientDrawable createFloatingGlassDialogBackground(Context context, int theme) {
        float d = context != null ? context.getResources().getDisplayMetrics().density : 2f;
        boolean dark = isDarkSurface(context, theme);
        int fill = getGlassCardFillColor(context, theme, true);
        int rim = dark ? Color.argb(66, 255, 255, 255) : Color.argb(190, 255, 255, 255);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(24f * d);
        gd.setColor(fill);
        gd.setStroke(Math.max(2, Math.round(1.25f * d)), rim);
        return gd;
    }

    public static void applyWallpaperBackdrop(Context context, View targetView, int theme) {
        if (context == null || targetView == null) return;
        int bg = getBgColor(context, theme);
        String path = PrefsManager.getHomeWallpaperPath(context);
        if (path == null || path.isEmpty()) {
            targetView.setBackgroundColor(bg);
            return;
        }
        File f = new File(path);
        if (!f.exists() || !f.isFile()) {
            targetView.setBackgroundColor(bg);
            return;
        }
        int blurRadius = PrefsManager.getWallpaperBlurRadius(context);
        String key = path + ":" + f.lastModified() + ":b" + blurRadius;
        Bitmap blurred = cachedWallKey.equals(key) ? cachedBlurredWall : null;
        if (blurred == null) {
            blurred = decodeAndBlurWallpaper(path, blurRadius);
            if (blurred != null) {
                cachedWallKey = key;
                cachedBlurredWall = blurred;
            }
        }
        if (blurred == null) {
            targetView.setBackgroundColor(bg);
            return;
        }
        boolean dark = isDarkSurface(context, theme);
        int scrim = ColorUtils.setAlphaComponent(bg, dark ? 118 : 102);
        targetView.setBackground(new CenterCropBlurredDrawable(blurred, scrim));
    }

    private static Bitmap decodeAndBlurWallpaper(String path, int radius) {
        try {
            int maxOut = radius <= 4 ? 760 : 480;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (maxDim / sample > maxOut) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeFile(path, opts);
            if (decoded == null) return null;

            float scaleCap = radius <= 4 ? 640f : 340f;
            float scale = Math.min(1f, scaleCap / Math.max(1, Math.max(decoded.getWidth(), decoded.getHeight())));
            Bitmap scaled = scale < 0.99f
                    ? Bitmap.createScaledBitmap(decoded,
                            Math.max(1, Math.round(decoded.getWidth() * scale)),
                            Math.max(1, Math.round(decoded.getHeight() * scale)),
                            true)
                    : decoded.copy(Bitmap.Config.ARGB_8888, true);
            if (scaled != decoded) decoded.recycle();
            if (scaled == null) return null;
            if (radius < 1) return scaled;
            return fastStackBlur(scaled, radius);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap fastStackBlur(Bitmap src, int radius) {
        Bitmap bmp = src.isMutable() ? src : src.copy(Bitmap.Config.ARGB_8888, true);
        if (radius < 1) return bmp;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] pix = new int[w * h];
        bmp.getPixels(pix, 0, w, 0, 0, w, h);
        int wm = w - 1;
        int hm = h - 1;
        int wh = w * h;
        int div = radius + radius + 1;
        int[] r = new int[wh];
        int[] g = new int[wh];
        int[] b = new int[wh];
        int rsum, gsum, bsum, x, y, i, p, yp, yi, yw;
        int[] vmin = new int[Math.max(w, h)];
        int divsum = (div + 1) >> 1;
        divsum *= divsum;
        int[] dv = new int[256 * divsum];
        for (i = 0; i < 256 * divsum; i++) dv[i] = (i / divsum);
        yw = yi = 0;
        int[][] stack = new int[div][3];
        int stackpointer, stackstart, rbs, routsum, goutsum, boutsum, rinsum, ginsum, binsum;
        int r1 = radius + 1;

        for (y = 0; y < h; y++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            for (i = -radius; i <= radius; i++) {
                p = pix[yi + Math.min(wm, Math.max(i, 0))];
                int[] sir = stack[i + radius];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);
                rbs = r1 - Math.abs(i);
                rsum += sir[0] * rbs;
                gsum += sir[1] * rbs;
                bsum += sir[2] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
            }
            stackpointer = radius;
            for (x = 0; x < w; x++) {
                r[yi] = dv[rsum];
                g[yi] = dv[gsum];
                b[yi] = dv[bsum];
                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;
                stackstart = stackpointer - radius + div;
                int[] sir = stack[stackstart % div];
                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];
                if (y == 0) vmin[x] = Math.min(x + radius + 1, wm);
                p = pix[yw + vmin[x]];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);
                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];
                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;
                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer];
                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];
                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];
                yi++;
            }
            yw += w;
        }
        for (x = 0; x < w; x++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            yp = -radius * w;
            for (i = -radius; i <= radius; i++) {
                yi = Math.max(0, yp) + x;
                int[] sir = stack[i + radius];
                sir[0] = r[yi];
                sir[1] = g[yi];
                sir[2] = b[yi];
                rbs = r1 - Math.abs(i);
                rsum += r[yi] * rbs;
                gsum += g[yi] * rbs;
                bsum += b[yi] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
                if (i < hm) yp += w;
            }
            yi = x;
            stackpointer = radius;
            for (y = 0; y < h; y++) {
                pix[yi] = (0xff000000) | (dv[rsum] << 16) | (dv[gsum] << 8) | dv[bsum];
                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;
                stackstart = stackpointer - radius + div;
                int[] sir = stack[stackstart % div];
                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];
                if (x == 0) vmin[y] = Math.min(y + r1, hm) * w;
                p = x + vmin[y];
                sir[0] = r[p];
                sir[1] = g[p];
                sir[2] = b[p];
                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];
                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;
                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer];
                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];
                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];
                yi += w;
            }
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h);
        return bmp;
    }

    private static class CenterCropBlurredDrawable extends Drawable {
        private final Bitmap bitmap;
        private final int scrimColor;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Rect srcRect = new Rect();

        CenterCropBlurredDrawable(Bitmap bitmap, int scrimColor) {
            this.bitmap = bitmap;
            this.scrimColor = scrimColor;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect dst = getBounds();
            if (dst.width() <= 0 || dst.height() <= 0 || bitmap == null || bitmap.isRecycled()) return;
            float viewRatio = (float) dst.width() / (float) dst.height();
            float bmpRatio = (float) bitmap.getWidth() / (float) Math.max(1, bitmap.getHeight());
            int sx = 0, sy = 0, sw = bitmap.getWidth(), sh = bitmap.getHeight();
            if (bmpRatio > viewRatio) {
                sw = Math.max(1, Math.round(bitmap.getHeight() * viewRatio));
                sx = (bitmap.getWidth() - sw) / 2;
            } else if (bmpRatio < viewRatio) {
                sh = Math.max(1, Math.round(bitmap.getWidth() / viewRatio));
                sy = (bitmap.getHeight() - sh) / 2;
            }
            srcRect.set(sx, sy, sx + sw, sy + sh);
            canvas.drawBitmap(bitmap, srcRect, dst, paint);
            canvas.drawColor(scrimColor);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    public static void ensureMinTouchTarget(View view, int minDp) {
        if (view == null || view.getContext() == null) return;
        final int minPx = dpScaled(view.getContext(), Math.max(48, minDp));
        view.setMinimumWidth(Math.max(view.getMinimumWidth(), minPx));
        view.setMinimumHeight(Math.max(view.getMinimumHeight(), minPx));
        view.post(() -> {
            if (!(view.getParent() instanceof View)) return;
            View parent = (View) view.getParent();
            Rect hit = new Rect();
            view.getHitRect(hit);
            int dw = Math.max(0, (minPx - hit.width()) / 2);
            int dh = Math.max(0, (minPx - hit.height()) / 2);
            if (dw > 0 || dh > 0) {
                hit.left -= dw;
                hit.right += dw;
                hit.top -= dh;
                hit.bottom += dh;
                TouchDelegate prev = parent.getTouchDelegate();
                if (prev == null) {
                    parent.setTouchDelegate(new TouchDelegate(hit, view));
                }
            }
        });
    }

    public static ImageButton createBorderlessSvgButton(
            Context context,
            int iconRes,
            int tintColor,
            String contentDescription,
            int sizeDp,
            int padDp,
            View.OnClickListener listener
    ) {
        ImageButton btn = new ImageButton(context);
        btn.setImageResource(iconRes);
        if (tintColor != 0) btn.setColorFilter(tintColor);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setContentDescription(contentDescription);
        try {
            TypedArray ta = context.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless});
            Drawable ripple = ta.getDrawable(0);
            ta.recycle();
            btn.setBackground(ripple != null ? ripple : null);
        } catch (Throwable ignored) {
            btn.setBackgroundColor(Color.TRANSPARENT);
        }
        int origSizePx = dpScaled(context, sizeDp);
        int origPadPx = dpScaled(context, padDp);
        int iconPx = Math.max(dpScaled(context, 14), origSizePx - (2 * origPadPx));
        int touchPx = Math.max(dpScaled(context, 48), origSizePx);
        int padPx = Math.max(0, (touchPx - iconPx) / 2);
        btn.setPadding(padPx, padPx, padPx, padPx);
        btn.setMinimumWidth(touchPx);
        btn.setMinimumHeight(touchPx);
        btn.setLayoutParams(new android.view.ViewGroup.LayoutParams(touchPx, touchPx));
        btn.setOnClickListener(listener);
        ensureMinTouchTarget(btn, 48);
        return btn;
    }

    public static MaterialSwitch createThemedSwitch(Context context, int theme) {
        Context themedCtx = new ContextThemeWrapper(
                context, com.google.android.material.R.style.Theme_Material3_DayNight_NoActionBar);
        MaterialSwitch sw = new MaterialSwitch(themedCtx);
        sw.setShowText(false);
        sw.setMinimumHeight(dpScaled(context, 48));
        applyMaterialSwitchTint(context, sw, theme);
        return sw;
    }

    public static void applyMaterialSwitchTint(Context context, MaterialSwitch sw, int theme) {
        if (sw == null || context == null) return;
        int accent = getAccentColor(context, theme);
        boolean dark = isDarkSurface(context, theme);

        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked, android.R.attr.state_enabled},
                new int[]{-android.R.attr.state_checked, android.R.attr.state_enabled},
                new int[]{android.R.attr.state_checked, -android.R.attr.state_enabled},
                new int[]{-android.R.attr.state_enabled}
        };

        int trackOffFill = dark ? Color.parseColor("#2A364B") : Color.parseColor("#DCE6E9");
        int trackOffOutline = dark ? Color.parseColor("#7E8FA6") : Color.parseColor("#6B7C82");
        int thumbOn = (theme == PrefsManager.THEME_NEON || ColorUtils.calculateLuminance(accent) > 0.62)
                ? Color.parseColor("#04101A")
                : Color.WHITE;
        int thumbOff = dark ? Color.parseColor("#A3B1C6") : Color.parseColor("#6B7C82");

        ColorStateList trackTint = new ColorStateList(states, new int[]{
                accent,
                trackOffFill,
                ColorUtils.setAlphaComponent(accent, 115),
                ColorUtils.setAlphaComponent(trackOffFill, 120)
        });
        ColorStateList trackOutlineTint = new ColorStateList(states, new int[]{
                Color.TRANSPARENT,
                trackOffOutline,
                Color.TRANSPARENT,
                ColorUtils.setAlphaComponent(trackOffOutline, 110)
        });
        ColorStateList thumbTint = new ColorStateList(states, new int[]{
                thumbOn,
                thumbOff,
                ColorUtils.setAlphaComponent(thumbOn, 185),
                ColorUtils.setAlphaComponent(thumbOff, 140)
        });

        sw.setTrackTintList(trackTint);
        sw.setTrackDecorationTintList(trackOutlineTint);
        sw.setThumbTintList(thumbTint);
        sw.setShowText(false);
    }

    public static void applySwitchTint(Context context, Switch sw, int theme) {
        if (sw == null) return;
        float d = context.getResources().getDisplayMetrics().density;
        int accent = getAccentColor(context, theme);
        boolean dark = isDarkSurface(context, theme);

        // מסלול אליפטי המכיל את העיגול עם שוליים פנימיים של לפחות 5dp מכל צד
        int trackW = Math.max(48, Math.round(52f * d));
        int trackH = Math.max(28, Math.round(32f * d));
        int thumbDia = Math.max(16, Math.round(18f * d));
        int inset = Math.max(5, (trackH - thumbDia) / 2);

        GradientDrawable trackOn = new GradientDrawable();
        trackOn.setShape(GradientDrawable.RECTANGLE);
        trackOn.setCornerRadius(999f);
        trackOn.setSize(trackW, trackH);
        trackOn.setColor(accent);

        GradientDrawable trackOff = new GradientDrawable();
        trackOff.setShape(GradientDrawable.RECTANGLE);
        trackOff.setCornerRadius(999f);
        trackOff.setSize(trackW, trackH);
        trackOff.setColor(dark ? Color.parseColor("#2A364B") : Color.parseColor("#DCE6E9"));
        trackOff.setStroke(Math.max(2, Math.round(1.6f * d)),
                dark ? Color.parseColor("#7E8FA6") : Color.parseColor("#6B7C82"));

        android.graphics.drawable.StateListDrawable trackStates = new android.graphics.drawable.StateListDrawable();
        trackStates.addState(new int[]{android.R.attr.state_checked}, trackOn);
        trackStates.addState(new int[]{}, trackOff);

        GradientDrawable thumbOnDot = new GradientDrawable();
        thumbOnDot.setShape(GradientDrawable.OVAL);
        thumbOnDot.setSize(thumbDia, thumbDia);
        thumbOnDot.setColor(theme == PrefsManager.THEME_NEON ? Color.parseColor("#04101A") : Color.WHITE);

        GradientDrawable thumbOffDot = new GradientDrawable();
        thumbOffDot.setShape(GradientDrawable.OVAL);
        thumbOffDot.setSize(thumbDia, thumbDia);
        thumbOffDot.setColor(dark ? Color.parseColor("#A3B1C6") : Color.parseColor("#6B7C82"));

        android.graphics.drawable.InsetDrawable thumbOn = new android.graphics.drawable.InsetDrawable(
                thumbOnDot, inset, inset, inset, inset);
        android.graphics.drawable.InsetDrawable thumbOff = new android.graphics.drawable.InsetDrawable(
                thumbOffDot, inset, inset, inset, inset);

        android.graphics.drawable.StateListDrawable thumbStates = new android.graphics.drawable.StateListDrawable();
        thumbStates.addState(new int[]{android.R.attr.state_checked}, thumbOn);
        thumbStates.addState(new int[]{}, thumbOff);

        sw.setThumbTintList(null);
        sw.setTrackTintList(null);
        sw.setShowText(false);
        sw.setSplitTrack(false);
        sw.setThumbTextPadding(0);
        sw.setSwitchMinWidth(trackW);
        sw.setTrackDrawable(trackStates);
        sw.setThumbDrawable(thumbStates);
    }

    public static void applySeekBarTint(SeekBar sb, int accent) {
        applySeekBarTint(sb, accent, true);
    }

    public static void applySeekBarTint(SeekBar sb, int accent, boolean showTickDots) {
        if (sb == null) return;
        float d = sb.getResources().getDisplayMetrics().density;
        int trackH = Math.max(6, Math.round(10.5f * d));
        int trackBgColor = ColorUtils.setAlphaComponent(accent, 65);

        sb.setProgressDrawable(new StickSeekTrackDrawable(trackBgColor, accent, trackH, showTickDots, d));
        sb.setProgressTintList(null);
        sb.setProgressBackgroundTintList(null);
        sb.setSecondaryProgressTintList(null);

        GradientDrawable stickThumb = new GradientDrawable();
        stickThumb.setShape(GradientDrawable.RECTANGLE);
        stickThumb.setCornerRadius(999f);
        stickThumb.setColor(accent);
        int rawW = Math.max(6, Math.round(6.2f * d));
        int thumbW = (rawW % 2 == 0) ? rawW : rawW + 1;
        int thumbH = Math.max(20, Math.round(26f * d));
        stickThumb.setSize(thumbW, thumbH);

        sb.setThumb(stickThumb);
        sb.setThumbTintList(null);
        sb.setThumbOffset(thumbW / 2);
        sb.setSplitTrack(false);
        sb.setMinimumHeight(Math.round(34f * d));
        int hPad = Math.round(10f * d);
        sb.setPadding(hPad, Math.round(4f * d), hPad, Math.round(4f * d));
    }

    private static class StickSeekTrackDrawable extends Drawable {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final int trackHeightPx;
        private final boolean showTickDots;
        private final float density;

        StickSeekTrackDrawable(int trackColor, int fillColor, int trackHeightPx, boolean showTickDots, float density) {
            this.trackPaint.setColor(trackColor);
            this.trackPaint.setStyle(Paint.Style.FILL);
            this.fillPaint.setColor(fillColor);
            this.fillPaint.setStyle(Paint.Style.FILL);
            this.dotTrackPaint.setColor(ColorUtils.setAlphaComponent(fillColor, 145));
            this.dotTrackPaint.setStyle(Paint.Style.FILL);
            this.dotFillPaint.setColor(ColorUtils.setAlphaComponent(getOnAccentTextColor(fillColor), 165));
            this.dotFillPaint.setStyle(Paint.Style.FILL);
            this.trackHeightPx = Math.max(2, trackHeightPx);
            this.showTickDots = showTickDots;
            this.density = Math.max(1f, density);
        }

        @Override
        protected boolean onLevelChange(int level) {
            invalidateSelf();
            return true;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float cy = b.exactCenterY();
            float halfH = trackHeightPx * 0.5f;
            float radius = halfH;

            rect.set(b.left, cy - halfH, b.right, cy + halfH);
            canvas.drawRoundRect(rect, radius, radius, trackPaint);

            float fraction = Math.max(0f, Math.min(1f, getLevel() / 10000f));
            float fillEnd = b.left + (b.width() * fraction);
            if (fraction > 0f) {
                rect.set(b.left, cy - halfH, Math.max(b.left + trackHeightPx * 0.5f, fillEnd), cy + halfH);
                canvas.drawRoundRect(rect, radius, radius, fillPaint);
            }

            if (showTickDots && b.width() > 20f * density) {
                float dotR = Math.max(1.3f, 1.25f * density);
                for (int step = 1; step < 20; step++) {
                    float dx = b.left + b.width() * (step / 20f);
                    canvas.drawCircle(dx, cy, dotR, dx <= fillEnd ? dotFillPaint : dotTrackPaint);
                }
            }
        }

        @Override public void setAlpha(int alpha) {
            trackPaint.setAlpha(alpha);
            fillPaint.setAlpha(alpha);
            dotTrackPaint.setAlpha(alpha);
            dotFillPaint.setAlpha(alpha);
        }
        @Override public void setColorFilter(@Nullable ColorFilter colorFilter) {
            trackPaint.setColorFilter(colorFilter);
            fillPaint.setColorFilter(colorFilter);
            dotTrackPaint.setColorFilter(colorFilter);
            dotFillPaint.setColorFilter(colorFilter);
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    public static void styleHorizontalProgressBar(ProgressBar pb, int accent) {
        if (pb == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(999f);
        bg.setColor(ColorUtils.setAlphaComponent(accent, 45));

        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(999f);
        fill.setColor(accent);
        ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);

        LayerDrawable ld = new LayerDrawable(new Drawable[]{bg, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        pb.setProgressDrawable(ld);
        pb.setProgressTintList(null);
        pb.setProgressBackgroundTintList(null);
    }

    public static void applyWindowStatusBar(Activity activity, int theme) {
        Window window = activity.getWindow();
        if (window == null) return;
        int topColor = getTopBarColor(activity, theme);
        boolean dark = isDarkSurface(activity, theme);
        window.setStatusBarColor(topColor);
        View decor = window.getDecorView();
        if (decor != null) {
            int vis = decor.getSystemUiVisibility();
            if (!dark && ColorUtils.calculateLuminance(topColor) > 0.5) {
                vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            decor.setSystemUiVisibility(vis);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.setNavigationBarColor(getBgColor(activity, theme));
        }
    }

    public static float spScaled(Context context, float baseSp) {
        return baseSp * (context != null ? PrefsManager.getUiScale(context) : 1.05f);
    }

    public static int dpScaled(Context context, int baseDp) {
        if (context == null) return baseDp;
        float density = context.getResources().getDisplayMetrics().density;
        float scale = PrefsManager.getUiScale(context);
        return Math.round(baseDp * density * Math.max(0.85f, Math.min(1.25f, scale)));
    }

    public static int getAvailableDialogHeightPx(Activity activity) {
        if (activity == null) return 1200;
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int totalH = dm.heightPixels;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                WindowMetrics wm = activity.getWindowManager().getCurrentWindowMetrics();
                Rect b = wm.getBounds();
                android.graphics.Insets sys = wm.getWindowInsets().getInsetsIgnoringVisibility(
                        WindowInsets.Type.statusBars()
                                | WindowInsets.Type.navigationBars()
                                | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = wm.getWindowInsets().getInsets(WindowInsets.Type.ime());
                int bottom = Math.max(sys.bottom, ime.bottom);
                int avail = b.height() - sys.top - bottom;
                if (avail > 200) return avail;
            } catch (Throwable ignored) {
            }
        } else {
            try {
                Rect frame = new Rect();
                Window w = activity.getWindow();
                if (w != null && w.getDecorView() != null) {
                    w.getDecorView().getWindowVisibleDisplayFrame(frame);
                    if (frame.height() > 200) return frame.height();
                }
            } catch (Throwable ignored) {
            }
        }
        return Math.max(Math.round(totalH * 0.85f), totalH - Math.round(72f * dm.density));
    }

    public static boolean isCompactLandscape(Context context) {
        if (context == null) return false;
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float d = Math.max(1f, dm.density);
        float wDp = dm.widthPixels / d;
        float hDp = dm.heightPixels / d;
        return wDp > hDp && hDp < 520f;
    }

    public static boolean isSmallScreen(Context context) {
        if (context == null) return false;
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float d = Math.max(1f, dm.density);
        float minDp = Math.min(dm.widthPixels, dm.heightPixels) / d;
        return minDp < 360f;
    }

    /**
     * החלת כיוון טקסט RTL חכם על תווית כך שגם טקסט באנגלית או משולב עברית+אנגלית
     * ייושר לימין בצורה תקינה וללא היפוך סימנים/נתיבים.
     */
    public static void applySmartRtlText(android.widget.TextView tv) {
        if (tv == null) return;
        tv.setTextDirection(View.TEXT_DIRECTION_RTL);
        int g = tv.getGravity();
        int horiz = g & Gravity.HORIZONTAL_GRAVITY_MASK;
        if (horiz == Gravity.NO_GRAVITY || horiz == Gravity.LEFT) {
            int vert = g & Gravity.VERTICAL_GRAVITY_MASK;
            tv.setGravity(Gravity.RIGHT | (vert != 0 ? vert : Gravity.CENTER_VERTICAL));
            tv.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        FontManager.applyToTextView(tv.getContext(), tv);
    }

    /**
     * עיטוף מקטעי LTR (שמות קבצים באנגלית, נתיבים, סיומות, תאריכים ומידות) בסימני LRI/PDI (\u2066...\u2069)
     * בתוך מחרוזת RTL: בשמות קבצים בעברית עם סיומת (.mp3 / .tar.gz), הנקודה נשארת צמודה לשם העברי והסיומת
     * מוצגת מיד אחריה ללא היפוך.
     */
    public static String formatBidiRtlText(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.indexOf('\u2066') >= 0 || raw.indexOf('\u200F') >= 0) {
            return raw;
        }
        StringBuilder out = new StringBuilder(raw.length() + 16);
        out.append('\u200F');
        int n = raw.length();
        int i = 0;
        while (i < n) {
            char c = raw.charAt(i);
            if (isLtrRunStart(raw, i)) {
                int start = i;
                int openParens = 0;
                int openBrackets = 0;
                while (i < n) {
                    char cur = raw.charAt(i);
                    if (cur == '(' && hasMoreLtrOrDigitAhead(raw, i + 1)) {
                        openParens++;
                        i++;
                    } else if (cur == '[' && hasMoreLtrOrDigitAhead(raw, i + 1)) {
                        openBrackets++;
                        i++;
                    } else if (cur == ')' && i > start && openParens > 0) {
                        openParens--;
                        i++;
                    } else if (cur == ']' && i > start && openBrackets > 0) {
                        openBrackets--;
                        i++;
                    } else if (isLtrCoreChar(cur)) {
                        i++;
                    } else if (cur == ' ' && i + 1 < n && (isLtrRunContinuation(raw, i + 1)
                            || ((openParens > 0 || openBrackets > 0) && isCloseOrInnerParenContinuation(raw, i + 1)))) {
                        i++;
                    } else if (isLtrAttachedPunct(cur) && hasMoreLtrOrDigitAhead(raw, i + 1)) {
                        i++;
                    } else if (cur == '\'' && i > start && raw.charAt(i - 1) != ' ') {
                        i++;
                    } else {
                        break;
                    }
                }
                while (i > start && raw.charAt(i - 1) == ' ') {
                    i--;
                }
                if (i <= start) {
                    // שסתום ביטחון קשיח: לעולם לא נתקע בלולאה אינסופית על תו מפעיל ללא ריצה מתקדמת
                    out.append(c);
                    i = start + 1;
                } else {
                    out.append('\u2066').append(raw, start, i).append('\u2069');
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean isAsciiAlphaNum(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    private static boolean isLtrCoreChar(char c) {
        if (isAsciiAlphaNum(c)) {
            return true;
        }
        return c == '/' || c == '\\' || c == '_' || c == '.' || c == ':'
                || c == '+' || c == '-' || c == '@' || c == '%' || c == '~';
    }

    private static boolean isLtrAttachedPunct(char c) {
        return c == '(' || c == '[' || c == '#' || c == '&' || c == '=' || c == '?' || c == ',' || c == '!' || c == ';';
    }

    private static boolean isDotStartBoundary(char prev) {
        return prev == ' ' || prev == '\t' || prev == '\n'
                || prev == '/' || prev == '\\' || prev == '(' || prev == '['
                || prev == '"' || prev == '\'' || prev == ':';
    }

    private static boolean isCloseOrInnerParenContinuation(String s, int idx) {
        if (idx >= s.length()) return false;
        char c = s.charAt(idx);
        return c == ')' || c == ']' || isLtrRunContinuation(s, idx) || isLtrAttachedPunct(c);
    }

    private static boolean isLtrParenRunStart(String s, int idx) {
        char open = s.charAt(idx);
        char close = (open == '(') ? ')' : (open == '[' ? ']' : '\0');
        if (close == '\0') return false;
        int depth = 1;
        boolean hasAlnum = false;
        for (int k = idx + 1; k < s.length(); k++) {
            char ch = s.charAt(k);
            if (isHebrewChar(ch)) return false;
            if (isAsciiAlphaNum(ch)) hasAlnum = true;
            if (ch == open) {
                depth++;
                continue;
            }
            if (ch == close) {
                depth--;
                if (depth == 0) {
                    return hasAlnum;
                }
                continue;
            }
            if (!(isLtrCoreChar(ch) || ch == ' ' || isLtrAttachedPunct(ch) || ch == '\'' || ch == ')' || ch == ']')) {
                return false;
            }
        }
        return false;
    }

    private static boolean isLtrRunStart(String s, int idx) {
        char c = s.charAt(idx);
        if (isAsciiAlphaNum(c)) {
            return true;
        }
        if ((c == '(' || c == '[') && isLtrParenRunStart(s, idx)) {
            return true;
        }
        if (c == '.' && idx + 1 < s.length()) {
            // שמירת נקודה מובילה לקובצי-נקודה (כגון .nomedia או /.git), אך לא נקודת סיומת אחרי שם עברי (שיר.mp3)
            if (idx == 0 || isDotStartBoundary(s.charAt(idx - 1))) {
                char next = s.charAt(idx + 1);
                return isAsciiAlphaNum(next) || next == '/';
            }
            return false;
        }
        if ((c == '/' || c == '~') && idx + 1 < s.length()) {
            char next = s.charAt(idx + 1);
            return isLtrCoreChar(next) || (next == '-' || next == '(');
        }
        return false;
    }

    private static boolean isLtrRunContinuation(String s, int idx) {
        if (idx >= s.length()) return false;
        char c = s.charAt(idx);
        if (isLtrRunStart(s, idx)) return true;
        if (c == '(' && idx + 1 < s.length() && (isLtrCoreChar(s.charAt(idx + 1)) || isLtrAttachedPunct(s.charAt(idx + 1)))) {
            return true;
        }
        return isLtrAttachedPunct(c) && hasMoreLtrOrDigitAhead(s, idx + 1);
    }

    private static boolean hasMoreLtrOrDigitAhead(String s, int idx) {
        int seenNonSpace = 0;
        for (int i = idx; i < s.length() && seenNonSpace < 3; i++) {
            char c = s.charAt(i);
            if (isHebrewChar(c)) return false;
            if (isAsciiAlphaNum(c) || c == '/') {
                return true;
            }
            if (c != ' ') {
                seenNonSpace++;
            }
        }
        return false;
    }

    private static boolean isHebrewChar(char c) {
        return c >= '\u0590' && c <= '\u05FF';
    }

    public static String getThemeNameHe(int theme) {
        if (theme == PrefsManager.THEME_DARK) return "כהה";
        if (theme == PrefsManager.THEME_NEON) return "ניאון";
        if (theme == PrefsManager.THEME_AMOLED) return "שחור עמוק";
        if (theme == PrefsManager.THEME_OCEAN) return "אוקיינוס";
        if (theme == PrefsManager.THEME_FOREST) return "יער שקט";
        if (theme == PrefsManager.THEME_SYSTEM) return "מערכת";
        if (theme == PrefsManager.THEME_ROSE) return "ורד כהה";
        if (theme == PrefsManager.THEME_PURPLE) return "סגול מלכותי";
        if (theme == PrefsManager.THEME_AMBER) return "ענבר חם";
        if (theme == PrefsManager.THEME_TEAL) return "טורקיז עמוק";
        if (theme == PrefsManager.THEME_SLATE) return "צפחה בהיר";
        return "בהיר נקי";
    }
}
