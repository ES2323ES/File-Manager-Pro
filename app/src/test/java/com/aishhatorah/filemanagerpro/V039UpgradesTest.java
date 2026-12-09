package com.aishhatorah.filemanagerpro;

import android.graphics.Bitmap;

import androidx.media3.common.PlaybackException;

import com.aishhatorah.filemanagerpro.viewer.VideoViewerController;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class V039UpgradesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void semverSupportsFourDigitsThreeDigitsAnd039() {
        assertEquals(0, UpdateChecker.compareSemver("0.3.8.6", "0.3.86"));
        assertEquals(0, UpdateChecker.compareSemver("0.3.8.5", "0.3.85"));
        assertTrue(UpdateChecker.compareSemver("0.3.87", "0.3.86") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.87", "0.3.8.6") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.9", "0.3.87") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.9", "0.3.86") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.9", "0.3.8.6") > 0);
        assertTrue(UpdateChecker.compareSemver("0.3.9", "0.3.85") > 0);
    }

    @Test
    public void updaterSkipsKosherApksAndSelectsRegularByAbi() {
        List<String> assets = Arrays.asList(
                "File-Manager-Pro.apk",
                "File-Manager-Pro-v0.3.9.apk",
                "File-Manager-Pro-v0.3.9-armeabi-v7a.apk",
                "File-Manager-Pro-v0.3.9-kosher.apk",
                "File-Manager-Pro-v0.3.9-kosher-armeabi-v7a.apk",
                "File-Manager-Pro-v0.3.9-Source.zip",
                "SHA256SUMS"
        );
        assertEquals("File-Manager-Pro-v0.3.9.apk",
                UpdateChecker.selectPreferredApkAssetName(assets, "0.3.9", new String[]{"arm64-v8a", "armeabi-v7a"}));
        assertEquals("File-Manager-Pro-v0.3.9-armeabi-v7a.apk",
                UpdateChecker.selectPreferredApkAssetName(assets, "0.3.9", new String[]{"armeabi-v7a"}));

        List<String> kosherOnly = Arrays.asList(
                "File-Manager-Pro-v0.3.9-kosher.apk",
                "File-Manager-Pro-v0.3.9-kosher-armeabi-v7a.apk"
        );
        assertNull(UpdateChecker.selectPreferredApkAssetName(kosherOnly, "0.3.9", new String[]{"arm64-v8a"}));
    }

    @Test
    public void apkVerifierRequiresExactAssetHashAndRejectsMissingOrFallback() {
        String shaArm64 = "1111111111111111111111111111111111111111111111111111111111111111";
        String shaOther = "2222222222222222222222222222222222222222222222222222222222222222";
        String sums = shaOther + "  File-Manager-Pro-v0.3.9-armeabi-v7a.apk\n";

        // No single-APK fallback when requested asset name does not appear in SHA256SUMS
        assertNull(ApkSecurityVerifier.parseExpectedSha256(sums, "File-Manager-Pro-v0.3.9.apk"));
        assertNull(ApkSecurityVerifier.parseExpectedSha256("", "File-Manager-Pro-v0.3.9.apk"));
        assertNull(ApkSecurityVerifier.parseExpectedSha256(null, "File-Manager-Pro-v0.3.9.apk"));

        String fullSums = sums + shaArm64 + "  File-Manager-Pro-v0.3.9.apk\n";
        assertEquals(shaArm64, ApkSecurityVerifier.parseExpectedSha256(fullSums, "File-Manager-Pro-v0.3.9.apk"));
    }

    @Test
    public void gitHubTrustAllowlistIsStrictAndClosed() {
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("github.com"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("api.github.com"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("objects.githubusercontent.com"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("release-assets.githubusercontent.com"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("raw.githubusercontent.com"));

        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("gist.github.com"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("user.githubusercontent.com"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("evilgithub.com"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("api.github.com.attacker.test"));

        assertTrue(GitHubTrustHelper.isAllowedInitialRepoUrl(
                "https://api.github.com/repos/ES2323ES/File-Manager-Pro/releases/latest"));
        assertTrue(GitHubTrustHelper.isAllowedInitialRepoUrl(
                "https://github.com/ES2323ES/File-Manager-Pro/releases"));
        assertFalse(GitHubTrustHelper.isAllowedInitialRepoUrl(
                "https://github.com/otheruser/File-Manager-Pro/releases"));
        assertFalse(GitHubTrustHelper.isAllowedInitialRepoUrl(
                "https://gist.github.com/ES2323ES/File-Manager-Pro/releases"));
        assertFalse(GitHubTrustHelper.isAllowedInitialRepoUrl(
                "http://api.github.com/repos/ES2323ES/File-Manager-Pro/releases/latest"));
    }

    @Test
    public void typeScriptSourceIsClassifiedAsCodeWhileValidMpegTsStreamIsVideo() throws Exception {
        File tsCode = tmp.newFile("app_component.ts");
        try (FileOutputStream fos = new FileOutputStream(tsCode)) {
            fos.write("export interface VideoMeta { title: string; duration: number; }\n".getBytes(StandardCharsets.UTF_8));
        }
        assertFalse(MediaFormatHelper.isVideoFile(tsCode));

        File realTs = tmp.newFile("broadcast.ts");
        byte[] packets = new byte[188 * 5];
        for (int i = 0; i < 5; i++) {
            packets[i * 188] = 0x47;
            packets[i * 188 + 1] = 0x40;
            packets[i * 188 + 2] = 0x00;
            packets[i * 188 + 3] = 0x10;
        }
        try (FileOutputStream fos = new FileOutputStream(realTs)) {
            fos.write(packets);
        }
        assertTrue(MediaFormatHelper.isVideoFile(realTs));

        assertTrue(MediaFormatHelper.isVideoFile("camcorder.mts"));
        assertTrue(MediaFormatHelper.isVideoFile("bluray.m2ts"));
    }

    @Test
    public void imageExportPreservesOriginalFormatAndNameWithoutForcedEditedSuffix() {
        ProImageEditorActivity.ExportSpec pngSpec = ProImageEditorActivity.resolveExportSpec("logo_alpha.png");
        assertEquals("logo_alpha.png", pngSpec.fileName);
        assertEquals(Bitmap.CompressFormat.PNG, pngSpec.compressFormat);
        assertFalse(pngSpec.fileName.contains("_ערוך"));

        ProImageEditorActivity.ExportSpec jpgSpec = ProImageEditorActivity.resolveExportSpec("vacation.JPG");
        assertEquals("vacation.JPG", jpgSpec.fileName);
        assertEquals(Bitmap.CompressFormat.JPEG, jpgSpec.compressFormat);

        ProImageEditorActivity.ExportSpec webpSpec = ProImageEditorActivity.resolveExportSpec("sticker.webp");
        assertEquals("sticker.webp", webpSpec.fileName);
        assertTrue(webpSpec.compressFormat == Bitmap.CompressFormat.WEBP
                || webpSpec.compressFormat == Bitmap.CompressFormat.WEBP_LOSSY);
    }

    @Test
    public void copyVerificationPassesOnIdenticalFileAndFailsOnTruncatedOrCorruptFile() throws Exception {
        File src = tmp.newFile("source.bin");
        byte[] payload = "FileManagerProVerificationPayload12345".getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream fos = new FileOutputStream(src)) {
            fos.write(payload);
        }

        File goodDst = tmp.newFile("good_dst.bin");
        try (FileOutputStream fos = new FileOutputStream(goodDst)) {
            fos.write(payload);
        }
        StorageUtils.verifyCopiedFileOrThrow(src, goodDst);

        File truncatedDst = tmp.newFile("truncated_dst.bin");
        try (FileOutputStream fos = new FileOutputStream(truncatedDst)) {
            fos.write(payload, 0, payload.length - 4);
        }
        try {
            StorageUtils.verifyCopiedFileOrThrow(src, truncatedDst);
            fail("Expected CopyVerificationException for truncated destination");
        } catch (StorageUtils.CopyVerificationException expected) {
            assertTrue(expected.getMessage().contains("size mismatch"));
        }

        File corruptedDst = tmp.newFile("corrupt_dst.bin");
        byte[] altered = payload.clone();
        altered[5] ^= 0x55;
        try (FileOutputStream fos = new FileOutputStream(corruptedDst)) {
            fos.write(altered);
        }
        try {
            StorageUtils.verifyCopiedFileOrThrow(src, corruptedDst);
            fail("Expected CopyVerificationException for hash mismatch");
        } catch (StorageUtils.CopyVerificationException expected) {
            assertTrue(expected.getMessage().contains("SHA-256"));
        }
    }

    @Test
    public void externalRouterRejectsPrivateAppDirsAndAllowsExternalStorageRoots() {
        String extOpen = "/data/user/0/com.aishhatorah.filemanagerpro/cache/external_open";
        List<String> forbidden = Arrays.asList(
                "/data/user/0/com.aishhatorah.filemanagerpro",
                "/data/user/0/com.aishhatorah.filemanagerpro/shared_prefs",
                "/data/user/0/com.aishhatorah.filemanagerpro/databases",
                "/data/user/0/com.aishhatorah.filemanagerpro/cache"
        );
        List<String> allowed = Arrays.asList("/storage/emulated/0", "/sdcard");

        assertFalse(ExternalFileRouterActivity.isAllowedExternalFilePath(
                "/data/user/0/com.aishhatorah.filemanagerpro/shared_prefs/prefs.xml", extOpen, forbidden, allowed));
        assertFalse(ExternalFileRouterActivity.isAllowedExternalFilePath(
                "/data/user/0/com.aishhatorah.filemanagerpro/databases/file_index.db", extOpen, forbidden, allowed));
        assertFalse(ExternalFileRouterActivity.isAllowedExternalFilePath(
                "/etc/hosts", extOpen, forbidden, allowed));

        assertTrue(ExternalFileRouterActivity.isAllowedExternalFilePath(
                "/storage/emulated/0/Download/song.mp3", extOpen, forbidden, allowed));
        assertTrue(ExternalFileRouterActivity.isAllowedExternalFilePath(
                extOpen + "/session_1/doc.pdf", extOpen, forbidden, allowed));
    }

    @Test
    public void exoAudioAndCodecErrorClassificationUsesErrorCode() {
        assertTrue(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED));
        assertTrue(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED));
        assertTrue(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED));

        assertFalse(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND));
        assertFalse(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED));
    }

    @Test
    public void audioFallbackTitleStripsExtensionWithoutBreakingDots() {
        assertEquals("01. נגינת החיים", AudioPlayerManager.resolveFallbackTitle("01. נגינת החיים.mp3"));
        assertEquals("README", AudioPlayerManager.resolveFallbackTitle("README"));
        assertEquals(".nomedia", AudioPlayerManager.resolveFallbackTitle(".nomedia"));
        assertEquals("שיר_עברי", AudioPlayerManager.stripExtension("שיר_עברי.flac"));
    }

    @Test
    public void appLoggerDailyRetentionDeletesFilesOlderThanThreeDaysOnly() throws Exception {
        File logsDir = tmp.newFolder("daily_logs");
        long now = 1_780_000_000_000L;
        File oldFile = new File(logsDir, "log_2025-01-01.jsonl");
        File freshFile = new File(logsDir, "log_2025-01-05.jsonl");
        try (FileOutputStream fos = new FileOutputStream(oldFile)) {
            fos.write("{}\n".getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream fos = new FileOutputStream(freshFile)) {
            fos.write("{}\n".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(oldFile.setLastModified(now - (4L * 24L * 3600L * 1000L)));
        assertTrue(freshFile.setLastModified(now - (1L * 24L * 3600L * 1000L)));

        AppLogger.cleanupOldLogs(logsDir, now);
        assertFalse(oldFile.exists());
        assertTrue(freshFile.exists());
    }

    @Test
    public void buildConfigVersionMatchesV039AndKosherFlagIsConsistent() {
        assertEquals("0.3.9", BuildConfig.VERSION_NAME);
        assertEquals(46, BuildConfig.VERSION_CODE);
        if (BuildConfig.KOSHER) {
            assertEquals("com.aishhatorah.filemanagerpro.kosher", BuildConfig.APPLICATION_ID);
        } else {
            assertEquals("com.aishhatorah.filemanagerpro", BuildConfig.APPLICATION_ID);
        }
        // Check unused-import warning prevention with Arrays/Collections
        assertTrue(Collections.singletonList("ok").size() == 1);
    }
}
