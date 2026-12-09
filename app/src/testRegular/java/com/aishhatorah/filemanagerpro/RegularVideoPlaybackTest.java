package com.aishhatorah.filemanagerpro;

import androidx.media3.common.PlaybackException;

import com.aishhatorah.filemanagerpro.viewer.VideoViewerController;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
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
}
