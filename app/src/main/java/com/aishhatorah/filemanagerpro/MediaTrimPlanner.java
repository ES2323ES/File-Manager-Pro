package com.aishhatorah.filemanagerpro;

import java.util.Locale;

/**
 * לוגיקת תכנון טווחי חיתוך (Pure Java) עבור חותך הווידאו וחותך האודיו:
 * - נרמול וקיבוע טווח [startMs, endMs] בתוך אורך המדיה
 * - חישוב כוונון עדין (±100ms / פריים)
 * - בחירת נקודת התחלה על בסיס keyframe (SEEK_TO_PREVIOUS_SYNC) בחיתוך מהיר
 * - הסטת חותמות זמן אחידה לכל הערוצים
 * - הערכת גודל קובץ פלט ובדיקת מקום פנוי ותקינות פלט
 */
public final class MediaTrimPlanner {

    public static final long DEFAULT_MIN_SPAN_MS = 500L;
    public static final long DEFAULT_SAFETY_MARGIN_BYTES = 8L * 1024L * 1024L;

    private MediaTrimPlanner() {
    }

    public static final class TrimRange {
        public final long durationMs;
        public final long startMs;
        public final long endMs;

        public TrimRange(long durationMs, long startMs, long endMs) {
            this.durationMs = Math.max(0L, durationMs);
            this.startMs = startMs;
            this.endMs = endMs;
        }

        public long clipDurationMs() {
            return Math.max(0L, endMs - startMs);
        }
    }

    public static TrimRange clampRange(long durationMs, long requestedStartMs, long requestedEndMs, long minSpanMs) {
        long safeMinSpan = Math.max(100L, minSpanMs);
        long safeDuration = Math.max(safeMinSpan, durationMs);
        long start = Math.max(0L, Math.min(safeDuration - safeMinSpan, requestedStartMs));
        long end = Math.max(start + safeMinSpan, Math.min(safeDuration, requestedEndMs));
        if (end - start < safeMinSpan) {
            start = Math.max(0L, end - safeMinSpan);
        }
        return new TrimRange(durationMs, start, end);
    }

    public static TrimRange nudgeStart(long durationMs, long currentStartMs, long currentEndMs,
                                       long deltaMs, long minSpanMs) {
        long safeMinSpan = Math.max(100L, minSpanMs);
        long safeDuration = Math.max(safeMinSpan, durationMs);
        long clampedEnd = Math.max(safeMinSpan, Math.min(safeDuration, currentEndMs));
        long clampedStart = Math.max(0L, Math.min(clampedEnd - safeMinSpan, currentStartMs + deltaMs));
        return new TrimRange(durationMs, clampedStart, clampedEnd);
    }

    public static TrimRange nudgeEnd(long durationMs, long currentStartMs, long currentEndMs,
                                     long deltaMs, long minSpanMs) {
        return clampRange(durationMs, currentStartMs, currentEndMs + deltaMs, minSpanMs);
    }

    /**
     * מציאת זמן ההתחלה בפועל לחיתוך:
     * - במצב מהיר (ללא דחיסה מחדש): מחזיר את ה-keyframe הקרוב ביותר שהוא &lt;= requestedStartUs
     *   (מקביל ל-MediaExtractor.SEEK_TO_PREVIOUS_SYNC), כדי לא להתחיל ב-P/B-frame קפוא או ירוק/שחור.
     * - במצב מדויק (קידוד מחדש): מחזיר את requestedStartUs בדיוק.
     */
    public static long resolveKeyframeStartUs(long requestedStartUs, long[] syncSampleTimesUs, boolean exactMode) {
        long clampedReq = Math.max(0L, requestedStartUs);
        if (exactMode || syncSampleTimesUs == null || syncSampleTimesUs.length == 0) {
            return clampedReq;
        }
        long bestPrevSync = syncSampleTimesUs[0];
        boolean foundPrev = false;
        for (long syncUs : syncSampleTimesUs) {
            if (syncUs <= clampedReq) {
                if (!foundPrev || syncUs > bestPrevSync) {
                    bestPrevSync = syncUs;
                    foundPrev = true;
                }
            }
        }
        return foundPrev ? Math.max(0L, bestPrevSync) : Math.max(0L, syncSampleTimesUs[0]);
    }

    /**
     * הסטת חותמת זמן אחידה לכל הערוצים ביחס לבסיס syncBaseStartUs.
     */
    public static long computeUnifiedRelativePtsUs(long sampleTimeUs, long syncBaseStartUs) {
        return Math.max(0L, sampleTimeUs - Math.max(0L, syncBaseStartUs));
    }

    public static String formatPlaybackTime(long ms) {
        long clamped = Math.max(0L, ms);
        long totalSeconds = clamped / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    public static String formatTimeMs(long ms, boolean showTenths) {
        if (!showTenths) {
            return formatPlaybackTime(ms);
        }
        long clamped = Math.max(0L, ms);
        long totalSeconds = clamped / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        long tenths = (clamped % 1000L) / 100L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d.%d", hours, minutes, seconds, tenths);
        }
        return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths);
    }

    /**
     * פירוק קלט זמן ידני בפורמטים: SS, SS.d, MM:SS, MM:SS.d, HH:MM:SS, HH:MM:SS.d.
     * מחזיר ערך שלילי אם הפורמט אינו תקין.
     */
    public static long parseTimeMs(String raw) {
        if (raw == null) return -1L;
        String clean = raw.trim().replace(',', '.');
        if (clean.isEmpty()) return -1L;
        String[] parts = clean.split(":");
        try {
            if (parts.length == 1) {
                double secs = Double.parseDouble(parts[0]);
                return secs >= 0 ? Math.round(secs * 1000.0) : -1L;
            } else if (parts.length == 2) {
                long mins = Long.parseLong(parts[0]);
                double secs = Double.parseDouble(parts[1]);
                if (mins < 0 || secs < 0 || secs >= 60.0) return -1L;
                return Math.round((mins * 60.0 + secs) * 1000.0);
            } else if (parts.length == 3) {
                long hrs = Long.parseLong(parts[0]);
                long mins = Long.parseLong(parts[1]);
                double secs = Double.parseDouble(parts[2]);
                if (hrs < 0 || mins < 0 || mins >= 60 || secs < 0 || secs >= 60.0) return -1L;
                return Math.round((hrs * 3600.0 + mins * 60.0 + secs) * 1000.0);
            }
        } catch (NumberFormatException ignored) {
            return -1L;
        }
        return -1L;
    }

    public static long estimateOutputBytes(long clipDurationMs, long totalDurationMs, long sourceBytes,
                                           int targetBitrateBps, boolean lossless) {
        long safeClip = Math.max(100L, clipDurationMs);
        if (lossless || targetBitrateBps <= 0) {
            long total = Math.max(safeClip, totalDurationMs);
            if (sourceBytes <= 0L || total <= 0L) {
                return Math.max(1024L, Math.round((safeClip / 1000.0) * 16_000.0));
            }
            double ratio = Math.min(1.0, (double) safeClip / (double) total);
            return Math.max(1024L, Math.round(sourceBytes * ratio));
        }
        long encoded = Math.round((safeClip / 1000.0) * (targetBitrateBps / 8.0) * 1.03);
        return Math.max(2048L, encoded);
    }

    public static boolean hasEnoughStorage(long freeBytes, long requiredBytes, long safetyBufferBytes) {
        if (freeBytes < 0L) return true; // לא ידוע - אל תחסום
        long needed = Math.max(0L, requiredBytes) + Math.max(0L, safetyBufferBytes);
        return freeBytes >= needed;
    }

    public static boolean isMuxerOutputValid(int tracksAdded, int samplesWritten) {
        return tracksAdded > 0 && samplesWritten > 0;
    }
}
