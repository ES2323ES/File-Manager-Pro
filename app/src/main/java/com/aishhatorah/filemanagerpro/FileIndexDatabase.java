package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.os.Environment;

import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * אינדקס קבצים ותיקיות מקומי מבוסס SQLite (WAL) לחיפוש מהיר ולקטגוריות אחסון:
 * כולל סריקה מקבילית (2-4 תהליכונים), סינון תיקיות מערכת, אינדקסי גודל/תאריך ו-FTS אופציונלי.
 */
public final class FileIndexDatabase extends SQLiteOpenHelper {

    private static final String DB_NAME = "file_index.db";
    private static final int DB_VERSION = 2;
    private static final int MAX_CRAWL_DEPTH = 24;
    private static final int BATCH_SIZE = 500;

    private static volatile FileIndexDatabase instance;
    private final ExecutorService backgroundPopulateExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean rebuildInProgress = false;
    private volatile boolean ftsAvailable = false;

    public static final class IndexedFileRecord {
        public final File file;
        public final long sizeBytes;
        public final long modifiedMs;
        public final boolean isHidden;

        public IndexedFileRecord(File file, long sizeBytes, long modifiedMs, boolean isHidden) {
            this.file = file;
            this.sizeBytes = sizeBytes;
            this.modifiedMs = modifiedMs;
            this.isHidden = isHidden;
        }
    }

    public static final class ScannedEntry {
        public final String path;
        public final String parentPath;
        public final String name;
        public final String volumeRoot;
        public final boolean isHidden;
        public final boolean isDir;
        public final long sizeBytes;
        public final long modifiedMs;

        public ScannedEntry(String path, String parentPath, String name, String volumeRoot,
                            boolean isHidden, boolean isDir, long sizeBytes, long modifiedMs) {
            this.path = path;
            this.parentPath = parentPath;
            this.name = name;
            this.volumeRoot = volumeRoot;
            this.isHidden = isHidden;
            this.isDir = isDir;
            this.sizeBytes = sizeBytes;
            this.modifiedMs = modifiedMs;
        }
    }

    public interface EntryBatchConsumer {
        void onBatch(List<ScannedEntry> batch);
    }

    private FileIndexDatabase(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    public static FileIndexDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (FileIndexDatabase.class) {
                if (instance == null) {
                    instance = new FileIndexDatabase(context);
                }
            }
        }
        return instance;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        try {
            db.enableWriteAheadLogging();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS entries ("
                + "path TEXT PRIMARY KEY,"
                + "parent_path TEXT,"
                + "name TEXT NOT NULL,"
                + "name_norm TEXT NOT NULL,"
                + "is_dir INTEGER NOT NULL,"
                + "is_hidden INTEGER NOT NULL DEFAULT 0,"
                + "size_bytes INTEGER NOT NULL DEFAULT 0,"
                + "modified_ms INTEGER NOT NULL DEFAULT 0,"
                + "volume_root TEXT"
                + ")");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_name_norm ON entries(name_norm)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_parent ON entries(parent_path)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_dir ON entries(is_dir)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_size ON entries(is_dir, is_hidden, size_bytes DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_mod ON entries(is_dir, is_hidden, modified_ms DESC)");
        ensureFtsTable(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            try {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_size ON entries(is_dir, is_hidden, size_bytes DESC)");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_entries_mod ON entries(is_dir, is_hidden, modified_ms DESC)");
                ensureFtsTable(db);
                rebuildFtsIndex(db);
                return;
            } catch (Throwable ignored) {
            }
        }
        db.execSQL("DROP TABLE IF EXISTS entries");
        db.execSQL("DROP TABLE IF EXISTS entries_fts");
        onCreate(db);
    }

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        checkFtsAvailability(db);
    }

    private void ensureFtsTable(SQLiteDatabase db) {
        try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts5("
                    + "path UNINDEXED, name_norm, tokenize='unicode61')");
            ftsAvailable = true;
        } catch (Throwable ignored) {
            ftsAvailable = false;
        }
    }

    private void checkFtsAvailability(SQLiteDatabase db) {
        try (Cursor c = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='entries_fts'", null)) {
            ftsAvailable = c.moveToFirst();
        } catch (Throwable ignored) {
            ftsAvailable = false;
        }
    }

    private void rebuildFtsIndex(SQLiteDatabase db) {
        if (!ftsAvailable) return;
        try {
            db.execSQL("DELETE FROM entries_fts");
            db.execSQL("INSERT INTO entries_fts(path, name_norm) SELECT path, name_norm FROM entries");
        } catch (Throwable ignored) {
            ftsAvailable = false;
        }
    }

    public static String normalize(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    public static String[] tokenize(String normalizedQuery) {
        if (normalizedQuery == null) return new String[0];
        String trimmed = normalize(normalizedQuery);
        if (trimmed.isEmpty()) return new String[0];
        String[] parts = trimmed.split("\\s+");
        List<String> clean = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (!p.isEmpty()) clean.add(p);
        }
        return clean.toArray(new String[0]);
    }

    public static boolean matchesAllTokens(String candidateNameNorm, String[] tokens) {
        if (candidateNameNorm == null || tokens == null || tokens.length == 0) return false;
        for (String tok : tokens) {
            if (tok != null && !tok.isEmpty() && !candidateNameNorm.contains(tok)) {
                return false;
            }
        }
        return true;
    }

    public static int computeSearchMatchTier(String nameNorm, String normalizedQuery, String[] tokens) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) return 3;
        String nm = nameNorm != null ? nameNorm : "";
        String base = nm;
        int dot = nm.lastIndexOf('.');
        if (dot > 0) base = nm.substring(0, dot);
        if (nm.equals(normalizedQuery) || base.equals(normalizedQuery)) return 0;
        if (nm.startsWith(normalizedQuery) || base.startsWith(normalizedQuery)) return 1;
        if (tokens != null && tokens.length > 0 && nm.contains(normalizedQuery)) return 2;
        return 3;
    }

    public static int compareSearchEntries(
            String nameA, boolean isDirA,
            String nameB, boolean isDirB,
            String normalizedQuery, String[] tokens) {
        if (isDirA != isDirB) {
            return isDirA ? -1 : 1;
        }
        String normA = normalize(nameA);
        String normB = normalize(nameB);
        int tierA = computeSearchMatchTier(normA, normalizedQuery, tokens);
        int tierB = computeSearchMatchTier(normB, normalizedQuery, tokens);
        if (tierA != tierB) {
            return Integer.compare(tierA, tierB);
        }
        int lenCmp = Integer.compare(normA.length(), normB.length());
        if (lenCmp != 0) {
            return lenCmp;
        }
        return StorageUtils.compareHebrewFirst(nameA != null ? nameA : "", nameB != null ? nameB : "");
    }

    public static void sortSearchResultsFoldersFirst(List<File> list, String normalizedQuery, String[] tokens) {
        if (list == null || list.size() <= 1) return;
        final String nq = normalizedQuery != null ? normalizedQuery : "";
        final java.util.Map<File, Boolean> dirMap = new java.util.HashMap<>(list.size());
        final java.util.Map<File, Integer> tierMap = new java.util.HashMap<>(list.size());
        final java.util.Map<File, String> normMap = new java.util.HashMap<>(list.size());
        for (File f : list) {
            if (f == null) continue;
            boolean isDir = f.isDirectory();
            String nm = normalize(f.getName());
            dirMap.put(f, isDir);
            normMap.put(f, nm);
            tierMap.put(f, computeSearchMatchTier(nm, nq, tokens));
        }
        Collections.sort(list, (a, b) -> {
            if (a == b) return 0;
            if (a == null) return 1;
            if (b == null) return -1;
            boolean aDir = Boolean.TRUE.equals(dirMap.get(a));
            boolean bDir = Boolean.TRUE.equals(dirMap.get(b));
            if (aDir != bDir) return aDir ? -1 : 1;
            if (!nq.isEmpty()) {
                int sa = tierMap.getOrDefault(a, 3);
                int sb = tierMap.getOrDefault(b, 3);
                if (sa != sb) return Integer.compare(sa, sb);
                String na = normMap.getOrDefault(a, "");
                String nb = normMap.getOrDefault(b, "");
                int lenCmp = Integer.compare(na.length(), nb.length());
                if (lenCmp != 0) return lenCmp;
            }
            return StorageUtils.compareHebrewFirst(a.getName(), b.getName());
        });
    }

    public static void mergeAndSortSearchResults(
            List<File> current,
            List<File> incoming,
            Set<String> seenPaths,
            String normalizedQuery,
            String[] tokens) {
        if (current == null) return;
        if (incoming != null && !incoming.isEmpty()) {
            Set<String> seen = seenPaths != null ? seenPaths : new java.util.HashSet<>();
            if (seenPaths == null) {
                for (File existing : current) {
                    if (existing != null) seen.add(existing.getAbsolutePath());
                }
            }
            for (File item : incoming) {
                if (item != null && seen.add(item.getAbsolutePath())) {
                    current.add(item);
                }
            }
        }
        sortSearchResultsFoldersFirst(current, normalizedQuery, tokens);
    }

    public static boolean shouldSkipScanDirectory(String absPath, String dirName) {
        if (dirName != null) {
            if (".FileManagerPro_Trash".equals(dirName) || ".thumbnails".equalsIgnoreCase(dirName)) {
                return true;
            }
            if ("cache".equalsIgnoreCase(dirName) || ".cache".equalsIgnoreCase(dirName)) {
                return true;
            }
        }
        if (absPath == null) return false;
        return absPath.endsWith("/Android/data")
                || absPath.endsWith("/Android/obb")
                || absPath.contains("/Android/data/")
                || absPath.contains("/Android/obb/")
                || absPath.contains("/.thumbnails")
                || absPath.endsWith("/cache");
    }

    public static int recommendedWorkerThreads() {
        int cores = Runtime.getRuntime().availableProcessors();
        return Math.min(4, Math.max(2, cores / 2));
    }

    public boolean isRebuildInProgress() {
        return rebuildInProgress;
    }

    public boolean hasIndexedEntries() {
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery("SELECT 1 FROM entries LIMIT 1", null)) {
                return c.moveToFirst();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void ensurePopulatedAsync(Context context) {
        if (context == null || rebuildInProgress) return;
        final Context appCtx = context.getApplicationContext();
        backgroundPopulateExecutor.execute(() -> {
            if (!StorageUtils.hasAllStoragePermissions(appCtx)) return;
            if (!hasIndexedEntries()) {
                clearAndRebuildSync(appCtx);
            }
        });
    }

    public void upsertFile(File file) {
        if (file == null || !file.exists()) return;
        upsertFiles(Collections.singletonList(file));
    }

    public void upsertFiles(List<File> files) {
        if (files == null || files.isEmpty()) return;
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransaction();
            try (SQLiteStatement stmt = db.compileStatement(
                    "INSERT OR REPLACE INTO entries "
                            + "(path, parent_path, name, name_norm, is_dir, is_hidden, size_bytes, modified_ms, volume_root) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
                 SQLiteStatement ftsDel = ftsAvailable ? db.compileStatement("DELETE FROM entries_fts WHERE path = ?") : null;
                 SQLiteStatement ftsIns = ftsAvailable ? db.compileStatement("INSERT INTO entries_fts(path, name_norm) VALUES (?, ?)") : null) {
                for (File f : files) {
                    if (f == null || !f.exists()) continue;
                    String path = f.getAbsolutePath();
                    if (path.contains(".FileManagerPro_Trash")) continue;
                    String norm = normalize(f.getName());
                    bindStatementRow(stmt, f, norm);
                    stmt.executeInsert();
                    if (ftsDel != null && ftsIns != null) {
                        ftsDel.clearBindings();
                        ftsDel.bindString(1, path);
                        ftsDel.executeUpdateDelete();
                        ftsIns.clearBindings();
                        ftsIns.bindString(1, path);
                        ftsIns.bindString(2, norm);
                        ftsIns.executeInsert();
                    }
                }
            }
            db.setTransactionSuccessful();
        } catch (Throwable ignored) {
        } finally {
            if (db != null) {
                try {
                    if (db.inTransaction()) db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public void upsertTree(File root) {
        if (root == null || !root.exists()) return;
        if (!root.isDirectory()) {
            upsertFile(root);
            return;
        }
        List<File> collected = new ArrayList<>();
        collectTreeForUpsert(root.toPath(), 0, collected);
        if (!collected.isEmpty()) {
            upsertFiles(collected);
        }
    }

    private static void collectTreeForUpsert(Path node, int depth, List<File> out) {
        if (node == null || depth > MAX_CRAWL_DEPTH) return;
        Path fileName = node.getFileName();
        String name = fileName != null ? fileName.toString() : "";
        if (shouldSkipScanDirectory(node.toString(), name)) return;
        out.add(node.toFile());
        try {
            if (Files.isDirectory(node, LinkOption.NOFOLLOW_LINKS)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(node)) {
                    for (Path child : ds) {
                        collectTreeForUpsert(child, depth + 1, out);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * רענון מצטבר לתיקייה בודדת בלבד במקום מחיקה ובנייה של כל האינדקס.
     */
    public void incrementalRefreshDirectory(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        String dirAbs = dir.getAbsolutePath();
        SQLiteDatabase db = null;
        try {
            db = getWritableDatabase();
            db.beginTransaction();
            db.delete("entries", "parent_path = ? AND is_dir = 0", new String[]{dirAbs});
            List<File> childrenFiles = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir.toPath())) {
                for (Path p : ds) {
                    childrenFiles.add(p.toFile());
                }
            } catch (Throwable ignored) {
            }
            db.setTransactionSuccessful();
            db.endTransaction();
            if (!childrenFiles.isEmpty()) {
                upsertFiles(childrenFiles);
            }
        } catch (Throwable ignored) {
            if (db != null) {
                try {
                    if (db.inTransaction()) db.endTransaction();
                } catch (Throwable ignored2) {
                }
            }
        }
    }

    public void removePath(String pathPrefix) {
        if (pathPrefix == null || pathPrefix.isEmpty()) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            String prefixSlash = pathPrefix.endsWith("/") ? pathPrefix : (pathPrefix + "/");
            String escaped = escapeLike(prefixSlash) + "%";
            db.delete("entries", "path = ? OR path LIKE ? ESCAPE '\\'",
                    new String[]{pathPrefix, escaped});
            if (ftsAvailable) {
                try {
                    db.delete("entries_fts", "path = ? OR path LIKE ? ESCAPE '\\'",
                            new String[]{pathPrefix, escaped});
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * קריאת תמונת מצב לקטגוריות (במיוחד מסמכים, APK, ארכיונים וקבצים ב-.nomedia) מתוך מסד האינדקס.
     */
    public int queryCategorySnapshotFromDb(
            Context context,
            StorageUtils.CategoryIndexSnapshot snapshot,
            boolean includeHidden,
            long recentCutoff,
            Set<String> seenPaths
    ) {
        if (snapshot == null) return 0;
        long startNs = System.nanoTime();
        int added = 0;
        StringBuilder sql = new StringBuilder(
                "SELECT path, name, size_bytes, modified_ms FROM entries WHERE is_dir = 0");
        if (!includeHidden) {
            sql.append(" AND is_hidden = 0");
        }
        sql.append(" ORDER BY modified_ms DESC");

        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery(sql.toString(), null)) {
                while (c.moveToNext()) {
                    String path = c.getString(0);
                    String fileName = c.getString(1);
                    long len = Math.max(0L, c.getLong(2));
                    long modMs = Math.max(0L, c.getLong(3));
                    if (path == null || fileName == null || path.isEmpty()) continue;
                    if (path.contains("/.FileManagerPro_Trash/")) continue;
                    if (seenPaths != null && !seenPaths.add(path)) continue;

                    String lower = fileName.toLowerCase(Locale.ROOT);
                    boolean isImg = MediaFormatHelper.isImageFile(lower);
                    boolean isAud = !isImg && MediaFormatHelper.isAudioFile(lower);
                    boolean isVid = !isImg && !isAud && MediaFormatHelper.isVideoFile(lower);
                    boolean isDoc = !isImg && !isAud && !isVid && MediaFormatHelper.isDocumentFile(lower);
                    boolean isApp = !isImg && !isAud && !isVid && !isDoc && MediaFormatHelper.isInstallableAppPackage(lower);
                    boolean isRecent = modMs >= recentCutoff && !fileName.startsWith(".") && snapshot.recent.size() < 2500;
                    if (!isImg && !isAud && !isVid && !isDoc && !isApp && !isRecent) continue;

                    File f = new File(path);
                    snapshot.sizeByPath.put(path, len);
                    snapshot.modifiedByPath.put(path, modMs);
                    if (isImg) {
                        snapshot.images.add(f);
                        snapshot.summary.imagesBytes += len;
                        snapshot.summary.imagesCount++;
                    } else if (isAud) {
                        snapshot.audio.add(f);
                        snapshot.summary.audioBytes += len;
                        snapshot.summary.audioCount++;
                    } else if (isVid) {
                        snapshot.videos.add(f);
                        snapshot.summary.videosBytes += len;
                        snapshot.summary.videosCount++;
                    } else if (isDoc) {
                        snapshot.documents.add(f);
                        snapshot.summary.documentsBytes += len;
                        snapshot.summary.documentsCount++;
                    } else if (isApp) {
                        snapshot.apps.add(f);
                        snapshot.summary.appsBytes += len;
                        snapshot.summary.appsCount++;
                    }
                    if (isRecent && snapshot.recent.size() < 2500) {
                        snapshot.recent.add(f);
                        snapshot.summary.recentBytes += len;
                        snapshot.summary.recentCount++;
                    }
                    added++;
                }
            }
        } catch (Throwable err) {
            AppLogger.error(context, "ScanTiming", "DB category query error", err);
        }
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        if (context != null) {
            AppLogger.info(context, "ScanTiming", "stage_db_nonmedia_ms=" + elapsedMs + " added=" + added);
        }
        return added;
    }

    public List<File> querySingleCategoryFromDb(
            Context context,
            StorageUtils.CategoryIndexSnapshot snapshot,
            String mode,
            boolean includeHidden,
            long recentCutoff,
            Set<String> seenPaths
    ) {
        List<File> out = new ArrayList<>();
        if (mode == null) return out;
        StringBuilder sql = new StringBuilder(
                "SELECT path, name, size_bytes, modified_ms FROM entries WHERE is_dir = 0");
        List<String> args = new ArrayList<>();
        if (!includeHidden) {
            sql.append(" AND is_hidden = 0");
        }
        if (FileBrowserActivity.MODE_RECENT.equals(mode)) {
            sql.append(" AND modified_ms >= ?");
            args.add(String.valueOf(recentCutoff));
        } else if (FileBrowserActivity.MODE_APPS.equals(mode)) {
            sql.append(" AND name_norm LIKE ?");
            args.add("%.apk%");
        }
        sql.append(" ORDER BY modified_ms DESC");
        if (FileBrowserActivity.MODE_RECENT.equals(mode)) {
            sql.append(" LIMIT 2500");
        }

        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
                while (c.moveToNext()) {
                    String path = c.getString(0);
                    String fileName = c.getString(1);
                    long len = Math.max(0L, c.getLong(2));
                    long modMs = Math.max(0L, c.getLong(3));
                    if (path == null || fileName == null) continue;
                    String lower = fileName.toLowerCase(Locale.ROOT);
                    boolean match;
                    if (FileBrowserActivity.MODE_IMAGES.equals(mode)) match = MediaFormatHelper.isImageFile(lower);
                    else if (FileBrowserActivity.MODE_AUDIO.equals(mode)) match = MediaFormatHelper.isAudioFile(lower);
                    else if (FileBrowserActivity.MODE_VIDEOS.equals(mode)) match = MediaFormatHelper.isVideoFile(lower);
                    else if (FileBrowserActivity.MODE_DOCUMENTS.equals(mode)) match = MediaFormatHelper.isDocumentFile(lower);
                    else if (FileBrowserActivity.MODE_APPS.equals(mode)) match = MediaFormatHelper.isInstallableAppPackage(lower);
                    else if (FileBrowserActivity.MODE_RECENT.equals(mode)) match = modMs >= recentCutoff && !fileName.startsWith(".");
                    else match = false;

                    if (!match) continue;
                    if (seenPaths != null && !seenPaths.add(path)) continue;
                    File f = new File(path);
                    if (snapshot != null) {
                        snapshot.sizeByPath.put(path, len);
                        snapshot.modifiedByPath.put(path, modMs);
                    }
                    out.add(f);
                }
            }
        } catch (Throwable err) {
            AppLogger.error(context, "ScanTiming", "DB single category query error", err);
        }
        return out;
    }

    public List<IndexedFileRecord> queryLargestFiles(boolean includeHidden, int limit) {
        List<IndexedFileRecord> out = new ArrayList<>();
        int safeLimit = Math.max(1, Math.min(200, limit));
        StringBuilder sql = new StringBuilder(
                "SELECT path, size_bytes, modified_ms, is_hidden FROM entries WHERE is_dir = 0 AND size_bytes > 102400");
        if (!includeHidden) {
            sql.append(" AND is_hidden = 0");
        }
        sql.append(" ORDER BY size_bytes DESC LIMIT ?");
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery(sql.toString(), new String[]{String.valueOf(safeLimit)})) {
                while (c.moveToNext()) {
                    String path = c.getString(0);
                    long sz = Math.max(0L, c.getLong(1));
                    long mod = Math.max(0L, c.getLong(2));
                    boolean hidden = c.getInt(3) != 0;
                    if (path == null || path.contains("/.FileManagerPro_Trash/")) continue;
                    File f = new File(path);
                    if (f.isFile()) {
                        out.add(new IndexedFileRecord(f, sz, mod, hidden));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public List<File> search(String query, File scopeRoot, boolean showHidden, int limit) {
        String nq = normalize(query);
        String[] tokens = tokenize(nq);
        if (tokens.length == 0) return Collections.emptyList();

        int safeLimit = Math.max(50, limit);
        List<File> out = new ArrayList<>();
        boolean canUseFts = ftsAvailable && canBuildSafeFtsPrefixQuery(tokens);

        StringBuilder sql = new StringBuilder("SELECT e.path, e.is_dir FROM entries e");
        List<String> args = new ArrayList<>();
        if (canUseFts) {
            sql.append(" INNER JOIN entries_fts f ON f.path = e.path WHERE f.entries_fts MATCH ?");
            args.add(buildFtsMatchExpression(tokens));
        } else {
            sql.append(" WHERE 1=1");
        }

        if (!showHidden) {
            sql.append(" AND e.is_hidden = 0");
        }
        if (scopeRoot != null) {
            String rootPath = scopeRoot.getAbsolutePath();
            String rootSlash = rootPath.endsWith("/") ? rootPath : (rootPath + "/");
            sql.append(" AND e.path LIKE ? ESCAPE '\\'");
            args.add(escapeLike(rootSlash) + "%");
        }
        if (!canUseFts) {
            for (String tok : tokens) {
                sql.append(" AND e.name_norm LIKE ? ESCAPE '\\'");
                args.add("%" + escapeLike(tok) + "%");
            }
        }
        sql.append(" ORDER BY e.is_dir DESC, e.name_norm ASC LIMIT ?");
        args.add(String.valueOf(safeLimit));

        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
                while (c.moveToNext()) {
                    String p = c.getString(0);
                    if (p == null) continue;
                    File f = new File(p);
                    if (f.exists()) {
                        out.add(f);
                    }
                }
            }
        } catch (Throwable err) {
            if (canUseFts) {
                ftsAvailable = false;
                return search(query, scopeRoot, showHidden, limit);
            }
        }
        return out;
    }

    private static boolean canBuildSafeFtsPrefixQuery(String[] tokens) {
        for (String tok : tokens) {
            if (tok.length() < 2) return false;
            for (int i = 0; i < tok.length(); i++) {
                char ch = tok.charAt(i);
                if (!Character.isLetterOrDigit(ch)) return false;
            }
        }
        return true;
    }

    private static String buildFtsMatchExpression(String[] tokens) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            if (i > 0) sb.append(" AND ");
            sb.append('"').append(tokens[i]).append("\"*");
        }
        return sb.toString();
    }

    public synchronized void clearAndRebuildSync(Context context) {
        if (context == null || !StorageUtils.hasAllStoragePermissions(context)) return;
        rebuildInProgress = true;
        long startNs = System.nanoTime();
        AtomicInteger totalEntries = new AtomicInteger(0);
        SQLiteDatabase db = null;
        try {
            List<File> roots = collectStorageRoots(context);
            if (roots.isEmpty()) return;

            db = getWritableDatabase();
            db.beginTransaction();
            db.delete("entries", null, null);
            if (ftsAvailable) {
                try {
                    db.delete("entries_fts", null, null);
                } catch (Throwable ignored) {
                }
            }
            db.setTransactionSuccessful();
            db.endTransaction();

            final SQLiteDatabase targetDb = db;
            final Object dbWriteLock = new Object();
            try (SQLiteStatement insertStmt = db.compileStatement(
                    "INSERT OR REPLACE INTO entries "
                            + "(path, parent_path, name, name_norm, is_dir, is_hidden, size_bytes, modified_ms, volume_root) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)");
                 SQLiteStatement ftsStmt = ftsAvailable
                         ? db.compileStatement("INSERT INTO entries_fts(path, name_norm) VALUES (?, ?)")
                         : null) {
                List<Path> rootPaths = new ArrayList<>(roots.size());
                for (File r : roots) rootPaths.add(r.toPath());
                scanRootsParallel(
                        rootPaths,
                        MAX_CRAWL_DEPTH,
                        recommendedWorkerThreads(),
                        null,
                        batch -> {
                            totalEntries.addAndGet(batch.size());
                            synchronized (dbWriteLock) {
                                flushScannedBatch(targetDb, batch, insertStmt, ftsStmt);
                            }
                        }
                );
            }
            long ms = (System.nanoTime() - startNs) / 1_000_000L;
            AppLogger.info(context, "ScanTiming",
                    "stage_db_rebuild_parallel_ms=" + ms + " entries=" + totalEntries.get()
                            + " threads=" + recommendedWorkerThreads());
        } catch (Throwable err) {
            AppLogger.error(context, "ScanTiming", "DB rebuild failed", err);
        } finally {
            rebuildInProgress = false;
            if (db != null) {
                try {
                    if (db.inTransaction()) db.endTransaction();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * מנוע סריקה מקבילי מבוקר (2-4 תהליכונים) עם Files.newDirectoryStream + BasicFileAttributes
     * ודילוג על Android/data, Android/obb, .thumbnails ו-cache. ניתן לבדיקה גם ב-JVM unit tests.
     */
    public static int scanRootsParallel(
            List<Path> roots,
            int maxDepth,
            int requestedThreads,
            AtomicBoolean cancelled,
            EntryBatchConsumer consumer
    ) {
        if (roots == null || roots.isEmpty() || consumer == null) return 0;
        int workers = Math.max(1, Math.min(4, requestedThreads));
        Set<String> visitedDirs = ConcurrentHashMap.newKeySet(512);
        AtomicInteger count = new AtomicInteger(0);

        List<Path> seedTasks = new ArrayList<>();
        List<ScannedEntry> topBatch = new ArrayList<>(BATCH_SIZE);

        for (Path root : roots) {
            if (isCancelled(cancelled)) break;
            if (root == null) continue;
            String rootStr = root.toString();
            String rootName = root.getFileName() != null ? root.getFileName().toString() : "";
            if (shouldSkipScanDirectory(rootStr, rootName)) continue;
            if (!visitedDirs.add(rootStr)) continue;

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
                for (Path child : stream) {
                    if (isCancelled(cancelled)) break;
                    Path childName = child.getFileName();
                    if (childName == null) continue;
                    String name = childName.toString();
                    String childAbs = child.toString();
                    if (shouldSkipScanDirectory(childAbs, name)) continue;

                    BasicFileAttributes attr;
                    try {
                        attr = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    } catch (Throwable ignored) {
                        continue;
                    }
                    if (attr.isSymbolicLink()) continue;
                    boolean isHidden = name.startsWith(".");
                    boolean isDir = attr.isDirectory();
                    topBatch.add(new ScannedEntry(
                            childAbs, rootStr, name, rootStr, isHidden, isDir,
                            isDir ? 0L : Math.max(0L, attr.size()),
                            Math.max(0L, attr.lastModifiedTime().toMillis())
                    ));
                    if (topBatch.size() >= BATCH_SIZE) {
                        count.addAndGet(topBatch.size());
                        consumer.onBatch(new ArrayList<>(topBatch));
                        topBatch.clear();
                    }
                    if (isDir && maxDepth > 0 && !isCancelled(cancelled)) {
                        seedTasks.add(child);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (!topBatch.isEmpty()) {
            count.addAndGet(topBatch.size());
            consumer.onBatch(new ArrayList<>(topBatch));
            topBatch.clear();
        }

        if (seedTasks.isEmpty() || isCancelled(cancelled)) {
            return count.get();
        }

        if (workers <= 1 || seedTasks.size() == 1) {
            List<ScannedEntry> localBatch = new ArrayList<>(BATCH_SIZE);
            for (Path dir : seedTasks) {
                if (isCancelled(cancelled)) break;
                crawlSubtree(dir, dir.getParent() != null ? dir.getParent().toString() : "",
                        dir.getFileName() != null && dir.getFileName().toString().startsWith("."),
                        1, maxDepth, visitedDirs, cancelled, localBatch, consumer, count);
            }
            if (!localBatch.isEmpty()) {
                count.addAndGet(localBatch.size());
                consumer.onBatch(localBatch);
            }
            return count.get();
        }

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(workers, seedTasks.size()));
        try {
            List<Callable<Void>> jobs = new ArrayList<>(seedTasks.size());
            for (Path subRoot : seedTasks) {
                jobs.add(() -> {
                    if (isCancelled(cancelled)) return null;
                    List<ScannedEntry> localBatch = new ArrayList<>(BATCH_SIZE);
                    boolean hidden = subRoot.getFileName() != null && subRoot.getFileName().toString().startsWith(".");
                    String volRoot = subRoot.getParent() != null ? subRoot.getParent().toString() : "";
                    crawlSubtree(subRoot, volRoot, hidden, 1, maxDepth, visitedDirs, cancelled, localBatch, consumer, count);
                    if (!localBatch.isEmpty()) {
                        count.addAndGet(localBatch.size());
                        consumer.onBatch(localBatch);
                    }
                    return null;
                });
            }
            List<Future<Void>> futures = pool.invokeAll(jobs);
            for (Future<Void> f : futures) {
                try {
                    f.get();
                } catch (Throwable ignored) {
                }
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
        return count.get();
    }

    private static boolean isCancelled(AtomicBoolean cancelled) {
        return Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.get());
    }

    private static void crawlSubtree(
            Path dirPath,
            String volumeRoot,
            boolean ancestorHidden,
            int depth,
            int maxDepth,
            Set<String> visitedDirs,
            AtomicBoolean cancelled,
            List<ScannedEntry> batch,
            EntryBatchConsumer consumer,
            AtomicInteger totalCounter
    ) {
        if (dirPath == null || depth > maxDepth || isCancelled(cancelled)) return;
        Path dirNamePath = dirPath.getFileName();
        String dirName = dirNamePath != null ? dirNamePath.toString() : "";
        String absPath = dirPath.toString();
        if (shouldSkipScanDirectory(absPath, dirName)) return;
        if (!visitedDirs.add(absPath)) return;

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dirPath)) {
            for (Path childPath : stream) {
                if (isCancelled(cancelled)) return;
                Path childNamePath = childPath.getFileName();
                if (childNamePath == null) continue;
                String name = childNamePath.toString();
                String childAbs = childPath.toString();
                if (shouldSkipScanDirectory(childAbs, name)) continue;

                BasicFileAttributes attr;
                try {
                    attr = Files.readAttributes(childPath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (Throwable ignored) {
                    continue;
                }
                if (attr.isSymbolicLink()) continue;

                boolean isHidden = ancestorHidden || name.startsWith(".");
                boolean isDir = attr.isDirectory();
                long sizeBytes = isDir ? 0L : Math.max(0L, attr.size());
                long modifiedMs = Math.max(0L, attr.lastModifiedTime().toMillis());
                batch.add(new ScannedEntry(childAbs, absPath, name, volumeRoot, isHidden, isDir, sizeBytes, modifiedMs));
                if (batch.size() >= BATCH_SIZE) {
                    totalCounter.addAndGet(batch.size());
                    consumer.onBatch(new ArrayList<>(batch));
                    batch.clear();
                }
                if (isDir) {
                    crawlSubtree(childPath, volumeRoot, isHidden, depth + 1, maxDepth, visitedDirs, cancelled, batch, consumer, totalCounter);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private List<File> collectStorageRoots(Context context) {
        Set<File> roots = new LinkedHashSet<>();
        File internal = Environment.getExternalStorageDirectory();
        if (internal != null && internal.exists() && internal.canRead()) {
            roots.add(internal);
        }
        StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(context);
        if (sd.available && sd.root != null && sd.root.exists() && sd.root.canRead()) {
            roots.add(sd.root);
        }
        for (StorageUtils.StorageStat otg : StorageUtils.getConnectedUsbOtgVolumes(context)) {
            if (otg.root != null && otg.root.exists() && otg.root.canRead()) {
                roots.add(otg.root);
            }
        }
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (downloads != null && downloads.exists() && downloads.canRead()) {
            boolean coveredByInternal = internal != null
                    && downloads.getAbsolutePath().startsWith(internal.getAbsolutePath());
            if (!coveredByInternal) {
                roots.add(downloads);
            }
        }
        return new ArrayList<>(roots);
    }

    private void flushScannedBatch(
            SQLiteDatabase db,
            List<ScannedEntry> batch,
            SQLiteStatement stmt,
            SQLiteStatement ftsStmt
    ) {
        if (batch == null || batch.isEmpty()) return;
        try {
            db.beginTransaction();
            for (int i = 0, n = batch.size(); i < n; i++) {
                ScannedEntry item = batch.get(i);
                String norm = normalize(item.name);
                stmt.clearBindings();
                stmt.bindString(1, item.path);
                stmt.bindString(2, item.parentPath);
                stmt.bindString(3, item.name);
                stmt.bindString(4, norm);
                stmt.bindLong(5, item.isDir ? 1L : 0L);
                stmt.bindLong(6, item.isHidden ? 1L : 0L);
                stmt.bindLong(7, item.sizeBytes);
                stmt.bindLong(8, item.modifiedMs);
                stmt.bindString(9, item.volumeRoot != null ? item.volumeRoot : "");
                stmt.executeInsert();
                if (ftsStmt != null) {
                    ftsStmt.clearBindings();
                    ftsStmt.bindString(1, item.path);
                    ftsStmt.bindString(2, norm);
                    ftsStmt.executeInsert();
                }
            }
            db.setTransactionSuccessful();
        } catch (Throwable ignored) {
        } finally {
            try {
                if (db.inTransaction()) db.endTransaction();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void bindStatementRow(SQLiteStatement stmt, File f, String nameNorm) {
        String path = f.getAbsolutePath();
        String parent = f.getParent();
        String name = f.getName();
        boolean isDir = f.isDirectory();
        boolean isHidden = name.startsWith(".");
        stmt.clearBindings();
        stmt.bindString(1, path);
        stmt.bindString(2, parent != null ? parent : "");
        stmt.bindString(3, name);
        stmt.bindString(4, nameNorm);
        stmt.bindLong(5, isDir ? 1L : 0L);
        stmt.bindLong(6, isHidden ? 1L : 0L);
        stmt.bindLong(7, isDir ? 0L : Math.max(0L, f.length()));
        stmt.bindLong(8, Math.max(0L, f.lastModified()));
        stmt.bindString(9, "");
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
