package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.net.Uri;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * מרכז הפקת מזהי URI לשיתוף ופתיחה דרך FileProvider ללא root-path או files-path,
 * תוך העתקה בטוחה לתיקיית cache מורשית בעת הצורך (למשל מקבצי SD/OTG או לוגים).
 */
public final class ShareUriHelper {

    public static final String SUBDIR_SHARE_TMP = "share_tmp";
    public static final String SUBDIR_DIAG_LOGS = "diag_logs";
    public static final String SUBDIR_UPDATES = "updates";
    public static final String SUBDIR_PKG_STAGE = "pkg_stage";

    private static final long MAX_STAGED_SHARE_BYTES = 128L * 1024L * 1024L;

    private ShareUriHelper() {
    }

    public static Uri getUriForAllowedFile(Context context, File file) throws IOException {
        if (context == null || file == null) {
            throw new IllegalArgumentException("Missing context or file");
        }
        String authority = context.getPackageName() + ".fileprovider";
        try {
            return FileProvider.getUriForFile(context, authority, file);
        } catch (IllegalArgumentException outsideConfiguredRoots) {
            // קובץ שנמצא על כרטיס SD חיצוני או כונן USB OTG אינו מכוסה תחת external-path ללא root-path:
            // עבור קבצים סבירים מעתיקים לתת-תיקייה ייעודית מותרת ב-cache כדי לשתף בבטחה.
            long len = file.length();
            if (!file.isFile() || len <= 0L || len > MAX_STAGED_SHARE_BYTES) {
                throw outsideConfiguredRoots;
            }
            File shareDir = new File(context.getCacheDir(), SUBDIR_SHARE_TMP);
            if (!shareDir.exists() && !shareDir.mkdirs()) {
                throw new IOException("Unable to prepare share cache dir");
            }
            String safeName = file.getName().replaceAll("[\\\\/:*?\"<>|]", "_");
            if (safeName.isEmpty()) safeName = "shared_file";
            File staged = new File(shareDir, safeName);
            Files.copy(file.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return FileProvider.getUriForFile(context, authority, staged);
        }
    }

    public static Uri getLogShareUri(Context context, File exportedLogFile) throws IOException {
        if (context == null || exportedLogFile == null) {
            throw new IllegalArgumentException("Missing log file");
        }
        String authority = context.getPackageName() + ".fileprovider";
        try {
            return FileProvider.getUriForFile(context, authority, exportedLogFile);
        } catch (IllegalArgumentException outsideConfiguredRoots) {
            File diagDir = new File(context.getCacheDir(), SUBDIR_DIAG_LOGS);
            if (!diagDir.exists() && !diagDir.mkdirs()) {
                throw new IOException("Unable to prepare diagnostic share dir");
            }
            File staged = new File(diagDir, exportedLogFile.getName());
            Files.copy(exportedLogFile.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return FileProvider.getUriForFile(context, authority, staged);
        }
    }

    public static void notifyShareUnavailable(Context context) {
        if (context == null) return;
        Toast.makeText(context, context.getString(R.string.share_file_outside_scope), Toast.LENGTH_SHORT).show();
    }
}
