package com.aishhatorah.filemanagerpro;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ScanBenchmarkTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void skipDirectoryRulesExcludeHeavySystemDirs() {
        assertTrue(FileIndexDatabase.shouldSkipScanDirectory("/storage/emulated/0/Android/data", "data"));
        assertTrue(FileIndexDatabase.shouldSkipScanDirectory("/storage/emulated/0/Android/obb", "obb"));
        assertTrue(FileIndexDatabase.shouldSkipScanDirectory("/storage/emulated/0/DCIM/.thumbnails", ".thumbnails"));
        assertTrue(FileIndexDatabase.shouldSkipScanDirectory("/storage/emulated/0/Download/cache", "cache"));
        assertTrue(FileIndexDatabase.shouldSkipScanDirectory("/storage/emulated/0/.FileManagerPro_Trash", ".FileManagerPro_Trash"));
        assertFalse(FileIndexDatabase.shouldSkipScanDirectory("/storage/emulated/0/Download/Docs", "Docs"));
    }

    @Test
    public void parallelDirectoryStreamScanCollectsEntriesAndRespectsExclusions() throws Exception {
        File root = tmp.newFolder("storage_bench");
        int topDirs = 8;
        int subDirsPerTop = 10;
        int filesPerSub = 40; // 3,200 user files + dirs

        for (int t = 0; t < topDirs; t++) {
            File top = new File(root, "Folder_" + t);
            assertTrue(top.mkdirs());
            for (int s = 0; s < subDirsPerTop; s++) {
                File sub = new File(top, "Sub_" + s);
                assertTrue(sub.mkdirs());
                for (int f = 0; f < filesPerSub; f++) {
                    File file = new File(sub, "doc_" + f + ".txt");
                    try (FileOutputStream fos = new FileOutputStream(file)) {
                        fos.write(f);
                    }
                }
            }
        }

        // Heavy directories that must be skipped by the scanner
        File skipData = new File(root, "Android/data/com.example/files");
        File skipThumbs = new File(root, "DCIM/.thumbnails");
        File skipCache = new File(root, "Download/cache");
        assertTrue(skipData.mkdirs());
        assertTrue(skipThumbs.mkdirs());
        assertTrue(skipCache.mkdirs());
        for (int i = 0; i < 300; i++) {
            new File(skipData, "ignored_" + i + ".bin").createNewFile();
            new File(skipThumbs, "thumb_" + i + ".jpg").createNewFile();
            new File(skipCache, "tmp_" + i + ".tmp").createNewFile();
        }

        // Baseline: legacy single-threaded recursive File.listFiles() + stat calls
        long legacyStartNs = System.nanoTime();
        AtomicInteger legacyCount = new AtomicInteger(0);
        legacyRecursiveWalk(root, legacyCount);
        long legacyMs = (System.nanoTime() - legacyStartNs) / 1_000_000L;

        // New engine: bounded parallel DirectoryStream + single BasicFileAttributes stat
        List<Path> roots = Collections.singletonList(root.toPath());
        AtomicInteger parallelCount = new AtomicInteger(0);
        List<String> sampledPaths = Collections.synchronizedList(new ArrayList<>());

        long parallelStartNs = System.nanoTime();
        int returnedTotal = FileIndexDatabase.scanRootsParallel(
                roots,
                16,
                4,
                new AtomicBoolean(false),
                batch -> {
                    parallelCount.addAndGet(batch.size());
                    for (FileIndexDatabase.ScannedEntry entry : batch) {
                        sampledPaths.add(entry.path);
                    }
                }
        );
        long parallelMs = (System.nanoTime() - parallelStartNs) / 1_000_000L;

        System.out.println("SCAN_BENCHMARK legacy_listFiles_ms=" + legacyMs
                + " legacy_count=" + legacyCount.get()
                + " parallel_dirStream_ms=" + parallelMs
                + " parallel_count=" + returnedTotal);

        assertEquals(parallelCount.get(), returnedTotal);
        assertTrue(returnedTotal >= topDirs * subDirsPerTop * filesPerSub);
        for (String p : sampledPaths) {
            assertFalse("Must skip Android/data: " + p, p.contains("/Android/data/"));
            assertFalse("Must skip .thumbnails: " + p, p.contains("/.thumbnails/"));
            assertFalse("Must skip cache dir files: " + p, p.contains("/cache/tmp_"));
        }
    }

    @Test
    public void parallelScanHonorsCancellationFlag() throws Exception {
        File root = tmp.newFolder("cancel_bench");
        for (int i = 0; i < 6; i++) {
            File dir = new File(root, "d_" + i);
            assertTrue(dir.mkdirs());
            for (int j = 0; j < 200; j++) {
                new File(dir, "f_" + j + ".dat").createNewFile();
            }
        }
        AtomicBoolean cancelled = new AtomicBoolean(true);
        AtomicInteger seen = new AtomicInteger(0);
        int total = FileIndexDatabase.scanRootsParallel(
                Collections.singletonList(root.toPath()),
                8,
                4,
                cancelled,
                batch -> seen.addAndGet(batch.size())
        );
        assertEquals(0, total);
        assertEquals(0, seen.get());
    }

    private static void legacyRecursiveWalk(File dir, AtomicInteger count) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            boolean isDir = child.isDirectory();
            long len = isDir ? 0L : child.length();
            long mod = child.lastModified();
            if (len >= -1L && mod >= -1L) {
                count.incrementAndGet();
            }
            if (isDir) {
                legacyRecursiveWalk(child, count);
            }
        }
    }
}
