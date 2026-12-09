package com.aishhatorah.filemanagerpro;

import android.media.MediaDataSource;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * מנוע נירמול זרם MPEG-TS לקבצי וידאו .mts / .m2ts (פורמט BDAV/AVCHD של 192 בתים לפאקט),
 * זרמי DVB 204-byte, וכן לקבצי .ts עם היסט פתיחה לא מיושר:
 * ממפה בזמן אמת (Zero-Copy, ללא קובץ זמני) לזרם תקני של 188 בתים, כולל התאוששות מסנכרון
 * וחילוץ ישיר של משך הווידאו מתוך חותמות הזמן PCR / PTS.
 */
public final class MpegTsNormalizer {

    public static final int TS_PACKET_SIZE = 188;
    public static final int BDAV_PACKET_SIZE = 192;
    public static final int TS_FEC_PACKET_SIZE = 204;
    private static final byte TS_SYNC_BYTE = 0x47;
    private static final int PROBE_BUFFER_BYTES = 262144;
    private static final int REQUIRED_CONSECUTIVE_SYNC = 6;
    private static final long MAX_PTS_PCR_SCAN_BYTES = 1024L * 1024L;
    private static final long PTS_WRAP_MODULO = 1L << 33;

    private static final Map<String, TsFormatInfo> FORMAT_CACHE =
            new LinkedHashMap<String, TsFormatInfo>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, TsFormatInfo> eldest) {
                    return size() > 16;
                }
            };

    private MpegTsNormalizer() {
    }

    public static boolean isLikelyMpegTsName(String fileName) {
        if (fileName == null) return false;
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".mts")
                || lower.endsWith(".m2ts")
                || lower.endsWith(".ts")
                || lower.endsWith(".m2t")
                || lower.endsWith(".tsv")
                || lower.endsWith(".tsa");
    }

    public static final class TsFormatInfo {
        public final int packetStride;
        public final int syncOffset;
        public final long physicalLength;
        public final long packetCount;

        public TsFormatInfo(int packetStride, int syncOffset, long physicalLength) {
            this.packetStride = packetStride;
            this.syncOffset = syncOffset;
            this.physicalLength = Math.max(0L, physicalLength);
            if (packetStride > 0 && this.physicalLength >= syncOffset + TS_PACKET_SIZE) {
                long remainingAfterSync = this.physicalLength - syncOffset;
                this.packetCount = 1L + (remainingAfterSync - TS_PACKET_SIZE) / packetStride;
            } else {
                this.packetCount = 0L;
            }
        }

        public boolean needsNormalization() {
            return packetCount > 0L
                    && (packetStride == BDAV_PACKET_SIZE
                    || packetStride == TS_FEC_PACKET_SIZE
                    || (packetStride == TS_PACKET_SIZE && syncOffset > 0));
        }

        public long getVirtualLength() {
            return packetCount * TS_PACKET_SIZE;
        }
    }

    public static TsFormatInfo getCachedTsLayoutIfPresent(File file) {
        if (file == null) return null;
        String key = file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified();
        synchronized (FORMAT_CACHE) {
            return FORMAT_CACHE.get(key);
        }
    }

    public static TsFormatInfo detectTsLayoutCached(File file) {
        if (file == null || !file.isFile()) {
            return new TsFormatInfo(0, 0, 0L);
        }
        String key = file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified();
        synchronized (FORMAT_CACHE) {
            TsFormatInfo cached = FORMAT_CACHE.get(key);
            if (cached != null) {
                return cached;
            }
        }
        TsFormatInfo detected = detectTsLayout(file);
        synchronized (FORMAT_CACHE) {
            FORMAT_CACHE.put(key, detected);
        }
        return detected;
    }

    public static TsFormatInfo detectTsLayout(File file) {
        if (file == null || !file.isFile()) {
            return new TsFormatInfo(0, 0, 0L);
        }
        long length = file.length();
        if (length < TS_PACKET_SIZE * 3L) {
            return new TsFormatInfo(0, 0, length);
        }
        byte[] probe = new byte[(int) Math.min(PROBE_BUFFER_BYTES, length)];
        try (FileInputStream fis = new FileInputStream(file)) {
            int totalRead = 0;
            while (totalRead < probe.length) {
                int r = fis.read(probe, totalRead, probe.length - totalRead);
                if (r <= 0) break;
                totalRead += r;
            }
            if (totalRead < probe.length) {
                byte[] trimmed = new byte[totalRead];
                System.arraycopy(probe, 0, trimmed, 0, totalRead);
                probe = trimmed;
            }
            return detectTsLayoutFromBytes(probe, length);
        } catch (IOException e) {
            return new TsFormatInfo(0, 0, length);
        }
    }

    public static TsFormatInfo detectTsLayoutFromBytes(byte[] probe, long physicalLength) {
        if (probe == null || probe.length < TS_PACKET_SIZE * 3) {
            return new TsFormatInfo(0, 0, physicalLength);
        }
        int bdavOffset = findSyncOffset(probe, BDAV_PACKET_SIZE);
        if (bdavOffset >= 0) {
            return new TsFormatInfo(BDAV_PACKET_SIZE, bdavOffset, physicalLength);
        }
        int fecOffset = findSyncOffset(probe, TS_FEC_PACKET_SIZE);
        if (fecOffset >= 0) {
            return new TsFormatInfo(TS_FEC_PACKET_SIZE, fecOffset, physicalLength);
        }
        int tsOffset = findSyncOffset(probe, TS_PACKET_SIZE);
        if (tsOffset >= 0) {
            return new TsFormatInfo(TS_PACKET_SIZE, tsOffset, physicalLength);
        }
        return new TsFormatInfo(0, 0, physicalLength);
    }

    private static int findSyncOffset(byte[] buf, int stride) {
        int needed = Math.min(REQUIRED_CONSECUTIVE_SYNC, Math.max(3, (buf.length / stride)));
        int maxStart = buf.length - (needed - 1) * stride - 1;
        if (maxStart < 0) return -1;

        for (int offset = 0; offset <= maxStart; offset++) {
            if (buf[offset] != TS_SYNC_BYTE) continue;
            boolean allMatch = true;
            for (int k = 1; k < needed; k++) {
                if (buf[offset + k * stride] != TS_SYNC_BYTE) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch) {
                return offset;
            }
        }

        // גיבוי אם פאקט אחד בפתיחה משובש: בדיקת רוב מוחלט של 0x47 לאורך החוצץ
        if (buf.length >= stride * 12) {
            int limit = Math.min(stride * 16, buf.length - stride * 8 - 1);
            for (int offset = 0; offset <= limit; offset++) {
                if (buf[offset] != TS_SYNC_BYTE) continue;
                int hits = 0;
                int checks = 0;
                for (int pos = offset; pos < buf.length && checks < 24; pos += stride) {
                    checks++;
                    if (buf[pos] == TS_SYNC_BYTE) hits++;
                }
                if (checks >= 8 && hits * 4 >= checks * 3 && buf[offset + stride] == TS_SYNC_BYTE) {
                    return offset;
                }
            }
        }
        return -1;
    }

    /**
     * חילוץ מהיר של משך הסרטון (במילישניות) ישירות מתוך PCR / PTS של זרם MPEG-TS.
     * משמש כגיבוי מיידי כשאורך הזרם אינו מדווח ע"י ExoPlayer או MediaMetadataRetriever.
     */
    public static long extractTsDurationMs(File file) {
        if (file == null || !file.isFile()) return 0L;
        TsFormatInfo info = detectTsLayoutCached(file);
        if (info.packetStride <= 0 || info.packetCount < 4L) {
            return 0L;
        }
        int stride = info.packetStride;
        long totalPackets = info.packetCount;
        long scanPackets = Math.min(totalPackets, MAX_PTS_PCR_SCAN_BYTES / stride);
        if (scanPackets < 2L) return 0L;

        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            byte[] buf = new byte[(int) (scanPackets * stride)];
            raf.seek(info.syncOffset);
            int headRead = readFullyUpTo(raf, buf, buf.length);
            long[] firstResult = scanFirstTimestamp90k(buf, headRead, stride);
            if (firstResult == null) return 0L;

            long firstTs90k = firstResult[0];
            int targetPid = (int) firstResult[1];
            boolean isPcrMode = firstResult[2] == 1L;

            long tailStartPkt = Math.max(0L, totalPackets - scanPackets);
            long tailPhys = info.syncOffset + tailStartPkt * (long) stride;
            raf.seek(tailPhys);
            int tailRead = readFullyUpTo(raf, buf, buf.length);
            long lastTs90k = scanLastTimestamp90k(buf, tailRead, stride, targetPid, isPcrMode);
            if (lastTs90k < 0L) {
                // ניסיון שני על כל PID שהוא אם PID ספציפי לא הופיע בזנב
                lastTs90k = scanLastTimestamp90k(buf, tailRead, stride, -1, isPcrMode);
            }
            if (lastTs90k >= 0L) {
                long diff90k = lastTs90k - firstTs90k;
                if (diff90k < 0L && firstTs90k > (PTS_WRAP_MODULO * 3L) / 4L && lastTs90k < PTS_WRAP_MODULO / 4L) {
                    diff90k += PTS_WRAP_MODULO;
                }
                if (diff90k > 0L) {
                    long ms = diff90k / 90L;
                    if (ms > 0L && ms <= 48L * 3600L * 1000L) {
                        if (info.getVirtualLength() > 2L * 1024L * 1024L) {
                            double impliedBps = (info.getVirtualLength() * 1000.0) / (double) ms;
                            long sampledMs = estimateDurationByBitrateSamplingMs(raf, info);
                            if (sampledMs > 0L && (impliedBps > 12_000_000.0 || impliedBps < 8_000.0
                                    || Math.abs(sampledMs - ms) > Math.max(sampledMs, ms) * 0.65)) {
                                return sampledMs;
                            }
                        }
                        return ms;
                    }
                }
            }

            // גיבוי עבור קבצים מאוחדים או קבצי מצלמה עם איפוס PCR/PTS באמצע הקובץ:
            // מדידת קצב הנתונים הממוצע מחלונות רציפים וגזירת משך הזמן הכולל
            return estimateDurationByBitrateSamplingMs(raf, info);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long estimateDurationByBitrateSamplingMs(RandomAccessFile raf, TsFormatInfo info) throws IOException {
        int stride = info.packetStride;
        long totalPackets = info.packetCount;
        if (stride <= 0 || totalPackets < 16L) return 0L;

        int winPkts = (int) Math.min(totalPackets, (512L * 1024L) / stride);
        if (winPkts < 8) return 0L;
        byte[] winBuf = new byte[winPkts * stride];

        double[] samplesBps = new double[5];
        int sampleCount = 0;

        for (int w = 0; w < 5; w++) {
            long startPkt = (totalPackets > winPkts)
                    ? ((totalPackets - winPkts) * w) / 4L
                    : 0L;
            raf.seek(info.syncOffset + startPkt * (long) stride);
            int read = readFullyUpTo(raf, winBuf, winBuf.length);
            if (read < stride * 4) continue;

            double bps = measureMonotonicWindowBytesPerSec(winBuf, read, stride);
            if (bps > 10_000.0 && bps < 25_000_000.0) {
                samplesBps[sampleCount++] = bps;
            }
        }
        if (sampleCount == 0) return 0L;

        java.util.Arrays.sort(samplesBps, 0, sampleCount);
        double medianBps = samplesBps[sampleCount / 2];
        long ms = Math.round((info.getVirtualLength() * 1000.0) / medianBps);
        if (ms <= 0L || ms > 48L * 3600L * 1000L) return 0L;
        return ms;
    }

    private static double measureMonotonicWindowBytesPerSec(byte[] buf, int len, int stride) {
        int bestPid = -1;
        long firstTs = -1L;
        int firstPkt = -1;
        long lastTs = -1L;
        int lastPkt = -1;
        boolean usePcr = true;

        int pktIdx = 0;
        for (int pos = 0; pos + TS_PACKET_SIZE <= len; pos += stride, pktIdx++) {
            if (buf[pos] != TS_SYNC_BYTE) continue;
            int pid = ((buf[pos + 1] & 0x1F) << 8) | (buf[pos + 2] & 0xFF);
            long pcr = parsePcr90k(buf, pos);
            if (pcr >= 0L) {
                if (firstTs < 0L) {
                    firstTs = pcr;
                    firstPkt = pktIdx;
                    bestPid = pid;
                    usePcr = true;
                } else if (pid == bestPid && pcr > firstTs) {
                    long delta = pcr - firstTs;
                    if (delta < 90000L * 120L) {
                        lastTs = pcr;
                        lastPkt = pktIdx;
                    }
                }
            }
        }

        if (firstTs < 0L || lastTs <= firstTs || lastPkt <= firstPkt) {
            firstTs = -1L;
            lastTs = -1L;
            bestPid = -1;
            usePcr = false;
            pktIdx = 0;
            for (int pos = 0; pos + TS_PACKET_SIZE <= len; pos += stride, pktIdx++) {
                if (buf[pos] != TS_SYNC_BYTE) continue;
                int pid = ((buf[pos + 1] & 0x1F) << 8) | (buf[pos + 2] & 0xFF);
                long pts = parsePesPts90k(buf, pos);
                if (pts >= 0L) {
                    if (firstTs < 0L) {
                        firstTs = pts;
                        firstPkt = pktIdx;
                        bestPid = pid;
                    } else if (pid == bestPid && pts > firstTs) {
                        long delta = pts - firstTs;
                        if (delta < 90000L * 120L) {
                            lastTs = pts;
                            lastPkt = pktIdx;
                        }
                    }
                }
            }
        }

        if (firstTs < 0L || lastTs <= firstTs || lastPkt <= firstPkt) {
            return -1.0;
        }
        long deltaTicks = lastTs - firstTs;
        if (deltaTicks < 9000L) return -1.0; // דרוש לפחות 0.1 שניה ליציבות
        long deltaBytes = (long) (lastPkt - firstPkt) * TS_PACKET_SIZE;
        return (deltaBytes * 90000.0) / (double) deltaTicks;
    }

    private static int readFullyUpTo(RandomAccessFile raf, byte[] dst, int maxLen) throws IOException {
        int total = 0;
        while (total < maxLen) {
            int r = raf.read(dst, total, maxLen - total);
            if (r <= 0) break;
            total += r;
        }
        return total;
    }

    private static long[] scanFirstTimestamp90k(byte[] buf, int len, int stride) {
        long fallbackPts = -1L;
        int fallbackPid = -1;
        for (int pos = 0; pos + TS_PACKET_SIZE <= len; pos += stride) {
            if (buf[pos] != TS_SYNC_BYTE) continue;
            int pid = ((buf[pos + 1] & 0x1F) << 8) | (buf[pos + 2] & 0xFF);
            long pcr = parsePcr90k(buf, pos);
            if (pcr >= 0L) {
                return new long[]{pcr, pid, 1L};
            }
            if (fallbackPts < 0L) {
                long pts = parsePesPts90k(buf, pos);
                if (pts >= 0L) {
                    fallbackPts = pts;
                    fallbackPid = pid;
                }
            }
        }
        if (fallbackPts >= 0L) {
            return new long[]{fallbackPts, fallbackPid, 0L};
        }
        return null;
    }

    private static long scanLastTimestamp90k(byte[] buf, int len, int stride, int preferredPid, boolean preferPcr) {
        int alignedEnd = ((len - TS_PACKET_SIZE) / stride) * stride;
        long fallbackPts = -1L;
        for (int pos = alignedEnd; pos >= 0; pos -= stride) {
            if (buf[pos] != TS_SYNC_BYTE) continue;
            int pid = ((buf[pos + 1] & 0x1F) << 8) | (buf[pos + 2] & 0xFF);
            if (preferredPid >= 0 && pid != preferredPid) continue;
            if (preferPcr) {
                long pcr = parsePcr90k(buf, pos);
                if (pcr >= 0L) return pcr;
            }
            if (fallbackPts < 0L) {
                long pts = parsePesPts90k(buf, pos);
                if (pts >= 0L) {
                    if (!preferPcr) return pts;
                    fallbackPts = pts;
                }
            }
        }
        return fallbackPts;
    }

    private static long parsePcr90k(byte[] buf, int pktPos) {
        int afc = (buf[pktPos + 3] >> 4) & 0x03;
        if ((afc & 0x02) == 0) return -1L;
        int afLen = buf[pktPos + 4] & 0xFF;
        if (afLen < 7) return -1L;
        int flags = buf[pktPos + 5] & 0xFF;
        if ((flags & 0x10) == 0) return -1L;
        long b0 = buf[pktPos + 6] & 0xFFL;
        long b1 = buf[pktPos + 7] & 0xFFL;
        long b2 = buf[pktPos + 8] & 0xFFL;
        long b3 = buf[pktPos + 9] & 0xFFL;
        long b4 = buf[pktPos + 10] & 0xFFL;
        return (b0 << 25) | (b1 << 17) | (b2 << 9) | (b3 << 1) | (b4 >> 7);
    }

    private static long parsePesPts90k(byte[] buf, int pktPos) {
        boolean pusi = (buf[pktPos + 1] & 0x40) != 0;
        if (!pusi) return -1L;
        int afc = (buf[pktPos + 3] >> 4) & 0x03;
        if ((afc & 0x01) == 0) return -1L;
        int payloadOff = pktPos + 4;
        if ((afc & 0x02) != 0) {
            int afLen = buf[pktPos + 4] & 0xFF;
            payloadOff += 1 + afLen;
        }
        if (payloadOff + 14 > pktPos + TS_PACKET_SIZE) return -1L;
        if (buf[payloadOff] != 0 || buf[payloadOff + 1] != 0 || buf[payloadOff + 2] != 1) return -1L;
        int streamId = buf[payloadOff + 3] & 0xFF;
        if (streamId < 0xBC || streamId == 0xBE || streamId == 0xBF) return -1L;
        int ptsDtsFlags = (buf[payloadOff + 7] >> 6) & 0x03;
        if ((ptsDtsFlags & 0x02) == 0) return -1L;
        int p = payloadOff + 9;
        long p0 = buf[p] & 0xFFL;
        long p1 = buf[p + 1] & 0xFFL;
        long p2 = buf[p + 2] & 0xFFL;
        long p3 = buf[p + 3] & 0xFFL;
        long p4 = buf[p + 4] & 0xFFL;
        return ((p0 & 0x0EL) << 29)
                | ((p1 & 0xFFL) << 22)
                | ((p2 & 0xFEL) << 14)
                | ((p3 & 0xFFL) << 7)
                | ((p4 & 0xFEL) >> 1);
    }

    /**
     * קורא חוצץ מהיר הממפה היסטים וירטואליים של 188 בתים לקבצי .mts / .m2ts של 192 בתים.
     */
    public static final class NormalizedTsStreamReader implements Closeable {
        private static final int CACHE_PACKETS = 2048;

        private final RandomAccessFile raf;
        private final TsFormatInfo info;
        private final byte[] cacheBuf;
        private long cachedStartPacket = -1L;
        private int cachedPacketCount = 0;
        private long lastRafPhysPos = -1L;
        private long cumulativeResyncBytes = 0L;
        private long lastResyncPacket = -1L;
        private boolean closed = false;

        public NormalizedTsStreamReader(File file, TsFormatInfo info) throws IOException {
            if (file == null || info == null || !info.needsNormalization()) {
                throw new IOException("Invalid TS normalization info");
            }
            this.raf = new RandomAccessFile(file, "r");
            this.info = info;
            this.cacheBuf = new byte[CACHE_PACKETS * info.packetStride];
        }

        public long getVirtualLength() {
            return info.getVirtualLength();
        }

        public synchronized int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
            if (closed) throw new IOException("Stream reader already closed");
            if (size <= 0) return 0;
            long virtualLen = info.getVirtualLength();
            if (position < 0L || position >= virtualLen) {
                return -1;
            }
            int totalWanted = (int) Math.min(size, virtualLen - position);
            int totalCopied = 0;
            long curVirt = position;

            while (totalCopied < totalWanted) {
                long pktIdx = curVirt / TS_PACKET_SIZE;
                int inPkt = (int) (curVirt % TS_PACKET_SIZE);

                if (cachedStartPacket < 0L
                        || pktIdx < cachedStartPacket
                        || pktIdx >= cachedStartPacket + cachedPacketCount) {
                    loadCacheWindow(pktIdx);
                    if (cachedPacketCount <= 0) {
                        break;
                    }
                }

                int localPkt = (int) (pktIdx - cachedStartPacket);
                int cacheOffset = localPkt * info.packetStride + inPkt;
                int availInPkt = TS_PACKET_SIZE - inPkt;
                int copyLen = Math.min(availInPkt, totalWanted - totalCopied);
                if (cacheOffset + copyLen > cacheBuf.length) {
                    break;
                }
                System.arraycopy(cacheBuf, cacheOffset, buffer, offset + totalCopied, copyLen);
                totalCopied += copyLen;
                curVirt += copyLen;
            }
            return totalCopied > 0 ? totalCopied : -1;
        }

        private void loadCacheWindow(long startPkt) throws IOException {
            long remainingPackets = info.packetCount - startPkt;
            if (remainingPackets <= 0L) {
                cachedStartPacket = -1L;
                cachedPacketCount = 0;
                return;
            }
            // בחזרה לאחור אל לפני נקודת התיקון האחרונה, מאפסים את היסט הסנכרון לקריאה נקייה
            if (cachedStartPacket >= 0L && startPkt < cachedStartPacket
                    && (lastResyncPacket < 0L || startPkt < lastResyncPacket)) {
                cumulativeResyncBytes = 0L;
                lastResyncPacket = -1L;
            }
            int pktsToRead = (int) Math.min(CACHE_PACKETS, remainingPackets);
            int bytesToRead = (pktsToRead - 1) * info.packetStride + TS_PACKET_SIZE;
            long physOffset = info.syncOffset + cumulativeResyncBytes + startPkt * (long) info.packetStride;

            if (lastRafPhysPos != physOffset) {
                raf.seek(physOffset);
            }
            int readSoFar = 0;
            while (readSoFar < bytesToRead) {
                int r = raf.read(cacheBuf, readSoFar, bytesToRead - readSoFar);
                if (r <= 0) break;
                readSoFar += r;
            }
            lastRafPhysPos = physOffset + readSoFar;
            if (readSoFar < TS_PACKET_SIZE) {
                cachedStartPacket = -1L;
                cachedPacketCount = 0;
                return;
            }

            // התאוששות אוטומטית אם באמצע קובץ מאוחד הוזזו הפאקטים בכמה בתים ושמירת ההיסט להמשך הקריאה
            boolean needsResync = readSoFar >= info.packetStride * 3 + TS_PACKET_SIZE
                    && (cacheBuf[0] != TS_SYNC_BYTE
                        || (cacheBuf[info.packetStride] != TS_SYNC_BYTE
                            && cacheBuf[info.packetStride * 2] != TS_SYNC_BYTE));
            if (needsResync) {
                int resyncShift = -1;
                int searchMax = Math.min(readSoFar - info.packetStride * 2 - TS_PACKET_SIZE, info.packetStride * 6);
                for (int s = 1; s <= searchMax; s++) {
                    if (cacheBuf[s] == TS_SYNC_BYTE
                            && cacheBuf[s + info.packetStride] == TS_SYNC_BYTE
                            && cacheBuf[s + info.packetStride * 2] == TS_SYNC_BYTE) {
                        resyncShift = s;
                        break;
                    }
                }
                if (resyncShift > 0) {
                    cumulativeResyncBytes += resyncShift;
                    lastResyncPacket = startPkt;
                    int shiftedLen = readSoFar - resyncShift;
                    System.arraycopy(cacheBuf, resyncShift, cacheBuf, 0, shiftedLen);
                    readSoFar = shiftedLen;
                }
            }

            cachedStartPacket = startPkt;
            cachedPacketCount = 1 + (readSoFar - TS_PACKET_SIZE) / info.packetStride;
        }

        @Override
        public synchronized void close() throws IOException {
            if (!closed) {
                closed = true;
                raf.close();
            }
        }
    }

    public static final class NormalizedTsMediaDataSource extends MediaDataSource {
        private final NormalizedTsStreamReader reader;

        public NormalizedTsMediaDataSource(File file, TsFormatInfo info) throws IOException {
            this.reader = new NormalizedTsStreamReader(file, info);
        }

        @Override
        public int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
            return reader.readAt(position, buffer, offset, size);
        }

        @Override
        public long getSize() {
            return reader.getVirtualLength();
        }

        @Override
        public void close() throws IOException {
            reader.close();
        }
    }

    /**
     * מגדיר מקור ל-MediaMetadataRetriever תוך טיפול שקוף בקבצי .mts / .m2ts של 192 בתים.
     */
    public static Closeable setMediaMetadataRetrieverSource(MediaMetadataRetriever retriever, File file) throws IOException {
        TsFormatInfo info = detectTsLayoutCached(file);
        if (info.needsNormalization()) {
            NormalizedTsMediaDataSource ds = new NormalizedTsMediaDataSource(file, info);
            retriever.setDataSource(ds);
            return ds;
        }
        retriever.setDataSource(file.getAbsolutePath());
        return null;
    }

    /**
     * מגדיר מקור ל-MediaPlayer תוך טיפול שקוף בקבצי .mts / .m2ts של 192 בתים (כגיבוי).
     */
    public static Closeable setMediaPlayerSource(MediaPlayer player, File file, boolean useFdFallback) throws IOException {
        TsFormatInfo info = detectTsLayoutCached(file);
        if (info.needsNormalization()) {
            NormalizedTsMediaDataSource ds = new NormalizedTsMediaDataSource(file, info);
            player.setDataSource(ds);
            return ds;
        }
        if (useFdFallback) {
            try (FileInputStream fis = new FileInputStream(file)) {
                player.setDataSource(fis.getFD());
            }
        } else {
            player.setDataSource(file.getAbsolutePath());
        }
        return null;
    }

    public static final class TsVideoInfo {
        public final int width;
        public final int height;
        public final float sar;
        public final boolean interlaced;
        public final String codec;

        public TsVideoInfo(int width, int height, float sar, boolean interlaced, String codec) {
            this.width = width;
            this.height = height;
            this.sar = (sar > 0.05f && !Float.isNaN(sar) && !Float.isInfinite(sar)) ? sar : 1.0f;
            this.interlaced = interlaced;
            this.codec = codec;
        }
    }

    private static final Map<String, TsVideoInfo> VIDEO_INFO_CACHE =
            new LinkedHashMap<String, TsVideoInfo>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, TsVideoInfo> eldest) {
                    return size() > 16;
                }
            };

    public static TsVideoInfo probeTsVideoInfoCached(File file) {
        if (file == null || !file.isFile()) return null;
        String key = file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified();
        synchronized (VIDEO_INFO_CACHE) {
            if (VIDEO_INFO_CACHE.containsKey(key)) {
                return VIDEO_INFO_CACHE.get(key);
            }
        }
        TsVideoInfo probed = probeTsVideoInfo(file);
        synchronized (VIDEO_INFO_CACHE) {
            VIDEO_INFO_CACHE.put(key, probed);
        }
        return probed;
    }

    public static TsVideoInfo probeTsVideoInfo(File file) {
        if (file == null || !file.isFile()) return null;
        TsFormatInfo info = detectTsLayoutCached(file);
        if (info.packetStride <= 0 || info.packetCount < 2L) {
            return null;
        }
        int stride = info.packetStride;
        long maxBytes = Math.min(info.physicalLength - info.syncOffset, 1536L * 1024L);
        if (maxBytes < TS_PACKET_SIZE) return null;

        byte[] chunk = new byte[(int) maxBytes];
        int totalRead = 0;
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(info.syncOffset);
            while (totalRead < chunk.length) {
                int r = raf.read(chunk, totalRead, chunk.length - totalRead);
                if (r <= 0) break;
                totalRead += r;
            }
        } catch (Throwable ignored) {
            return null;
        }
        if (totalRead < TS_PACKET_SIZE) return null;

        int pmtPid = -1;
        int videoPid = -1;
        int videoStreamType = 0;

        byte[] esBuf = new byte[128 * 1024];
        int esLen = 0;

        for (int off = 0; off + TS_PACKET_SIZE <= totalRead; off += stride) {
            if (chunk[off] != TS_SYNC_BYTE) continue;
            boolean pusi = (chunk[off + 1] & 0x40) != 0;
            int pid = ((chunk[off + 1] & 0x1F) << 8) | (chunk[off + 2] & 0xFF);
            int afc = (chunk[off + 3] >> 4) & 0x03;
            if (afc == 0 || afc == 2) continue;

            int payloadOff = off + 4;
            if (afc == 3) {
                int afLen = chunk[payloadOff] & 0xFF;
                payloadOff += 1 + afLen;
            }
            int pktEnd = off + TS_PACKET_SIZE;
            if (payloadOff >= pktEnd) continue;

            if (pid == 0x0000 && pmtPid < 0 && pusi) {
                int ptr = chunk[payloadOff] & 0xFF;
                int sec = payloadOff + 1 + ptr;
                if (sec + 12 <= pktEnd && (chunk[sec] & 0xFF) == 0x00) {
                    int secLen = ((chunk[sec + 1] & 0x0F) << 8) | (chunk[sec + 2] & 0xFF);
                    int secEnd = Math.min(pktEnd, sec + 3 + secLen - 4);
                    for (int p = sec + 8; p + 4 <= secEnd; p += 4) {
                        int progNum = ((chunk[p] & 0xFF) << 8) | (chunk[p + 1] & 0xFF);
                        int candidatePid = ((chunk[p + 2] & 0x1F) << 8) | (chunk[p + 3] & 0xFF);
                        if (progNum != 0 && candidatePid > 0) {
                            pmtPid = candidatePid;
                            break;
                        }
                    }
                }
            } else if (pmtPid >= 0 && pid == pmtPid && videoPid < 0 && pusi) {
                int ptr = chunk[payloadOff] & 0xFF;
                int sec = payloadOff + 1 + ptr;
                if (sec + 12 <= pktEnd && (chunk[sec] & 0xFF) == 0x02) {
                    int secLen = ((chunk[sec + 1] & 0x0F) << 8) | (chunk[sec + 2] & 0xFF);
                    int progInfoLen = ((chunk[sec + 10] & 0x0F) << 8) | (chunk[sec + 11] & 0xFF);
                    int pos = sec + 12 + progInfoLen;
                    int secEnd = Math.min(pktEnd, sec + 3 + secLen - 4);
                    while (pos + 5 <= secEnd) {
                        int st = chunk[pos] & 0xFF;
                        int elemPid = ((chunk[pos + 1] & 0x1F) << 8) | (chunk[pos + 2] & 0xFF);
                        int esInfoLen = ((chunk[pos + 3] & 0x0F) << 8) | (chunk[pos + 4] & 0xFF);
                        if (st == 0x1B || st == 0x24 || st == 0x01 || st == 0x02 || st == 0x80) {
                            videoPid = elemPid;
                            videoStreamType = st;
                            break;
                        }
                        pos += 5 + esInfoLen;
                    }
                }
            }

            if (videoPid < 0 && pusi && payloadOff + 9 <= pktEnd
                    && chunk[payloadOff] == 0x00 && chunk[payloadOff + 1] == 0x00
                    && chunk[payloadOff + 2] == 0x01) {
                int sid = chunk[payloadOff + 3] & 0xFF;
                if (sid >= 0xE0 && sid <= 0xEF) {
                    videoPid = pid;
                }
            }

            if (pid == videoPid) {
                int dataStart = payloadOff;
                if (pusi && dataStart + 9 <= pktEnd
                        && chunk[dataStart] == 0x00 && chunk[dataStart + 1] == 0x00
                        && chunk[dataStart + 2] == 0x01) {
                    int pesSid = chunk[dataStart + 3] & 0xFF;
                    if (pesSid >= 0xE0 && pesSid <= 0xEF) {
                        int pesHdrDataLen = chunk[dataStart + 8] & 0xFF;
                        dataStart += 9 + pesHdrDataLen;
                    }
                }
                if (dataStart < pktEnd) {
                    int copy = Math.min(pktEnd - dataStart, esBuf.length - esLen);
                    if (copy > 0) {
                        System.arraycopy(chunk, dataStart, esBuf, esLen, copy);
                        esLen += copy;
                        if (esLen >= 16) {
                            TsVideoInfo parsed = tryParseElementaryStreamVideoInfo(esBuf, esLen, videoStreamType);
                            if (parsed != null) {
                                return parsed;
                            }
                        }
                    }
                    if (esLen >= esBuf.length) {
                        break;
                    }
                }
            }
        }
        return esLen >= 16 ? tryParseElementaryStreamVideoInfo(esBuf, esLen, videoStreamType) : null;
    }

    private static TsVideoInfo tryParseElementaryStreamVideoInfo(byte[] es, int len, int streamType) {
        if (es == null || len < 8) return null;
        int i = 0;
        while (i + 4 < len) {
            if (es[i] == 0 && es[i + 1] == 0 && es[i + 2] == 1) {
                int nalByte = es[i + 3] & 0xFF;
                int start = i + 3;
                int nextStart = findNextStartCode(es, start + 1, len);
                int nalLen = nextStart - start;

                if (streamType == 0x01 || streamType == 0x02 || streamType == 0x80 || nalByte == 0xB3) {
                    if (nalByte == 0xB3 && nalLen >= 8) {
                        return parseMpeg2SequenceHeader(es, start, len);
                    }
                }
                if (streamType == 0x24 || ((streamType == 0) && ((nalByte >> 1) & 0x3F) == 33)) {
                    if (((nalByte >> 1) & 0x3F) == 33 && nalLen >= 8) {
                        TsVideoInfo hevc = parseHevcSps(es, start, nalLen);
                        if (hevc != null) return hevc;
                    }
                }
                if (streamType == 0x1B || streamType == 0) {
                    if ((nalByte & 0x1F) == 7 && nalLen >= 6) {
                        TsVideoInfo avc = parseH264Sps(es, start, nalLen);
                        if (avc != null) return avc;
                    }
                }
                i = nextStart;
            } else {
                i++;
            }
        }
        return null;
    }

    private static int findNextStartCode(byte[] buf, int from, int len) {
        for (int i = from; i + 3 < len; i++) {
            if (buf[i] == 0 && buf[i + 1] == 0 && buf[i + 2] == 1) {
                return (i > from && buf[i - 1] == 0) ? i - 1 : i;
            }
        }
        return len;
    }

    private static byte[] removeEmulationPrevention(byte[] src, int offset, int length) {
        byte[] out = new byte[length];
        int outLen = 0;
        int zeros = 0;
        int end = Math.min(src.length, offset + length);
        for (int i = offset; i < end; i++) {
            int b = src[i] & 0xFF;
            if (zeros >= 2 && b == 0x03) {
                zeros = 0;
                continue;
            }
            out[outLen++] = (byte) b;
            zeros = (b == 0) ? (zeros + 1) : 0;
        }
        if (outLen == out.length) return out;
        byte[] trimmed = new byte[outLen];
        System.arraycopy(out, 0, trimmed, 0, outLen);
        return trimmed;
    }

    private static TsVideoInfo parseH264Sps(byte[] es, int offset, int nalLen) {
        if (nalLen < 5) return null;
        byte[] rbsp = removeEmulationPrevention(es, offset + 1, nalLen - 1);
        if (rbsp.length < 4) return null;
        ExpGolombReader br = new ExpGolombReader(rbsp);
        try {
            int profileIdc = br.readBits(8);
            br.readBits(8); // constraints + reserved
            br.readBits(8); // level_idc
            br.readUE();    // seq_parameter_set_id

            int chromaFormatIdc = 1;
            int separateColourPlaneFlag = 0;
            if (profileIdc == 100 || profileIdc == 110 || profileIdc == 122 || profileIdc == 244
                    || profileIdc == 44 || profileIdc == 83 || profileIdc == 86 || profileIdc == 118
                    || profileIdc == 128 || profileIdc == 138 || profileIdc == 139 || profileIdc == 134
                    || profileIdc == 135) {
                chromaFormatIdc = br.readUE();
                if (chromaFormatIdc == 3) {
                    separateColourPlaneFlag = br.readBit();
                }
                br.readUE(); // bit_depth_luma_minus8
                br.readUE(); // bit_depth_chroma_minus8
                br.readBit(); // qpprime_y_zero_transform_bypass_flag
                if (br.readBit() == 1) { // seq_scaling_matrix_present_flag
                    int count = (chromaFormatIdc != 3) ? 8 : 12;
                    for (int i = 0; i < count; i++) {
                        if (br.readBit() == 1) {
                            int sizeOfList = (i < 6) ? 16 : 64;
                            int lastScale = 8;
                            int nextScale = 8;
                            for (int j = 0; j < sizeOfList; j++) {
                                if (nextScale != 0) {
                                    int delta = br.readSE();
                                    nextScale = (lastScale + delta + 256) & 0xFF;
                                }
                                lastScale = (nextScale == 0) ? lastScale : nextScale;
                            }
                        }
                    }
                }
            }

            br.readUE(); // log2_max_frame_num_minus4
            int picOrderCntType = br.readUE();
            if (picOrderCntType == 0) {
                br.readUE();
            } else if (picOrderCntType == 1) {
                br.readBit();
                br.readSE();
                br.readSE();
                int numRef = br.readUE();
                if (numRef > 256) return null;
                for (int i = 0; i < numRef; i++) {
                    br.readSE();
                }
            }
            br.readUE(); // max_num_ref_frames
            br.readBit(); // gaps_in_frame_num_value_allowed_flag
            int picWidthInMbsMinus1 = br.readUE();
            int picHeightInMapUnitsMinus1 = br.readUE();
            int frameMbsOnlyFlag = br.readBit();
            if (frameMbsOnlyFlag == 0) {
                br.readBit(); // mb_adaptive_frame_field_flag
            }
            br.readBit(); // direct_8x8_inference_flag
            int cropLeft = 0, cropRight = 0, cropTop = 0, cropBottom = 0;
            if (br.readBit() == 1) {
                cropLeft = br.readUE();
                cropRight = br.readUE();
                cropTop = br.readUE();
                cropBottom = br.readUE();
            }

            int subWidthC = (chromaFormatIdc == 1 || chromaFormatIdc == 2) ? 2 : 1;
            int subHeightC = (chromaFormatIdc == 1) ? 2 : 1;
            int cropUnitX = (chromaFormatIdc == 0 || separateColourPlaneFlag == 1) ? 1 : subWidthC;
            int cropUnitY = ((chromaFormatIdc == 0 || separateColourPlaneFlag == 1) ? 1 : subHeightC) * (2 - frameMbsOnlyFlag);

            int width = (picWidthInMbsMinus1 + 1) * 16 - (cropLeft + cropRight) * cropUnitX;
            int height = (2 - frameMbsOnlyFlag) * (picHeightInMapUnitsMinus1 + 1) * 16 - (cropTop + cropBottom) * cropUnitY;
            if (width < 64 || width > 8192 || height < 64 || height > 8192) {
                return null;
            }

            float sar = 1.0f;
            if (br.hasRemainingBits() && br.readBit() == 1) { // vui_parameters_present_flag
                if (br.hasRemainingBits() && br.readBit() == 1) { // aspect_ratio_info_present_flag
                    int idc = br.readBits(8);
                    sar = resolveH264Sar(idc, br);
                }
            }
            return new TsVideoInfo(width, height, sar, frameMbsOnlyFlag == 0, "h264");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static float resolveH264Sar(int idc, ExpGolombReader br) {
        switch (idc) {
            case 2: return 12f / 11f;
            case 3: return 10f / 11f;
            case 4: return 16f / 11f;
            case 5: return 40f / 33f;
            case 6: return 24f / 11f;
            case 7: return 20f / 11f;
            case 8: return 32f / 11f;
            case 9: return 80f / 33f;
            case 10: return 18f / 11f;
            case 11: return 15f / 11f;
            case 12: return 64f / 33f;
            case 13: return 160f / 99f;
            case 14: return 4f / 3f;
            case 15: return 3f / 2f;
            case 16: return 2f;
            case 255:
                int num = br.readBits(16);
                int den = br.readBits(16);
                return (num > 0 && den > 0) ? ((float) num / (float) den) : 1.0f;
            default:
                return 1.0f;
        }
    }

    private static TsVideoInfo parseHevcSps(byte[] es, int offset, int nalLen) {
        if (nalLen < 8) return null;
        byte[] rbsp = removeEmulationPrevention(es, offset + 2, nalLen - 2);
        if (rbsp.length < 6) return null;
        ExpGolombReader br = new ExpGolombReader(rbsp);
        try {
            br.readBits(4); // sps_video_parameter_set_id
            int maxSubLayersMinus1 = br.readBits(3);
            br.readBit(); // sps_temporal_id_nesting_flag
            // profile_tier_level(1, maxSubLayersMinus1)
            br.readBits(2); // general_profile_space
            br.readBit();   // general_tier_flag
            br.readBits(5); // general_profile_idc
            br.readBits(32); // general_profile_compatibility_flag
            br.readBits(48); // constraint flags
            br.readBits(8);  // general_level_idc
            boolean[] subLayerProfilePresent = new boolean[maxSubLayersMinus1];
            boolean[] subLayerLevelPresent = new boolean[maxSubLayersMinus1];
            for (int i = 0; i < maxSubLayersMinus1; i++) {
                subLayerProfilePresent[i] = br.readBit() == 1;
                subLayerLevelPresent[i] = br.readBit() == 1;
            }
            if (maxSubLayersMinus1 > 0) {
                for (int i = maxSubLayersMinus1; i < 8; i++) {
                    br.readBits(2);
                }
            }
            for (int i = 0; i < maxSubLayersMinus1; i++) {
                if (subLayerProfilePresent[i]) br.readBits(88);
                if (subLayerLevelPresent[i]) br.readBits(8);
            }
            br.readUE(); // sps_seq_parameter_set_id
            int chromaFormatIdc = br.readUE();
            int separateColourPlaneFlag = 0;
            if (chromaFormatIdc == 3) {
                separateColourPlaneFlag = br.readBit();
            }
            int width = br.readUE();
            int height = br.readUE();
            if (br.readBit() == 1) { // conformance_window_flag
                int left = br.readUE();
                int right = br.readUE();
                int top = br.readUE();
                int bottom = br.readUE();
                int subWidthC = (chromaFormatIdc == 1 || chromaFormatIdc == 2) ? 2 : 1;
                int subHeightC = (chromaFormatIdc == 1) ? 2 : 1;
                int cropX = (chromaFormatIdc == 0 || separateColourPlaneFlag == 1) ? 1 : subWidthC;
                int cropY = (chromaFormatIdc == 0 || separateColourPlaneFlag == 1) ? 1 : subHeightC;
                width -= (left + right) * cropX;
                height -= (top + bottom) * cropY;
            }
            if (width < 64 || width > 8192 || height < 64 || height > 8192) {
                return null;
            }
            return new TsVideoInfo(width, height, 1.0f, false, "hevc");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static TsVideoInfo parseMpeg2SequenceHeader(byte[] es, int offset, int totalLen) {
        if (offset + 8 > totalLen) return null;
        int w = ((es[offset + 1] & 0xFF) << 4) | ((es[offset + 2] & 0xF0) >> 4);
        int h = ((es[offset + 2] & 0x0F) << 8) | (es[offset + 3] & 0xFF);
        if (w < 64 || w > 8192 || h < 64 || h > 8192) return null;
        int arInfo = (es[offset + 4] & 0xF0) >> 4;
        float dar = 0f;
        if (arInfo == 2) dar = 4f / 3f;
        else if (arInfo == 3) dar = 16f / 9f;
        else if (arInfo == 4) dar = 2.21f;
        float sar = dar > 0f ? (dar * (float) h / (float) w) : 1.0f;

        boolean interlaced = false;
        int scanEnd = Math.min(totalLen, offset + 512);
        for (int i = offset + 8; i + 5 < scanEnd; i++) {
            if (es[i] == 0 && es[i + 1] == 0 && es[i + 2] == 1 && (es[i + 3] & 0xFF) == 0xB5) {
                int extId = (es[i + 4] & 0xF0) >> 4;
                if (extId == 1) {
                    int progressiveSeq = (es[i + 5] >> 3) & 0x01;
                    interlaced = (progressiveSeq == 0);
                    break;
                }
            }
        }
        return new TsVideoInfo(w, h, sar, interlaced, "mpeg2");
    }

    private static final class ExpGolombReader {
        private final byte[] data;
        private int bitPos = 0;

        ExpGolombReader(byte[] data) {
            this.data = data;
        }

        boolean hasRemainingBits() {
            return bitPos < data.length * 8;
        }

        int readBit() {
            if (bitPos >= data.length * 8) {
                throw new IndexOutOfBoundsException("EOF");
            }
            int byteIdx = bitPos >>> 3;
            int bitOffset = 7 - (bitPos & 7);
            bitPos++;
            return (data[byteIdx] >>> bitOffset) & 1;
        }

        int readBits(int n) {
            int val = 0;
            for (int i = 0; i < n; i++) {
                val = (val << 1) | readBit();
            }
            return val;
        }

        int readUE() {
            int leadingZeros = 0;
            while (readBit() == 0) {
                leadingZeros++;
                if (leadingZeros > 30) {
                    throw new IllegalStateException("Invalid UE");
                }
            }
            if (leadingZeros == 0) return 0;
            int suffix = readBits(leadingZeros);
            return ((1 << leadingZeros) - 1) + suffix;
        }

        int readSE() {
            int ue = readUE();
            int sign = ((ue & 1) == 0) ? -1 : 1;
            return sign * ((ue + 1) >>> 1);
        }
    }
}
