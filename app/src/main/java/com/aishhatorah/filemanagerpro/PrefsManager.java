package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class PrefsManager {
    private static final String PREFS_NAME = "file_manager_pro_prefs";
    public static final String FIXED_GITHUB_REPO = "ES2323ES/File-Manager-Pro";

    // סעיף 8: ערכות נושא מורחבות ומקצועיות
    public static final int THEME_LIGHT = 0;
    public static final int THEME_DARK = 1;
    public static final int THEME_NEON = 2;
    public static final int THEME_AMOLED = 3;
    public static final int THEME_OCEAN = 4;
    public static final int THEME_FOREST = 5;
    public static final int THEME_SYSTEM = 6;
    public static final int THEME_ROSE = 7;
    public static final int THEME_PURPLE = 8;
    public static final int THEME_AMBER = 9;
    public static final int THEME_TEAL = 10;
    public static final int THEME_SLATE = 11;

    // סעיף 5: אפשרויות מיון כולל לפי יצירה
    public static final int SORT_NAME = 0;
    public static final int SORT_SIZE = 1;
    public static final int SORT_DATE = 2;
    public static final int SORT_TYPE = 3;
    public static final int SORT_CREATED = 4;

    public static final String[] DEFAULT_HOME_CATEGORIES = new String[]{
            "internal", "sd_card", "downloads", "images", "audio", "videos",
            "documents", "apps", "recent", "recycle_bin", "audio_cutter", "video_cutter"
    };

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static int getThemeMode(Context context) {
        return prefs(context).getInt("theme_mode", THEME_LIGHT);
    }

    public static void setThemeMode(Context context, int mode) {
        prefs(context).edit().putInt("theme_mode", mode).apply();
    }

    public static int getCustomAccentColor(Context context) {
        return prefs(context).getInt("custom_accent_color", 0);
    }

    public static void setCustomAccentColor(Context context, int argbColor) {
        prefs(context).edit().putInt("custom_accent_color", argbColor).apply();
    }

    // סעיף 6 + #22: גודל תצוגה באפליקציה (ברירת מחדל 105%)
    public static float getUiScale(Context context) {
        float val = prefs(context).getFloat("ui_scale_factor", 1.05f);
        return Math.max(0.82f, Math.min(1.32f, val));
    }

    public static void setUiScale(Context context, float scale) {
        float clamped = Math.max(0.82f, Math.min(1.32f, scale));
        prefs(context).edit().putFloat("ui_scale_factor", clamped).apply();
    }

    public static boolean isReduceAnimations(Context context) {
        return context != null && prefs(context).getBoolean("reduce_animations", false);
    }

    public static void setReduceAnimations(Context context, boolean reduce) {
        if (context == null) return;
        prefs(context).edit().putBoolean("reduce_animations", reduce).apply();
    }

    public static final int GLASS_OPACITY_SOFT = 0;
    public static final int GLASS_OPACITY_BALANCED = 1;
    public static final int GLASS_OPACITY_OPAQUE = 2;

    public static int getGlassOpacityLevel(Context context) {
        if (context == null) return GLASS_OPACITY_BALANCED;
        int lvl = prefs(context).getInt("glass_opacity_level", GLASS_OPACITY_BALANCED);
        return Math.max(GLASS_OPACITY_SOFT, Math.min(GLASS_OPACITY_OPAQUE, lvl));
    }

    public static void setGlassOpacityLevel(Context context, int level) {
        if (context == null) return;
        int clamped = Math.max(GLASS_OPACITY_SOFT, Math.min(GLASS_OPACITY_OPAQUE, level));
        prefs(context).edit().putInt("glass_opacity_level", clamped).apply();
    }

    // סעיף 6: בחירת מנוע ניגון/צפייה (אפליקציה מול מערכת)
    public static boolean isUseInternalVideoPlayer(Context context) {
        if (BuildConfig.KOSHER) return false;
        return prefs(context).getBoolean("engine_internal_video", true);
    }

    public static void setUseInternalVideoPlayer(Context context, boolean internal) {
        prefs(context).edit().putBoolean("engine_internal_video", internal).apply();
    }

    public static boolean isUseInternalImageViewer(Context context) {
        return prefs(context).getBoolean("engine_internal_image", true);
    }

    public static void setUseInternalImageViewer(Context context, boolean internal) {
        prefs(context).edit().putBoolean("engine_internal_image", internal).apply();
    }

    public static boolean isUseInternalAudioPlayer(Context context) {
        return prefs(context).getBoolean("engine_internal_audio", true);
    }

    public static void setUseInternalAudioPlayer(Context context, boolean internal) {
        prefs(context).edit().putBoolean("engine_internal_audio", internal).apply();
    }

    // סעיף 44: מצב מחוות אוטומטי בנגן (כמו סטטוס בוואטסאפ) והגדרות מחוות מפורטות
    public static final String KEY_GESTURE_IMAGE_TAP_NAV = "gesture_image_tap_nav";
    public static final String KEY_GESTURE_IMAGE_SWIPE_NAV = "gesture_image_swipe_nav";
    public static final String KEY_GESTURE_PINCH_ZOOM = "gesture_pinch_zoom";
    public static final String KEY_GESTURE_VIDEO_SEEK_SWIPE = "gesture_video_seek_swipe";
    public static final String KEY_GESTURE_VIDEO_VOL_BRIGHT = "gesture_video_vol_bright";
    public static final String KEY_GESTURE_VIDEO_HOLD_2X = "gesture_video_hold_2x";
    public static final String KEY_GESTURE_PDF_SWIPE = "gesture_pdf_swipe";

    private static boolean getGestureFlag(Context context, String key) {
        SharedPreferences sp = prefs(context);
        if (sp.contains(key)) {
            return sp.getBoolean(key, true);
        }
        return sp.getBoolean("viewer_auto_gesture_mode", true);
    }

    public static boolean isGestureImageTapNav(Context context) {
        return getGestureFlag(context, KEY_GESTURE_IMAGE_TAP_NAV);
    }

    public static void setGestureImageTapNav(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_IMAGE_TAP_NAV, enabled).apply();
    }

    public static boolean isGestureImageSwipeNav(Context context) {
        return getGestureFlag(context, KEY_GESTURE_IMAGE_SWIPE_NAV);
    }

    public static void setGestureImageSwipeNav(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_IMAGE_SWIPE_NAV, enabled).apply();
    }

    public static boolean isGesturePinchZoom(Context context) {
        return getGestureFlag(context, KEY_GESTURE_PINCH_ZOOM);
    }

    public static void setGesturePinchZoom(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_PINCH_ZOOM, enabled).apply();
    }

    public static boolean isGestureVideoSeekSwipe(Context context) {
        return getGestureFlag(context, KEY_GESTURE_VIDEO_SEEK_SWIPE);
    }

    public static void setGestureVideoSeekSwipe(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_VIDEO_SEEK_SWIPE, enabled).apply();
    }

    public static boolean isGestureVideoVolumeBrightness(Context context) {
        return getGestureFlag(context, KEY_GESTURE_VIDEO_VOL_BRIGHT);
    }

    public static void setGestureVideoVolumeBrightness(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_VIDEO_VOL_BRIGHT, enabled).apply();
    }

    public static boolean isGestureVideoHold2x(Context context) {
        return getGestureFlag(context, KEY_GESTURE_VIDEO_HOLD_2X);
    }

    public static void setGestureVideoHold2x(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_VIDEO_HOLD_2X, enabled).apply();
    }

    public static boolean isGesturePdfSwipe(Context context) {
        return getGestureFlag(context, KEY_GESTURE_PDF_SWIPE);
    }

    public static void setGesturePdfSwipe(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GESTURE_PDF_SWIPE, enabled).apply();
    }

    public static boolean isAutoGestureMode(Context context) {
        return isGestureImageTapNav(context)
                || isGestureImageSwipeNav(context)
                || isGesturePinchZoom(context)
                || isGestureVideoSeekSwipe(context)
                || isGestureVideoVolumeBrightness(context)
                || isGestureVideoHold2x(context)
                || isGesturePdfSwipe(context);
    }

    public static void setAutoGestureMode(Context context, boolean enabled) {
        prefs(context).edit()
                .putBoolean("viewer_auto_gesture_mode", enabled)
                .putBoolean(KEY_GESTURE_IMAGE_TAP_NAV, enabled)
                .putBoolean(KEY_GESTURE_IMAGE_SWIPE_NAV, enabled)
                .putBoolean(KEY_GESTURE_PINCH_ZOOM, enabled)
                .putBoolean(KEY_GESTURE_VIDEO_SEEK_SWIPE, enabled)
                .putBoolean(KEY_GESTURE_VIDEO_VOL_BRIGHT, enabled)
                .putBoolean(KEY_GESTURE_VIDEO_HOLD_2X, enabled)
                .putBoolean(KEY_GESTURE_PDF_SWIPE, enabled)
                .apply();
    }

    public static boolean isMiniBarReturnToSongFolder(Context context) {
        return prefs(context).getBoolean("mini_bar_return_song_folder", true);
    }

    public static void setMiniBarReturnToSongFolder(Context context, boolean toSongFolder) {
        prefs(context).edit().putBoolean("mini_bar_return_song_folder", toSongFolder).apply();
    }

    // סעיף 40: יצירת קבצי גיבוי .bak אוטומטית לפני שמירת שינויים
    public static boolean isCreateBackupOnSave(Context context) {
        return prefs(context).getBoolean("create_bak_on_save", true);
    }

    public static void setCreateBackupOnSave(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("create_bak_on_save", enabled).apply();
    }

    // סעיף 38: כניסה מהירה למסך הבית האחרון
    public static boolean isQuickAccessEnabled(Context context) {
        return prefs(context).getBoolean("quick_access_enabled", true);
    }

    public static void setQuickAccessEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("quick_access_enabled", enabled).apply();
    }

    public static String getLastVisitedPath(Context context) {
        return prefs(context).getString("last_visited_path", "");
    }

    public static void setLastVisitedPath(Context context, String path) {
        prefs(context).edit().putString("last_visited_path", path == null ? "" : path).apply();
    }

    public static String getLastVisitedMode(Context context) {
        return prefs(context).getString("last_visited_mode", "");
    }

    public static void setLastVisitedMode(Context context, String mode) {
        prefs(context).edit().putString("last_visited_mode", mode == null ? "" : mode).apply();
    }

    // סעיף 31: חותמת זמן לניקוי "קבצים חדשים"
    public static long getRecentClearedTimestamp(Context context) {
        return prefs(context).getLong("recent_cleared_ts", 0L);
    }

    public static void setRecentClearedTimestamp(Context context, long ts) {
        prefs(context).edit().putLong("recent_cleared_ts", ts).apply();
    }

    // סעיף 32: קביעת אפליקציות ברירת מחדל לסוגי קבצים ("פתיחה באמצעות" -> תמיד)
    public static String getDefaultOpenAction(Context context, String ext) {
        if (ext == null) return "";
        String norm = ext.trim().toLowerCase(Locale.ROOT);
        if (!norm.startsWith(".")) norm = "." + norm;
        return prefs(context).getString("default_open_" + norm, "");
    }

    public static void setDefaultOpenAction(Context context, String ext, String targetAction) {
        if (ext == null) return;
        String norm = ext.trim().toLowerCase(Locale.ROOT);
        if (!norm.startsWith(".")) norm = "." + norm;
        SharedPreferences.Editor ed = prefs(context).edit();
        if (targetAction == null || targetAction.trim().isEmpty()) {
            ed.remove("default_open_" + norm);
        } else {
            ed.putString("default_open_" + norm, targetAction.trim());
        }
        ed.apply();
    }

    public static Map<String, String> getAllDefaultOpenActions(Context context) {
        Map<String, String> result = new HashMap<>();
        Map<String, ?> all = prefs(context).getAll();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey().startsWith("default_open_") && e.getValue() instanceof String) {
                result.put(e.getKey().substring("default_open_".length()), (String) e.getValue());
            }
        }
        return result;
    }

    public static void clearAllDefaultOpenActions(Context context) {
        SharedPreferences sp = prefs(context);
        SharedPreferences.Editor ed = sp.edit();
        for (String key : sp.getAll().keySet()) {
            if (key.startsWith("default_open_")) {
                ed.remove(key);
            }
        }
        ed.apply();
    }

    // סעיף 33: סידור והסתרת קטגוריות במסך הבית
    public static List<String> getHomeCategoryOrder(Context context) {
        String raw = prefs(context).getString("home_category_order", "");
        List<String> list = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String s : raw.split(",")) {
                String t = s.trim();
                if (!t.isEmpty() && !list.contains(t)) {
                    list.add(t);
                }
            }
        }
        for (String def : DEFAULT_HOME_CATEGORIES) {
            if (!list.contains(def)) {
                list.add(def);
            }
        }
        return list;
    }

    public static void setHomeCategoryOrder(Context context, List<String> order) {
        if (order == null || order.isEmpty()) {
            prefs(context).edit().remove("home_category_order").apply();
            return;
        }
        prefs(context).edit().putString("home_category_order", TextUtils.join(",", order)).apply();
    }

    public static int getHomeVisibleLimit(Context context) {
        return prefs(context).getInt("home_visible_limit", -1);
    }

    public static void setHomeVisibleLimit(Context context, int limit) {
        prefs(context).edit().putInt("home_visible_limit", limit).apply();
    }

    // סעיף 26: תצוגה ליניארית (כל הקבצים) או מחולקת לפי תיקיות
    public static boolean isDefaultLinearCategoryMode(String mode) {
        return FileBrowserActivity.MODE_DOCUMENTS.equals(mode);
    }

    public static boolean isCategoryLinearView(Context context, String mode) {
        String key = "linear_view_" + (mode == null ? "" : mode);
        return prefs(context).getBoolean(key, isDefaultLinearCategoryMode(mode));
    }

    public static void setCategoryLinearView(Context context, String mode, boolean linear) {
        String key = "linear_view_" + (mode == null ? "" : mode);
        prefs(context).edit().putBoolean(key, linear).apply();
    }

    public static String getHomeWallpaperPath(Context context) {
        return prefs(context).getString("home_wallpaper_path", "");
    }

    public static void setHomeWallpaperPath(Context context, String path) {
        prefs(context).edit().putString("home_wallpaper_path", path == null ? "" : path).apply();
    }

    public static final int DEFAULT_WALLPAPER_BLUR = 14;

    public static int getWallpaperBlurRadius(Context context) {
        int val = prefs(context).getInt("wallpaper_blur_radius", DEFAULT_WALLPAPER_BLUR);
        return Math.max(0, Math.min(28, val));
    }

    public static void setWallpaperBlurRadius(Context context, int radius) {
        int clamped = Math.max(0, Math.min(28, radius));
        prefs(context).edit().putInt("wallpaper_blur_radius", clamped).apply();
    }

    public static boolean isShowHomeCategoryLabels(Context context) {
        return prefs(context).getBoolean("show_home_category_labels", true);
    }

    public static void setShowHomeCategoryLabels(Context context, boolean show) {
        prefs(context).edit().putBoolean("show_home_category_labels", show).apply();
    }

    // עורך טקסט וקוד (סעיפים 11, 23)
    public static boolean isTextWrapEnabled(Context context) {
        return prefs(context).getBoolean("text_editor_wrap", true);
    }

    public static void setTextWrapEnabled(Context context, boolean wrap) {
        prefs(context).edit().putBoolean("text_editor_wrap", wrap).apply();
    }

    public static float getTextFontSizeSp(Context context) {
        return prefs(context).getFloat("text_editor_font_sp", 14.5f);
    }

    public static void setTextFontSizeSp(Context context, float sp) {
        prefs(context).edit().putFloat("text_editor_font_sp", Math.max(9f, Math.min(32f, sp))).apply();
    }

    public static boolean isShowHidden(Context context) {
        return prefs(context).getBoolean("show_hidden", false);
    }

    public static void setShowHidden(Context context, boolean show) {
        prefs(context).edit().putBoolean("show_hidden", show).apply();
    }

    public static boolean isGridLayout(Context context) {
        return prefs(context).getBoolean("grid_layout", false);
    }

    public static void setGridLayout(Context context, boolean grid) {
        prefs(context).edit().putBoolean("grid_layout", grid).apply();
    }

    private static String gridKeyForMode(String mode) {
        return "grid_layout_mode_" + (mode == null ? FileBrowserActivity.MODE_INTERNAL : mode);
    }

    public static boolean isGridLayoutForMode(Context context, String mode) {
        SharedPreferences sp = prefs(context);
        String key = gridKeyForMode(mode);
        if (sp.contains(key)) {
            return sp.getBoolean(key, false);
        }
        if (FileBrowserActivity.MODE_IMAGES.equals(mode) || FileBrowserActivity.MODE_VIDEOS.equals(mode)) {
            return true;
        }
        return isGridLayout(context);
    }

    public static void setGridLayoutForMode(Context context, String mode, boolean grid) {
        prefs(context).edit().putBoolean(gridKeyForMode(mode), grid).apply();
    }

    public static void setGeneralGridLayoutAndSyncNonMedia(Context context, boolean grid) {
        SharedPreferences.Editor ed = prefs(context).edit();
        ed.putBoolean("grid_layout", grid);
        String[] generalModes = {
                FileBrowserActivity.MODE_INTERNAL,
                FileBrowserActivity.MODE_SD_CARD,
                FileBrowserActivity.MODE_USB_OTG,
                FileBrowserActivity.MODE_DOWNLOADS,
                FileBrowserActivity.MODE_AUDIO,
                FileBrowserActivity.MODE_DOCUMENTS,
                FileBrowserActivity.MODE_APPS,
                FileBrowserActivity.MODE_RECENT,
                FileBrowserActivity.MODE_RECYCLE_BIN
        };
        for (String m : generalModes) {
            ed.putBoolean(gridKeyForMode(m), grid);
        }
        ed.apply();
    }

    public static int getSortMode(Context context) {
        return prefs(context).getInt("sort_mode", SORT_NAME);
    }

    public static void setSortMode(Context context, int mode) {
        prefs(context).edit().putInt("sort_mode", mode).apply();
    }

    public static boolean isSortAscending(Context context) {
        return prefs(context).getBoolean("sort_asc", true);
    }

    public static void setSortAscending(Context context, boolean asc) {
        prefs(context).edit().putBoolean("sort_asc", asc).apply();
    }

    private static String normalizeFolderSortKey(String scopeKey) {
        return scopeKey == null ? "" : scopeKey.trim();
    }

    public static int getEffectiveSortMode(Context context, String scopeKey) {
        String norm = normalizeFolderSortKey(scopeKey);
        if (!norm.isEmpty()) {
            String key = "folder_sort_mode_" + norm;
            SharedPreferences sp = prefs(context);
            if (sp.contains(key)) {
                return sp.getInt(key, getSortMode(context));
            }
        }
        return getSortMode(context);
    }

    public static void setFolderSortMode(Context context, String scopeKey, int mode) {
        String norm = normalizeFolderSortKey(scopeKey);
        if (norm.isEmpty()) {
            setSortMode(context, mode);
            return;
        }
        prefs(context).edit().putInt("folder_sort_mode_" + norm, mode).apply();
    }

    public static boolean isEffectiveSortAscending(Context context, String scopeKey) {
        String norm = normalizeFolderSortKey(scopeKey);
        if (!norm.isEmpty()) {
            String key = "folder_sort_asc_" + norm;
            SharedPreferences sp = prefs(context);
            if (sp.contains(key)) {
                return sp.getBoolean(key, isSortAscending(context));
            }
        }
        return isSortAscending(context);
    }

    public static void setFolderSortAscending(Context context, String scopeKey, boolean asc) {
        String norm = normalizeFolderSortKey(scopeKey);
        if (norm.isEmpty()) {
            setSortAscending(context, asc);
            return;
        }
        prefs(context).edit().putBoolean("folder_sort_asc_" + norm, asc).apply();
    }

    public static int getInstalledAppsSortMode(Context context) {
        return prefs(context).getInt("installed_apps_sort_mode", 0);
    }

    public static void setInstalledAppsSortMode(Context context, int mode) {
        prefs(context).edit().putInt("installed_apps_sort_mode", mode).apply();
    }

    public static boolean isInstalledAppsSortAscending(Context context) {
        return prefs(context).getBoolean("installed_apps_sort_asc", true);
    }

    public static void setInstalledAppsSortAscending(Context context, boolean asc) {
        prefs(context).edit().putBoolean("installed_apps_sort_asc", asc).apply();
    }

    public static boolean isUseRecycleBin(Context context) {
        return prefs(context).getBoolean("use_recycle_bin", true);
    }

    public static void setUseRecycleBin(Context context, boolean use) {
        prefs(context).edit().putBoolean("use_recycle_bin", use).apply();
    }

    public static boolean isConfirmDelete(Context context) {
        return prefs(context).getBoolean("confirm_delete", true);
    }

    public static void setConfirmDelete(Context context, boolean confirm) {
        prefs(context).edit().putBoolean("confirm_delete", confirm).apply();
    }

    public static boolean isShowThumbnails(Context context) {
        return prefs(context).getBoolean("show_thumbnails", true);
    }

    public static void setShowThumbnails(Context context, boolean show) {
        prefs(context).edit().putBoolean("show_thumbnails", show).apply();
    }

    public static boolean isShowFolderThumbnails(Context context) {
        return prefs(context).getBoolean("show_folder_thumbnails", false);
    }

    public static void setShowFolderThumbnails(Context context, boolean show) {
        prefs(context).edit().putBoolean("show_folder_thumbnails", show).apply();
    }

    public static boolean isShowFolderSizes(Context context) {
        return prefs(context).getBoolean("show_folder_sizes", false);
    }

    public static void setShowFolderSizes(Context context, boolean show) {
        prefs(context).edit().putBoolean("show_folder_sizes", show).apply();
    }

    public static boolean isAlert96Enabled(Context context) {
        return prefs(context).getBoolean("alert_96_enabled", true);
    }

    public static void setAlert96Enabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("alert_96_enabled", enabled).apply();
    }

    public static boolean isAutoCheckUpdates(Context context) {
        return prefs(context).getBoolean("auto_check_updates", true);
    }

    public static void setAutoCheckUpdates(Context context, boolean auto) {
        prefs(context).edit().putBoolean("auto_check_updates", auto).apply();
    }

    public static String getGithubRepo(Context context) {
        return FIXED_GITHUB_REPO;
    }

    public static String getLastKnownAppVersion(Context context) {
        return prefs(context).getString("last_known_app_version", "");
    }

    public static void setLastKnownAppVersion(Context context, String version) {
        prefs(context).edit().putString("last_known_app_version", version).apply();
    }

    public static boolean isPendingUpdateSuccessBanner(Context context) {
        return prefs(context).getBoolean("pending_update_success_banner", false);
    }

    public static void setPendingUpdateSuccessBanner(Context context, boolean pending) {
        prefs(context).edit().putBoolean("pending_update_success_banner", pending).apply();
    }

    public static List<String> getRecentSearches(Context context) {
        String raw = prefs(context).getString("recent_searches_list", "");
        List<String> list = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String item : raw.split("\n")) {
                String t = item.trim();
                if (!t.isEmpty() && !list.contains(t)) {
                    list.add(t);
                }
            }
        }
        return list;
    }

    public static void addRecentSearch(Context context, String query) {
        if (query == null) return;
        String clean = query.trim().replace("\n", " ");
        if (clean.isEmpty()) return;
        List<String> list = getRecentSearches(context);
        list.remove(clean);
        list.add(0, clean);
        while (list.size() > 10) {
            list.remove(list.size() - 1);
        }
        prefs(context).edit().putString("recent_searches_list", TextUtils.join("\n", list)).apply();
    }

    public static void removeRecentSearch(Context context, String query) {
        if (query == null) return;
        List<String> list = getRecentSearches(context);
        if (list.remove(query.trim())) {
            prefs(context).edit().putString("recent_searches_list", TextUtils.join("\n", list)).apply();
        }
    }

    public static void clearRecentSearches(Context context) {
        prefs(context).edit().remove("recent_searches_list").apply();
    }

    public static boolean isStorageOnboardingHandled(Context context) {
        return context != null && prefs(context).getBoolean("storage_onboarding_handled", false);
    }

    public static void setStorageOnboardingHandled(Context context, boolean handled) {
        if (context == null) return;
        prefs(context).edit().putBoolean("storage_onboarding_handled", handled).apply();
    }

    public static boolean isStorageRestrictedMode(Context context) {
        return context != null && prefs(context).getBoolean("storage_restricted_mode", false);
    }

    public static void setStorageRestrictedMode(Context context, boolean restricted) {
        if (context == null) return;
        prefs(context).edit().putBoolean("storage_restricted_mode", restricted).apply();
    }

    public static boolean isStrictGitHubSystemCertsOnly(Context context) {
        return context != null && prefs(context).getBoolean("strict_github_system_certs_only", false);
    }

    public static void setStrictGitHubSystemCertsOnly(Context context, boolean strict) {
        if (context == null) return;
        prefs(context).edit().putBoolean("strict_github_system_certs_only", strict).apply();
    }

    // דגל פנימי המאפשר לכבות/להפעיל את עקיפות MTS/M2TS לבדיקה מול גרסאות Media3 חדשות
    public static boolean isMtsWorkaroundEnabled(Context context) {
        return context == null || prefs(context).getBoolean("mts_workaround_enabled", true);
    }

    public static void setMtsWorkaroundEnabled(Context context, boolean enabled) {
        if (context == null) return;
        prefs(context).edit().putBoolean("mts_workaround_enabled", enabled).apply();
    }

    public static String getAppFontKey(Context context) {
        if (context == null) return FontManager.KEY_VARELA;
        String val = prefs(context).getString("app_font_key", FontManager.KEY_VARELA);
        return (val == null || val.trim().isEmpty()) ? FontManager.KEY_VARELA : val.trim();
    }

    public static void setAppFontKey(Context context, String key) {
        if (context == null) return;
        String clean = (key == null || key.trim().isEmpty()) ? FontManager.KEY_VARELA : key.trim();
        prefs(context).edit().putString("app_font_key", clean).apply();
    }

    public static String getCustomFontPath(Context context) {
        if (context == null) return "";
        return prefs(context).getString("custom_font_path", "");
    }

    public static void setCustomFontPath(Context context, String path) {
        if (context == null) return;
        prefs(context).edit().putString("custom_font_path", path == null ? "" : path).apply();
    }

    public static String getCustomFontDisplayName(Context context) {
        if (context == null) return "";
        return prefs(context).getString("custom_font_name", "");
    }

    public static void setCustomFontDisplayName(Context context, String name) {
        if (context == null) return;
        prefs(context).edit().putString("custom_font_name", name == null ? "" : name).apply();
    }

    public static boolean isFirstLaunchOnboardingDone(Context context) {
        return context != null && prefs(context).getBoolean("first_launch_onboarding_done", false);
    }

    public static void setFirstLaunchOnboardingDone(Context context, boolean done) {
        if (context == null) return;
        prefs(context).edit().putBoolean("first_launch_onboarding_done", done).apply();
    }

    // ==================== הגדרות מערך GIF (0.4.0) ====================
    public static int getGifCreateFps(Context context) {
        if (context == null) return 10;
        return Math.max(1, Math.min(30, prefs(context).getInt("gif_create_fps", 10)));
    }

    public static void setGifCreateFps(Context context, int fps) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_create_fps", Math.max(1, Math.min(30, fps))).apply();
    }

    public static int getGifCreateWidth(Context context) {
        if (context == null) return 480;
        return Math.max(0, prefs(context).getInt("gif_create_width", 480));
    }

    public static void setGifCreateWidth(Context context, int width) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_create_width", Math.max(0, width)).apply();
    }

    public static int getGifCreateColors(Context context) {
        if (context == null) return 256;
        int v = prefs(context).getInt("gif_create_colors", 256);
        return (v == 64 || v == 128 || v == 256) ? v : 256;
    }

    public static void setGifCreateColors(Context context, int colors) {
        if (context == null) return;
        int clean = (colors == 64 || colors == 128 || colors == 256) ? colors : 256;
        prefs(context).edit().putInt("gif_create_colors", clean).apply();
    }

    public static boolean isGifCreateDither(Context context) {
        return context == null || prefs(context).getBoolean("gif_create_dither", true);
    }

    public static void setGifCreateDither(Context context, boolean dither) {
        if (context == null) return;
        prefs(context).edit().putBoolean("gif_create_dither", dither).apply();
    }

    public static int getGifCreateLoopCount(Context context) {
        if (context == null) return 0; // 0 = אינסוף, -1 = פעם אחת, >0 = N חזרות
        return prefs(context).getInt("gif_create_loop_count", 0);
    }

    public static void setGifCreateLoopCount(Context context, int loopCount) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_create_loop_count", Math.max(-1, Math.min(999, loopCount))).apply();
    }

    public static float getGifCreateSpeed(Context context) {
        if (context == null) return 1.0f;
        float sp = prefs(context).getFloat("gif_create_speed", 1.0f);
        return Math.max(0.25f, Math.min(4.0f, sp));
    }

    public static void setGifCreateSpeed(Context context, float speed) {
        if (context == null) return;
        prefs(context).edit().putFloat("gif_create_speed", Math.max(0.25f, Math.min(4.0f, speed))).apply();
    }

    public static int getGifExtractSelectionMode(Context context) {
        if (context == null) return 0;
        return Math.max(0, Math.min(3, prefs(context).getInt("gif_extract_mode", 0)));
    }

    public static void setGifExtractSelectionMode(Context context, int mode) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_extract_mode", Math.max(0, Math.min(3, mode))).apply();
    }

    public static int getGifExtractEveryN(Context context) {
        if (context == null) return 2;
        return Math.max(1, Math.min(100, prefs(context).getInt("gif_extract_every_n", 2)));
    }

    public static void setGifExtractEveryN(Context context, int n) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_extract_every_n", Math.max(1, Math.min(100, n))).apply();
    }

    public static int getGifExtractMaxCount(Context context) {
        if (context == null) return 24;
        return Math.max(1, Math.min(300, prefs(context).getInt("gif_extract_max_count", 24)));
    }

    public static void setGifExtractMaxCount(Context context, int count) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_extract_max_count", Math.max(1, Math.min(300, count))).apply();
    }

    public static String getGifExtractFormat(Context context) {
        if (context == null) return "PNG";
        String f = prefs(context).getString("gif_extract_format", "PNG");
        if ("JPEG".equals(f) || "WEBP".equals(f)) return f;
        return "PNG";
    }

    public static void setGifExtractFormat(Context context, String fmt) {
        if (context == null) return;
        String clean = ("JPEG".equals(fmt) || "WEBP".equals(fmt)) ? fmt : "PNG";
        prefs(context).edit().putString("gif_extract_format", clean).apply();
    }

    public static int getGifExtractQuality(Context context) {
        if (context == null) return 95;
        return Math.max(60, Math.min(100, prefs(context).getInt("gif_extract_quality", 95)));
    }

    public static void setGifExtractQuality(Context context, int quality) {
        if (context == null) return;
        prefs(context).edit().putInt("gif_extract_quality", Math.max(60, Math.min(100, quality))).apply();
    }

    public static boolean isGifExtractKeepOriginalSize(Context context) {
        return context == null || prefs(context).getBoolean("gif_extract_keep_orig_size", true);
    }

    public static void setGifExtractKeepOriginalSize(Context context, boolean keepOriginal) {
        if (context == null) return;
        prefs(context).edit().putBoolean("gif_extract_keep_orig_size", keepOriginal).apply();
    }

    public static void resetAll(Context context) {
        String currentKnown = getLastKnownAppVersion(context);
        boolean onboardingDone = isFirstLaunchOnboardingDone(context);
        prefs(context).edit()
                .clear()
                .putString("last_known_app_version", currentKnown)
                .putBoolean("first_launch_onboarding_done", onboardingDone)
                .apply();
        FontManager.invalidateCache();
    }
}
