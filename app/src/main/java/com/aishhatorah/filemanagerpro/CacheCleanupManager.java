package com.aishhatorah.filemanagerpro;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * מנהל ניקוי מטמון חכם ואוטומטי:
 * מונע הצטברות של ג'יגות בזיכרון הפנימי ע"י ניקוי מיידי בגמר השימוש (תצוגת ארכיון, פתיחה חיצונית, חיתוך וכו'),
 * סבב ניקוי אוטומטי מדי שעה, ואכיפת תקרת גודל קשיחה (64MB) ו-TTL קצר לקבצים זמניים.
 */
public final class CacheCleanupManager {

    public static final long DEFAULT_TEMP_TTL_MS = 15L * 60L * 1000L; // 15 דקות
    public static final long APK_CACHE_TTL_MS = 6L * 60L * 60L * 1000L; // 6 שעות
    public static final long HOURLY_INTERVAL_MS = 60L * 60L * 1000L; // כל שעה
    public static final long MAX_TOTAL_CACHE_BYTES = 64L * 1024L * 1024L; // תקרת 64MB למטמון

    private static final AtomicBoolean HOURLY_STARTED = new AtomicBoolean(false);
    private static final AtomicLong LAST_PRUNE_WALL_MS = new AtomicLong(0L);
    private static ScheduledExecutorService hourlyScheduler;

    private static final String[] TEMP_DIR_NAMES = {
            "arch_preview",
            "external_open",
            "open_with",
            "vcf_import",
            "shared_apks",
            "pkg_stage",
            "diag_logs",
            "share_tmp"
    };

    private static final String[] TEMP_FILE_PREFIXES = {
            "mts_play_",
            "fmp_pkg_stage_",
            "ts_cut_src_",
            "cut_comp_src_",
            "mts_pre_comp_",
            "bundle_icon_",
            ".tmp_edit_",
            ".tmp_del_"
    };

    private CacheCleanupManager() {
    }

    public static void startHourlyScheduler(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        if (!HOURLY_STARTED.compareAndSet(false, true)) return;
        try {
            hourlyScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "fmp-hourly-cache-cleaner");
                t.setDaemon(true);
                return t;
            });
            hourlyScheduler.scheduleWithFixedDelay(() -> {
                try {
                    pruneCaches(appCtx);
                } catch (Throwable ignored) {
                }
            }, 60L, 60L, TimeUnit.MINUTES);
        } catch (Throwable ignored) {
        }
    }

    public static void maybePruneHourly(Context context) {
        if (context == null) return;
        long now = System.currentTimeMillis();
        long prev = LAST_PRUNE_WALL_MS.get();
        if (prev > 0L && (now - prev) < HOURLY_INTERVAL_MS) return;
        if (!LAST_PRUNE_WALL_MS.compareAndSet(prev, now)) return;
        final Context appCtx = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                pruneCaches(appCtx);
            } catch (Throwable ignored) {
            }
        });
    }

    public static void cleanupArchivePreviewDir(Context context) {
        if (context == null) return;
        try {
            File dir = new File(context.getCacheDir(), "arch_preview");
            deleteChildrenOnly(dir);
        } catch (Throwable ignored) {
        }
    }

    public static void cleanupPreviewFileIfManagedCache(Context context, File file) {
        if (context == null || file == null) return;
        try {
            File cacheDir = context.getCacheDir();
            if (cacheDir == null) return;
            String canonicalCache = cacheDir.getCanonicalPath();
            String canonicalFile = file.getCanonicalPath();
            if (!canonicalFile.startsWith(canonicalCache + File.separator)) {
                return;
            }
            File archDir = new File(cacheDir, "arch_preview");
            String archPath = archDir.getCanonicalPath();
            if (canonicalFile.startsWith(archPath + File.separator)) {
                deleteRecursivelySafe(file);
                File parent = file.getParentFile();
                if (parent != null && !parent.getCanonicalPath().equals(archPath)) {
                    String[] rem = parent.list();
                    if (rem == null || rem.length == 0) {
                        Files.deleteIfExists(parent.toPath());
                    }
                }
                return;
            }
            File extDir = new File(cacheDir, "external_open");
            String extPath = extDir.getCanonicalPath();
            if (canonicalFile.startsWith(extPath + File.separator)) {
                File sessionDir = file.getParentFile();
                if (sessionDir != null && !sessionDir.getCanonicalPath().equals(extPath)) {
                    deleteRecursivelySafe(sessionDir);
                } else {
                    deleteRecursivelySafe(file);
                }
                return;
            }
            File openWithDir = new File(cacheDir, "open_with");
            String openWithPath = openWithDir.getCanonicalPath();
            if (canonicalFile.startsWith(openWithPath + File.separator)) {
                deleteRecursivelySafe(file);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void cleanupOldExternalOpenSessions(Context context, long maxAgeMs) {
        if (context == null) return;
        try {
            File extRoot = new File(context.getCacheDir(), "external_open");
            if (!extRoot.exists() || !extRoot.isDirectory()) return;
            long cutoff = System.currentTimeMillis() - Math.max(0L, maxAgeMs);
            File[] children = extRoot.listFiles();
            if (children == null) return;
            for (File child : children) {
                if (child.lastModified() <= cutoff) {
                    deleteRecursivelySafe(child);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void cleanupDownloadedApkUpdates(Context context, String currentVersionName) {
        if (context == null) return;
        File internal = context.getCacheDir();
        File external = context.getExternalCacheDir();
        cleanupApksInDir(internal, currentVersionName);
        cleanupApksInDir(external, currentVersionName);
        if (internal != null) {
            cleanupApksInDir(new File(internal, ShareUriHelper.SUBDIR_UPDATES), currentVersionName);
        }
        if (external != null) {
            cleanupApksInDir(new File(external, ShareUriHelper.SUBDIR_UPDATES), currentVersionName);
        }
    }

    private static void cleanupApksInDir(File dir, String currentVersionName) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        long now = System.currentTimeMillis();
        for (File f : files) {
            if (!f.isFile()) continue;
            String n = f.getName();
            if (n.startsWith("FileManagerPro-") && n.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                String ver = n.substring("FileManagerPro-".length(), n.length() - 4);
                boolean obsolete = currentVersionName != null && !currentVersionName.isEmpty()
                        && UpdateChecker.compareSemver(ver, currentVersionName) <= 0;
                if (obsolete || (now - f.lastModified()) > APK_CACHE_TTL_MS) {
                    try {
                        Files.deleteIfExists(f.toPath());
                    } catch (IOException ignored) {
                    }
                }
            }
        }
    }

    public static void pruneCaches(Context context) {
        if (context == null) return;
        try {
            LAST_PRUNE_WALL_MS.set(System.currentTimeMillis());
            cleanupDownloadedApkUpdates(context, BuildConfig.VERSION_NAME);
            pruneCacheRoots(
                    context.getCacheDir(),
                    context.getExternalCacheDir(),
                    System.currentTimeMillis(),
                    MAX_TOTAL_CACHE_BYTES
            );
        } catch (Throwable ignored) {
        }
    }

    public static void pruneCacheRoots(File internalCache, File externalCache, long nowMs, long maxTotalBytes) {
        List<File> roots = new ArrayList<>();
        if (internalCache != null && internalCache.exists()) {
            roots.add(internalCache);
        }
        if (externalCache != null && externalCache.exists() && !samePath(internalCache, externalCache)) {
            roots.add(externalCache);
        }
        if (roots.isEmpty()) return;

        long tempCutoff = nowMs - DEFAULT_TEMP_TTL_MS;
        long apkCutoff = nowMs - APK_CACHE_TTL_MS;

        for (File root : roots) {
            for (String dirName : TEMP_DIR_NAMES) {
                File sub = new File(root, dirName);
                if (sub.exists() && sub.isDirectory()) {
                    deleteOlderThan(sub, tempCutoff);
                }
            }
            File[] rootChildren = root.listFiles();
            if (rootChildren != null) {
                for (File f : rootChildren) {
                    String name = f.getName();
                    if (isManagedTempFileName(name) && f.lastModified() <= tempCutoff) {
                        deleteRecursivelySafe(f);
                    } else if (f.isFile() && name.startsWith("FileManagerPro-")
                            && name.toLowerCase(Locale.ROOT).endsWith(".apk")
                            && f.lastModified() <= apkCutoff) {
                        try {
                            Files.deleteIfExists(f.toPath());
                        } catch (IOException ignored) {
                        }
                    }
                }
            }
        }

        if (maxTotalBytes < 0L) return;
        List<File> allFiles = new ArrayList<>();
        long totalBytes = 0L;
        for (File root : roots) {
            totalBytes += collectAllFiles(root, allFiles);
        }
        if (totalBytes <= maxTotalBytes) return;

        Collections.sort(allFiles, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });

        for (File f : allFiles) {
            if (totalBytes <= maxTotalBytes) break;
            long len = f.length();
            try {
                if (Files.deleteIfExists(f.toPath())) {
                    totalBytes -= len;
                }
            } catch (IOException ignored) {
            }
        }
        for (File root : roots) {
            removeEmptySubdirs(root, false);
        }
    }

    private static boolean isManagedTempFileName(String name) {
        if (name == null) return false;
        for (String prefix : TEMP_FILE_PREFIXES) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }

    private static void deleteOlderThan(File dir, long cutoffMs) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                deleteOlderThan(child, cutoffMs);
                String[] rem = child.list();
                if (rem == null || rem.length == 0) {
                    try {
                        Files.deleteIfExists(child.toPath());
                    } catch (IOException ignored) {
                    }
                }
            } else if (child.lastModified() <= cutoffMs) {
                try {
                    Files.deleteIfExists(child.toPath());
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static long collectAllFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return 0L;
        long sum = 0L;
        for (File c : children) {
            if (c.isDirectory()) {
                sum += collectAllFiles(c, out);
            } else {
                out.add(c);
                sum += Math.max(0L, c.length());
            }
        }
        return sum;
    }

    private static void removeEmptySubdirs(File dir, boolean deleteSelf) {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    removeEmptySubdirs(c, true);
                }
            }
        }
        if (deleteSelf) {
            String[] after = dir.list();
            if (after == null || after.length == 0) {
                try {
                    Files.deleteIfExists(dir.toPath());
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void deleteChildrenOnly(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            deleteRecursivelySafe(c);
        }
    }

    private static void deleteRecursivelySafe(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursivelySafe(c);
                }
            }
        }
        try {
            Files.deleteIfExists(f.toPath());
        } catch (IOException ignored) {
        }
    }

    private static boolean samePath(File a, File b) {
        if (a == null || b == null) return false;
        try {
            return a.getCanonicalPath().equals(b.getCanonicalPath());
        } catch (Throwable ignored) {
            return a.getAbsolutePath().equals(b.getAbsolutePath());
        }
    }
}
