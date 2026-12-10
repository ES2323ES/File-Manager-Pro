package com.aishhatorah.filemanagerpro;

import com.aishhatorah.filemanagerpro.viewer.VideoViewerController;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Unit tests for Stage 2 Video UI layout/auto-hide (#9) and Search folders-first sorting (#10).
 */
public class Stage2AndSearchTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void posterRect_fitCenterLandscape16x9OnPortraitScreen() {
        VideoViewerController.PosterRect rect =
                VideoViewerController.computeFitCenterPosterRect(1080, 1920, 1920, 1080, 1.0f, 0);
        assertEquals(0f, rect.left, 0.5f);
        assertEquals(1080f, rect.width, 0.5f);
        assertEquals(607.5f, rect.height, 0.5f);
        assertEquals((1920f - 607.5f) * 0.5f, rect.top, 0.5f);
        assertEquals(0, rect.appliedRotationDegrees);
    }

    @Test
    public void posterRect_fitCenter4x3OnLandscapeScreen() {
        VideoViewerController.PosterRect rect =
                VideoViewerController.computeFitCenterPosterRect(1920, 1080, 1440, 1080, 1.0f, 0);
        assertEquals(1440f, rect.width, 0.5f);
        assertEquals(1080f, rect.height, 0.5f);
        assertEquals(240f, rect.left, 0.5f);
        assertEquals(0f, rect.top, 0.5f);
    }

    @Test
    public void posterRect_anamorphic1440x1080WithSar4x3Fills1080pScreen() {
        float sar = 4f / 3f;
        VideoViewerController.PosterRect rect =
                VideoViewerController.computeFitCenterPosterRect(1920, 1080, 1440, 1080, sar, 0);
        assertEquals(1920f, rect.width, 0.5f);
        assertEquals(1080f, rect.height, 0.5f);
        assertEquals(0f, rect.left, 0.5f);
        assertEquals(0f, rect.top, 0.5f);
    }

    @Test
    public void posterRect_portraitRotated90SwapsDisplayDimensions() {
        VideoViewerController.PosterRect rect =
                VideoViewerController.computeFitCenterPosterRect(1080, 1920, 1920, 1080, 1.0f, 90);
        assertEquals(1080f, rect.width, 0.5f);
        assertEquals(1920f, rect.height, 0.5f);
        assertEquals(0f, rect.left, 0.5f);
        assertEquals(0f, rect.top, 0.5f);
        assertEquals(90, rect.appliedRotationDegrees);
    }

    @Test
    public void autoHideTimer_onlyRunsDuringActiveUnobstructedPlayback() {
        assertTrue(VideoViewerController.shouldScheduleAutoHideTimer(
                false, false, true, false, false, false, 0));

        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                true, false, true, false, false, false, 0));
        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                false, true, true, false, false, false, 0));
        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                false, false, false, false, false, false, 0));
        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                false, false, true, true, false, false, 0));
        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                false, false, true, false, true, false, 0));
        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                false, false, true, false, false, true, 0));
        assertFalse(VideoViewerController.shouldScheduleAutoHideTimer(
                false, false, true, false, false, false, 1));
    }

    @Test
    public void searchCompare_placesDirectoriesStrictlyBeforeFiles() {
        String q = FileIndexDatabase.normalize("report");
        String[] tokens = FileIndexDatabase.tokenize(q);

        // Even when file is an exact match and folder is only a substring match, folder must win.
        int cmp = FileIndexDatabase.compareSearchEntries(
                "monthly_report_archive", true,
                "report", false,
                q, tokens
        );
        assertTrue(cmp < 0);

        int rev = FileIndexDatabase.compareSearchEntries(
                "report", false,
                "monthly_report_archive", true,
                q, tokens
        );
        assertTrue(rev > 0);
    }

    @Test
    public void searchSortAndIncrementalMerge_keepsFoldersFirstAndDeduplicates() throws IOException {
        File fExact = tmp.newFile("דוח.pdf");
        File fAlpha = tmp.newFile("aaa_דוח.txt");
        File dirSub = tmp.newFolder("תיקיית דוח שנתית");
        File dirExact = tmp.newFolder("דוח");

        String normQ = FileIndexDatabase.normalize("דוח");
        String[] tokens = FileIndexDatabase.tokenize(normQ);

        List<File> batch1 = new ArrayList<>(Arrays.asList(fExact, dirSub, fAlpha));
        FileIndexDatabase.sortSearchResultsFoldersFirst(batch1, normQ, tokens);

        assertEquals(dirSub, batch1.get(0));
        assertTrue(batch1.get(1).isFile());
        assertTrue(batch1.get(2).isFile());

        Set<String> seen = new HashSet<>();
        for (File f : batch1) seen.add(f.getAbsolutePath());

        List<File> batch2 = Arrays.asList(dirSub, dirExact, tmp.newFile("דוח_סיכום.docx"));
        FileIndexDatabase.mergeAndSortSearchResults(batch1, batch2, seen, normQ, tokens);

        assertEquals(5, batch1.size());
        assertTrue(batch1.get(0).isDirectory());
        assertTrue(batch1.get(1).isDirectory());
        assertEquals(dirExact, batch1.get(0));
        assertEquals(dirSub, batch1.get(1));
        assertTrue(batch1.get(2).isFile());
        assertTrue(batch1.get(3).isFile());
        assertTrue(batch1.get(4).isFile());
    }
}
