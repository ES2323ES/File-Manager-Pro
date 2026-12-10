package com.aishhatorah.filemanagerpro;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Parcelable;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * יעד שיתוף (ACTION_SEND / ACTION_SEND_MULTIPLE):
 * מאפשר לאפליקציות אחרות לשתף קבצים ישירות לתוך File Manager Pro,
 * לבחור תיקיית יעד, להעתיק בבטחה ברקע עם אימות שלמות, ולפתור התנגשויות בלי דריסה שקטה.
 */
public class ShareReceiverActivity extends AppCompatActivity {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean handled = false;
    private OperationProgressHelper.Handle activeProgress = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handleShareIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handled = false;
        handleShareIntent(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (activeProgress != null && !activeProgress.isFinished()) {
            activeProgress.finish();
        }
        executor.shutdownNow();
    }

    private void handleShareIntent(Intent intent) {
        if (handled) return;
        handled = true;

        List<Uri> uris = extractSharedUris(intent);
        if (uris.isEmpty()) {
            Toast.makeText(this, R.string.share_receiver_no_files, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (!StorageUtils.hasAllStoragePermissions(this)) {
            Toast.makeText(this, R.string.share_receiver_need_permission, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        File initialDir = Environment.getExternalStorageDirectory();
        String lastVisited = PrefsManager.getLastVisitedPath(this);
        if (lastVisited != null && !lastVisited.isEmpty()) {
            File candidate = new File(lastVisited);
            if (candidate.exists() && candidate.isDirectory() && candidate.canWrite()) {
                initialDir = candidate;
            }
        }

        FolderPickerDialogHelper.show(
                this,
                getString(R.string.share_receiver_pick_folder_title),
                initialDir,
                destFolder -> startCopySharedUris(uris, destFolder, intent.getType()),
                this::finish
        );
    }

    private void startCopySharedUris(List<Uri> uris, File destFolder, String intentMimeFallback) {
        if (destFolder == null || !destFolder.isDirectory()) {
            finish();
            return;
        }
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this,
                getString(R.string.share_receiver_copy_title),
                getString(R.string.share_receiver_copy_starting),
                true
        );
        activeProgress = progress;

        final int totalCount = uris.size();
        executor.execute(() -> {
            int savedCount = 0;
            String lastSavedName = "";
            FileConflictDialogHelper.ConflictState conflictState = new FileConflictDialogHelper.ConflictState();
            List<String> scanPaths = new ArrayList<>();

            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                ContentResolver cr = getContentResolver();
                for (int i = 0; i < totalCount; i++) {
                    OperationProgressHelper.throwIfCancelled();
                    Uri uri = uris.get(i);
                    String mime = safeResolveMimeType(cr, uri, intentMimeFallback);
                    SourceMeta meta = querySourceMeta(cr, uri);
                    String cleanName = sanitizeSharedFileName(
                            meta.displayName != null ? meta.displayName : uri.getLastPathSegment(),
                            mime,
                            getString(R.string.share_receiver_default_filename)
                    );

                    final int fileIdx = i;
                    progress.updateCounts(
                            getString(R.string.share_receiver_copy_item, cleanName),
                            fileIdx,
                            totalCount,
                            ""
                    );

                    File targetFile = new File(destFolder, cleanName);
                    if (targetFile.exists()) {
                        FileConflictDialogHelper.Resolution decision = FileConflictDialogHelper.promptSync(
                                ShareReceiverActivity.this,
                                targetFile,
                                false,
                                totalCount > 1,
                                conflictState
                        );
                        if (decision == FileConflictDialogHelper.Resolution.CANCEL) {
                            throw new OperationProgressHelper.OperationCancelledException();
                        } else if (decision == FileConflictDialogHelper.Resolution.SKIP) {
                            continue;
                        } else if (decision == FileConflictDialogHelper.Resolution.RENAME) {
                            targetFile = StorageUtils.uniqueDestinationFile(destFolder, cleanName);
                        }
                    }

                    final String displayTargetName = targetFile.getName();
                    File copied = MediaUriCopyHelper.copyUriAtomically(
                            this,
                            uri,
                            targetFile,
                            meta.sizeBytes,
                            progress::isCancelled,
                            (doneBytes, totalBytes) -> {
                                if (totalBytes > 0L) {
                                    int pct = (int) Math.min(99L, (doneBytes * 100L) / totalBytes);
                                    String right = StorageUtils.formatSize(doneBytes) + " / " + StorageUtils.formatSize(totalBytes);
                                    progress.updateCustom(
                                            getString(R.string.share_receiver_copy_item, displayTargetName),
                                            (fileIdx + 1) + " / " + totalCount + " (" + pct + "%)",
                                            right,
                                            Math.min(1000, ((fileIdx * 1000) + (pct * 10)) / Math.max(1, totalCount)),
                                            displayTargetName
                                    );
                                }
                            }
                    );

                    verifyCopiedIntegrity(copied, meta.sizeBytes);
                    FileIndexDatabase.getInstance(getApplicationContext()).upsertFile(copied);
                    scanPaths.add(copied.getAbsolutePath());
                    savedCount++;
                    lastSavedName = copied.getName();
                }

                if (!scanPaths.isEmpty()) {
                    MediaScannerConnection.scanFile(
                            getApplicationContext(),
                            scanPaths.toArray(new String[0]),
                            null,
                            null
                    );
                }

                final int finalSaved = savedCount;
                final String finalLast = lastSavedName;
                progress.finish();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        String msg = (finalSaved == 1 && !finalLast.isEmpty())
                                ? getString(R.string.share_receiver_saved_one, finalLast)
                                : getString(R.string.share_receiver_saved_many, finalSaved, totalCount);
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                        finish();
                    }
                });
            } catch (Exception err) {
                progress.finish();
                boolean cancelled = OperationProgressHelper.isCancellationException(err);
                if (!cancelled) {
                    AppLogger.error(this, "ShareReceiver", "Failed copying shared content", err);
                }
                if (!scanPaths.isEmpty()) {
                    MediaScannerConnection.scanFile(
                            getApplicationContext(),
                            scanPaths.toArray(new String[0]),
                            null,
                            null
                    );
                }
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(
                                this,
                                cancelled
                                        ? getString(R.string.share_receiver_cancelled)
                                        : getString(R.string.share_receiver_failed),
                                Toast.LENGTH_LONG
                        ).show();
                        finish();
                    }
                });
            }
        });
    }

    private static void verifyCopiedIntegrity(File copied, long expectedSizeBytes) throws IOException {
        if (copied == null || !copied.exists() || !copied.isFile() || copied.length() <= 0L) {
            if (copied != null) MediaUriCopyHelper.deleteQuietly(copied);
            throw new StorageUtils.CopyVerificationException("Copied shared file is missing or empty");
        }
        if (expectedSizeBytes > 0L && copied.length() != expectedSizeBytes) {
            MediaUriCopyHelper.deleteQuietly(copied);
            throw new StorageUtils.CopyVerificationException(
                    "Copied size mismatch: expected=" + expectedSizeBytes + " actual=" + copied.length());
        }
    }

    private static String safeResolveMimeType(ContentResolver cr, Uri uri, String fallbackMime) {
        if (cr != null && uri != null) {
            try {
                String t = cr.getType(uri);
                if (t != null && !t.trim().isEmpty()) return t;
            } catch (Throwable ignored) {
            }
        }
        return fallbackMime != null ? fallbackMime : "";
    }

    private static final class SourceMeta {
        final String displayName;
        final long sizeBytes;

        SourceMeta(String displayName, long sizeBytes) {
            this.displayName = displayName;
            this.sizeBytes = sizeBytes;
        }
    }

    private static SourceMeta querySourceMeta(ContentResolver cr, Uri uri) {
        if (cr == null || uri == null) return new SourceMeta(null, -1L);
        String name = null;
        long size = -1L;
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIdx >= 0 && !c.isNull(nameIdx)) {
                    name = c.getString(nameIdx);
                }
                int sizeIdx = c.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                    size = Math.max(-1L, c.getLong(sizeIdx));
                }
            }
        } catch (Throwable ignored) {
        }
        return new SourceMeta(name, size);
    }

    public static List<Uri> extractSharedUris(Intent intent) {
        List<Uri> out = new ArrayList<>();
        if (intent == null) return out;
        Set<String> seen = new LinkedHashSet<>();

        ClipData clip = intent.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                ClipData.Item item = clip.getItemAt(i);
                Uri u = item != null ? item.getUri() : null;
                if (u != null && seen.add(u.toString())) {
                    out.add(u);
                }
            }
        }

        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream != null && seen.add(stream.toString())) {
                out.add(stream);
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Parcelable> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) {
                for (Parcelable p : list) {
                    if (p instanceof Uri) {
                        Uri u = (Uri) p;
                        if (seen.add(u.toString())) {
                            out.add(u);
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * ניקוי מאובטח של שם קובץ משותף מנתיבים, תווי בקרה ורצפי `..`,
     * ניתן לבדיקת יחידה ישירה ב-JVM.
     */
    public static String sanitizeSharedFileName(String rawName, String mimeType, String fallbackBase) {
        String s = rawName != null ? rawName : "";
        int lastSlash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (lastSlash >= 0) {
            s = s.substring(lastSlash + 1);
        }
        StringBuilder cleaned = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 32 || ch == 127) continue;
            if (ch == '/' || ch == '\\' || ch == ':' || ch == '*' || ch == '?'
                    || ch == '"' || ch == '<' || ch == '>' || ch == '|') {
                cleaned.append('_');
            } else {
                cleaned.append(ch);
            }
        }
        String name = cleaned.toString().trim();
        while (name.contains("..")) {
            name = name.replace("..", "_");
        }
        while (name.startsWith(".")) {
            name = name.substring(1).trim();
        }
        while (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1).trim();
        }
        // הסרת שמות שנשארו מקו תחתון בלבד
        boolean onlyUnderscores = !name.isEmpty();
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) != '_') {
                onlyUnderscores = false;
                break;
            }
        }
        if (name.isEmpty() || onlyUnderscores) {
            name = (fallbackBase != null && !fallbackBase.trim().isEmpty())
                    ? fallbackBase.trim()
                    : "shared_file";
        }

        String ext = "";
        int dotIdx = name.lastIndexOf('.');
        if (dotIdx > 0 && dotIdx < name.length() - 1) {
            ext = name.substring(dotIdx);
        } else if (mimeType != null && !mimeType.trim().isEmpty() && !"*/*".equals(mimeType.trim())) {
            String guessed = resolveExtensionFromMime(mimeType.trim().toLowerCase(Locale.ROOT));
            if (guessed != null && !guessed.isEmpty()) {
                ext = "." + guessed;
                name = name + ext;
                dotIdx = name.lastIndexOf('.');
            }
        }

        if (name.length() > 180) {
            if (!ext.isEmpty() && dotIdx > 0 && ext.length() < 20) {
                String stem = name.substring(0, Math.max(1, 180 - ext.length()));
                name = stem + ext;
            } else {
                name = name.substring(0, 180);
            }
        }
        return name;
    }

    private static String resolveExtensionFromMime(String mimeLower) {
        if (mimeLower == null || mimeLower.isEmpty()) return null;
        try {
            MimeTypeMap map = MimeTypeMap.getSingleton();
            if (map != null) {
                String guessed = map.getExtensionFromMimeType(mimeLower);
                if (guessed != null && !guessed.trim().isEmpty()) {
                    return guessed.trim().toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {
        }
        switch (mimeLower) {
            case "image/jpeg":
            case "image/jpg":
                return "jpg";
            case "image/png":
                return "png";
            case "image/webp":
                return "webp";
            case "image/gif":
                return "gif";
            case "application/pdf":
                return "pdf";
            case "audio/mpeg":
                return "mp3";
            case "audio/mp4":
            case "audio/aac":
                return "m4a";
            case "video/mp4":
                return "mp4";
            case "text/plain":
                return "txt";
            case "application/zip":
                return "zip";
            default:
                return null;
        }
    }
}
