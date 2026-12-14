package com.aishhatorah.filemanagerpro;

import androidx.media3.common.PlaybackException;

import com.aishhatorah.filemanagerpro.viewer.VideoViewerController;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RegularVideoPlaybackTest {

    @Test
    public void exoAudioAndCodecErrorClassificationUsesErrorCode() {
        assertTrue(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED));
        assertTrue(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED));
        assertTrue(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED));

        assertFalse(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND));
        assertFalse(VideoViewerController.isAudioOrCodecErrorCode(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED));
    }

    @Test
    public void computesHighResMatchedSurfaceBufferSizesWithoutDownscaling() {
        assertArrayEquals(new int[]{1920, 1080},
                VlcMtsPlayerHelper.computeMatchedBufferSize(1440, 1080, 4f / 3f, 1080, 2400));
        assertArrayEquals(new int[]{3840, 2160},
                VlcMtsPlayerHelper.computeMatchedBufferSize(3840, 2160, 1.0f, 1080, 2400));
        assertArrayEquals(new int[]{720, 540},
                VlcMtsPlayerHelper.computeMatchedBufferSize(720, 480, 8f / 9f, 1080, 2400));
    }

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
}
