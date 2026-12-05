package com.aishhatorah.filemanagerpro;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * סעיף 18 + סעיף 6 (שדרוג מהירות הסריקה):
 * מטמון מהיר של נפחי קטגוריות ורשימות הקבצים (מבוסס MediaStore SQLite + FileIndexDatabase)
 * עם עדכון מצטבר לפעולות קבצים ו-ContentObserver לזיהוי שינויים חיצוניים במערכת.
 */
public final class FileScanCache {

    private static final long CACHE_TTL_MS = 180_000L;
    private static final long OBSERVER_DEBOUNCE_MS = 900L;
    private static final Object LOCK = new Object();

    private static volatile StorageUtils.CategoryIndexSnapshot cachedSnapshot = null;
    private static volatile boolean cachedIncludeHidden = false;
    private static volatile long lastUpdatedAt = 0L;
    private static volatile boolean dirty = true;

    private static final AtomicBoolean observerRegistered = new AtomicBoolean(false);
    private static final Handler observerHandler = new Handler(Looper.getMainLooper());
    private static final Runnable markDirtyFromObserver = FileScanCache::invalidate;

    private FileScanCache() {
    }

    public static void ensureObserverRegistered(Context context) {
        if (context == null || observerRegistered.get()) return;
        Context appCtx = context.getApplicationContext();
        ContentResolver cr = appCtx.getContentResolver();
        if (cr == null) return;
        if (!observerRegistered.compareAndSet(false, true)) return;
        try {
            ContentObserver observer = new ContentObserver(observerHandler) {
                @Override
                public void onChange(boolean selfChange) {
                    onChange(selfChange, null);
                }

                @Override
                public void onChange(boolean selfChange, Uri uri) {
                    observerHandler.removeCallbacks(markDirtyFromObserver);
                    observerHandler.postDelayed(markDirtyFromObserver, OBSERVER_DEBOUNCE_MS);
                }
            };
            cr.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer);
            cr.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            cr.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer);
            cr.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer);
        } catch (Throwable err) {
            observerRegistered.set(false);
            AppLogger.warn(appCtx, "ScanTiming", "MediaStore observer registration skipped: " + err.getMessage());
        }
    }

    public static void prewarm(Context context) {
        if (context == null || !StorageUtils.hasAllStoragePermissions(context)) return;
        ensureObserverRegistered(context);
        getSnapshot(context, PrefsManager.isShowHidden(context), false);
    }

    public static StorageUtils.CategoryBytesSummary getCached() {
        StorageUtils.CategoryIndexSnapshot snap = cachedSnapshot;
        return snap != null ? snap.summary : null;
    }

    public static boolean isDirty() {
        return dirty || cachedSnapshot == null;
    }

    public static boolean isFresh(boolean showHidden) {
        return !dirty
                && cachedSnapshot != null
                && cachedIncludeHidden == showHidden
                && (System.currentTimeMillis() - lastUpdatedAt) < CACHE_TTL_MS;
    }

    /**
     * מחזיר מיד נתונים לתצוגה הדרגתית (מהזיכרון או ממסד האינדקס) בלי לחכות לסריקה מלאה.
     */
    public static StorageUtils.CategoryIndexSnapshot peekInstantSnapshot(Context context, boolean showHidden) {
        StorageUtils.CategoryIndexSnapshot mem = cachedSnapshot;
        if (mem != null && cachedIncludeHidden == showHidden) {
            return mem;
        }
        if (context == null) return null;
        FileIndexDatabase db = FileIndexDatabase.getInstance(context);
        if (!db.hasIndexedEntries()) return null;

        synchronized (LOCK) {
            if (cachedSnapshot != null && cachedIncludeHidden == showHidden) {
                return cachedSnapshot;
            }
            StorageUtils.CategoryIndexSnapshot quick = new StorageUtils.CategoryIndexSnapshot();
            long sevenDaysAgo = System.currentTimeMillis() - (7L * 24L * 3600L * 1000L);
            long recentCutoff = Math.max(sevenDaysAgo, PrefsManager.getRecentClearedTimestamp(context));
            Set<String> seen = new HashSet<>(1024);
            db.queryCategorySnapshotFromDb(context, quick, showHidden, recentCutoff, seen);
            quick.summary.recycleBinBytes = RecycleBinManager.getTrashTotalBytes(context);
            quick.summary.recycleBinCount = RecycleBinManager.getTrashItemCount(context);
            return quick;
        }
    }

    public static StorageUtils.CategoryBytesSummary refreshNow(Context context) {
        if (context == null) return new StorageUtils.CategoryBytesSummary();
        ensureObserverRegistered(context);
        StorageUtils.CategoryIndexSnapshot snap = getSnapshot(context, PrefsManager.isShowHidden(context), true);
        FileIndexDatabase.getInstance(context).clearAndRebuildSync(context);
        return snap.summary;
    }

    public static StorageUtils.CategoryIndexSnapshot getSnapshot(Context context, boolean showHidden, boolean forceRefresh) {
        if (context == null) return new StorageUtils.CategoryIndexSnapshot();
        ensureObserverRegistered(context);
        if (!forceRefresh && isFresh(showHidden)) {
            return cachedSnapshot;
        }
        synchronized (LOCK) {
            if (!forceRefresh && isFresh(showHidden)) {
                return cachedSnapshot;
            }
            StorageUtils.CategoryIndexSnapshot fresh = StorageUtils.buildCategoryIndexSnapshot(context, showHidden);
            cachedSnapshot = fresh;
            cachedIncludeHidden = showHidden;
            lastUpdatedAt = System.currentTimeMillis();
            dirty = false;
            return fresh;
        }
    }

    public static StorageUtils.CategoryIndexSnapshot peekFreshSnapshot(boolean showHidden) {
        return isFresh(showHidden) ? cachedSnapshot : null;
    }

    public static List<File> extractCategoryFiles(StorageUtils.CategoryIndexSnapshot snap, String mode) {
        if (snap == null || mode == null) return Collections.emptyList();
        if (FileBrowserActivity.MODE_IMAGES.equals(mode)) return new ArrayList<>(snap.images);
        if (FileBrowserActivity.MODE_AUDIO.equals(mode)) return new ArrayList<>(snap.audio);
        if (FileBrowserActivity.MODE_VIDEOS.equals(mode)) return new ArrayList<>(snap.videos);
        if (FileBrowserActivity.MODE_DOCUMENTS.equals(mode)) return new ArrayList<>(snap.documents);
        if (FileBrowserActivity.MODE_APPS.equals(mode)) return new ArrayList<>(snap.apps);
        if (FileBrowserActivity.MODE_RECENT.equals(mode)) return new ArrayList<>(snap.recent);
        return Collections.emptyList();
    }

    public static void clearRecentCacheNow() {
        synchronized (LOCK) {
            if (cachedSnapshot != null) {
                cachedSnapshot.recent.clear();
                cachedSnapshot.summary.recentCount = 0;
                cachedSnapshot.summary.recentBytes = 0L;
            }
        }
    }

    public static StorageUtils.CategoryIndexSnapshot refreshSingleCategory(
            Context context, String mode, boolean showHidden) {
        if (context == null) return new StorageUtils.CategoryIndexSnapshot();
        ensureObserverRegistered(context);
        synchronized (LOCK) {
            if (cachedSnapshot == null || cachedIncludeHidden != showHidden) {
                return getSnapshot(context, showHidden, true);
            }
            StorageUtils.querySingleCategoryIntoSnapshot(context, cachedSnapshot, mode, showHidden);
            lastUpdatedAt = System.currentTimeMillis();
            return cachedSnapshot;
        }
    }

    public static void onFileAdded(Context context, File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            onTreeAdded(context, file);
            return;
        }
        synchronized (LOCK) {
            StorageUtils.CategoryIndexSnapshot snap = cachedSnapshot;
            if (snap == null) return;
            addSingleFileLocked(context, snap, file, cachedIncludeHidden);
        }
    }

    public static void onTreeAdded(Context context, File root) {
        if (root == null || !root.exists()) return;
        if (!root.isDirectory()) {
            onFileAdded(context, root);
            return;
        }
        List<File> files = new ArrayList<>();
        collectFilesShallow(root.toPath(), 0, files);
        if (files.isEmpty()) return;
        synchronized (LOCK) {
            StorageUtils.CategoryIndexSnapshot snap = cachedSnapshot;
            if (snap == null) return;
            for (File f : files) {
                addSingleFileLocked(context, snap, f, cachedIncludeHidden);
            }
        }
    }

    public static void onPathRemoved(Context context, String removedPath) {
        if (removedPath == null || removedPath.isEmpty()) return;
        synchronized (LOCK) {
            StorageUtils.CategoryIndexSnapshot snap = cachedSnapshot;
            if (snap == null) return;
            String prefixSlash = removedPath.endsWith("/") ? removedPath : (removedPath + "/");
            String downloadsRoot = resolveDownloadsPrefix();

            List<String> toRemove = new ArrayList<>();
            for (String p : snap.sizeByPath.keySet()) {
                if (p.equals(removedPath) || p.startsWith(prefixSlash)) {
                    toRemove.add(p);
                }
            }

            if (toRemove.isEmpty() && downloadsRoot != null && removedPath.startsWith(downloadsRoot)) {
                snap.summary.downloadsCount = Math.max(0, snap.summary.downloadsCount - 1);
            }

            for (String targetPath : toRemove) {
                Long prevLen = snap.sizeByPath.remove(targetPath);
                snap.modifiedByPath.remove(targetPath);
                long sz = prevLen != null ? prevLen : 0L;
                if (downloadsRoot != null && targetPath.startsWith(downloadsRoot)) {
                    snap.summary.downloadsCount = Math.max(0, snap.summary.downloadsCount - 1);
                    snap.summary.downloadsBytes = Math.max(0L, snap.summary.downloadsBytes - sz);
                }
            }

            snap.summary.imagesBytes = removeMatchingAndSum(snap.images, removedPath, prefixSlash, snap.sizeByPath);
            snap.summary.imagesCount = snap.images.size();
            snap.summary.audioBytes = removeMatchingAndSum(snap.audio, removedPath, prefixSlash, snap.sizeByPath);
            snap.summary.audioCount = snap.audio.size();
            snap.summary.videosBytes = removeMatchingAndSum(snap.videos, removedPath, prefixSlash, snap.sizeByPath);
            snap.summary.videosCount = snap.videos.size();
            snap.summary.documentsBytes = removeMatchingAndSum(snap.documents, removedPath, prefixSlash, snap.sizeByPath);
            snap.summary.documentsCount = snap.documents.size();
            snap.summary.appsBytes = removeMatchingAndSum(snap.apps, removedPath, prefixSlash, snap.sizeByPath);
            snap.summary.appsCount = snap.apps.size();
            snap.summary.recentBytes = removeMatchingAndSum(snap.recent, removedPath, prefixSlash, snap.sizeByPath);
            snap.summary.recentCount = snap.recent.size();

            if (context != null) {
                snap.summary.recycleBinBytes = RecycleBinManager.getTrashTotalBytes(context);
                snap.summary.recycleBinCount = RecycleBinManager.getTrashItemCount(context);
            }
        }
    }

    public static void onPathRenamed(Context context, File oldFile, File newFile) {
        if (oldFile != null) {
            onPathRemoved(context, oldFile.getAbsolutePath());
        }
        if (newFile != null && newFile.exists()) {
            onTreeAdded(context, newFile);
        }
    }

    public static void onTrashChanged(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            StorageUtils.CategoryIndexSnapshot snap = cachedSnapshot;
            if (snap == null) return;
            snap.summary.recycleBinBytes = RecycleBinManager.getTrashTotalBytes(context);
            snap.summary.recycleBinCount = RecycleBinManager.getTrashItemCount(context);
        }
    }

    private static void addSingleFileLocked(
            Context context,
            StorageUtils.CategoryIndexSnapshot snap,
            File file,
            boolean includeHidden
    ) {
        if (file == null || !file.isFile()) return;
        String path = file.getAbsolutePath();
        if (path.contains("/.FileManagerPro_Trash/")) return;
        String name = file.getName();
        if (!includeHidden && (name.startsWith(".") || path.contains("/."))) return;

        long len = Math.max(0L, file.length());
        long modMs = Math.max(0L, file.lastModified());
        boolean already = snap.sizeByPath.containsKey(path);
        snap.sizeByPath.put(path, len);
        snap.modifiedByPath.put(path, modMs);
        if (already) return;

        String downloadsRoot = resolveDownloadsPrefix();
        if (downloadsRoot != null && path.startsWith(downloadsRoot)) {
            snap.summary.downloadsCount++;
            snap.summary.downloadsBytes += len;
        }

        String lower = name.toLowerCase(Locale.ROOT);
        if (MediaFormatHelper.isImageFile(lower)) {
            snap.images.add(0, file);
            snap.summary.imagesCount++;
            snap.summary.imagesBytes += len;
        } else if (MediaFormatHelper.isAudioFile(lower)) {
            snap.audio.add(0, file);
            snap.summary.audioCount++;
            snap.summary.audioBytes += len;
        } else if (MediaFormatHelper.isVideoFile(lower)) {
            snap.videos.add(0, file);
            snap.summary.videosCount++;
            snap.summary.videosBytes += len;
        } else if (MediaFormatHelper.isDocumentFile(lower)) {
            snap.documents.add(0, file);
            snap.summary.documentsCount++;
            snap.summary.documentsBytes += len;
        } else if (MediaFormatHelper.isInstallableAppPackage(lower)) {
            snap.apps.add(0, file);
            snap.summary.appsCount++;
            snap.summary.appsBytes += len;
        }

        long sevenDaysAgo = System.currentTimeMillis() - (7L * 24L * 3600L * 1000L);
        long recentCutoff = context != null
                ? Math.max(sevenDaysAgo, PrefsManager.getRecentClearedTimestamp(context))
                : sevenDaysAgo;
        if (modMs >= recentCutoff && !name.startsWith(".") && snap.recent.size() < 2500) {
            snap.recent.add(0, file);
            snap.summary.recentCount++;
            snap.summary.recentBytes += len;
        }
    }

    private static long removeMatchingAndSum(
            List<File> list,
            String exactPath,
            String prefixSlash,
            java.util.Map<String, Long> sizes
    ) {
        long sum = 0L;
        Iterator<File> it = list.iterator();
        while (it.hasNext()) {
            File f = it.next();
            String p = f.getAbsolutePath();
            if (p.equals(exactPath) || p.startsWith(prefixSlash)) {
                it.remove();
            } else {
                Long sz = sizes.get(p);
                sum += sz != null ? sz : Math.max(0L, f.length());
            }
        }
        return sum;
    }

    private static String resolveDownloadsPrefix() {
        try {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (dl != null) {
                String p = dl.getAbsolutePath();
                return p.endsWith("/") ? p : (p + "/");
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void collectFilesShallow(Path dir, int depth, List<File> out) {
        if (dir == null || depth > 8 || out.size() > 1000) return;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path child : ds) {
                if (Files.isSymbolicLink(child)) continue;
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                    String name = child.getFileName() != null ? child.getFileName().toString() : "";
                    if (!FileIndexDatabase.shouldSkipScanDirectory(child.toString(), name)) {
                        collectFilesShallow(child, depth + 1, out);
                    }
                } else {
                    out.add(child.toFile());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void invalidate() {
        dirty = true;
        lastUpdatedAt = 0L;
    }

    public static long getLastUpdatedAt() {
        return lastUpdatedAt;
    }
}
