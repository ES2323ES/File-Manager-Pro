package com.aishhatorah.filemanagerpro;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MpegTsNormalizerTest {

    @Test
    public void detectsAndUnwraps192ByteBdavMtsPackets() throws Exception {
        int packetCount = 300;
        byte[] rawMts = new byte[packetCount * 192];
        byte[] expectedTs = new byte[packetCount * 188];

        for (int p = 0; p < packetCount; p++) {
            int mtsBase = p * 192;
            int tsBase = p * 188;
            // 4-byte BDAV TP_extra_header
            rawMts[mtsBase] = (byte) (p & 0xFF);
            rawMts[mtsBase + 1] = 0x11;
            rawMts[mtsBase + 2] = 0x22;
            rawMts[mtsBase + 3] = 0x33;
            // 188-byte MPEG-TS packet starting with 0x47
            rawMts[mtsBase + 4] = 0x47;
            expectedTs[tsBase] = 0x47;
            for (int i = 1; i < 188; i++) {
                byte val = (byte) ((p * 31 + i) & 0xFF);
                rawMts[mtsBase + 4 + i] = val;
                expectedTs[tsBase + i] = val;
            }
        }

        MpegTsNormalizer.TsFormatInfo probeInfo = MpegTsNormalizer.detectTsLayoutFromBytes(rawMts, rawMts.length);
        assertEquals(192, probeInfo.packetStride);
        assertEquals(4, probeInfo.syncOffset);
        assertEquals(packetCount, probeInfo.packetCount);
        assertTrue(probeInfo.needsNormalization());
        assertEquals(expectedTs.length, probeInfo.getVirtualLength());

        File tmp = File.createTempFile("test_camcorder_", ".mts");
        tmp.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(rawMts);
        }

        MpegTsNormalizer.TsFormatInfo fileInfo = MpegTsNormalizer.detectTsLayout(tmp);
        assertTrue(fileInfo.needsNormalization());
        assertEquals(expectedTs.length, fileInfo.getVirtualLength());

        byte[] readBack = new byte[expectedTs.length];
        try (MpegTsNormalizer.NormalizedTsStreamReader reader =
                     new MpegTsNormalizer.NormalizedTsStreamReader(tmp, fileInfo)) {
            // Read across packet boundaries with odd chunk sizes
            int pos = 0;
            while (pos < readBack.length) {
                int step = Math.min(333, readBack.length - pos);
                int r = reader.readAt(pos, readBack, pos, step);
                assertTrue(r > 0);
                pos += r;
            }
            assertArrayEquals(expectedTs, readBack);

            // Random-access seek read near the end of stream
            int tailOffset = expectedTs.length - 500;
            byte[] tailBuf = new byte[500];
            int tailRead = reader.readAt(tailOffset, tailBuf, 0, tailBuf.length);
            assertEquals(500, tailRead);
            assertArrayEquals(Arrays.copyOfRange(expectedTs, tailOffset, expectedTs.length), tailBuf);
        }
    }

    @Test
    public void detectsOffset188ByteTsAndRejectsStandardOrMp4() {
        // 188-byte TS with 13 leading garbage bytes
        byte[] offsetTs = new byte[13 + 188 * 10];
        for (int p = 0; p < 10; p++) {
            offsetTs[13 + p * 188] = 0x47;
        }
        MpegTsNormalizer.TsFormatInfo offsetInfo = MpegTsNormalizer.detectTsLayoutFromBytes(offsetTs, offsetTs.length);
        assertEquals(188, offsetInfo.packetStride);
        assertEquals(13, offsetInfo.syncOffset);
        assertEquals(10, offsetInfo.packetCount);
        assertTrue(offsetInfo.needsNormalization());

        // Standard aligned 188-byte TS needs no wrapper
        byte[] standardTs = new byte[188 * 10];
        for (int p = 0; p < 10; p++) {
            standardTs[p * 188] = 0x47;
        }
        MpegTsNormalizer.TsFormatInfo standardInfo = MpegTsNormalizer.detectTsLayoutFromBytes(standardTs, standardTs.length);
        assertEquals(188, standardInfo.packetStride);
        assertEquals(0, standardInfo.syncOffset);
        assertFalse(standardInfo.needsNormalization());

        // MP4 header is not TS
        byte[] mp4 = new byte[1024];
        mp4[4] = 'f';
        mp4[5] = 't';
        mp4[6] = 'y';
        mp4[7] = 'p';
        MpegTsNormalizer.TsFormatInfo mp4Info = MpegTsNormalizer.detectTsLayoutFromBytes(mp4, mp4.length);
        assertEquals(0, mp4Info.packetStride);
        assertFalse(mp4Info.needsNormalization());
    }

    @Test
    public void detectsPaddedBdavMtsBeyond2KbAndExtractsPcrDuration() throws Exception {
        int leadingGarbage = 4096 + 4;
        int packetCount = 40;
        byte[] raw = new byte[leadingGarbage + packetCount * 192];
        for (int p = 0; p < packetCount; p++) {
            int base = leadingGarbage + p * 192;
            raw[base] = 0x47;
            // PID = 0x0100
            raw[base + 1] = 0x01;
            raw[base + 2] = 0x00;
            // adaptation_field_control = 0x02 (adaptation field only), af_len = 7, PCR flag = 0x10
            raw[base + 3] = 0x20;
            raw[base + 4] = 0x07;
            raw[base + 5] = 0x10;
            // Encode PCR base = p * 90_000 (1 second per packet -> 39 seconds total)
            long pcr90k = p * 90_000L;
            raw[base + 6] = (byte) ((pcr90k >> 25) & 0xFF);
            raw[base + 7] = (byte) ((pcr90k >> 17) & 0xFF);
            raw[base + 8] = (byte) ((pcr90k >> 9) & 0xFF);
            raw[base + 9] = (byte) ((pcr90k >> 1) & 0xFF);
            raw[base + 10] = (byte) ((pcr90k & 0x01) << 7);
        }

        File tmp = File.createTempFile("test_padded_pcr_", ".mts");
        tmp.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(raw);
        }

        MpegTsNormalizer.TsFormatInfo info = MpegTsNormalizer.detectTsLayout(tmp);
        assertEquals(192, info.packetStride);
        assertEquals(leadingGarbage, info.syncOffset);
        assertTrue(info.needsNormalization());

        long durationMs = MpegTsNormalizer.extractTsDurationMs(tmp);
        assertEquals((packetCount - 1) * 1000L, durationMs);
    }

    @Test
    public void extractsBitrateDurationWhenPcrResetsMidStream() throws Exception {
        // מדמה קובץ MTS מאוחד שבו השעון מתאפס באמצע הקובץ (0..2s ואז שוב 0..2s)
        // כך ש-lastPcr - firstPcr == 0, והמערכת חייבת לעבור לאמידת קצב נתונים מונוטוני
        int packetCount = 400;
        byte[] raw = new byte[packetCount * 192];
        for (int p = 0; p < packetCount; p++) {
            int base = p * 192;
            raw[base + 4] = 0x47;
            raw[base + 5] = 0x01;
            raw[base + 6] = 0x00;
            raw[base + 7] = 0x20;
            raw[base + 8] = 0x07;
            raw[base + 9] = 0x10;
            int localPkt = (p < 200) ? (200 + p) : (p - 200);
            // 10ms (900 ticks) per packet -> 400 packets = 4000ms (~4 seconds), with tail PCR < head PCR due to reset
            long pcr90k = localPkt * 900L;
            raw[base + 10] = (byte) ((pcr90k >> 25) & 0xFF);
            raw[base + 11] = (byte) ((pcr90k >> 17) & 0xFF);
            raw[base + 12] = (byte) ((pcr90k >> 9) & 0xFF);
            raw[base + 13] = (byte) ((pcr90k >> 1) & 0xFF);
            raw[base + 14] = (byte) ((pcr90k & 0x01) << 7);
        }

        File tmp = File.createTempFile("test_pcr_reset_", ".mts");
        tmp.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(raw);
        }

        long durationMs = MpegTsNormalizer.extractTsDurationMs(tmp);
        assertTrue("Expected ~4000ms bitrate duration, got " + durationMs,
                durationMs >= 3500L && durationMs <= 4500L);
    }

    @Test
    public void probes1440x1080iAvcSpsAndSarFromBdavMts() throws Exception {
        byte[] spsNal = buildTestH264High100Interlaced1440x1080Sar4x3Sps();
        int packetCount = 4;
        byte[] raw = new byte[packetCount * 192];

        // Packet 0: PAT (PID 0x0000) -> Program 1 uses PMT PID 0x0100
        int p0 = 4;
        raw[p0] = 0x47;
        raw[p0 + 1] = 0x40;
        raw[p0 + 2] = 0x00;
        raw[p0 + 3] = 0x10;
        raw[p0 + 4] = 0x00; // pointer_field
        raw[p0 + 5] = 0x00; // table_id = 0x00 (PAT)
        raw[p0 + 6] = (byte) 0xB0;
        raw[p0 + 7] = 0x0D; // section_length = 13
        raw[p0 + 13] = 0x00; // program_number = 1
        raw[p0 + 14] = 0x01;
        raw[p0 + 15] = (byte) 0xE1; // PMT PID = 0x0100
        raw[p0 + 16] = 0x00;

        // Packet 1: PMT (PID 0x0100) -> Video stream_type = 0x1B (H.264), PID = 0x1011
        int p1 = 192 + 4;
        raw[p1] = 0x47;
        raw[p1 + 1] = 0x41;
        raw[p1 + 2] = 0x00;
        raw[p1 + 3] = 0x10;
        raw[p1 + 4] = 0x00; // pointer_field
        raw[p1 + 5] = 0x02; // table_id = 0x02 (PMT)
        raw[p1 + 6] = (byte) 0xB0;
        raw[p1 + 7] = 0x12; // section_length = 18
        raw[p1 + 15] = 0x00; // program_info_length = 0
        raw[p1 + 16] = 0x00;
        raw[p1 + 17] = 0x1B; // stream_type = H.264
        raw[p1 + 18] = (byte) 0xF0; // PID = 0x1011
        raw[p1 + 19] = 0x11;
        raw[p1 + 20] = 0x00; // ES_info_length = 0
        raw[p1 + 21] = 0x00;

        // Packet 2: Video PES (PID 0x1011) containing H.264 SPS NAL
        int p2 = 2 * 192 + 4;
        raw[p2] = 0x47;
        raw[p2 + 1] = 0x50;
        raw[p2 + 2] = 0x11;
        raw[p2 + 3] = 0x10;
        int pesStart = p2 + 4;
        raw[pesStart] = 0x00;
        raw[pesStart + 1] = 0x00;
        raw[pesStart + 2] = 0x01;
        raw[pesStart + 3] = (byte) 0xE0; // video PES
        raw[pesStart + 8] = 0x00; // pes_header_data_length = 0
        int esStart = pesStart + 9;
        // Annex B start code + SPS + trailing start code so findNextStartCode terminates cleanly
        raw[esStart] = 0x00;
        raw[esStart + 1] = 0x00;
        raw[esStart + 2] = 0x00;
        raw[esStart + 3] = 0x01;
        System.arraycopy(spsNal, 0, raw, esStart + 4, spsNal.length);
        int endSc = esStart + 4 + spsNal.length;
        raw[endSc] = 0x00;
        raw[endSc + 1] = 0x00;
        raw[endSc + 2] = 0x01;
        raw[endSc + 3] = 0x68; // PPS

        // Packet 3: Another video packet on same PID
        int p3 = 3 * 192 + 4;
        raw[p3] = 0x47;
        raw[p3 + 1] = 0x10;
        raw[p3 + 2] = 0x11;
        raw[p3 + 3] = 0x11;

        File tmp = File.createTempFile("test_1080i_avc_", ".mts");
        tmp.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(raw);
        }

        MpegTsNormalizer.TsVideoInfo info = MpegTsNormalizer.probeTsVideoInfo(tmp);
        assertTrue("Expected non-null TsVideoInfo", info != null);
        assertEquals(1440, info.width);
        assertEquals(1080, info.height);
        assertTrue(info.interlaced);
        assertEquals("h264", info.codec);
        assertTrue("Expected SAR ~4/3, got " + info.sar, Math.abs(info.sar - (4f / 3f)) < 0.01f);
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

    private static byte[] buildTestH264High100Interlaced1440x1080Sar4x3Sps() {
        BitWriter bw = new BitWriter();
        bw.writeBits(100, 8); // High profile_idc
        bw.writeBits(0, 8);   // constraint flags
        bw.writeBits(40, 8);  // level 4.0
        bw.writeUE(0);        // sps_id
        bw.writeUE(1);        // chroma_format_idc (4:2:0)
        bw.writeUE(0);        // bit_depth_luma_minus8
        bw.writeUE(0);        // bit_depth_chroma_minus8
        bw.writeBit(0);       // qpprime_y_zero_transform_bypass_flag
        bw.writeBit(0);       // seq_scaling_matrix_present_flag
        bw.writeUE(0);        // log2_max_frame_num_minus4
        bw.writeUE(0);        // pic_order_cnt_type
        bw.writeUE(2);        // log2_max_pic_order_cnt_lsb_minus4
        bw.writeUE(2);        // max_num_ref_frames
        bw.writeBit(0);       // gaps_in_frame_num_value_allowed_flag
        bw.writeUE(89);       // pic_width_in_mbs_minus1 -> 90 * 16 = 1440
        bw.writeUE(33);       // pic_height_in_map_units_minus1 -> 34 * 16 * 2 = 1088
        bw.writeBit(0);       // frame_mbs_only_flag = 0 (interlaced)
        bw.writeBit(1);       // mb_adaptive_frame_field_flag
        bw.writeBit(1);       // direct_8x8_inference_flag
        bw.writeBit(1);       // frame_cropping_flag
        bw.writeUE(0);        // crop_left
        bw.writeUE(0);        // crop_right
        bw.writeUE(0);        // crop_top
        bw.writeUE(2);        // crop_bottom = 2 -> 2 * (2 * 2) = 8 pixels -> 1088 - 8 = 1080
        bw.writeBit(1);       // vui_parameters_present_flag
        bw.writeBit(1);       // aspect_ratio_info_present_flag
        bw.writeBits(14, 8);  // aspect_ratio_idc = 14 (4:3 SAR for 1440x1080)
        bw.writeBit(1);       // rbsp stop bit
        byte[] rbsp = bw.toByteArray();

        // Prepend NAL byte 0x67 and escape any 0x000000..0x000003 sequences
        byte[] escaped = new byte[rbsp.length * 2 + 1];
        int outLen = 0;
        escaped[outLen++] = 0x67;
        int zeros = 0;
        for (byte b : rbsp) {
            int ub = b & 0xFF;
            if (zeros >= 2 && ub <= 3) {
                escaped[outLen++] = 0x03;
                zeros = 0;
            }
            escaped[outLen++] = (byte) ub;
            zeros = (ub == 0) ? (zeros + 1) : 0;
        }
        return Arrays.copyOf(escaped, outLen);
    }

    private static final class BitWriter {
        private final byte[] buf = new byte[128];
        private int bitPos = 0;

        void writeBit(int bit) {
            if ((bit & 1) != 0) {
                buf[bitPos >>> 3] |= (1 << (7 - (bitPos & 7)));
            }
            bitPos++;
        }

        void writeBits(int val, int count) {
            for (int i = count - 1; i >= 0; i--) {
                writeBit((val >>> i) & 1);
            }
        }

        void writeUE(int val) {
            int codeNum = val + 1;
            int bits = 32 - Integer.numberOfLeadingZeros(codeNum);
            for (int i = 0; i < bits - 1; i++) {
                writeBit(0);
            }
            writeBits(codeNum, bits);
        }

        byte[] toByteArray() {
            int byteLen = (bitPos + 7) >>> 3;
            return Arrays.copyOf(buf, byteLen);
        }
    }
}
