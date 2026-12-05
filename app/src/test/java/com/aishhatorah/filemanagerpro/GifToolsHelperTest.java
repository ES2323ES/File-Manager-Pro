package com.aishhatorah.filemanagerpro;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.Assert.*;

public class GifToolsHelperTest {

    @Test
    public void parseGifFrameTimelineReadsPerFrameDelays() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Minimal GIF89a header without global color table (packed = 0)
        out.write(new byte[]{'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, 0x00, 0, 0});

        // Frame 1 GCE: delay = 50 centis (500ms) = 0x32, 0x00
        out.write(new byte[]{0x21, (byte) 0xF9, 0x04, 0x04, 0x32, 0x00, 0x00, 0x00});
        // Frame 1 Image Descriptor + LZW min code size 2 + 1 data block + terminator
        out.write(new byte[]{0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0x00, 0x02, 0x01, 0x00, 0x00});

        // Frame 2 GCE: delay = 25 centis (250ms) = 0x19, 0x00
        out.write(new byte[]{0x21, (byte) 0xF9, 0x04, 0x04, 0x19, 0x00, 0x00, 0x00});
        // Frame 2 Image Descriptor
        out.write(new byte[]{0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0x00, 0x02, 0x01, 0x00, 0x00});

        // Trailer
        out.write(0x3B);

        List<GifToolsHelper.GifFrameTiming> timeline = GifToolsHelper.parseGifFrameTimeline(out.toByteArray());
        assertEquals(2, timeline.size());
        assertEquals(0L, timeline.get(0).startMs);
        assertEquals(500, timeline.get(0).delayMs);
        assertEquals(500L, timeline.get(1).startMs);
        assertEquals(250, timeline.get(1).delayMs);
    }

    @Test
    public void lzwEncoderCompressesUniformAndRepeatingDataSignificantly() {
        byte[] frame = new byte[100 * 100]; // 10,000 pixels
        for (int y = 0; y < 100; y++) {
            byte color = (byte) (y / 25); // 4 horizontal bands
            for (int x = 0; x < 100; x++) {
                frame[y * 100 + x] = color;
            }
        }
        byte[] encoded = GifToolsHelper.encodeIndexedFrameLzw(frame);
        assertTrue("LZW output should be non-empty", encoded.length > 4);
        assertTrue("LZW should strongly compress repetitive 10,000-pixel frame, got " + encoded.length,
                encoded.length < 1500);
        // First 9-bit code is Clear Code = 256 (0x100) LSB-first -> byte[0] == 0x00, bit 0 of byte[1] == 1
        assertEquals(0x00, encoded[0] & 0xFF);
        assertEquals(0x01, encoded[1] & 0x01);
    }

    @Test
    public void lzwEncoderHandlesEmptyInputCleanly() {
        byte[] encoded = GifToolsHelper.encodeIndexedFrameLzw(new byte[0]);
        // ClearCode (256, 9 bits) + EofCode (257, 9 bits) = 18 bits -> 3 bytes
        assertEquals(3, encoded.length);
    }

    @Test
    public void adaptivePaletteAndDitherRespectBoundsAndTransparency() {
        int w = 16;
        int h = 16;
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x == 0 && y == 0) {
                    pixels[0] = 0x00000000; // Transparent
                } else {
                    int r = (x * 16) & 0xFF;
                    int g = (y * 16) & 0xFF;
                    int b = ((x + y) * 8) & 0xFF;
                    pixels[y * w + x] = (0xFF << 24) | (r << 16) | (g << 8) | b;
                }
            }
        }

        GifToolsHelper.AdaptivePalette palette = GifToolsHelper.buildAdaptivePalette(pixels, w, h);
        assertTrue(palette.hasTransparency);
        assertTrue(palette.colorCount >= 1 && palette.colorCount <= 255);

        byte[] out = new byte[w * h];
        GifToolsHelper.quantizeWithDither(pixels, w, h, palette, out);

        assertEquals(255, out[0] & 0xFF);
        for (int i = 1; i < out.length; i++) {
            int idx = out[i] & 0xFF;
            assertTrue("Opaque pixel index out of palette range: " + idx,
                    idx >= 0 && idx < palette.colorCount);
        }
    }
}

