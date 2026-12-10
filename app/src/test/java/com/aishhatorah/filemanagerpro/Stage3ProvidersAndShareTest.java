package com.aishhatorah.filemanagerpro;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Unit tests for Stage 3 (#12 ShareReceiverActivity + AppDocumentsProvider, #13 USB root mapping).
 */
public class Stage3ProvidersAndShareTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void shareSanitizeFileName_stripsTraversalControlCharsAndAddsMimeExtension() {
        assertEquals("safe_name.pdf",
                ShareReceiverActivity.sanitizeSharedFileName("../../etc/safe:name.pdf", "application/pdf", "fallback"));
        assertEquals("fallback.jpg",
                ShareReceiverActivity.sanitizeSharedFileName("../\\..*\u0007", "image/jpeg", "fallback"));
        String longName = "a".repeat(220) + ".mp3";
        String sanitizedLong = ShareReceiverActivity.sanitizeSharedFileName(longName, "audio/mpeg", "fallback");
        assertTrue(sanitizedLong.length() <= 180);
        assertTrue(sanitizedLong.endsWith(".mp3"));
    }

    @Test
    public void documentsProvider_encodesDecodesAndRejectsTraversalAndPrivateDirs() throws IOException {
        File storageRoot = tmp.newFolder("internal_root");
        File docsDir = new File(storageRoot, "Documents");
        assertTrue(docsDir.mkdirs());
        File sampleFile = new File(docsDir, "report.pdf");
        assertTrue(sampleFile.createNewFile());

        File forbiddenPrivate = tmp.newFolder("app_private");
        File secretFile = new File(forbiddenPrivate, "secret.db");
        assertTrue(secretFile.createNewFile());

        File androidData = new File(storageRoot, "Android/data/com.example");
        assertTrue(androidData.mkdirs());
        File androidDataFile = new File(androidData, "cache.bin");
        assertTrue(androidDataFile.createNewFile());

        String encoded = AppDocumentsProvider.encodeDocumentId(sampleFile);
        assertTrue(encoded.startsWith(AppDocumentsProvider.DOC_ID_PREFIX));
        assertEquals(sampleFile.getCanonicalPath(), AppDocumentsProvider.decodeDocumentId(encoded));

        List<File> allowed = Collections.singletonList(storageRoot);
        List<File> forbidden = Collections.singletonList(forbiddenPrivate);

        File resolved = AppDocumentsProvider.resolveAuthorizedFile(encoded, allowed, forbidden);
        assertNotNull(resolved);
        assertEquals(sampleFile.getCanonicalPath(), resolved.getCanonicalPath());

        // Reject .. traversal and backslash
        assertNull(AppDocumentsProvider.decodeDocumentId("doc:/tmp/../etc/passwd"));
        assertNull(AppDocumentsProvider.decodeDocumentId("doc:\\windows\\win.ini"));
        assertNull(AppDocumentsProvider.resolveAuthorizedFile(
                sampleFile.getAbsolutePath() + "/../../app_private/secret.db", allowed, forbidden));

        // Reject private dir & Android/data & trash
        assertNull(AppDocumentsProvider.resolveAuthorizedFile(
                AppDocumentsProvider.DOC_ID_PREFIX + secretFile.getCanonicalPath(), allowed, forbidden));
        assertNull(AppDocumentsProvider.resolveAuthorizedFile(
                AppDocumentsProvider.DOC_ID_PREFIX + androidDataFile.getCanonicalPath(), allowed, forbidden));

        // Reject escaping symlink if filesystem supports symlinks
        File link = new File(docsDir, "escape_link.db");
        try {
            Files.createSymbolicLink(link.toPath(), secretFile.toPath());
            assertNull(AppDocumentsProvider.resolveAuthorizedFile(
                    AppDocumentsProvider.DOC_ID_PREFIX + link.getAbsolutePath(), allowed, forbidden));
        } catch (UnsupportedOperationException | IOException ignored) {
        }
    }

    @Test
    public void documentsProvider_kosherHidesVideoFilesWhileAllowingOtherMedia() {
        assertFalse(AppDocumentsProvider.shouldExposeDocument("movie.mp4", false, true));
        assertFalse(AppDocumentsProvider.shouldExposeDocument("clip.mts", false, true));
        assertTrue(AppDocumentsProvider.shouldExposeDocument("movie.mp4", false, false));
        assertTrue(AppDocumentsProvider.shouldExposeDocument("song.mp3", false, true));
        assertTrue(AppDocumentsProvider.shouldExposeDocument("photo.jpg", false, true));
        assertTrue(AppDocumentsProvider.shouldExposeDocument("VideosFolder", true, true));
        assertFalse(AppDocumentsProvider.shouldExposeDocument(".FileManagerPro_Trash", true, false));
    }

    @Test
    public void usbRootIdMapping_resolvesPrimarySdAndUsbVolumes() throws IOException {
        File internal = tmp.newFolder("emulated_0");
        File sd = tmp.newFolder("1234-5678");
        File usb1 = tmp.newFolder("A1B2-C3D4");
        File usb2 = tmp.newFolder("FEED-BEEF");
        List<File> usbRoots = Arrays.asList(usb1, usb2);

        assertEquals("A1B2-C3D4", FileBrowserActivity.extractDocumentRootIdFromPath("/root/A1B2-C3D4"));
        assertEquals("primary", FileBrowserActivity.extractDocumentRootIdFromPath("/tree/primary:Download"));
        assertEquals("1234-5678", FileBrowserActivity.extractDocumentRootIdFromPath("/document/1234-5678:Music"));
        assertNull(FileBrowserActivity.extractDocumentRootIdFromPath("/unknown/path"));

        assertEquals(internal,
                FileBrowserActivity.resolveStorageVolumeByDocumentRootId("primary", internal, sd, usbRoots));
        assertEquals(sd,
                FileBrowserActivity.resolveStorageVolumeByDocumentRootId("1234-5678", internal, sd, usbRoots));
        assertEquals(usb1,
                FileBrowserActivity.resolveStorageVolumeByDocumentRootId("a1b2-c3d4", internal, sd, usbRoots));
        assertEquals(usb2,
                FileBrowserActivity.resolveStorageVolumeByDocumentRootId("FEED-BEEF", internal, sd, usbRoots));
        assertNull(
                FileBrowserActivity.resolveStorageVolumeByDocumentRootId("MISSING-VOL", internal, sd, usbRoots));
    }
}
