package com.aishhatorah.filemanagerpro;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class V0386UpgradesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void tokParserReadsZipPackagedManifestAndText() throws Exception {
        File tokFile = tmp.newFile("book.tok");
        String manifestJson = "{\"title\":\"ספר העימוד\",\"author\":\"אש התורה\",\"version\":\"1.0\",\"settings\":{\"fontFamily\":\"FrankRuhlLibre\",\"fontSize\":14,\"rtl\":true}}";
        String textJson = "{\"chapters\":[{\"title\":\"פרק א\",\"paragraphs\":[\"שלום עולם\",\"פסקה שנייה לדוגמה\"]}]}";

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tokFile))) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(manifestJson.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("text.json"));
            zos.write(textJson.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        String rendered = TokDocumentParser.extractReadableText(tokFile);
        assertTrue(rendered.contains("פרטי המסמך והגדרות עימוד"));
        assertTrue(rendered.contains("ספר העימוד"));
        assertTrue(rendered.contains("FrankRuhlLibre"));
        assertTrue(rendered.contains("תוכן המסמך"));
        assertTrue(rendered.contains("פרק א"));
        assertTrue(rendered.contains("פסקה שנייה לדוגמה"));
    }

    @Test
    public void tokParserReadsConcatenatedDualGzipJsonStreams() throws Exception {
        String manifestJson = "{\"software\":\"ImudPro\",\"pageSize\":\"A4\",\"columns\":2}";
        String bodyJson = "{\"pages\":[{\"text\":\"עמוד ראשון\"},{\"text\":\"עמוד שני\"}]}";

        ByteArrayOutputStream combined = new ByteArrayOutputStream();
        try (GZIPOutputStream gz1 = new GZIPOutputStream(combined)) {
            gz1.write(manifestJson.getBytes(StandardCharsets.UTF_8));
        }
        try (GZIPOutputStream gz2 = new GZIPOutputStream(combined)) {
            gz2.write(bodyJson.getBytes(StandardCharsets.UTF_8));
        }

        String rendered = TokDocumentParser.extractReadableTextFromBytes(combined.toByteArray(), "sample.tok");
        assertTrue(rendered.contains("ImudPro"));
        assertTrue(rendered.contains("A4"));
        assertTrue(rendered.contains("--- עמוד 1 ---"));
        assertTrue(rendered.contains("עמוד ראשון"));
        assertTrue(rendered.contains("--- עמוד 2 ---"));
        assertTrue(rendered.contains("עמוד שני"));
    }

    @Test
    public void tokParserHandlesMissingAndEmptyInputs() {
        assertTrue(TokDocumentParser.extractReadableText(null).contains("לא נמצא"));
        assertTrue(TokDocumentParser.extractReadableTextFromBytes(new byte[0], "a.tok").contains("ריק"));
        assertTrue(MediaFormatHelper.isTokDocument("layout.TOK"));
    }

    @Test
    public void countExtractableFilesCountsOnlyFilesAndHandlesMissingOrCorrupt() throws Exception {
        File zipFile = tmp.newFile("six_files.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            zos.putNextEntry(new ZipEntry("folder/"));
            zos.closeEntry();
            for (int i = 1; i <= 6; i++) {
                zos.putNextEntry(new ZipEntry("folder/file_" + i + ".txt"));
                zos.write(("item " + i).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }

        assertEquals(6, ArchiveUtils.countExtractableFiles(zipFile, null));
        assertEquals(0, ArchiveUtils.countExtractableFiles(new File(tmp.getRoot(), "missing.zip"), null));

        File badZip = tmp.newFile("corrupt.zip");
        try (FileOutputStream fos = new FileOutputStream(badZip)) {
            fos.write(new byte[]{1, 2, 3, 4, 5});
        }
        assertEquals(-1, ArchiveUtils.countExtractableFiles(badZip, null));
    }

    @Test
    public void operationCancellationHelpersDetectWrappedAndInterruptedStates() {
        OperationProgressHelper.OperationCancelledException direct =
                new OperationProgressHelper.OperationCancelledException();
        IOException wrapped = new IOException("outer", direct);
        RuntimeException doubleWrapped = new RuntimeException("top", wrapped);

        assertTrue(OperationProgressHelper.isCancellationException(direct));
        assertTrue(OperationProgressHelper.isCancellationException(wrapped));
        assertTrue(OperationProgressHelper.isCancellationException(doubleWrapped));
        assertFalse(OperationProgressHelper.isCancellationException(new IOException("disk full")));

        Thread.currentThread().interrupt();
        try {
            assertTrue(OperationProgressHelper.isCurrentThreadCancelled());
            try {
                OperationProgressHelper.throwIfCancelled();
                fail("Expected OperationCancelledException");
            } catch (IOException expected) {
                assertTrue(OperationProgressHelper.isCancellationException(expected));
            }
        } finally {
            Thread.interrupted();
        }
        assertFalse(OperationProgressHelper.isCurrentThreadCancelled());
    }
}
