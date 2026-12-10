package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Movie;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Build;
import android.view.Surface;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * מנוע GIF מתקדם ב-Java טהורה עם הזרמה פריים-אחר-פריים (Streaming):
 * - קידוד והזרמה ישירה לדיסק ללא החזקת כל התמונות בזיכרון (מונע OOM)
 * - שליטה מלאה ב-FPS, רוחב (כולל מקורי), כמות צבעים (64/128/256), Dithering וחזרות
 * - פירוק GIF/וידאו לתמונות PNG / JPEG / WebP עם מצבי בחירה (כולם, כל N, טווח, כמות מרבית)
 * - המרת GIF לקובץ MP4 תקני (במהדורה הרגילה בלבד)
 */
public final class GifToolsHelper {

    public static final int SAFE_MAX_GIF_FRAMES = 120;
    public static final int SAFE_MAX_EXTRACT_FRAMES = 300;
    private static final String TAG = "GifToolsHelper";

    public interface GifProgressCallback {
        void onProgress(int done, int total);
    }

    public enum ExtractionSelectionMode {
        ALL,
        EVERY_N,
        RANGE,
        MAX_COUNT;

        public static ExtractionSelectionMode fromOrdinal(int ordinal) {
            ExtractionSelectionMode[] vals = values();
            if (ordinal < 0 || ordinal >= vals.length) return ALL;
            return vals[ordinal];
        }
    }

    public enum ImageOutputFormat {
        PNG(".png"),
        JPEG(".jpg"),
        WEBP(".webp");

        public final String extension;

        ImageOutputFormat(String extension) {
            this.extension = extension;
        }

        public static ImageOutputFormat fromName(String name) {
            if ("JPEG".equalsIgnoreCase(name) || "JPG".equalsIgnoreCase(name)) return JPEG;
            if ("WEBP".equalsIgnoreCase(name)) return WEBP;
            return PNG;
        }
    }

    public static final class CreationOptions {
        public int fps = 10;
        public int maxWidth = 480; // 0 = שמור גודל מקורי
        public int maxColors = 256; // 256 / 128 / 64
        public boolean dither = true;
        public int loopCount = 0; // 0 = אינסוף, -1 = פעם אחת (ללא לולאה), >0 = N חזרות
        public long startMs = 0L;
        public long endMs = -1L; // <= 0 => ברירת מחדל (עד 10 שניות מהתחלה)
        public float speedMultiplier = 1.0f;

        public CreationOptions() {
        }

        public CreationOptions(int fps, int maxWidth, int maxColors, boolean dither, int loopCount) {
            this.fps = clampFps(fps);
            this.maxWidth = maxWidth <= 0 ? 0 : Math.max(32, maxWidth);
            this.maxColors = clampMaxColors(maxColors);
            this.dither = dither;
            this.loopCount = Math.max(-1, Math.min(999, loopCount));
        }
    }

    public static final class ExtractionOptions {
        public ExtractionSelectionMode mode = ExtractionSelectionMode.ALL;
        public int everyN = 2;
        public int rangeStartFrame = 1; // 1-based
        public int rangeEndFrame = SAFE_MAX_EXTRACT_FRAMES; // 1-based
        public int maxCount = 24;
        public ImageOutputFormat format = ImageOutputFormat.PNG;
        public int quality = 95;
        public boolean keepOriginalSize = true;
        public int maxWidth = 1080;
    }

    public static final class GifFrameTiming {
        public final long startMs;
        public final int delayMs;

        public GifFrameTiming(long startMs, int delayMs) {
            this.startMs = startMs;
            this.delayMs = delayMs;
        }
    }

    private static final class DecodedGifFrame {
        final Bitmap bitmap;
        final long startMs;
        final int delayMs;

        DecodedGifFrame(Bitmap bitmap, long startMs, int delayMs) {
            this.bitmap = bitmap;
            this.startMs = startMs;
            this.delayMs = delayMs;
        }
    }

    private GifToolsHelper() {
    }

    public static int clampFps(int fps) {
        return Math.max(1, Math.min(30, fps));
    }

    public static int clampMaxColors(int colors) {
        if (colors == 64 || colors == 128) return colors;
        return 256;
    }

    public static int computeScaledWidth(int origWidth, int maxWidth) {
        if (origWidth <= 0) return 1;
        if (maxWidth <= 0 || origWidth <= maxWidth) return origWidth;
        return maxWidth;
    }

    public static int computeScaledHeight(int origWidth, int origHeight, int maxWidth) {
        if (origWidth <= 0 || origHeight <= 0) return 1;
        int targetW = computeScaledWidth(origWidth, maxWidth);
        if (targetW == origWidth) return origHeight;
        return Math.max(1, Math.round((float) origHeight * targetW / origWidth));
    }

    public static long estimateGifBytes(int width, int height, int frameCount, int maxColors) {
        int safeW = Math.max(16, width);
        int safeH = Math.max(16, height);
        int safeFrames = Math.max(1, frameCount);
        int c = clampMaxColors(maxColors);
        double colorFactor = c == 64 ? 0.56 : (c == 128 ? 0.78 : 1.0);
        // הערכת LZW משוערת לפריים טיפוסי: ~28% מנתוני האינדקס + תקורת פלטה וכותרות
        double perFrame = (safeW * (double) safeH * 0.28 * colorFactor) + 900.0;
        return Math.max(1024L, Math.round(safeFrames * perFrame + 1024.0));
    }

    public static String buildExtractFolderName(String fileNameOrStem, int index) {
        String raw = fileNameOrStem == null ? "" : fileNameOrStem.trim();
        String stem = raw.replaceFirst("\\.[^.]+$", "");
        if (stem.isEmpty()) stem = "frames";
        return String.format(Locale.US, "%s_%03d", stem, Math.max(1, index));
    }

    public static File findUniqueExtractFolder(File parent, String fileNameOrStem) {
        File safeParent = parent != null ? parent : new File(".");
        for (int idx = 1; idx < 9999; idx++) {
            File cand = new File(safeParent, buildExtractFolderName(fileNameOrStem, idx));
            if (!cand.exists()) {
                return cand;
            }
        }
        return StorageUtils.uniqueDestinationFile(safeParent, buildExtractFolderName(fileNameOrStem, 1));
    }

    public static List<Integer> selectFrameIndices(
            int totalFrames,
            ExtractionSelectionMode mode,
            int everyN,
            int rangeStartOneBased,
            int rangeEndOneBased,
            int maxCount,
            int safetyCap
    ) {
        List<Integer> result = new ArrayList<>();
        if (totalFrames <= 0) return result;
        int cap = safetyCap > 0 ? safetyCap : SAFE_MAX_EXTRACT_FRAMES;
        ExtractionSelectionMode effectiveMode = mode != null ? mode : ExtractionSelectionMode.ALL;

        if (effectiveMode == ExtractionSelectionMode.EVERY_N) {
            int step = Math.max(1, everyN);
            for (int i = 0; i < totalFrames && result.size() < cap; i += step) {
                result.add(i);
            }
            if (result.isEmpty()) result.add(0);
            return result;
        }

        if (effectiveMode == ExtractionSelectionMode.RANGE) {
            int startIdx = Math.max(0, Math.min(totalFrames - 1, rangeStartOneBased - 1));
            int endIdx = Math.max(0, Math.min(totalFrames - 1, rangeEndOneBased - 1));
            if (endIdx < startIdx) {
                int tmp = startIdx;
                startIdx = endIdx;
                endIdx = tmp;
            }
            int span = (endIdx - startIdx) + 1;
            if (span <= cap) {
                for (int i = startIdx; i <= endIdx; i++) {
                    result.add(i);
                }
            } else {
                for (int i = 0; i < cap; i++) {
                    int pos = cap == 1
                            ? startIdx
                            : startIdx + (int) Math.round((i * (long) (span - 1)) / (double) (cap - 1));
                    if (result.isEmpty() || result.get(result.size() - 1) != pos) {
                        result.add(pos);
                    }
                }
            }
            return result;
        }

        if (effectiveMode == ExtractionSelectionMode.MAX_COUNT) {
            int target = Math.max(1, Math.min(Math.min(maxCount, cap), totalFrames));
            if (target == 1) {
                result.add(0);
                return result;
            }
            for (int i = 0; i < target; i++) {
                int pos = (int) Math.round((i * (long) (totalFrames - 1)) / (double) (target - 1));
                pos = Math.max(0, Math.min(totalFrames - 1, pos));
                if (result.isEmpty() || result.get(result.size() - 1) != pos) {
                    result.add(pos);
                }
            }
            return result;
        }

        int limit = Math.min(totalFrames, cap);
        for (int i = 0; i < limit; i++) {
            result.add(i);
        }
        return result;
    }

    /**
     * מפרסר תקני ל-GIF87a/GIF89a המחלץ את השהיית כל פריים מתוך ה-Graphic Control Extension (0x21 0xF9).
     */
    public static List<GifFrameTiming> parseGifFrameTimeline(byte[] data) {
        List<GifFrameTiming> timeline = new ArrayList<>();
        if (data == null || data.length < 14) return timeline;
        if (data[0] != 'G' || data[1] != 'I' || data[2] != 'F') return timeline;

        int pos = 10;
        int packed = data[pos++] & 0xFF;
        pos += 2; // bg color + aspect ratio
        if ((packed & 0x80) != 0) {
            int gctSize = 3 * (1 << ((packed & 0x07) + 1));
            pos += gctSize;
        }

        int pendingDelayMs = 100;
        long cursorMs = 0L;

        while (pos < data.length) {
            int blockId = data[pos++] & 0xFF;
            if (blockId == 0x3B) {
                break; // Trailer
            } else if (blockId == 0x21) {
                if (pos >= data.length) break;
                int label = data[pos++] & 0xFF;
                if (label == 0xF9 && pos + 5 < data.length) {
                    int blockSize = data[pos++] & 0xFF;
                    if (blockSize >= 4 && pos + blockSize <= data.length) {
                        int delayCentis = (data[pos + 1] & 0xFF) | ((data[pos + 2] & 0xFF) << 8);
                        pendingDelayMs = delayCentis <= 1 ? 100 : delayCentis * 10;
                    }
                    pos += blockSize;
                    if (pos < data.length && data[pos] == 0) pos++;
                } else {
                    pos = skipGifSubBlocks(data, pos);
                }
            } else if (blockId == 0x2C) {
                if (pos + 9 > data.length) break;
                int imgPacked = data[pos + 8] & 0xFF;
                pos += 9;
                if ((imgPacked & 0x80) != 0) {
                    int lctSize = 3 * (1 << ((imgPacked & 0x07) + 1));
                    pos += lctSize;
                }
                if (pos >= data.length) break;
                pos++; // LZW minimum code size
                pos = skipGifSubBlocks(data, pos);

                timeline.add(new GifFrameTiming(cursorMs, pendingDelayMs));
                cursorMs += pendingDelayMs;
                pendingDelayMs = 100;
            } else {
                break;
            }
        }
        return timeline;
    }

    private static int skipGifSubBlocks(byte[] data, int pos) {
        while (pos < data.length) {
            int subLen = data[pos++] & 0xFF;
            if (subLen == 0) break;
            pos += subLen;
        }
        return Math.min(pos, data.length);
    }

    private static byte[] readFileBytes(File file) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream((int) Math.min(file.length(), 48 * 1024 * 1024L));
        byte[] buf = new byte[16 * 1024];
        try (FileInputStream fis = new FileInputStream(file)) {
            int r;
            while ((r = fis.read(buf)) != -1) {
                OperationProgressHelper.throwIfCancelled();
                baos.write(buf, 0, r);
            }
        }
        return baos.toByteArray();
    }

    private static List<GifFrameTiming> buildSyntheticTimelineIfNeeded(byte[] gifBytes, Movie movie) {
        List<GifFrameTiming> rawTimeline = parseGifFrameTimeline(gifBytes);
        if (!rawTimeline.isEmpty()) return rawTimeline;
        List<GifFrameTiming> fallback = new ArrayList<>();
        int duration = Math.max(100, movie.duration());
        int stepMs = Math.max(40, duration / Math.min(SAFE_MAX_EXTRACT_FRAMES, Math.max(1, duration / 70)));
        for (int t = 0; t < duration && fallback.size() < SAFE_MAX_EXTRACT_FRAMES; t += stepMs) {
            int delay = Math.min(stepMs, Math.max(20, duration - t));
            fallback.add(new GifFrameTiming(t, delay));
        }
        return fallback;
    }

    private static List<DecodedGifFrame> decodeGifTimeline(
            File gifFile,
            int maxFrames,
            int maxWidth,
            boolean preserveTransparency,
            GifProgressCallback cb
    ) throws IOException {
        OperationProgressHelper.throwIfCancelled();
        byte[] gifBytes = readFileBytes(gifFile);
        @SuppressWarnings("deprecation")
        Movie movie = Movie.decodeByteArray(gifBytes, 0, gifBytes.length);
        if (movie == null || movie.width() <= 0 || movie.height() <= 0) {
            throw new IOException("לא ניתן לפענח קובץ GIF");
        }

        List<GifFrameTiming> rawTimeline = parseGifFrameTimeline(gifBytes);
        List<GifFrameTiming> chosenTimeline = new ArrayList<>();

        if (!rawTimeline.isEmpty()) {
            if (rawTimeline.size() <= maxFrames) {
                chosenTimeline.addAll(rawTimeline);
            } else {
                double stride = (double) rawTimeline.size() / (double) maxFrames;
                for (int i = 0; i < maxFrames; i++) {
                    int startIdx = (int) Math.floor(i * stride);
                    int endIdx = Math.min(rawTimeline.size(), (int) Math.floor((i + 1) * stride));
                    if (endIdx <= startIdx) endIdx = Math.min(rawTimeline.size(), startIdx + 1);
                    int mergedDelay = 0;
                    for (int j = startIdx; j < endIdx; j++) {
                        mergedDelay += rawTimeline.get(j).delayMs;
                    }
                    chosenTimeline.add(new GifFrameTiming(rawTimeline.get(startIdx).startMs, Math.max(20, mergedDelay)));
                }
            }
        } else {
            chosenTimeline.addAll(buildSyntheticTimelineIfNeeded(gifBytes, movie));
        }

        int w = computeScaledWidth(movie.width(), maxWidth);
        int h = computeScaledHeight(movie.width(), movie.height(), maxWidth);
        float scale = (float) w / movie.width();

        List<DecodedGifFrame> frames = new ArrayList<>(chosenTimeline.size());
        long movieDuration = Math.max(1, movie.duration());
        int totalSteps = Math.max(1, chosenTimeline.size());
        for (int i = 0; i < chosenTimeline.size(); i++) {
            OperationProgressHelper.throwIfCancelled();
            GifFrameTiming timing = chosenTimeline.get(i);
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(preserveTransparency ? Color.TRANSPARENT : Color.BLACK);
            Canvas canvas = new Canvas(bmp);
            canvas.scale(scale, scale);
            int sampleTime = (int) Math.min(Math.max(0L, timing.startMs), movieDuration - 1L);
            movie.setTime(sampleTime);
            movie.draw(canvas, 0, 0);
            frames.add(new DecodedGifFrame(bmp, timing.startMs, timing.delayMs));
            if (cb != null) {
                cb.onProgress(i + 1, totalSteps * 2);
            }
        }

        if (frames.isEmpty()) {
            throw new IOException("קובץ ה-GIF אינו מכיל פריימים");
        }
        return frames;
    }

    public static List<Bitmap> decodeGifFrames(File gifFile, int maxFrames) throws IOException {
        List<DecodedGifFrame> timeline = decodeGifTimeline(gifFile, maxFrames, 720, false, null);
        List<Bitmap> frames = new ArrayList<>(timeline.size());
        for (DecodedGifFrame f : timeline) {
            frames.add(f.bitmap);
        }
        return frames;
    }

    public static int splitGifToPngs(File gifFile, File outDir) throws IOException {
        return splitGifToPngs(gifFile, outDir, null);
    }

    public static int splitGifToPngs(File gifFile, File outDir, GifProgressCallback cb) throws IOException {
        ExtractionOptions opts = new ExtractionOptions();
        opts.mode = ExtractionSelectionMode.ALL;
        opts.format = ImageOutputFormat.PNG;
        opts.quality = 100;
        opts.keepOriginalSize = false;
        opts.maxWidth = 1080;
        return splitGifToImages(gifFile, outDir, opts, cb);
    }

    /**
     * מפרק קובץ GIF לתמונות PNG / JPEG / WebP בהזרמה מלאה:
     * משתמש ב-Bitmap יחיד לרינדור חוזר פריים-אחר-פריים ומונע העמסת זיכרון.
     */
    public static int splitGifToImages(
            File gifFile,
            File outDir,
            ExtractionOptions opts,
            GifProgressCallback cb
    ) throws IOException {
        ExtractionOptions safeOpts = opts != null ? opts : new ExtractionOptions();
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("לא ניתן ליצור תיקיית פלט");
        }
        List<File> writtenFiles = new ArrayList<>();
        Bitmap workBmp = null;
        try {
            OperationProgressHelper.throwIfCancelled();
            byte[] gifBytes = readFileBytes(gifFile);
            @SuppressWarnings("deprecation")
            Movie movie = Movie.decodeByteArray(gifBytes, 0, gifBytes.length);
            if (movie == null || movie.width() <= 0 || movie.height() <= 0) {
                throw new IOException("לא ניתן לפענח קובץ GIF");
            }
            List<GifFrameTiming> timeline = buildSyntheticTimelineIfNeeded(gifBytes, movie);
            List<Integer> selected = selectFrameIndices(
                    timeline.size(),
                    safeOpts.mode,
                    safeOpts.everyN,
                    safeOpts.rangeStartFrame,
                    safeOpts.rangeEndFrame,
                    safeOpts.maxCount,
                    SAFE_MAX_EXTRACT_FRAMES
            );
            if (selected.isEmpty()) {
                throw new IOException("לא נמצאו פריימים בטווח המבוקש");
            }

            int origW = movie.width();
            int origH = movie.height();
            int targetW = safeOpts.keepOriginalSize ? origW : computeScaledWidth(origW, safeOpts.maxWidth);
            int targetH = safeOpts.keepOriginalSize ? origH : computeScaledHeight(origW, origH, safeOpts.maxWidth);
            float scale = (float) targetW / origW;

            workBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(workBmp);
            long movieDuration = Math.max(1, movie.duration());
            String base = gifFile.getName().replaceAll("(?i)\\.gif$", "");
            if (base.isEmpty()) base = "gif";

            boolean opaqueBg = safeOpts.format == ImageOutputFormat.JPEG;
            int total = selected.size();
            for (int i = 0; i < total; i++) {
                OperationProgressHelper.throwIfCancelled();
                GifFrameTiming timing = timeline.get(selected.get(i));
                workBmp.eraseColor(opaqueBg ? Color.WHITE : Color.TRANSPARENT);
                canvas.save();
                canvas.scale(scale, scale);
                int sampleTime = (int) Math.min(Math.max(0L, timing.startMs), movieDuration - 1L);
                movie.setTime(sampleTime);
                movie.draw(canvas, 0, 0);
                canvas.restore();

                File out = new File(outDir, String.format(Locale.US, "%s_frame_%03d%s",
                        base, i + 1, safeOpts.format.extension));
                compressBitmapToFile(workBmp, out, safeOpts.format, safeOpts.quality);
                writtenFiles.add(out);
                if (cb != null) {
                    cb.onProgress(i + 1, total);
                }
            }
            return writtenFiles.size();
        } catch (OutOfMemoryError oom) {
            android.util.Log.e(TAG, "OOM during splitGifToImages", oom);
            cleanupWrittenFiles(writtenFiles);
            throw new IOException("זיכרון המכשיר אינו מספיק לפירוק קובץ זה", oom);
        } catch (Throwable t) {
            if (OperationProgressHelper.isCancellationException(t)) {
                cleanupWrittenFiles(writtenFiles);
                throw t;
            }
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() != null ? t.getMessage() : "שגיאה בפירוק GIF", t);
        } finally {
            if (workBmp != null && !workBmp.isRecycled()) {
                workBmp.recycle();
            }
        }
    }

    /**
     * חילוץ פריימים מתוך סרטון וידאו לתמונות בודדות (זמין במהדורה הרגילה בלבד).
     */
    public static int videoToImages(
            Context context,
            File videoFile,
            File outDir,
            ExtractionOptions opts,
            GifProgressCallback cb
    ) throws IOException {
        if (BuildConfig.KOSHER) {
            throw new IOException("חילוץ פריימים מווידאו חסום בגירסה הכשרה");
        }
        ExtractionOptions safeOpts = opts != null ? opts : new ExtractionOptions();
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("לא ניתן ליצור תיקיית פלט");
        }

        List<File> writtenFiles = new ArrayList<>();
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(videoFile.getAbsolutePath());
            long durMs = extractVideoDurationMs(mmr, 5000L);
            // סריקה של ~2 פריימים לשנייה לציר הבחירה (עד 1200 נקודות)
            int timelineSlots = Math.max(4, Math.min(1200, (int) Math.ceil(durMs / 500.0)));
            List<Integer> selected = selectFrameIndices(
                    timelineSlots,
                    safeOpts.mode,
                    safeOpts.everyN,
                    safeOpts.rangeStartFrame,
                    safeOpts.rangeEndFrame,
                    safeOpts.maxCount,
                    SAFE_MAX_EXTRACT_FRAMES
            );
            if (selected.isEmpty()) {
                throw new IOException("לא נמצאו פריימים בטווח המבוקש");
            }

            String stem = videoFile.getName().replaceFirst("\\.[^.]+$", "");
            if (stem.isEmpty()) stem = "video";

            int total = selected.size();
            for (int i = 0; i < total; i++) {
                OperationProgressHelper.throwIfCancelled();
                int slot = selected.get(i);
                long timeUs = (timelineSlots <= 1)
                        ? 0L
                        : ((slot * durMs * 1000L) / (timelineSlots - 1L));
                Bitmap raw = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (raw == null) continue;
                Bitmap outBmp = safeOpts.keepOriginalSize
                        ? raw
                        : scaleDown(raw, safeOpts.maxWidth > 0 ? safeOpts.maxWidth : 1080);
                try {
                    File out = new File(outDir, String.format(Locale.US, "%s_frame_%03d%s",
                            stem, writtenFiles.size() + 1, safeOpts.format.extension));
                    compressBitmapToFile(outBmp, out, safeOpts.format, safeOpts.quality);
                    writtenFiles.add(out);
                } finally {
                    if (outBmp != raw && !outBmp.isRecycled()) outBmp.recycle();
                    if (!raw.isRecycled()) raw.recycle();
                }
                if (cb != null) {
                    cb.onProgress(i + 1, total);
                }
            }
            if (writtenFiles.isEmpty()) {
                throw new IOException("לא ניתן לחלץ פריימים מהוידאו");
            }
            return writtenFiles.size();
        } catch (OutOfMemoryError oom) {
            AppLogger.error(context, TAG, "OOM during videoToImages", oom);
            cleanupWrittenFiles(writtenFiles);
            throw new IOException("זיכרון המכשיר אינו מספיק לחילוץ פריימים מקובץ זה", oom);
        } catch (Throwable t) {
            if (OperationProgressHelper.isCancellationException(t)) {
                cleanupWrittenFiles(writtenFiles);
                throw t;
            }
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() != null ? t.getMessage() : "שגיאה בחילוץ פריימים מהוידאו", t);
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
    }

    public static File videoToGif(Context context, File videoFile, File outGif, int maxWidth, int fps) throws IOException {
        return videoToGif(context, videoFile, outGif, maxWidth, fps, null);
    }

    public static File videoToGif(Context context, File videoFile, File outGif, int maxWidth, int fps, GifProgressCallback cb) throws IOException {
        CreationOptions opts = new CreationOptions();
        opts.fps = clampFps(fps);
        opts.maxWidth = maxWidth;
        opts.maxColors = 256;
        opts.dither = true;
        opts.loopCount = 0;
        opts.startMs = 0L;
        opts.endMs = 10_000L;
        return videoToGif(context, videoFile, outGif, opts, cb);
    }

    /**
     * המרת וידאו ל-GIF בהזרמה: פריים אחד בכל פעם ללא החזקת רשימת Bitmaps בזיכרון.
     */
    public static File videoToGif(
            Context context,
            File videoFile,
            File outGif,
            CreationOptions opts,
            GifProgressCallback cb
    ) throws IOException {
        if (BuildConfig.KOSHER) {
            throw new IOException("יצירת GIF מווידאו חסומה בגירסה הכשרה");
        }
        CreationOptions safeOpts = opts != null ? opts : new CreationOptions();
        int fps = clampFps(safeOpts.fps);
        float speed = Math.max(0.25f, Math.min(4.0f, safeOpts.speedMultiplier));
        int delayMs = Math.max(20, Math.round(1000f / fps));

        File partFile = new File(outGif.getParentFile() != null ? outGif.getParentFile() : new File("."),
                "." + outGif.getName() + ".part");
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        StreamingGifEncoder encoder = null;
        try {
            mmr.setDataSource(videoFile.getAbsolutePath());
            long durMs = extractVideoDurationMs(mmr, 4000L);
            long startMs = Math.max(0L, Math.min(Math.max(0L, durMs - 200L), safeOpts.startMs));
            long defaultEnd = Math.min(durMs, startMs + 10_000L);
            long endMs = safeOpts.endMs > startMs ? Math.min(durMs, safeOpts.endMs) : defaultEnd;
            long clipMs = Math.max(200L, endMs - startMs);

            double effectiveSec = (clipMs / 1000.0) / speed;
            int totalFrames = Math.max(2, Math.min(SAFE_MAX_GIF_FRAMES, (int) Math.round(effectiveSec * fps)));

            int[] dims = extractOrientedVideoSize(mmr);
            int targetW = computeScaledWidth(dims[0], safeOpts.maxWidth);
            int targetH = computeScaledHeight(dims[0], dims[1], safeOpts.maxWidth);

            boolean encodedAny = false;
            for (int i = 0; i < totalFrames; i++) {
                OperationProgressHelper.throwIfCancelled();
                long offsetMs = totalFrames <= 1 ? 0L : ((i * clipMs) / (totalFrames - 1L));
                long timeUs = Math.max(0L, startMs + offsetMs) * 1000L;

                Bitmap frame;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && dims[0] > 0 && dims[1] > 0) {
                    frame = mmr.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH);
                } else {
                    Bitmap raw = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (raw == null) {
                        frame = null;
                    } else if (safeOpts.maxWidth > 0 && raw.getWidth() > safeOpts.maxWidth) {
                        frame = scaleDown(raw, safeOpts.maxWidth);
                        if (frame != raw) raw.recycle();
                    } else {
                        frame = raw;
                    }
                }

                if (frame != null) {
                    try {
                        if (encoder == null) {
                            int encW = safeOpts.maxWidth > 0 ? Math.min(frame.getWidth(), safeOpts.maxWidth) : frame.getWidth();
                            int encH = safeOpts.maxWidth > 0
                                    ? computeScaledHeight(frame.getWidth(), frame.getHeight(), safeOpts.maxWidth)
                                    : frame.getHeight();
                            encoder = new StreamingGifEncoder(partFile, encW, encH, safeOpts);
                        }
                        encoder.writeFrame(frame, delayMs);
                        encodedAny = true;
                    } finally {
                        if (!frame.isRecycled()) frame.recycle();
                    }
                }
                if (cb != null) {
                    cb.onProgress(i + 1, totalFrames);
                }
            }
            if (!encodedAny || encoder == null) {
                throw new IOException("לא ניתן לחלץ פריימים מהוידאו");
            }
            encoder.finish();
            encoder.close();
            encoder = null;
            promotePartFile(partFile, outGif);
            return outGif;
        } catch (OutOfMemoryError oom) {
            AppLogger.error(context, TAG, "OOM during videoToGif", oom);
            if (partFile.exists()) partFile.delete();
            throw new IOException("זיכרון המכשיר אינו מספיק ליצירת GIF מווידאו זה — נסה להקטין רוחב או קצב פריימים", oom);
        } catch (Throwable t) {
            if (partFile.exists()) partFile.delete();
            if (OperationProgressHelper.isCancellationException(t)) throw t;
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() != null ? t.getMessage() : "שגיאה ביצירת GIF מווידאו", t);
        } finally {
            if (encoder != null) {
                try { encoder.close(); } catch (Throwable ignored) {}
            }
            try { mmr.release(); } catch (Throwable ignored) {}
        }
    }

    /**
     * יצירת GIF מסדרת קובצי תמונה בהזרמה: טעינה, קידוד ושחרור תמונה אחת בכל פעם ללא הצטברות בזיכרון.
     */
    public static File imagesToGifFromFiles(
            List<File> imageFiles,
            File outGif,
            CreationOptions opts,
            GifProgressCallback cb
    ) throws IOException {
        if (imageFiles == null || imageFiles.size() < 2) {
            throw new IOException("נדרשות לפחות 2 תמונות ליצירת GIF");
        }
        CreationOptions safeOpts = opts != null ? opts : new CreationOptions();
        int delayMs = Math.max(20, Math.round(1000f / clampFps(safeOpts.fps)));
        int limit = Math.min(SAFE_MAX_GIF_FRAMES, imageFiles.size());

        File partFile = new File(outGif.getParentFile() != null ? outGif.getParentFile() : new File("."),
                "." + outGif.getName() + ".part");
        StreamingGifEncoder encoder = null;
        try {
            int targetW = -1;
            int targetH = -1;
            int encoded = 0;
            for (int i = 0; i < limit; i++) {
                OperationProgressHelper.throwIfCancelled();
                File imgFile = imageFiles.get(i);
                if (imgFile == null || !imgFile.isFile()) continue;

                int decodeMaxW = safeOpts.maxWidth > 0 ? safeOpts.maxWidth : 1920;
                Bitmap bmp = decodeSampledBitmap(imgFile, decodeMaxW);
                if (bmp == null) continue;
                try {
                    if (encoder == null) {
                        targetW = computeScaledWidth(bmp.getWidth(), safeOpts.maxWidth);
                        targetH = computeScaledHeight(bmp.getWidth(), bmp.getHeight(), safeOpts.maxWidth);
                        encoder = new StreamingGifEncoder(partFile, targetW, targetH, safeOpts);
                    }
                    encoder.writeFrame(bmp, delayMs);
                    encoded++;
                } finally {
                    if (!bmp.isRecycled()) bmp.recycle();
                }
                if (cb != null) {
                    cb.onProgress(i + 1, limit);
                }
            }
            if (encoded == 0 || encoder == null) {
                throw new IOException("לא ניתן לפענח את התמונות הנבחרות");
            }
            encoder.finish();
            encoder.close();
            encoder = null;
            promotePartFile(partFile, outGif);
            return outGif;
        } catch (OutOfMemoryError oom) {
            android.util.Log.e(TAG, "OOM during imagesToGifFromFiles", oom);
            if (partFile.exists()) partFile.delete();
            throw new IOException("זיכרון המכשיר אינו מספיק ליצירת GIF — הקטן רוחב פלט או צמצם כמות תמונות", oom);
        } catch (Throwable t) {
            if (partFile.exists()) partFile.delete();
            if (OperationProgressHelper.isCancellationException(t)) throw t;
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getMessage() != null ? t.getMessage() : "שגיאה ביצירת GIF", t);
        } finally {
            if (encoder != null) {
                try { encoder.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static File imagesToGif(List<Bitmap> bitmaps, int delayMs, int maxWidth, File outGif) throws IOException {
        return imagesToGif(bitmaps, delayMs, maxWidth, outGif, null);
    }

    public static File imagesToGif(List<Bitmap> bitmaps, int delayMs, int maxWidth, File outGif, GifProgressCallback cb) throws IOException {
        CreationOptions opts = new CreationOptions();
        opts.maxWidth = maxWidth;
        opts.fps = delayMs > 0 ? clampFps(Math.round(1000f / delayMs)) : 10;
        encodeBitmapsToGif(bitmaps, delayMs, outGif, opts, cb);
        return outGif;
    }

    public static File convertGifToMp4(File gifFile, File outMp4) throws IOException {
        return convertGifToMp4(gifFile, outMp4, null);
    }

    public static File convertGifToMp4(File gifFile, File outMp4, GifProgressCallback cb) throws IOException {
        if (BuildConfig.KOSHER) {
            throw new IOException("המרת GIF לווידאו חסומה בגירסה הכשרה");
        }
        List<DecodedGifFrame> frames = decodeGifTimeline(gifFile, 240, 720, false, cb);
        Bitmap first = frames.get(0).bitmap;
        int width = first.getWidth() & ~1;
        int height = first.getHeight() & ~1;
        if (width < 16) width = 16;
        if (height < 16) height = 16;

        long totalDurationMs = 0L;
        for (DecodedGifFrame f : frames) {
            totalDurationMs += Math.max(20, f.delayMs);
        }
        int avgFps = Math.max(4, Math.min(60, Math.round((frames.size() * 1000f) / Math.max(100L, totalDurationMs))));

        MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, avgFps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface surface = codec.createInputSurface();
        codec.start();

        MediaMuxer muxer = new MediaMuxer(outMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int[] trackState = new int[]{-1, 0}; // [trackIndex, muxerStarted(0/1)]
        long[] lastPtsState = new long[]{-1L};
        Deque<Long> scheduledPtsUs = new ArrayDeque<>();

        EglVideoSurfaceRenderer eglRenderer = null;
        try {
            eglRenderer = new EglVideoSurfaceRenderer(surface, width, height);
        } catch (Throwable ignored) {
            eglRenderer = null;
        }

        try {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long cursorUs = 0L;
            int total = frames.size();

            for (int i = 0; i < total; i++) {
                OperationProgressHelper.throwIfCancelled();
                DecodedGifFrame gf = frames.get(i);
                long ptsUs = cursorUs;
                long frameDurUs = Math.max(20_000L, gf.delayMs * 1000L);
                scheduledPtsUs.addLast(ptsUs);

                if (eglRenderer != null) {
                    eglRenderer.drawBitmap(gf.bitmap, ptsUs * 1000L);
                } else {
                    Canvas c = surface.lockCanvas(null);
                    c.drawBitmap(gf.bitmap, 0, 0, null);
                    surface.unlockCanvasAndPost(c);
                }
                drainEncoderOutput(codec, muxer, info, trackState, lastPtsState, eglRenderer == null ? scheduledPtsUs : null, false);
                cursorUs += frameDurUs;
                if (cb != null) {
                    cb.onProgress(total + i + 1, total * 2);
                }
            }

            DecodedGifFrame lastFrame = frames.get(frames.size() - 1);
            long tailPtsUs = Math.max(cursorUs - 10_000L, lastPtsState[0] + 10_000L);
            scheduledPtsUs.addLast(tailPtsUs);
            if (eglRenderer != null) {
                eglRenderer.drawBitmap(lastFrame.bitmap, tailPtsUs * 1000L);
            } else {
                Canvas c = surface.lockCanvas(null);
                c.drawBitmap(lastFrame.bitmap, 0, 0, null);
                surface.unlockCanvasAndPost(c);
            }

            codec.signalEndOfInputStream();
            drainEncoderOutput(codec, muxer, info, trackState, lastPtsState, eglRenderer == null ? scheduledPtsUs : null, true);
        } finally {
            for (DecodedGifFrame f : frames) {
                if (f.bitmap != null && !f.bitmap.isRecycled()) f.bitmap.recycle();
            }
            if (eglRenderer != null) {
                try { eglRenderer.release(); } catch (Throwable ignored) {}
            }
            try { codec.stop(); } catch (Throwable ignored) {}
            try { codec.release(); } catch (Throwable ignored) {}
            try { surface.release(); } catch (Throwable ignored) {}
            try {
                if (trackState[1] == 1) muxer.stop();
                muxer.release();
            } catch (Throwable ignored) {}
        }
        return outMp4;
    }

    private static void drainEncoderOutput(MediaCodec codec, MediaMuxer muxer, MediaCodec.BufferInfo info,
                                           int[] trackState, long[] lastWrittenPtsUs,
                                           Deque<Long> fallbackPtsQueue, boolean waitForEos) {
        long timeoutUs = waitForEos ? 10_000L : 2_000L;
        int emptySpins = 0;
        while (true) {
            int status = codec.dequeueOutputBuffer(info, timeoutUs);
            if (status == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!waitForEos || ++emptySpins > 25) break;
                continue;
            }
            emptySpins = 0;
            if (status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (trackState[1] == 0) {
                    trackState[0] = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    trackState[1] = 1;
                }
            } else if (status >= 0) {
                ByteBuffer buf = codec.getOutputBuffer(status);
                if (buf != null && info.size > 0 && trackState[1] == 1
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    long ptsUs = info.presentationTimeUs;
                    if (fallbackPtsQueue != null && !fallbackPtsQueue.isEmpty()) {
                        ptsUs = fallbackPtsQueue.removeFirst();
                    }
                    if (ptsUs <= lastWrittenPtsUs[0]) {
                        ptsUs = lastWrittenPtsUs[0] + 10_000L;
                    }
                    lastWrittenPtsUs[0] = ptsUs;
                    info.presentationTimeUs = ptsUs;
                    muxer.writeSampleData(trackState[0], buf, info);
                }
                codec.releaseOutputBuffer(status, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            }
        }
    }

    private static final class EglVideoSurfaceRenderer {
        private final EGLDisplay eglDisplay;
        private final EGLContext eglContext;
        private final EGLSurface eglSurface;
        private final int program;
        private final int textureId;
        private final int aPos;
        private final int aTex;
        private final FloatBuffer vertexBuf;
        private final FloatBuffer texBuf;

        EglVideoSurfaceRenderer(Surface surface, int width, int height) {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw new IllegalStateException("No EGL display");
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) throw new IllegalStateException("EGL init failed");

            int[] attribList = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    0x3142, 1, // EGL_RECORDABLE_ANDROID
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] numConfigs = new int[1];
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                throw new IllegalStateException("EGL config failed");
            }
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface,
                    new int[]{EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                throw new IllegalStateException("EGL makeCurrent failed");
            }

            GLES20.glViewport(0, 0, width, height);
            String vs = "attribute vec4 aPos;\nattribute vec2 aTex;\nvarying vec2 vTex;\nvoid main(){gl_Position=aPos;vTex=aTex;}";
            String fs = "precision mediump float;\nvarying vec2 vTex;\nuniform sampler2D uTex;\nvoid main(){gl_FragColor=texture2D(uTex,vTex);}";
            int vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs);
            int fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vShader);
            GLES20.glAttachShader(program, fShader);
            GLES20.glLinkProgram(program);
            GLES20.glDeleteShader(vShader);
            GLES20.glDeleteShader(fShader);

            aPos = GLES20.glGetAttribLocation(program, "aPos");
            aTex = GLES20.glGetAttribLocation(program, "aTex");

            int[] texIds = new int[1];
            GLES20.glGenTextures(1, texIds, 0);
            textureId = texIds[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            float[] verts = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};
            float[] uvs = {0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f};
            vertexBuf = ByteBuffer.allocateDirect(verts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            vertexBuf.put(verts).position(0);
            texBuf = ByteBuffer.allocateDirect(uvs.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            texBuf.put(uvs).position(0);
        }

        private static int compileShader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            return s;
        }

        void drawBitmap(Bitmap bmp, long ptsNs) {
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glUseProgram(program);

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);

            GLES20.glEnableVertexAttribArray(aPos);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, vertexBuf);
            GLES20.glEnableVertexAttribArray(aTex);
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texBuf);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs);
            EGL14.eglSwapBuffers(eglDisplay, eglSurface);
        }

        void release() {
            GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
            GLES20.glDeleteProgram(program);
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(eglDisplay, eglSurface);
            EGL14.eglDestroyContext(eglDisplay, eglContext);
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(eglDisplay);
        }
    }

    private static Bitmap scaleDown(Bitmap src, int maxWidth) {
        if (src == null || maxWidth <= 0 || src.getWidth() <= maxWidth) return src;
        int w = maxWidth;
        int h = computeScaledHeight(src.getWidth(), src.getHeight(), maxWidth);
        return Bitmap.createScaledBitmap(src, w, h, true);
    }

    private static Bitmap decodeSampledBitmap(File file, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int sample = 1;
        int cap = Math.max(256, maxDim * 2);
        while (bounds.outWidth > 0 && (bounds.outWidth / sample) > cap) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
    }

    private static long extractVideoDurationMs(MediaMetadataRetriever mmr, long fallbackMs) {
        try {
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long dur = durStr != null ? Long.parseLong(durStr) : fallbackMs;
            return dur > 0L ? dur : fallbackMs;
        } catch (Throwable ignored) {
            return fallbackMs;
        }
    }

    private static int[] extractOrientedVideoSize(MediaMetadataRetriever mmr) {
        int w = 480;
        int h = 360;
        int rot = 0;
        try {
            String ws = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String hs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String rs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (ws != null) w = Math.max(16, Integer.parseInt(ws));
            if (hs != null) h = Math.max(16, Integer.parseInt(hs));
            if (rs != null) rot = Integer.parseInt(rs);
        } catch (Throwable ignored) {
        }
        if (rot == 90 || rot == 270) {
            return new int[]{h, w};
        }
        return new int[]{w, h};
    }

    @SuppressWarnings("deprecation")
    private static void compressBitmapToFile(Bitmap bmp, File out, ImageOutputFormat fmt, int quality) throws IOException {
        int q = Math.max(10, Math.min(100, quality));
        Bitmap.CompressFormat cf;
        if (fmt == ImageOutputFormat.JPEG) {
            cf = Bitmap.CompressFormat.JPEG;
        } else if (fmt == ImageOutputFormat.WEBP) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cf = q >= 100 ? Bitmap.CompressFormat.WEBP_LOSSLESS : Bitmap.CompressFormat.WEBP_LOSSY;
            } else {
                cf = Bitmap.CompressFormat.WEBP;
            }
        } else {
            cf = Bitmap.CompressFormat.PNG;
            q = 100;
        }
        try (FileOutputStream fos = new FileOutputStream(out)) {
            if (!bmp.compress(cf, q, fos)) {
                throw new IOException("כשל בדחיסת תמונת פלט");
            }
        }
    }

    private static void cleanupWrittenFiles(List<File> files) {
        for (File f : files) {
            if (f != null && f.exists()) {
                f.delete();
            }
        }
    }

    private static void promotePartFile(File partFile, File destFile) throws IOException {
        if (destFile.exists() && !destFile.delete()) {
            partFile.delete();
            throw new IOException("לא ניתן להחליף קובץ יעד קיים");
        }
        if (!partFile.renameTo(destFile)) {
            try (FileInputStream fis = new FileInputStream(partFile);
                 FileOutputStream fos = new FileOutputStream(destFile)) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    fos.write(buf, 0, n);
                }
            } finally {
                partFile.delete();
            }
        }
    }

    public static void encodeBitmapsToGif(List<Bitmap> frames, int delayMs, File outFile) throws IOException {
        encodeBitmapsToGif(frames, delayMs, outFile, null);
    }

    public static void encodeBitmapsToGif(List<Bitmap> frames, int delayMs, File outFile, GifProgressCallback cb) throws IOException {
        encodeBitmapsToGif(frames, delayMs, outFile, null, cb);
    }

    /**
     * מקודד GIF89a איכותי ודחוס בהזרמה (פריים-אחר-פריים עם מאגרים ממוחזרים):
     * - פלטה אדפטיבית לכל פריים (Median-Cut עד 255 / 128 / 64 צבעים + אינדקס 255 לשקיפות)
     * - Floyd-Steinberg Error Diffusion או מיפוי חד לפי בחירה
     * - דחיסת LZW תקנית עם טבלת מחרוזות עד 4096 ערכים (9->12 ביט)
     */
    public static void encodeBitmapsToGif(
            List<Bitmap> frames,
            int delayMs,
            File outFile,
            CreationOptions opts,
            GifProgressCallback cb
    ) throws IOException {
        if (frames == null || frames.isEmpty()) throw new IOException("אין פריימים לקידוד");
        CreationOptions safeOpts = opts != null ? opts : new CreationOptions();
        Bitmap first = frames.get(0);
        int w = computeScaledWidth(first.getWidth(), safeOpts.maxWidth > 0 ? safeOpts.maxWidth : first.getWidth());
        int h = computeScaledHeight(first.getWidth(), first.getHeight(), safeOpts.maxWidth > 0 ? safeOpts.maxWidth : first.getWidth());

        try (StreamingGifEncoder encoder = new StreamingGifEncoder(outFile, w, h, safeOpts)) {
            int totalFrames = frames.size();
            for (int fIdx = 0; fIdx < totalFrames; fIdx++) {
                OperationProgressHelper.throwIfCancelled();
                encoder.writeFrame(frames.get(fIdx), delayMs);
                if (cb != null) {
                    cb.onProgress(fIdx + 1, totalFrames);
                }
            }
            encoder.finish();
        }
    }

    /**
     * מקודד GIF89a בהזרמה המחזיק בזיכרון מאגר יחיד לפריים הבודד וכותב מיידית לדיסק.
     */
    public static final class StreamingGifEncoder implements Closeable {
        private final OutputStream out;
        private final int width;
        private final int height;
        private final int maxColors;
        private final boolean dither;
        private final int[] pixels;
        private final byte[] indexed;
        private boolean finished = false;
        private boolean closed = false;

        public StreamingGifEncoder(File outFile, int width, int height, CreationOptions opts) throws IOException {
            this(new BufferedOutputStream(new FileOutputStream(outFile)), width, height, opts);
        }

        public StreamingGifEncoder(OutputStream out, int width, int height, CreationOptions opts) throws IOException {
            this.out = out;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            CreationOptions safeOpts = opts != null ? opts : new CreationOptions();
            this.maxColors = clampMaxColors(safeOpts.maxColors);
            this.dither = safeOpts.dither;
            this.pixels = new int[this.width * this.height];
            this.indexed = new byte[this.width * this.height];
            writeHeader(safeOpts.loopCount);
        }

        private void writeHeader(int loopCount) throws IOException {
            byte[] gct = buildStandard256ColorTable();
            out.write("GIF89a".getBytes());
            writeShortLE(out, width);
            writeShortLE(out, height);
            out.write(0xF7); // Global color table flag + 8-bit color (256 entries)
            out.write(255);  // Background index
            out.write(0);    // Pixel aspect ratio
            out.write(gct);  // 256 * 3 = 768 bytes

            // Netscape 2.0 Application Extension: loopCount == 0 => אינסוף, >0 => N חזרות, <0 => פעם אחת
            if (loopCount >= 0) {
                int repeat = Math.min(65535, loopCount);
                out.write(new byte[]{
                        0x21, (byte) 0xFF, 0x0B,
                        'N', 'E', 'T', 'S', 'C', 'A', 'P', 'E', '2', '.', '0',
                        0x03, 0x01,
                        (byte) (repeat & 0xFF),
                        (byte) ((repeat >> 8) & 0xFF),
                        0x00
                });
            }
        }

        public void writeFrame(Bitmap bmp, int delayMs) throws IOException {
            if (bmp == null) return;
            Bitmap target = (bmp.getWidth() == width && bmp.getHeight() == height)
                    ? bmp : Bitmap.createScaledBitmap(bmp, width, height, true);
            try {
                target.getPixels(pixels, 0, width, 0, 0, width, height);
            } finally {
                if (target != bmp && !target.isRecycled()) {
                    target.recycle();
                }
            }
            writeArgbFrame(pixels, delayMs);
        }

        public void writeArgbFrame(int[] argbPixels, int delayMs) throws IOException {
            int delayCentis = Math.max(2, delayMs / 10);
            AdaptivePalette palette = buildAdaptivePalette(argbPixels, width, height, maxColors);
            if (dither) {
                quantizeWithDither(argbPixels, width, height, palette, indexed);
            } else {
                quantizeNearestNoDither(argbPixels, width, height, palette, indexed);
            }

            // Graphic Control Extension
            out.write(0x21);
            out.write(0xF9);
            out.write(0x04);
            out.write(palette.hasTransparency ? 0x09 : 0x04);
            writeShortLE(out, delayCentis);
            out.write(palette.hasTransparency ? 255 : 0x00);
            out.write(0x00);

            // Image Descriptor with Local Color Table (256 entries -> 0x87)
            out.write(0x2C);
            writeShortLE(out, 0);
            writeShortLE(out, 0);
            writeShortLE(out, width);
            writeShortLE(out, height);
            out.write(0x87);
            out.write(palette.colorTableBytes);

            // LZW minimum code size 8 + sub-blocks
            out.write(0x08);
            writeLzwData(out, indexed);
            out.write(0x00);
        }

        public void finish() throws IOException {
            if (!finished) {
                finished = true;
                out.write(0x3B);
                out.flush();
            }
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                try {
                    finish();
                } finally {
                    closed = true;
                    out.close();
                }
            }
        }
    }

    static final class AdaptivePalette {
        final byte[] colorTableBytes = new byte[256 * 3];
        final int[] rgbPalette = new int[256];
        final int colorCount;
        final boolean hasTransparency;
        private final short[] rgb555Cache = new short[32768];

        AdaptivePalette(int[] colors, boolean hasTransparency) {
            this.hasTransparency = hasTransparency;
            this.colorCount = Math.min(colors.length, 255);
            Arrays.fill(rgb555Cache, (short) -1);
            for (int i = 0; i < 256; i++) {
                int rgb = i < colorCount ? colors[i] : 0;
                rgbPalette[i] = rgb;
                colorTableBytes[i * 3] = (byte) ((rgb >> 16) & 0xFF);
                colorTableBytes[i * 3 + 1] = (byte) ((rgb >> 8) & 0xFF);
                colorTableBytes[i * 3 + 2] = (byte) (rgb & 0xFF);
            }
        }

        int nearestIndex(int r, int g, int b) {
            int cr = Math.max(0, Math.min(255, r));
            int cg = Math.max(0, Math.min(255, g));
            int cb = Math.max(0, Math.min(255, b));
            int key = ((cr >> 3) << 10) | ((cg >> 3) << 5) | (cb >> 3);
            short cached = rgb555Cache[key];
            if (cached >= 0) return cached;

            int bestIdx = 0;
            int bestDist = Integer.MAX_VALUE;
            for (int i = 0; i < colorCount; i++) {
                int p = rgbPalette[i];
                int dr = cr - ((p >> 16) & 0xFF);
                int dg = cg - ((p >> 8) & 0xFF);
                int db = cb - (p & 0xFF);
                int dist = dr * dr * 30 + dg * dg * 59 + db * db * 11;
                if (dist < bestDist) {
                    bestDist = dist;
                    bestIdx = i;
                    if (dist == 0) break;
                }
            }
            rgb555Cache[key] = (short) bestIdx;
            return bestIdx;
        }
    }

    static AdaptivePalette buildAdaptivePalette(int[] pixels, int w, int h) {
        return buildAdaptivePalette(pixels, w, h, 255);
    }

    static AdaptivePalette buildAdaptivePalette(int[] pixels, int w, int h, int maxColors) {
        int paletteCap = Math.max(2, Math.min(255, maxColors == 256 ? 255 : maxColors));
        int[] counts = new int[32768];
        boolean hasTrans = false;
        int totalPx = w * h;
        int step = totalPx > 90_000 ? 2 : 1;
        int nonZeroBuckets = 0;

        for (int i = 0; i < totalPx; i += step) {
            int argb = pixels[i];
            int a = (argb >>> 24) & 0xFF;
            if (a < 128) {
                hasTrans = true;
                continue;
            }
            int r5 = (argb >> 19) & 0x1F;
            int g5 = (argb >> 11) & 0x1F;
            int b5 = (argb >> 3) & 0x1F;
            int idx = (r5 << 10) | (g5 << 5) | b5;
            if (counts[idx] == 0) nonZeroBuckets++;
            counts[idx]++;
        }

        if (nonZeroBuckets == 0) {
            return new AdaptivePalette(new int[]{0x000000, 0xFFFFFF}, hasTrans);
        }

        int[] buckets = new int[nonZeroBuckets];
        int p = 0;
        for (int i = 0; i < 32768; i++) {
            if (counts[i] > 0) buckets[p++] = i;
        }

        List<int[]> boxes = new ArrayList<>(paletteCap);
        boxes.add(buckets);

        while (boxes.size() < paletteCap) {
            int splitIdx = -1;
            int bestScore = 0;
            int splitAxis = 0;
            for (int bIdx = 0; bIdx < boxes.size(); bIdx++) {
                int[] box = boxes.get(bIdx);
                if (box.length < 2) continue;
                int minR = 31, maxR = 0, minG = 31, maxG = 0, minB = 31, maxB = 0;
                for (int code : box) {
                    int r = (code >> 10) & 0x1F;
                    int g = (code >> 5) & 0x1F;
                    int b = code & 0x1F;
                    if (r < minR) minR = r;
                    if (r > maxR) maxR = r;
                    if (g < minG) minG = g;
                    if (g > maxG) maxG = g;
                    if (b < minB) minB = b;
                    if (b > maxB) maxB = b;
                }
                int rSpan = maxR - minR;
                int gSpan = maxG - minG;
                int bSpan = maxB - minB;
                int span = Math.max(rSpan, Math.max(gSpan, bSpan));
                if (span == 0) continue;
                int score = span * (box.length > 16 ? 2 : 1);
                if (score > bestScore) {
                    bestScore = score;
                    splitIdx = bIdx;
                    if (gSpan >= rSpan && gSpan >= bSpan) splitAxis = 1;
                    else if (rSpan >= bSpan) splitAxis = 0;
                    else splitAxis = 2;
                }
            }
            if (splitIdx < 0) break;

            int[] target = boxes.remove(splitIdx);
            final int axisShift = splitAxis == 0 ? 10 : (splitAxis == 1 ? 5 : 0);
            Integer[] boxed = new Integer[target.length];
            long totalWeight = 0;
            for (int i = 0; i < target.length; i++) {
                boxed[i] = target[i];
                totalWeight += counts[target[i]];
            }
            Arrays.sort(boxed, (a, b) -> Integer.compare((a >> axisShift) & 0x1F, (b >> axisShift) & 0x1F));
            long acc = 0;
            int mid = 1;
            for (int i = 0; i < boxed.length - 1; i++) {
                acc += counts[boxed[i]];
                if (acc * 2 >= totalWeight) {
                    mid = Math.max(1, i + 1);
                    break;
                }
                mid = i + 1;
            }
            int[] left = new int[mid];
            int[] right = new int[boxed.length - mid];
            for (int i = 0; i < mid; i++) left[i] = boxed[i];
            for (int i = mid; i < boxed.length; i++) right[i - mid] = boxed[i];
            boxes.add(left);
            boxes.add(right);
        }

        int[] paletteColors = new int[boxes.size()];
        for (int i = 0; i < boxes.size(); i++) {
            int[] box = boxes.get(i);
            long sumR = 0, sumG = 0, sumB = 0, sumW = 0;
            for (int code : box) {
                int wCount = counts[code];
                int r = ((code >> 10) & 0x1F) * 255 / 31;
                int g = ((code >> 5) & 0x1F) * 255 / 31;
                int b = (code & 0x1F) * 255 / 31;
                sumR += (long) r * wCount;
                sumG += (long) g * wCount;
                sumB += (long) b * wCount;
                sumW += wCount;
            }
            if (sumW <= 0) sumW = 1;
            int ar = (int) (sumR / sumW);
            int ag = (int) (sumG / sumW);
            int ab = (int) (sumB / sumW);
            paletteColors[i] = (ar << 16) | (ag << 8) | ab;
        }
        return new AdaptivePalette(paletteColors, hasTrans);
    }

    static void quantizeNearestNoDither(int[] pixels, int w, int h, AdaptivePalette palette, byte[] outIndexed) {
        int total = w * h;
        for (int i = 0; i < total; i++) {
            int argb = pixels[i];
            if (palette.hasTransparency && ((argb >>> 24) & 0xFF) < 128) {
                outIndexed[i] = (byte) 255;
            } else {
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                outIndexed[i] = (byte) palette.nearestIndex(r, g, b);
            }
        }
    }

    static void quantizeWithDither(int[] pixels, int w, int h, AdaptivePalette palette, byte[] outIndexed) {
        int rowStride = (w + 2) * 3;
        int[] curErr = new int[rowStride];
        int[] nextErr = new int[rowStride];

        for (int y = 0; y < h; y++) {
            Arrays.fill(nextErr, 0);
            int rowOff = y * w;
            for (int x = 0; x < w; x++) {
                int argb = pixels[rowOff + x];
                if (palette.hasTransparency && ((argb >>> 24) & 0xFF) < 128) {
                    outIndexed[rowOff + x] = (byte) 255;
                    continue;
                }
                int eIdx = (x + 1) * 3;
                int r = Math.max(0, Math.min(255, ((argb >> 16) & 0xFF) + (curErr[eIdx] >> 4)));
                int g = Math.max(0, Math.min(255, ((argb >> 8) & 0xFF) + (curErr[eIdx + 1] >> 4)));
                int b = Math.max(0, Math.min(255, (argb & 0xFF) + (curErr[eIdx + 2] >> 4)));

                int pIdx = palette.nearestIndex(r, g, b);
                outIndexed[rowOff + x] = (byte) pIdx;

                int prgb = palette.rgbPalette[pIdx];
                int er = r - ((prgb >> 16) & 0xFF);
                int eg = g - ((prgb >> 8) & 0xFF);
                int eb = b - (prgb & 0xFF);

                er = Math.max(-48, Math.min(48, er));
                eg = Math.max(-48, Math.min(48, eg));
                eb = Math.max(-48, Math.min(48, eb));

                curErr[eIdx + 3] += er * 7;
                curErr[eIdx + 4] += eg * 7;
                curErr[eIdx + 5] += eb * 7;

                nextErr[eIdx - 3] += er * 3;
                nextErr[eIdx - 2] += eg * 3;
                nextErr[eIdx - 1] += eb * 3;

                nextErr[eIdx] += er * 5;
                nextErr[eIdx + 1] += eg * 5;
                nextErr[eIdx + 2] += eb * 5;

                nextErr[eIdx + 3] += er;
                nextErr[eIdx + 4] += eg;
                nextErr[eIdx + 5] += eb;
            }
            int[] tmp = curErr;
            curErr = nextErr;
            nextErr = tmp;
        }
    }

    private static byte[] buildStandard256ColorTable() {
        byte[] table = new byte[256 * 3];
        int idx = 0;
        for (int r = 0; r < 6; r++) {
            for (int g = 0; g < 6; g++) {
                for (int b = 0; b < 6; b++) {
                    table[idx++] = (byte) (r * 51);
                    table[idx++] = (byte) (g * 51);
                    table[idx++] = (byte) (b * 51);
                }
            }
        }
        for (int i = 0; i < 40; i++) {
            byte v = (byte) Math.min(255, (i * 255) / 39);
            table[idx++] = v;
            table[idx++] = v;
            table[idx++] = v;
        }
        return table;
    }

    /**
     * דחיסת LZW תקנית לפי מפרט GIF89a (קוד מינימום 8 ביט, מילון גדיל עד 4096 ערכים ברוחב משתנה 9..12 ביט).
     */
    public static byte[] encodeIndexedFrameLzw(byte[] indexedPixels) {
        ByteArrayOutputStream blockBuf = new ByteArrayOutputStream(Math.max(256, indexedPixels.length / 2));
        final int clearCode = 256;
        final int eofCode = 257;
        final int hashSize = 5003;
        final int[] hashKeys = new int[hashSize];
        final int[] hashCodes = new int[hashSize];
        Arrays.fill(hashKeys, -1);

        int nextCode = 258;
        int codeBits = 9;
        int maxCodeForBits = 1 << codeBits;
        BitAccumulator bits = new BitAccumulator(blockBuf);

        bits.write(clearCode, codeBits);
        if (indexedPixels.length == 0) {
            bits.write(eofCode, codeBits);
            bits.flush();
            return blockBuf.toByteArray();
        }

        int prefix = indexedPixels[0] & 0xFF;
        for (int i = 1; i < indexedPixels.length; i++) {
            int suffix = indexedPixels[i] & 0xFF;
            int fCode = (suffix << 12) | prefix;
            int hIdx = ((suffix << 5) ^ prefix) % hashSize;
            if (hIdx < 0) hIdx += hashSize;
            int disp = hIdx == 0 ? 1 : (hashSize - hIdx);

            boolean found = false;
            while (hashKeys[hIdx] != -1) {
                if (hashKeys[hIdx] == fCode) {
                    prefix = hashCodes[hIdx];
                    found = true;
                    break;
                }
                hIdx -= disp;
                if (hIdx < 0) hIdx += hashSize;
            }
            if (found) continue;

            bits.write(prefix, codeBits);
            prefix = suffix;

            if (nextCode < 4096) {
                hashKeys[hIdx] = fCode;
                hashCodes[hIdx] = nextCode++;
                if (nextCode > maxCodeForBits && codeBits < 12) {
                    codeBits++;
                    maxCodeForBits = 1 << codeBits;
                }
            } else {
                bits.write(clearCode, codeBits);
                Arrays.fill(hashKeys, -1);
                nextCode = 258;
                codeBits = 9;
                maxCodeForBits = 1 << codeBits;
            }
        }

        bits.write(prefix, codeBits);
        bits.write(eofCode, codeBits);
        bits.flush();
        return blockBuf.toByteArray();
    }

    private static void writeLzwData(OutputStream out, byte[] indexedPixels) throws IOException {
        byte[] raw = encodeIndexedFrameLzw(indexedPixels);
        int off = 0;
        while (off < raw.length) {
            int chunk = Math.min(255, raw.length - off);
            out.write(chunk);
            out.write(raw, off, chunk);
            off += chunk;
        }
    }

    private static final class BitAccumulator {
        private final ByteArrayOutputStream out;
        private int accum = 0;
        private int bitCount = 0;

        BitAccumulator(ByteArrayOutputStream out) {
            this.out = out;
        }

        void write(int code, int bits) {
            accum |= (code << bitCount);
            bitCount += bits;
            while (bitCount >= 8) {
                out.write(accum & 0xFF);
                accum >>>= 8;
                bitCount -= 8;
            }
        }

        void flush() {
            if (bitCount > 0) {
                out.write(accum & 0xFF);
                accum = 0;
                bitCount = 0;
            }
        }
    }

    private static void writeShortLE(OutputStream out, int val) throws IOException {
        out.write(val & 0xFF);
        out.write((val >> 8) & 0xFF);
    }
}
