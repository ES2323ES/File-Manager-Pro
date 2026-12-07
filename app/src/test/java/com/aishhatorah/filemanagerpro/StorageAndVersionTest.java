package com.aishhatorah.filemanagerpro;

import org.junit.Test;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class StorageAndVersionTest {

    @Test
    public void hebrewFirstComparatorOrdersHebrewBeforeLatin() {
        assertTrue(StorageUtils.compareHebrewFirst("אבגד", "abcd") < 0);
        assertTrue(StorageUtils.compareHebrewFirst("abcd", "אבגד") > 0);
        assertTrue(StorageUtils.compareHebrewFirst("אבג", "תשר") < 0);
        assertEquals("1.5 KB", StorageUtils.formatSize(1536));
    }

    @Test
    public void digitsFirstNaturalSortOrdersNumbersAndHebrewCorrectly() {
        assertTrue(StorageUtils.startsWithDigit("01_פרק"));
        assertFalse(StorageUtils.startsWithDigit("אגרת"));
        assertTrue(StorageUtils.compareHebrewFirst("1", "אגרת") < 0);
        assertTrue(StorageUtils.compareHebrewFirst("9_שיר", "א_בראשית") < 0);
        assertTrue(StorageUtils.compareHebrewFirst("2", "10") < 0);
        assertTrue(StorageUtils.compareHebrewFirst("02_הלכות", "10_הלכות") < 0);
        assertTrue(StorageUtils.compareHebrewFirst("10_הלכות", "אגרת") < 0);
        assertTrue(StorageUtils.compareHebrewFirst("אגרת", "notes") < 0);
    }

    @Test
    public void videoFormatsRecognizedConsistently() {
        String[] videoExts = {"clip.mp4", "movie.mkv", "legacy.avi", "stream.ts", "camcorder.mts", "bluray.m2ts", "flash.flv", "win.wmv", "apple.mov", "web.webm", "mobile.3gp"};
        for (String name : videoExts) {
            assertTrue("Expected video format: " + name, MediaFormatHelper.isVideoFile(name));
        }
    }

    @Test
    public void fileScanCacheSnapshotExtractionWorks() {
        StorageUtils.CategoryIndexSnapshot snap = new StorageUtils.CategoryIndexSnapshot();
        File img = new File("/tmp/pic.jpg");
        File vid = new File("/tmp/clip.mkv");
        snap.images.add(img);
        snap.videos.add(vid);

        List<File> imgs = FileScanCache.extractCategoryFiles(snap, FileBrowserActivity.MODE_IMAGES);
        List<File> vids = FileScanCache.extractCategoryFiles(snap, FileBrowserActivity.MODE_VIDEOS);
        assertEquals(1, imgs.size());
        assertEquals(img, imgs.get(0));
        assertEquals(1, vids.size());
        assertEquals(vid, vids.get(0));

        FileScanCache.invalidate();
        assertTrue(FileScanCache.isDirty());
    }

    @Test
    public void versionHelperFormatsOfficialAndComparesSemver() {
        assertEquals("0.3.8.6", UpdateChecker.formatOfficialVer("0.3.8.6"));
        assertTrue(UpdateChecker.compareSemver("0.3.8.6", "0.3.8.5") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.8.5", "0.3.8.4") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.8.6", "0.3.8.1") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.8.6", "0.3.8") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.7", "0.3.6") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.6", "0.3.5") > 0);
        assertEquals(0, UpdateChecker.compareSemver("0.3.8.6", "0.3.8.6"));
        assertTrue(UpdateChecker.compareSemver("0.3.4", "0.3.3") > 0);
    }

    @Test
    public void releaseApkSelectionRespectsDeviceAbiAndSha256Sums() {
        List<String> assets = Arrays.asList(
                "File-Manager-Pro-v0.3.8.6-Source.zip",
                "File-Manager-Pro-v0.3.8.6-armeabi-v7a.apk",
                "File-Manager-Pro-v0.3.8.6.apk",
                "File-Manager-Pro.apk",
                "SHA256SUMS"
        );
        assertEquals("File-Manager-Pro-v0.3.8.6.apk",
                UpdateChecker.selectPreferredApkAssetName(assets, "0.3.8.6", new String[]{"arm64-v8a", "armeabi-v7a"}));
        assertEquals("File-Manager-Pro-v0.3.8.6-armeabi-v7a.apk",
                UpdateChecker.selectPreferredApkAssetName(assets, "0.3.8.6", new String[]{"armeabi-v7a", "armeabi"}));

        String shaArm64 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String shaArm32 = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        String sums = shaArm64 + "  File-Manager-Pro.apk\n"
                + shaArm64 + "  File-Manager-Pro-v0.3.8.6.apk\n"
                + shaArm32 + "  File-Manager-Pro-v0.3.8.6-armeabi-v7a.apk\n";
        assertEquals(shaArm64, ApkSecurityVerifier.parseExpectedSha256(sums, "File-Manager-Pro-v0.3.8.6.apk"));
        assertEquals(shaArm32, ApkSecurityVerifier.parseExpectedSha256(sums, "File-Manager-Pro-v0.3.8.6-armeabi-v7a.apk"));
    }
}
