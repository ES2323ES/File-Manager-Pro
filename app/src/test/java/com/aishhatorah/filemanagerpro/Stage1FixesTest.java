package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * בדיקות יחידה לשלב 1 (#1, #4, #7, #8).
 */
public class Stage1FixesTest {

    private static Context createInMemoryPrefsContext() {
        final Map<String, Object> map = new HashMap<>();
        final SharedPreferences prefs = new SharedPreferences() {
            @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
            @Override public String getString(String k, String d) {
                Object v = map.get(k);
                return v instanceof String ? (String) v : d;
            }
            @Override @SuppressWarnings("unchecked")
            public Set<String> getStringSet(String k, Set<String> d) {
                Object v = map.get(k);
                return v instanceof Set ? new HashSet<>((Set<String>) v) : d;
            }
            @Override public int getInt(String k, int d) {
                Object v = map.get(k);
                return v instanceof Integer ? (Integer) v : d;
            }
            @Override public long getLong(String k, long d) {
                Object v = map.get(k);
                return v instanceof Long ? (Long) v : d;
            }
            @Override public float getFloat(String k, float d) {
                Object v = map.get(k);
                return v instanceof Float ? (Float) v : d;
            }
            @Override public boolean getBoolean(String k, boolean d) {
                Object v = map.get(k);
                return v instanceof Boolean ? (Boolean) v : d;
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
                return prefs;
            }
        };
    }

    @Test
    public void defaultFont_isVarelaRoundAndPreservesExplicitUserChoice() {
        Context ctx = createInMemoryPrefsContext();
        assertEquals(FontManager.KEY_VARELA, PrefsManager.getAppFontKey(ctx));

        PrefsManager.setAppFontKey(ctx, FontManager.KEY_SYSTEM);
        assertEquals(FontManager.KEY_SYSTEM, PrefsManager.getAppFontKey(ctx));

        PrefsManager.setAppFontKey(ctx, FontManager.KEY_RUBIK);
        assertEquals(FontManager.KEY_RUBIK, PrefsManager.getAppFontKey(ctx));
    }

    @Test
    public void bidiRtlText_isolatesParenthesizedEnglishAndFilenamesCorrectly() {
        assertEquals("\u200Fקובץ \u2066(PDF)\u2069", ThemeHelper.formatBidiRtlText("קובץ (PDF)"));
        assertEquals("\u200F\u2066(English)\u2069 טקסט", ThemeHelper.formatBidiRtlText("(English) טקסט"));
        assertEquals("\u200Fשם \u2066(v2) (final)\u2069", ThemeHelper.formatBidiRtlText("שם (v2) (final)"));
        assertEquals("\u200F\u2066a (b) c\u2069", ThemeHelper.formatBidiRtlText("a (b) c"));
        assertEquals("\u200Fדוח \u2066(PDF, 2024)\u2069", ThemeHelper.formatBidiRtlText("דוח (PDF, 2024)"));
        assertEquals("\u200Fגרסה \u2066((Beta))\u2069", ThemeHelper.formatBidiRtlText("גרסה ((Beta))"));
        assertEquals("\u200Fקובץ \u2066(v1 & v2)\u2069 מוכן", ThemeHelper.formatBidiRtlText("קובץ (v1 & v2) מוכן"));
    }

    @Test
    public void formatPlaybackTime_formatsUnderAndOverOneHourProperly() {
        assertEquals("00:00", MediaTrimPlanner.formatPlaybackTime(0L));
        assertEquals("00:00", MediaTrimPlanner.formatPlaybackTime(-5_000L));
        assertEquals("59:59", MediaTrimPlanner.formatPlaybackTime(3_599_000L));
        assertEquals("1:00:00", MediaTrimPlanner.formatPlaybackTime(3_600_000L));
        assertEquals("1:02:05", MediaTrimPlanner.formatPlaybackTime(3_725_000L));
        assertEquals("12:34:56", MediaTrimPlanner.formatPlaybackTime(45_296_000L));
    }

    @Test
    public void audioTitleNumbering_isolatesNumericPrefixWithoutMutatingFallbackTitle() {
        assertEquals("01. נגינת החיים", AudioPlayerManager.resolveFallbackTitle("01. נגינת החיים.mp3"));
        assertEquals("\u200F\u206601.\u2069 נגינת החיים", ThemeHelper.formatBidiRtlText("01. נגינת החיים"));
        assertEquals("\u200F\u20661.\u2069שם", ThemeHelper.formatBidiRtlText("1.שם"));
        assertEquals("\u200Fשם \u206601.\u2069", ThemeHelper.formatBidiRtlText("שם 01."));
        assertEquals("\u200F\u20662024.\u2069 סיכום", ThemeHelper.formatBidiRtlText("2024. סיכום"));
    }

    @Test
    public void audioPalette_accentContrastAlwaysMeetsAccessibilityThreshold() {
        int darkBg = 0xFF0A0E17;
        int adjustedDark = AudioPaletteHelper.ensureAccessibleAccent(0xFF1E293B, darkBg, true);
        assertTrue(AudioPaletteHelper.computeContrastRatio(adjustedDark, darkBg) >= 4.5);

        int lightBg = 0xFFF8FAFC;
        int adjustedLight = AudioPaletteHelper.ensureAccessibleAccent(0xFFE2E8F0, lightBg, false);
        assertTrue(AudioPaletteHelper.computeContrastRatio(adjustedLight, lightBg) >= 4.5);
    }
}
