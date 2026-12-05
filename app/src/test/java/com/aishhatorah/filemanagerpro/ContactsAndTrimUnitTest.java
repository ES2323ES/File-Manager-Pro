package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import com.aishhatorah.filemanagerpro.viewer.ContactsMultiSelectState;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * בדיקות יחידה ללוגיקת בחירה מרובה באנשי קשר (סעיף 2), תכנון חיתוך מדיה/keyframe (סעיף 5),
 * וטווחי שקיפות הזכוכית (סעיף 3.1 + 4.5).
 */
public class ContactsAndTrimUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Context createInMemoryContext() {
        final Map<String, Object> map = new HashMap<>();
        final SharedPreferences sp = new SharedPreferences() {
            @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
            @Override public String getString(String k, String def) {
                Object v = map.get(k);
                return v instanceof String ? (String) v : def;
            }
            @Override @SuppressWarnings("unchecked")
            public Set<String> getStringSet(String k, Set<String> def) {
                Object v = map.get(k);
                return v instanceof Set ? new HashSet<>((Set<String>) v) : def;
            }
            @Override public int getInt(String k, int def) {
                Object v = map.get(k);
                return v instanceof Integer ? (Integer) v : def;
            }
            @Override public long getLong(String k, long def) {
                Object v = map.get(k);
                return v instanceof Long ? (Long) v : def;
            }
            @Override public float getFloat(String k, float def) {
                Object v = map.get(k);
                return v instanceof Float ? (Float) v : def;
            }
            @Override public boolean getBoolean(String k, boolean def) {
                Object v = map.get(k);
                return v instanceof Boolean ? (Boolean) v : def;
            }
            @Override public boolean contains(String k) { return map.containsKey(k); }
            @Override public Editor edit() {
                return new Editor() {
                    private final Map<String, Object> pending = new HashMap<>();
                    private final Set<String> removals = new HashSet<>();
                    private boolean clearAll = false;
                    @Override public Editor putString(String k, String v) {
                        if (v == null) removals.add(k); else pending.put(k, v);
                        return this;
                    }
                    @Override public Editor putStringSet(String k, Set<String> v) {
                        if (v == null) removals.add(k); else pending.put(k, new HashSet<>(v));
                        return this;
                    }
                    @Override public Editor putInt(String k, int v) { pending.put(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { pending.put(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { pending.put(k, v); return this; }
                    @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
                    @Override public Editor remove(String k) { removals.add(k); pending.remove(k); return this; }
                    @Override public Editor clear() { clearAll = true; pending.clear(); removals.clear(); return this; }
                    @Override public boolean commit() { apply(); return true; }
                    @Override public void apply() {
                        if (clearAll) map.clear();
                        for (String k : removals) map.remove(k);
                        map.putAll(pending);
                    }
                };
            }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        };
        return new ContextWrapper(null) {
            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return sp;
            }
        };
    }

    @Test
    public void contactsMultiSelectHandlesFilteredSelectAllAndSinglePassDeletion() {
        String c1 = "David";
        String c2 = "Miriam";
        String c3 = "Dan";
        String c4 = "Yael";

        List<String> all = new ArrayList<>(Arrays.asList(c1, c2, c3, c4));
        List<String> filtered = Arrays.asList(c1, c3); // e.g., search "D"

        ContactsMultiSelectState<String> state = new ContactsMultiSelectState<>();
        assertFalse(state.isActive());

        state.enter(c1);
        assertTrue(state.isActive());
        assertEquals(1, state.getSelectedCount());
        assertFalse(state.areAllDisplayedSelected(filtered));

        // Select all displayed only marks c1 + c3 (filtered), not c2/c4
        assertTrue(state.toggleSelectAllDisplayed(filtered));
        assertTrue(state.areAllDisplayedSelected(filtered));
        assertEquals(2, state.countSelectedIn(filtered));
        assertFalse(state.isSelected(c2));
        assertFalse(state.isSelected(c4));

        // Calling toggleSelectAllDisplayed again deselects displayed items
        assertFalse(state.toggleSelectAllDisplayed(filtered));
        assertEquals(0, state.getSelectedCount());

        // Select non-contiguous items (c2 and c4) and delete in single pass
        state.toggle(c2);
        state.toggle(c4);
        int removed = state.deleteSelectedFrom(all);
        assertEquals(2, removed);
        assertFalse(state.isActive());
        assertEquals(Arrays.asList(c1, c3), all);
    }

    @Test
    public void mediaTrimPlannerClampsNudgesAndResolvesPreviousKeyframe() {
        MediaTrimPlanner.TrimRange clamped = MediaTrimPlanner.clampRange(10_000L, -500L, 12_000L, 500L);
        assertEquals(0L, clamped.startMs);
        assertEquals(10_000L, clamped.endMs);

        MediaTrimPlanner.TrimRange nudgedStart = MediaTrimPlanner.nudgeStart(10_000L, 9_400L, 9_800L, 200L, 500L);
        assertEquals(9_300L, nudgedStart.startMs);
        assertEquals(9_800L, nudgedStart.endMs);

        MediaTrimPlanner.TrimRange nudgedEnd = MediaTrimPlanner.nudgeEnd(10_000L, 2_000L, 2_400L, -500L, 500L);
        assertEquals(2_000L, nudgedEnd.startMs);
        assertEquals(2_500L, nudgedEnd.endMs);

        // Keyframe resolution: fast mode picks latest sync <= requestedStartUs; exact mode keeps requestedStartUs
        long[] syncsUs = new long[]{0L, 2_000_000L, 4_000_000L, 6_000_000L};
        assertEquals(2_000_000L, MediaTrimPlanner.resolveKeyframeStartUs(3_450_000L, syncsUs, false));
        assertEquals(3_450_000L, MediaTrimPlanner.resolveKeyframeStartUs(3_450_000L, syncsUs, true));
        assertEquals(0L, MediaTrimPlanner.resolveKeyframeStartUs(500_000L, syncsUs, false));

        // Unified relative timestamp offset keeps A/V synced relative to keyframe base
        assertEquals(1_450_000L, MediaTrimPlanner.computeUnifiedRelativePtsUs(3_450_000L, 2_000_000L));
        assertEquals(0L, MediaTrimPlanner.computeUnifiedRelativePtsUs(1_800_000L, 2_000_000L));

        assertEquals(92_300L, MediaTrimPlanner.parseTimeMs("01:32.3"));
        assertEquals(3_661_000L, MediaTrimPlanner.parseTimeMs("1:01:01"));
        assertTrue(MediaTrimPlanner.parseTimeMs("bad") < 0L);

        assertTrue(MediaTrimPlanner.hasEnoughStorage(20_000_000L, 5_000_000L, MediaTrimPlanner.DEFAULT_SAFETY_MARGIN_BYTES));
        assertFalse(MediaTrimPlanner.hasEnoughStorage(5_000_000L, 5_000_000L, MediaTrimPlanner.DEFAULT_SAFETY_MARGIN_BYTES));
        assertTrue(MediaTrimPlanner.isMuxerOutputValid(2, 10));
        assertFalse(MediaTrimPlanner.isMuxerOutputValid(0, 10));
        assertFalse(MediaTrimPlanner.isMuxerOutputValid(2, 0));
    }

    @Test
    public void glassAlphaConstantsAndModesMatchUpdatedOpaqueRanges() throws Exception {
        assertTrue(ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_DARK >= 190
                && ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_DARK <= 220);
        assertTrue(ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_LIGHT >= 200
                && ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_LIGHT <= 230);
        assertTrue(ThemeHelper.GLASS_ALPHA_READING_NO_WALLPAPER_LIGHT >= 245);

        Context ctx = createInMemoryContext();
        // No wallpaper, balanced level
        assertEquals(ThemeHelper.GLASS_ALPHA_NORMAL_NO_WALLPAPER_DARK,
                ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_DARK, false));
        assertEquals(ThemeHelper.GLASS_ALPHA_NORMAL_NO_WALLPAPER_LIGHT,
                ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_LIGHT, false));
        assertEquals(ThemeHelper.GLASS_ALPHA_READING_NO_WALLPAPER_DARK,
                ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_DARK, true));

        // With wallpaper file present, switches to wallpaper alpha constants
        File wallpaper = new File(tmp.getRoot(), "wall.jpg");
        try (FileOutputStream fos = new FileOutputStream(wallpaper)) {
            fos.write(new byte[]{1, 2, 3, 4});
        }
        PrefsManager.setHomeWallpaperPath(ctx, wallpaper.getAbsolutePath());
        assertEquals(ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_DARK,
                ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_DARK, false));
        assertEquals(ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_LIGHT,
                ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_LIGHT, false));
        assertEquals(ThemeHelper.GLASS_ALPHA_READING_WALLPAPER_LIGHT,
                ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_LIGHT, true));

        // Soft vs Opaque user preference stays safely within [176, 255]
        PrefsManager.setGlassOpacityLevel(ctx, PrefsManager.GLASS_OPACITY_SOFT);
        int softWall = ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_DARK, false);
        assertTrue(softWall >= 176 && softWall < ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_DARK);

        PrefsManager.setGlassOpacityLevel(ctx, PrefsManager.GLASS_OPACITY_OPAQUE);
        int opaqueWall = ThemeHelper.getGlassAlpha(ctx, PrefsManager.THEME_DARK, false);
        assertTrue(opaqueWall > ThemeHelper.GLASS_ALPHA_NORMAL_WALLPAPER_DARK && opaqueWall <= 255);
    }
}
