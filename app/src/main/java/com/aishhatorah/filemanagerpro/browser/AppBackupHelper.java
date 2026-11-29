package com.aishhatorah.filemanagerpro.browser;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;

import com.aishhatorah.filemanagerpro.AppPackageInstaller;
import com.aishhatorah.filemanagerpro.MediaFormatHelper;
import com.aishhatorah.filemanagerpro.StorageUtils;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * ניהול חבילות אפליקציות מותקנות: טעינת base.apk + split APKs,
 * מיון לפי שם / זמן התקנה ועדכון / נפח,
 * גיבוי לתיקיית backups/apps, זיהוי סטטוס גיבוי עדכני או ישן והכנת חבילות לשיתוף.
 */
public final class AppBackupHelper {

    public static final int SORT_APP_NAME = 0;
    public static final int SORT_APP_INSTALL_UPDATE_TIME = 1;
    public static final int SORT_APP_SIZE = 2;

    public enum BackupStatus {
        NONE,
        CURRENT,
        OUTDATED
    }

    public static class InstalledAppEntry {
        public String appName;
        public String packageName;
        public String versionName;
        public long versionCode;
        public long sizeBytes;
        public long firstInstallTime;
        public long lastUpdateTime;
        public File sourceApk;
        public final List<File> splitApks = new ArrayList<>();
        public boolean isSystem;
        public BackupStatus backupStatus = BackupStatus.NONE;
        public File matchedBackupFile;
        public long backedUpVersionCode;
        public String backedUpVersionName;

        public boolean isSplitBundle() {
            return !splitApks.isEmpty();
        }

        public long getLatestActivityTime() {
            return Math.max(lastUpdateTime, firstInstallTime);
        }
    }

    private static final class CachedBackupMeta {
        final String packageName;
        final long versionCode;
        final String versionName;
        final File file;

        CachedBackupMeta(String packageName, long versionCode, String versionName, File file) {
            this.packageName = packageName;
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.file = file;
        }
    }

    private static final Map<String, CachedBackupMeta> BACKUP_META_CACHE = new ConcurrentHashMap<>();

    private AppBackupHelper() {
    }

    public static List<InstalledAppEntry> loadInstalledApps(PackageManager pm) {
        List<InstalledAppEntry> entries = new ArrayList<>();
        if (pm == null) return entries;
        try {
            List<PackageInfo> pkgs = pm.getInstalledPackages(0);
            for (PackageInfo pi : pkgs) {
                if (pi == null || pi.applicationInfo == null) continue;
                ApplicationInfo ai = pi.applicationInfo;
                InstalledAppEntry e = new InstalledAppEntry();
                e.packageName = pi.packageName != null ? pi.packageName : "";
                e.versionName = (pi.versionName != null && !pi.versionName.trim().isEmpty())
                        ? pi.versionName.trim() : "1.0";
                e.versionCode = getVersionCodeCompat(pi);
                e.firstInstallTime = pi.firstInstallTime;
                e.lastUpdateTime = pi.lastUpdateTime;
                e.isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                CharSequence lbl = ai.loadLabel(pm);
                e.appName = (lbl != null && lbl.length() > 0) ? lbl.toString() : e.packageName;

                String basePath = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
                e.sourceApk = (basePath != null && !basePath.isEmpty()) ? new File(basePath) : null;

                long totalBytes = (e.sourceApk != null && e.sourceApk.exists()) ? e.sourceApk.length() : 0L;
                Set<String> seenPaths = new HashSet<>();
                if (e.sourceApk != null) {
                    seenPaths.add(e.sourceApk.getAbsolutePath());
                }

                String[] splits = (ai.splitPublicSourceDirs != null && ai.splitPublicSourceDirs.length > 0)
                        ? ai.splitPublicSourceDirs
                        : ai.splitSourceDirs;
                if (splits != null) {
                    for (String sp : splits) {
                        if (sp == null || sp.isEmpty()) continue;
                        File sf = new File(sp);
                        if (sf.exists() && sf.isFile() && seenPaths.add(sf.getAbsolutePath())) {
                            e.splitApks.add(sf);
                            totalBytes += sf.length();
                        }
                    }
                }
                e.sizeBytes = totalBytes;
                entries.add(e);
            }
            Collections.sort(entries, (a, b) -> StorageUtils.compareHebrewFirst(a.appName, b.appName));
        } catch (Throwable ignored) {
        }
        return entries;
    }

    @SuppressWarnings("deprecation")
    private static long getVersionCodeCompat(PackageInfo pi) {
        if (pi == null) return 0L;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return pi.getLongVersionCode();
        }
        return pi.versionCode;
    }

    public static File resolveDefaultAppsBackupDir(Context context) {
        return StorageUtils.resolvePreferredBackupsDir(context, "apps");
    }

    public static List<File> collectCandidateAppBackupDirs(Context context) {
        Map<String, File> unique = new LinkedHashMap<>();
        if (context != null) {
            StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(context);
            if (sd.available && sd.root != null && sd.root.exists()) {
                File sdApps = new File(new File(sd.root, "backups"), "apps");
                if (sdApps.exists() && sdApps.isDirectory()) {
                    unique.put(sdApps.getAbsolutePath(), sdApps);
                }
            }
        }
        File internal = Environment.getExternalStorageDirectory();
        if (internal != null && internal.exists()) {
            File internalApps = new File(new File(internal, "backups"), "apps");
            if (internalApps.exists() && internalApps.isDirectory()) {
                unique.put(internalApps.getAbsolutePath(), internalApps);
            }
        }
        return new ArrayList<>(unique.values());
    }

    public static void scanInstalledAppsBackupStates(Context context, List<InstalledAppEntry> entries) {
        if (context == null || entries == null || entries.isEmpty()) return;
        for (InstalledAppEntry e : entries) {
            e.backupStatus = BackupStatus.NONE;
            e.matchedBackupFile = null;
            e.backedUpVersionCode = 0L;
            e.backedUpVersionName = null;
        }
        List<File> dirs = collectCandidateAppBackupDirs(context);
        if (dirs.isEmpty()) return;

        PackageManager pm = context.getPackageManager();
        File tempCacheRoot = context.getCacheDir();
        Map<String, CachedBackupMeta> bestByPackage = new HashMap<>();

        for (File dir : dirs) {
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (f == null || !f.isFile()) continue;
                String low = f.getName().toLowerCase(Locale.ROOT);
                if (!MediaFormatHelper.isInstallableAppPackage(low)) continue;
                CachedBackupMeta meta = inspectBackupFileCached(pm, tempCacheRoot, f);
                if (meta == null || meta.packageName == null || meta.packageName.isEmpty()) continue;
                CachedBackupMeta existing = bestByPackage.get(meta.packageName);
                if (existing == null || AppPackageInstaller.compareAppVersions(
                        meta.versionCode, meta.versionName, existing.versionCode, existing.versionName) > 0) {
                    bestByPackage.put(meta.packageName, meta);
                }
            }
        }

        for (InstalledAppEntry entry : entries) {
            if (entry.packageName == null || entry.packageName.isEmpty()) continue;
            CachedBackupMeta match = bestByPackage.get(entry.packageName);
            if (match != null) {
                entry.matchedBackupFile = match.file;
                entry.backedUpVersionCode = match.versionCode;
                entry.backedUpVersionName = match.versionName;
                entry.backupStatus = evaluateBackupStatus(
                        entry.versionCode, entry.versionName, match.versionCode, match.versionName);
            }
        }
    }

    public static BackupStatus evaluateBackupStatus(
            long installedVerCode,
            String installedVerName,
            long backedUpVerCode,
            String backedUpVerName
    ) {
        int cmp = AppPackageInstaller.compareAppVersions(
                installedVerCode, installedVerName, backedUpVerCode, backedUpVerName);
        return cmp > 0 ? BackupStatus.OUTDATED : BackupStatus.CURRENT;
    }

    private static CachedBackupMeta inspectBackupFileCached(PackageManager pm, File cacheRoot, File pkgFile) {
        String key = pkgFile.getAbsolutePath() + ":" + pkgFile.length() + ":" + pkgFile.lastModified();
        CachedBackupMeta cached = BACKUP_META_CACHE.get(key);
        if (cached != null) return cached;

        String pkg = "";
        long verCode = 0L;
        String verName = "";
        String low = pkgFile.getName().toLowerCase(Locale.ROOT);

        if (low.endsWith(".apk")) {
            PackageInfo pi = getArchivePackageInfoCompat(pm, pkgFile.getAbsolutePath());
            if (pi != null && pi.packageName != null) {
                pkg = pi.packageName;
                verCode = getVersionCodeCompat(pi);
                verName = pi.versionName != null ? pi.versionName.trim() : "";
            }
        }
        if (pkg.isEmpty()) {
            // חבילה מפוצלת (.apks / .apkm / .xapk / .apkx / .apk+)
            File tmpDir = new File(cacheRoot, "fmp_bak_scan_" + System.nanoTime());
            //noinspection ResultOfMethodCallIgnored
            tmpDir.mkdirs();
            try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(pkgFile)))) {
                ZipEntry ze;
                File firstApk = null;
                while ((ze = zis.getNextEntry()) != null) {
                    if (ze.isDirectory()) {
                        zis.closeEntry();
                        continue;
                    }
                    String leaf = new File(ze.getName().replace('\\', '/')).getName();
                    String l = leaf.toLowerCase(Locale.ROOT);
                    if (l.endsWith(".apk")) {
                        boolean isBase = l.equals("base.apk") || l.endsWith("_base.apk")
                                || (!l.contains("config.") && !l.startsWith("split_config"));
                        if (isBase || firstApk == null) {
                            File extracted = new File(tmpDir, isBase ? "base.apk" : "cand.apk");
                            try (FileOutputStream fos = new FileOutputStream(extracted)) {
                                byte[] buf = new byte[16 * 1024];
                                int r;
                                while ((r = zis.read(buf)) != -1) fos.write(buf, 0, r);
                            }
                            if (extracted.length() > 0) {
                                firstApk = extracted;
                                if (isBase) break;
                            }
                        }
                    }
                    zis.closeEntry();
                }
                if (firstApk != null && firstApk.exists()) {
                    PackageInfo pi = getArchivePackageInfoCompat(pm, firstApk.getAbsolutePath());
                    if (pi != null && pi.packageName != null) {
                        pkg = pi.packageName;
                        verCode = getVersionCodeCompat(pi);
                        verName = pi.versionName != null ? pi.versionName.trim() : "";
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                StorageUtils.deleteRecursively(tmpDir);
            }
        }

        if (pkg.isEmpty()) return null;
        CachedBackupMeta result = new CachedBackupMeta(pkg, verCode, verName, pkgFile);
        BACKUP_META_CACHE.put(key, result);
        return result;
    }

    @SuppressWarnings("deprecation")
    private static PackageInfo getArchivePackageInfoCompat(PackageManager pm, String apkPath) {
        if (pm == null || apkPath == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0));
            }
            return pm.getPackageArchiveInfo(apkPath, 0);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void sortInstalledApps(List<InstalledAppEntry> entries, int sortMode, boolean ascending) {
        if (entries == null || entries.size() <= 1) return;
        Collections.sort(entries, (a, b) -> {
            int cmp;
            if (sortMode == SORT_APP_INSTALL_UPDATE_TIME) {
                cmp = Long.compare(a.getLatestActivityTime(), b.getLatestActivityTime());
            } else if (sortMode == SORT_APP_SIZE) {
                cmp = Long.compare(a.sizeBytes, b.sizeBytes);
            } else {
                cmp = StorageUtils.compareHebrewFirst(a.appName, b.appName);
            }
            if (cmp == 0 && sortMode != SORT_APP_NAME) {
                cmp = StorageUtils.compareHebrewFirst(a.appName, b.appName);
            }
            return ascending ? cmp : -cmp;
        });
    }

    public static String sanitizeFileName(String raw) {
        if (raw == null) return "app";
        String cleaned = raw.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_").trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1).trim();
        }
        return cleaned.isEmpty() ? "app" : cleaned;
    }

    public static String buildBackupFileName(InstalledAppEntry app) {
        String namePart = sanitizeFileName(app != null ? app.appName : "app");
        String verPart = sanitizeFileName(app != null ? app.versionName : "1.0");
        String ext = (app != null && app.isSplitBundle()) ? ".apks" : ".apk";
        return namePart + "_" + verPart + ext;
    }

    public static File backupAppToDownloads(InstalledAppEntry app, File downloadsDir) throws IOException {
        if (app == null || app.sourceApk == null || !app.sourceApk.exists()) {
            throw new IOException("קובץ ההתקנה של האפליקציה אינו זמין");
        }
        if (downloadsDir == null) {
            throw new IOException("תיקיית היעד אינה זמינה");
        }
        if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
            throw new IOException("לא ניתן ליצור את תיקיית היעד");
        }

        File out = StorageUtils.uniqueDestinationFile(downloadsDir, buildBackupFileName(app));
        if (app.isSplitBundle()) {
            createSplitApksArchive(app.sourceApk, app.splitApks, out);
        } else {
            copyFile(app.sourceApk, out);
        }
        return out;
    }

    public static File prepareShareablePackage(Context context, InstalledAppEntry app) throws IOException {
        if (app == null || app.sourceApk == null || !app.sourceApk.exists()) {
            throw new IOException("קובץ ההתקנה אינו זמין");
        }
        if (!app.isSplitBundle()) {
            return app.sourceApk;
        }
        File shareDir = new File(context.getCacheDir(), "shared_apks");
        if (!shareDir.exists() && !shareDir.mkdirs()) {
            throw new IOException("לא ניתן ליצור תיקיית שיתוף זמנית");
        }
        File out = new File(shareDir, buildBackupFileName(app));
        createSplitApksArchive(app.sourceApk, app.splitApks, out);
        return out;
    }

    public static void createSplitApksArchive(File baseApk, List<File> splitApks, File destZip) throws IOException {
        if (baseApk == null || !baseApk.exists() || !baseApk.isFile()) {
            throw new IOException("קובץ base.apk חסר");
        }
        if (destZip.getParentFile() != null && !destZip.getParentFile().exists()) {
            //noinspection ResultOfMethodCallIgnored
            destZip.getParentFile().mkdirs();
        }
        Set<String> usedNames = new HashSet<>();
        boolean success = false;
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destZip)))) {
            zos.setLevel(Deflater.BEST_SPEED);
            String baseEntryName = ensureUniqueApkEntryName(usedNames, "base.apk");
            writeZipApkEntry(zos, baseApk, baseEntryName);

            if (splitApks != null) {
                int idx = 1;
                for (File split : splitApks) {
                    if (split == null || !split.exists() || !split.isFile()) continue;
                    String rawName = split.getName();
                    if (rawName.isEmpty() || !rawName.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                        rawName = "split_" + idx + ".apk";
                    }
                    String entryName = ensureUniqueApkEntryName(usedNames, rawName);
                    writeZipApkEntry(zos, split, entryName);
                    idx++;
                }
            }
            zos.finish();
            success = true;
        } finally {
            if (!success && destZip.exists()) {
                //noinspection ResultOfMethodCallIgnored
                destZip.delete();
            }
        }
    }

    private static String ensureUniqueApkEntryName(Set<String> usedNames, String candidate) {
        String clean = sanitizeFileName(candidate);
        if (!clean.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
            clean = clean + ".apk";
        }
        if (usedNames.add(clean.toLowerCase(java.util.Locale.ROOT))) {
            return clean;
        }
        String stem = clean.substring(0, clean.length() - 4);
        int i = 1;
        while (true) {
            String next = stem + "_" + i + ".apk";
            if (usedNames.add(next.toLowerCase(java.util.Locale.ROOT))) {
                return next;
            }
            i++;
        }
    }

    private static void writeZipApkEntry(ZipOutputStream zos, File src, String entryName) throws IOException {
        ZipEntry ze = new ZipEntry(entryName);
        ze.setTime(src.lastModified());
        zos.putNextEntry(ze);
        byte[] buf = new byte[32 * 1024];
        try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(src))) {
            int r;
            while ((r = bis.read(buf)) != -1) {
                zos.write(buf, 0, r);
            }
        }
        zos.closeEntry();
    }

    public static void copyFile(File src, File dst) throws IOException {
        if (src == null || !src.exists()) {
            throw new IOException("קובץ המקור אינו קיים");
        }
        if (dst.getParentFile() != null && !dst.getParentFile().exists()) {
            //noinspection ResultOfMethodCallIgnored
            dst.getParentFile().mkdirs();
        }
        byte[] buf = new byte[32 * 1024];
        try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(src));
             BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(dst))) {
            int r;
            while ((r = bis.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
            bos.flush();
        }
    }
}
