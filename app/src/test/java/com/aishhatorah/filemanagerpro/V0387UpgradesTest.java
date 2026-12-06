package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class V0387UpgradesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Context createInMemoryPrefsContext() {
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
    public void defaultUiScaleIs105PercentAndRepoSlugPointsToUpstream() {
        Context ctx = createInMemoryPrefsContext();
        assertEquals(1.05f, PrefsManager.getUiScale(ctx), 0.0001f);
        assertEquals("ES2323ES/File-Manager-Pro", PrefsManager.FIXED_GITHUB_REPO);
    }

    @Test
    public void formatBidiRtlPreservesHebrewExtensionsWithoutDotInversion() {
        String mp3 = ThemeHelper.formatBidiRtlText("שיר חדש.mp3");
        assertTrue(mp3.startsWith("\u200F"));
        assertTrue(mp3.contains("שיר חדש.\u2066mp3\u2069"));

        String tarGz = ThemeHelper.formatBidiRtlText("גיבוי_שנתי.tar.gz");
        assertTrue(tarGz.contains(".\u2066tar.gz\u2069"));

        // Leading dotfile at token boundary keeps dot inside LTR run
        String dotfile = ThemeHelper.formatBidiRtlText("קובץ .nomedia קיים");
        assertTrue(dotfile.contains("\u2066.nomedia\u2069"));

        // Hebrew text with unbalanced parenthesis followed by extension keeps dot+ext clean
        String parenHebrew = ThemeHelper.formatBidiRtlText("מסמך (טיוטה.pdf");
        assertFalse(parenHebrew.contains("\u2066(טיוטה"));
        assertTrue(parenHebrew.contains(".\u2066pdf\u2069"));
    }

    @Test
    public void changelogMarkdownParserExtractsFullStructureAndReleaseNotes() {
        String sampleChangelog = "# Changelog\n\n"
                + "## v0.3.88\n\n"
                + "### תיאור מקוצר\n"
                + "שיפור מנגנון העדכונים ותיקוני יציבות\n\n"
                + "### תיאור כללי\n"
                + "שחרור המציג את גוף השינויים ישירות מתוך המסמך עם גלילה פנימית.\n\n"
                + "### תכונות חדשות\n"
                + "- **חלון עדכון משופר:** כפתורי הפעולה מקובעים בתחתית.\n\n"
                + "### תיקוני באגים\n"
                + "- **תיקון גלילה:** אין צורך לגלול מעבר לפירוט.\n\n"
                + "## v0.3.87\n\n"
                + "### תיאור מקוצר\n"
                + "קודמת\n\n"
                + "### תיאור כללי\n"
                + "גרסה קודמת\n\n"
                + "### תכונות חדשות\n"
                + "- תכונה קודמת\n";

        List<ChangelogDialogHelper.ChangelogEntry> entries =
                ChangelogDialogHelper.parseChangelogMarkdown(sampleChangelog);
        assertEquals(2, entries.size());
        assertEquals("0.3.88", entries.get(0).version);
        assertEquals("שיפור מנגנון העדכונים ותיקוני יציבות", entries.get(0).shortSummary);
        assertEquals(1, entries.get(0).features.size());
        assertEquals(1, entries.get(0).fixes.size());

        ChangelogDialogHelper.ChangelogEntry found =
                ChangelogDialogHelper.findEntryInChangelogMarkdown(sampleChangelog, "v0.3.87");
        assertNotNull(found);
        assertEquals("קודמת", found.shortSummary);

        String releaseNotesFormat = "## גירסה v0.3.88\n\n"
                + "תיאור כללי קצר.\n\n"
                + "### תכונות חדשות\n"
                + "- תכונה א\n\n"
                + "### תיקוני באגים\n"
                + "- תיקון ב\n";
        ChangelogDialogHelper.ChangelogEntry parsedRelease =
                ChangelogDialogHelper.parseSingleReleaseMarkdown(releaseNotesFormat, "0.3.88");
        assertEquals("0.3.88", parsedRelease.version);
        assertEquals("תיאור כללי קצר.", parsedRelease.overview);
        assertEquals(1, parsedRelease.features.size());
        assertEquals(1, parsedRelease.fixes.size());
    }

    @Test
    public void archiveExtractionAndStorageCopyRespectConflictResolvers() throws Exception {
        File zipFile = tmp.newFile("sample.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zos.putNextEntry(new ZipEntry("note.txt"));
            zos.write("new-content".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        File outDir = tmp.newFolder("extract_target");
        File existing = new File(outDir, "note.txt");
        try (FileOutputStream fos = new FileOutputStream(existing)) {
            fos.write("old-content".getBytes(StandardCharsets.UTF_8));
        }

        // SKIP keeps original file intact
        ArchiveUtils.extractArchive(zipFile, outDir, null, null, (f, dir) -> FileConflictDialogHelper.Resolution.SKIP);
        assertEquals("old-content", readUtf8(existing));

        // RENAME writes unique sibling alongside original
        ArchiveUtils.extractArchive(zipFile, outDir, null, null, (f, dir) -> FileConflictDialogHelper.Resolution.RENAME);
        assertEquals("old-content", readUtf8(existing));
        File renamed = new File(outDir, "note (1).txt");
        assertTrue(renamed.exists());
        assertEquals("new-content", readUtf8(renamed));

        // REPLACE overwrites original file
        ArchiveUtils.extractArchive(zipFile, outDir, null, null, (f, dir) -> FileConflictDialogHelper.Resolution.REPLACE);
        assertEquals("new-content", readUtf8(existing));

        // StorageUtils copy with SKIP leaves destination untouched
        File srcDir = tmp.newFolder("src_dir");
        File srcFile = new File(srcDir, "note.txt");
        try (FileOutputStream fos = new FileOutputStream(srcFile)) {
            fos.write("from-src".getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream fos = new FileOutputStream(existing)) {
            fos.write("keep-me".getBytes(StandardCharsets.UTF_8));
        }
        StorageUtils.copyFileOrDir(srcFile, outDir, null, new int[]{0}, 1,
                (f, dir) -> FileConflictDialogHelper.Resolution.SKIP);
        assertEquals("keep-me", readUtf8(existing));
    }

    private static String readUtf8(File f) throws Exception {
        byte[] buf = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0;
            while (off < buf.length) {
                int r = fis.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
        }
        return new String(buf, StandardCharsets.UTF_8);
    }
}
