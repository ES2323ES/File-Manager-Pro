package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;

/**
 * מנגנון העתקת URI לקובץ מקומי מהיר ועמיד עבור חותך הווידאו וחותך האודיו:
 * - העדפת ערוץ FileChannel (העברה ישירה בצעדים של 1MB) כשמקור ה-Content תומך ב-ParcelFileDescriptor
 * - גיבוי מוזרם בחוצץ 256KB לספקי SAF / צינורות שאינם ניתנים לדילוג
 * - כתיבה לקובץ .part ושינוי שם אטומי בסיום + מחיקה מובטחת בביטול או כשל
 * - ניקוי קבצים זמניים ישנים אוטומטית מהמטמון
 */
public final class MediaUriCopyHelper {

    public static final String CACHE_PREFIX = "cut_src_";
    private static final long STALE_CACHE_AGE_MS = 2L * 3600L * 1000L;
    private static final long CHANNEL_CHUNK_BYTES = 1024L * 1024L;
    private static final int STREAM_BUFFER_BYTES = 256 * 1024;

    public interface CancelSignal {
        boolean isCancelled();
    }

    public interface ProgressListener {
        void onProgress(long copiedBytes, long totalBytes);
    }

    private MediaUriCopyHelper() {
    }

    public static void sweepStaleCacheFiles(@Nullable File cacheDir) {
        if (cacheDir == null || !cacheDir.isDirectory()) return;
        long cutoff = System.currentTimeMillis() - STALE_CACHE_AGE_MS;
        File[] files = cacheDir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f == null || !f.isFile()) continue;
            String name = f.getName();
            if (name.startsWith(CACHE_PREFIX) && f.lastModified() < cutoff) {
                deleteQuietly(f);
            }
        }
    }

    public static File copyUriAtomically(
            Context context,
            Uri uri,
            File destFile,
            long expectedBytes,
            @Nullable CancelSignal cancelSignal,
            @Nullable ProgressListener progressListener
    ) throws Exception {
        if (context == null || uri == null || destFile == null) {
            throw new IllegalArgumentException("Missing source or destination for media copy");
        }
        File parent = destFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File partFile = new File(destFile.getParentFile(), destFile.getName() + ".part");
        deleteQuietly(partFile);

        boolean succeeded = false;
        try {
            boolean channelTried = false;
            try (ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r")) {
                if (pfd != null) {
                    long pfdSize = pfd.getStatSize();
                    long totalForProgress = expectedBytes > 0L ? expectedBytes : Math.max(0L, pfdSize);
                    if (pfdSize > 0L) {
                        channelTried = copyViaFileChannel(
                                pfd, partFile, totalForProgress, cancelSignal, progressListener);
                    }
                }
            } catch (OperationProgressHelper.OperationCancelledException cancelEx) {
                throw cancelEx;
            } catch (OperationCancelledInternal ex) {
                throw new OperationProgressHelper.OperationCancelledException();
            } catch (Throwable ignored) {
                channelTried = false;
                deleteQuietly(partFile);
            }

            if (!channelTried) {
                deleteQuietly(partFile);
                copyViaBufferedStream(
                        context, uri, partFile, expectedBytes, cancelSignal, progressListener);
            }

            checkCancelled(cancelSignal);
            if (!partFile.exists() || partFile.length() <= 0L) {
                throw new IOException("Copied temporary file is empty");
            }
            if (destFile.exists()) {
                deleteQuietly(destFile);
            }
            if (!partFile.renameTo(destFile)) {
                Files.move(partFile.toPath(), destFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            succeeded = true;
            return destFile;
        } finally {
            if (!succeeded) {
                deleteQuietly(partFile);
                deleteQuietly(destFile);
            }
        }
    }

    private static boolean copyViaFileChannel(
            ParcelFileDescriptor pfd,
            File partFile,
            long totalBytes,
            @Nullable CancelSignal cancelSignal,
            @Nullable ProgressListener progressListener
    ) throws Exception {
        try (FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
             FileChannel src = fis.getChannel();
             FileOutputStream fos = new FileOutputStream(partFile);
             FileChannel dst = fos.getChannel()) {
            long pos = 0L;
            long srcSize = src.size();
            if (srcSize <= 0L) return false;
            long lastReportMs = 0L;
            while (pos < srcSize) {
                checkCancelled(cancelSignal);
                long transferred = dst.transferFrom(src, pos, Math.min(CHANNEL_CHUNK_BYTES, srcSize - pos));
                if (transferred <= 0L) {
                    long fallback = src.transferTo(pos, Math.min(CHANNEL_CHUNK_BYTES, srcSize - pos), dst);
                    if (fallback <= 0L) {
                        return false;
                    }
                    pos += fallback;
                } else {
                    pos += transferred;
                }
                if (progressListener != null && totalBytes > 0L) {
                    long now = System.currentTimeMillis();
                    if (now - lastReportMs >= 80L || pos >= srcSize) {
                        lastReportMs = now;
                        progressListener.onProgress(pos, Math.max(totalBytes, srcSize));
                    }
                }
            }
            fos.getFD().sync();
            return pos > 0L;
        }
    }

    private static void copyViaBufferedStream(
            Context context,
            Uri uri,
            File partFile,
            long expectedBytes,
            @Nullable CancelSignal cancelSignal,
            @Nullable ProgressListener progressListener
    ) throws Exception {
        try (InputStream rawIn = context.getContentResolver().openInputStream(uri);
             BufferedInputStream in = rawIn != null ? new BufferedInputStream(rawIn, STREAM_BUFFER_BYTES) : null;
             BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(partFile), STREAM_BUFFER_BYTES)) {
            if (in == null) {
                throw new IllegalStateException("Input stream unavailable");
            }
            byte[] buf = new byte[STREAM_BUFFER_BYTES];
            long totalRead = 0L;
            long lastReportMs = 0L;
            int r;
            while ((r = in.read(buf)) > 0) {
                checkCancelled(cancelSignal);
                out.write(buf, 0, r);
                totalRead += r;
                if (progressListener != null && expectedBytes > 0L) {
                    long now = System.currentTimeMillis();
                    if (now - lastReportMs >= 80L) {
                        lastReportMs = now;
                        progressListener.onProgress(totalRead, expectedBytes);
                    }
                }
            }
            out.flush();
        } catch (OperationCancelledInternal ex) {
            throw new OperationProgressHelper.OperationCancelledException();
        }
    }

    private static void checkCancelled(@Nullable CancelSignal cancelSignal) throws IOException {
        if (Thread.currentThread().isInterrupted()
                || (cancelSignal != null && cancelSignal.isCancelled())) {
            throw new OperationCancelledInternal();
        }
        OperationProgressHelper.throwIfCancelled();
    }

    public static void deleteQuietly(@Nullable File f) {
        if (f == null) return;
        try {
            Files.deleteIfExists(f.toPath());
        } catch (Throwable ignored) {
        }
    }

    private static final class OperationCancelledInternal extends RuntimeException {
    }
}
