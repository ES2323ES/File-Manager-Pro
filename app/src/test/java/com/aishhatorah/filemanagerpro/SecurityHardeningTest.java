package com.aishhatorah.filemanagerpro;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.*;

/**
 * בדיקות יחידה להקשחת אבטחה, זהות המאגר והגנות ארכיונים ועדכונים (סעיף 0 + 4.1 + 4.5).
 */
public class SecurityHardeningTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void archiveIsSafeEntryNameAndZipSlipRejectionWork() throws Exception {
        assertFalse(ArchiveUtils.isSafeEntryName(null));
        assertFalse(ArchiveUtils.isSafeEntryName(""));
        assertFalse(ArchiveUtils.isSafeEntryName("   "));
        assertFalse(ArchiveUtils.isSafeEntryName("../evil.txt"));
        assertFalse(ArchiveUtils.isSafeEntryName("nested/../../evil.txt"));
        assertFalse(ArchiveUtils.isSafeEntryName("/etc/passwd"));
        assertFalse(ArchiveUtils.isSafeEntryName("..\\windows\\system32\\cmd.exe"));
        assertTrue(ArchiveUtils.isSafeEntryName("docs/readme.txt"));

        // Synthetic zip containing malicious traversal entry must fail extraction
        File maliciousZip = new File(tmp.getRoot(), "zip_slip.zip");
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(raw)) {
            zos.putNextEntry(new ZipEntry("../escaped.txt"));
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        try (FileOutputStream fos = new FileOutputStream(maliciousZip)) {
            fos.write(raw.toByteArray());
        }
        File outDir = tmp.newFolder("extract_safe_target");
        boolean rejected = false;
        try {
            ArchiveUtils.extractArchive(maliciousZip, outDir, null);
        } catch (IOException | SecurityException ex) {
            rejected = true;
        }
        assertTrue("Zip-Slip entry must be rejected during extraction", rejected);
        assertFalse(new File(tmp.getRoot(), "escaped.txt").exists());
    }

    @Test
    public void archiveBombEntryLimitRejectsExcessiveEntries() throws Exception {
        File manyEntriesZip = new File(tmp.getRoot(), "many_entries.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(manyEntriesZip))) {
            zos.setLevel(0);
            for (int i = 0; i < 20_005; i++) {
                zos.putNextEntry(new ZipEntry("e/" + i + ".txt"));
                zos.closeEntry();
            }
        }
        File outDir = tmp.newFolder("out_bomb_target");
        boolean rejected = false;
        try {
            ArchiveUtils.extractArchive(manyEntriesZip, outDir, null);
        } catch (IOException ex) {
            rejected = true;
        }
        assertTrue("Archive exceeding MAX_EXTRACT_ENTRIES must fail safely", rejected);
    }

    @Test
    public void gitHubHostAllowListBlocksSpoofedDomainsAndInsecureSchemes() {
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("github.com"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("api.github.com"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHost("objects.githubusercontent.com"));

        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("evilgithub.com"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("github.com.evil.io"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHost("api.github.com.evil"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHttpsUrl("http://github.com/ES2323ES/File-Manager-Pro"));
        assertFalse(GitHubTrustHelper.isAllowedGitHubHttpsUrl("http://api.github.com/repos/ES2323ES/File-Manager-Pro/releases"));
        assertTrue(GitHubTrustHelper.isAllowedGitHubHttpsUrl("https://api.github.com/repos/ES2323ES/File-Manager-Pro/releases"));
    }

    @Test
    public void apkSecurityVerifierSha256AndCertDigestsWork() throws Exception {
        File fakeApk = new File(tmp.getRoot(), "File-Manager-Pro-v0.3.88.apk");
        try (FileOutputStream fos = new FileOutputStream(fakeApk)) {
            fos.write("synthetic-apk-payload-0388".getBytes(StandardCharsets.UTF_8));
        }

        String actualHex = ApkSecurityVerifier.computeSha256Hex(fakeApk);
        assertEquals(64, actualHex.length());

        String sums = actualHex + "  File-Manager-Pro-v0.3.88.apk\n";
        assertEquals(actualHex, ApkSecurityVerifier.parseExpectedSha256(sums, "File-Manager-Pro-v0.3.88.apk"));
        assertTrue(ApkSecurityVerifier.verifyFileSha256(fakeApk, actualHex));

        String wrongHex = "0000000000000000000000000000000000000000000000000000000000000000";
        assertFalse(ApkSecurityVerifier.verifyFileSha256(fakeApk, wrongHex));

        assertTrue(ApkSecurityVerifier.verifyCertificateDigestsMatch(
                Arrays.asList("abcd", "1234"),
                Arrays.asList("1234", "abcd")));
        assertFalse(ApkSecurityVerifier.verifyCertificateDigestsMatch(
                Collections.singletonList("abcd"),
                Collections.singletonList("efgh")));
        assertFalse(ApkSecurityVerifier.verifyCertificateDigestsMatch(
                Collections.emptyList(),
                Collections.singletonList("abcd")));
    }

    @Test
    public void filePathsXmlContainsNoRootOrPrivateFilesExposure() throws Exception {
        Path filePaths = Paths.get("src", "main", "res", "xml", "file_paths.xml");
        if (!Files.exists(filePaths)) {
            filePaths = Paths.get("app", "src", "main", "res", "xml", "file_paths.xml");
        }
        assertTrue("file_paths.xml must exist", Files.exists(filePaths));

        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        Document doc = dbf.newDocumentBuilder().parse(filePaths.toFile());
        NodeList rootPaths = doc.getElementsByTagName("root-path");
        NodeList filesPaths = doc.getElementsByTagName("files-path");
        assertEquals("file_paths.xml must never expose <root-path>", 0, rootPaths.getLength());
        assertEquals("file_paths.xml must not expose internal <files-path>", 0, filesPaths.getLength());
        assertTrue(doc.getElementsByTagName("cache-path").getLength() > 0);
    }

    @Test
    public void upstreamRepoFixedAndZeroForkSlugLeftInSources() throws Exception {
        assertEquals("ES2323ES/File-Manager-Pro", PrefsManager.FIXED_GITHUB_REPO);

        Path srcRoot = Files.exists(Paths.get("src", "main"))
                ? Paths.get("src", "main")
                : Paths.get("app", "src", "main");
        assertTrue(Files.exists(srcRoot));
        final String forbiddenForkSlug = ("YS" + "mauas/File-Manager-Pro").toLowerCase();
        final int[] badHits = new int[]{0};
        Files.walk(srcRoot)
                .filter(Files::isRegularFile)
                .filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".xml"))
                .forEach(p -> {
                    try {
                        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8).toLowerCase();
                        if (text.contains(forbiddenForkSlug)) {
                            badHits[0]++;
                        }
                    } catch (IOException ignored) {
                    }
                });
        assertEquals("Old fork repo slug must not appear in src/main sources or resources", 0, badHits[0]);
    }

    @Test
    public void formatBidiRtlTextHandlesTildeAndSpacesWithoutOomOrHang() {
        String[] samples = {
                "~12.3 MB",
                "משקל משוער: ~12.3 MB (מקורי 45.0 MB) • ייצוא מהיר",
                "משקל מקורי: 45.0 MB  •  ייצוא מהיר ללא דחיסה (~12.3 MB)",
                "משקל מקורי: 45.0 MB  •  אחרי הפחתה: ~12.3 MB (חיסכון 73%)",
                "~.",
                "~",
                "(    abc)",
                "קובץ (~0%)"
        };
        for (String sample : samples) {
            String formatted = ThemeHelper.formatBidiRtlText(sample);
            assertNotNull(formatted);
            assertTrue(formatted.length() <= sample.length() + 32);
            assertEquals(formatted, ThemeHelper.formatBidiRtlText(formatted));
        }
    }

    @Test
    public void categoryDefaultLinearViewMatchesDocumentsAndMediaSpecs() {
        assertTrue(PrefsManager.isDefaultLinearCategoryMode(FileBrowserActivity.MODE_DOCUMENTS));
        assertFalse(PrefsManager.isDefaultLinearCategoryMode(FileBrowserActivity.MODE_IMAGES));
        assertFalse(PrefsManager.isDefaultLinearCategoryMode(FileBrowserActivity.MODE_VIDEOS));
        assertFalse(PrefsManager.isDefaultLinearCategoryMode(FileBrowserActivity.MODE_AUDIO));
    }
}
