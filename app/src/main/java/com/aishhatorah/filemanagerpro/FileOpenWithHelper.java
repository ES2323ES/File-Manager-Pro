package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.util.Locale;

/**
 * סעיפים 6, 14, 32: מערכת "פתיחה באמצעות" + זיהוי קבצים לא מוכרים + זכירת בחירת "תמיד" או "פעם אחת".
 */
public final class FileOpenWithHelper {

    public static final String ACTION_INTERNAL_CODE = "internal_code";
    public static final String ACTION_INTERNAL_IMAGE = "internal_image";
    public static final String ACTION_INTERNAL_AUDIO = "internal_audio";
    public static final String ACTION_INTERNAL_VIDEO = "internal_video";
    public static final String ACTION_INTERNAL_ARCHIVE = "internal_archive";
    public static final String ACTION_INTERNAL_FONT = "internal_font";
    public static final String ACTION_INTERNAL_CONTACTS = "internal_contacts";
    public static final String ACTION_SYSTEM_APP = "system_app";

    private FileOpenWithHelper() {
    }

    public static boolean tryOpenByDefaultOrBuiltin(Activity activity, File file) {
        return tryOpenByDefaultOrBuiltin(activity, file, null, false);
    }

    public static boolean tryOpenByDefaultOrBuiltin(
            Activity activity,
            File file,
            java.util.ArrayList<String> mediaList,
            boolean scopedOnly
    ) {
        if (activity == null || file == null || !file.exists()) return false;
        String name = file.getName();
        String ext = MediaFormatHelper.getExtensionNormalized(name);

        // סעיף 32: בדוק אם המשתמש הגדיר "תמיד" לסיומת זו
        if (!ext.isEmpty()) {
            String savedDefault = PrefsManager.getDefaultOpenAction(activity, ext);
            if (!savedDefault.isEmpty()) {
                executeOpenAction(activity, file, savedDefault, mediaList, scopedOnly);
                return true;
            }
        }

        // חבילות התקנה לאנדרואיד
        if (MediaFormatHelper.isInstallableAppPackage(name)) {
            AppPackageInstaller.inspectAndInstall(activity, file);
            return true;
        }

        // סעיף 6: בחירת מנוע פנימי vs מערכת לוידאו / תמונות / אודיו
        if (MediaFormatHelper.isVideoFile(file)) {
            if (BuildConfig.KOSHER) {
                Toast.makeText(activity, activity.getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                return true;
            }
            executeOpenAction(activity, file,
                    PrefsManager.isUseInternalVideoPlayer(activity) ? ACTION_INTERNAL_VIDEO : ACTION_SYSTEM_APP,
                    mediaList, scopedOnly);
            return true;
        }
        if (MediaFormatHelper.isImageFile(name)) {
            executeOpenAction(activity, file,
                    PrefsManager.isUseInternalImageViewer(activity) ? ACTION_INTERNAL_IMAGE : ACTION_SYSTEM_APP,
                    mediaList, scopedOnly);
            return true;
        }
        if (MediaFormatHelper.isAudioFile(name)) {
            executeOpenAction(activity, file,
                    PrefsManager.isUseInternalAudioPlayer(activity) ? ACTION_INTERNAL_AUDIO : ACTION_SYSTEM_APP,
                    mediaList, scopedOnly);
            return true;
        }

        // ארכיונים
        if (MediaFormatHelper.isZipOrArchiveFile(name)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_ARCHIVE, mediaList, scopedOnly);
            return true;
        }

        // גופנים (.ttf / .otf / .ttc / .woff / .woff2)
        if (MediaFormatHelper.isFontFile(name)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_FONT, mediaList, scopedOnly);
            return true;
        }

        // קבצי גיבוי אנשי קשר (.vcf / .vcard)
        if (MediaFormatHelper.isContactFile(name)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_CONTACTS, mediaList, scopedOnly);
            return true;
        }

        // קבצי קוד וטקסט מתקדמים
        if (MediaFormatHelper.isTextFile(name) || MediaFormatHelper.isCodeOrSyntaxFile(name)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_CODE, mediaList, scopedOnly);
            return true;
        }

        // PDF / Office במסמך מובנה
        if (MediaFormatHelper.isDocumentFile(name)) {
            Intent i = new Intent(activity, BuiltInViewerActivity.class);
            i.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, file.getAbsolutePath());
            activity.startActivity(i);
            return true;
        }

        // סעיף 14: קובץ לא מוכר -> הצג תיבת "פתח כ..."
        showOpenAsDialog(activity, file);
        return true;
    }

    public static void openExternalFileDirect(Activity activity, File file, String mimeHint, Runnable onClosedDialogOnly) {
        if (activity == null || file == null || !file.exists()) {
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        String name = file.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        String mime = mimeHint != null ? mimeHint.toLowerCase(Locale.ROOT) : "";

        if (MediaFormatHelper.isInstallableAppPackage(name)
                || "application/vnd.android.package-archive".equals(mime)
                || "application/x-apks".equals(mime)
                || "application/x-apk".equals(mime)) {
            AppPackageInstaller.inspectAndInstall(activity, file, onClosedDialogOnly);
            return;
        }

        if (MediaFormatHelper.isVideoFile(file)
                || (mime.startsWith("video/") && !MediaFormatHelper.isMpegTsAmbiguousExtension(name))) {
            if (BuildConfig.KOSHER) {
                Toast.makeText(activity, activity.getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                if (onClosedDialogOnly != null) onClosedDialogOnly.run();
                return;
            }
            executeOpenAction(activity, file, ACTION_INTERNAL_VIDEO);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isImageFile(name) || mime.startsWith("image/")) {
            executeOpenAction(activity, file, ACTION_INTERNAL_IMAGE);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isAudioFile(name) || mime.startsWith("audio/")) {
            executeOpenAction(activity, file, ACTION_INTERNAL_AUDIO);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isZipOrArchiveFile(name)
                || "application/zip".equals(mime)
                || "application/x-zip-compressed".equals(mime)
                || "application/x-tar".equals(mime)
                || "application/gzip".equals(mime)
                || "application/x-gzip".equals(mime)
                || "application/vnd.rar".equals(mime)
                || "application/x-rar-compressed".equals(mime)
                || "application/x-7z-compressed".equals(mime)
                || "application/java-archive".equals(mime)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_ARCHIVE);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isPdfFile(name)
                || "application/pdf".equals(mime)
                || MediaFormatHelper.isDocumentFile(name)
                || lower.endsWith(".docx") || lower.endsWith(".xlsx") || lower.endsWith(".pptx")
                || lower.endsWith(".odt") || lower.endsWith(".ods") || lower.endsWith(".odp")
                || lower.endsWith(".tok")) {
            if ((MediaFormatHelper.isTextFile(name) || MediaFormatHelper.isCodeOrSyntaxFile(name))
                    && !MediaFormatHelper.isPdfFile(name)
                    && !"application/pdf".equals(mime)) {
                executeOpenAction(activity, file, ACTION_INTERNAL_CODE);
            } else {
                Intent i = new Intent(activity, BuiltInViewerActivity.class);
                i.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, file.getAbsolutePath());
                activity.startActivity(i);
            }
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isFontFile(name)
                || mime.startsWith("font/")
                || "application/x-font-ttf".equals(mime)
                || "application/font-sfnt".equals(mime)
                || "application/font-woff".equals(mime)
                || "application/font-woff2".equals(mime)
                || "application/x-font-woff".equals(mime)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_FONT);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isContactFile(name)
                || "text/vcard".equals(mime)
                || "text/x-vcard".equals(mime)
                || "text/directory".equals(mime)) {
            executeOpenAction(activity, file, ACTION_INTERNAL_CONTACTS);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }
        if (MediaFormatHelper.isTextFile(name) || MediaFormatHelper.isCodeOrSyntaxFile(name) || mime.startsWith("text/")) {
            executeOpenAction(activity, file, ACTION_INTERNAL_CODE);
            if (onClosedDialogOnly != null) onClosedDialogOnly.run();
            return;
        }

        showOpenAsDialog(activity, file, onClosedDialogOnly);
    }

    public static void showOpenAsDialog(Activity activity, File file) {
        showOpenAsDialog(activity, file, null);
    }

    public static void showOpenAsDialog(Activity activity, File file, Runnable onFinished) {
        String ext = MediaFormatHelper.getExtensionNormalized(file.getName());
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);

        String[] labels = BuildConfig.KOSHER
                ? new String[]{
                "מסמך / טקסט / קוד",
                "תמונה",
                "שמע (אודיו)",
                "ארכיון דחוס",
                "גופן (תצוגה מקדימה)",
                "אנשי קשר (גיבוי VCF)",
                "אפליקציית מערכת חיצונית"
        }
                : new String[]{
                "מסמך / טקסט / קוד",
                "תמונה",
                "שמע (אודיו)",
                "וידאו (סרטון)",
                "ארכיון דחוס",
                "גופן (תצוגה מקדימה)",
                "אנשי קשר (גיבוי VCF)",
                "אפליקציית מערכת חיצונית"
        };
        String[] actions = BuildConfig.KOSHER
                ? new String[]{
                ACTION_INTERNAL_CODE,
                ACTION_INTERNAL_IMAGE,
                ACTION_INTERNAL_AUDIO,
                ACTION_INTERNAL_ARCHIVE,
                ACTION_INTERNAL_FONT,
                ACTION_INTERNAL_CONTACTS,
                ACTION_SYSTEM_APP
        }
                : new String[]{
                ACTION_INTERNAL_CODE,
                ACTION_INTERNAL_IMAGE,
                ACTION_INTERNAL_AUDIO,
                ACTION_INTERNAL_VIDEO,
                ACTION_INTERNAL_ARCHIVE,
                ACTION_INTERNAL_FONT,
                ACTION_INTERNAL_CONTACTS,
                ACTION_SYSTEM_APP
        };

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);

        RadioGroup rg = new RadioGroup(activity);
        rg.setOrientation(RadioGroup.VERTICAL);
        for (int i = 0; i < labels.length; i++) {
            RadioButton rb = new RadioButton(activity);
            rb.setId(1000 + i);
            rb.setText(labels[i]);
            rb.setTextColor(textPrimary);
            rb.setPadding(8, 10, 8, 10);
            if (i == 0) rb.setChecked(true);
            rg.addView(rb);
        }
        panel.addView(rg);

        android.app.AlertDialog dlg = ThemedDialogHelper.showCustomDialog(
                activity,
                "פתיחה באמצעות — " + file.getName(),
                "בחר כיצד לפתוח את הקובץ. תוכל לבחור \"תמיד\" כדי לשמור לסיומת זו:",
                panel,
                "פעם אחת",
                () -> {
                    int sel = rg.getCheckedRadioButtonId() - 1000;
                    if (sel < 0 || sel >= actions.length) sel = 0;
                    executeOpenAction(activity, file, actions[sel]);
                    if (onFinished != null) onFinished.run();
                },
                ext.isEmpty() ? null : "תמיד (" + ext + ")",
                () -> {
                    int sel = rg.getCheckedRadioButtonId() - 1000;
                    if (sel < 0 || sel >= actions.length) sel = 0;
                    PrefsManager.setDefaultOpenAction(activity, ext, actions[sel]);
                    executeOpenAction(activity, file, actions[sel]);
                    if (onFinished != null) onFinished.run();
                },
                true
        );
        if (dlg != null && onFinished != null) {
            dlg.setOnCancelListener(d -> onFinished.run());
        }
    }

    public static void executeOpenAction(Activity activity, File file, String action) {
        executeOpenAction(activity, file, action, null, false);
    }

    public static void executeOpenAction(
            Activity activity,
            File file,
            String action,
            java.util.ArrayList<String> mediaList,
            boolean scopedOnly
    ) {
        try {
            if (BuildConfig.KOSHER && (ACTION_INTERNAL_VIDEO.equals(action)
                    || (ACTION_SYSTEM_APP.equals(action) && MediaFormatHelper.isVideoFile(file)))) {
                Toast.makeText(activity, activity.getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                return;
            }
            if (ACTION_INTERNAL_CODE.equals(action)) {
                Intent i = new Intent(activity, CodeEditorActivity.class);
                i.putExtra(CodeEditorActivity.EXTRA_FILE_PATH, file.getAbsolutePath());
                activity.startActivity(i);
                return;
            }
            if (ACTION_SYSTEM_APP.equals(action)) {
                openWithSystemChooser(activity, file);
                return;
            }
            Intent i = new Intent(activity, BuiltInViewerActivity.class);
            i.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, file.getAbsolutePath());
            i.putExtra(BuiltInViewerActivity.EXTRA_FORCE_TYPE, action);
            if (mediaList != null && !mediaList.isEmpty()) {
                i.putStringArrayListExtra(BuiltInViewerActivity.EXTRA_MEDIA_LIST, mediaList);
                i.putExtra(BuiltInViewerActivity.EXTRA_SCOPED_LIST_ONLY, scopedOnly);
            }
            activity.startActivity(i);
        } catch (Throwable t) {
            AppLogger.error(activity, "OpenWith", "Failed opening file", t);
            Toast.makeText(activity, "לא ניתן לפתוח קובץ זה: " + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    public static void openWithSystemChooser(Activity activity, File file) {
        try {
            Uri uri = ShareUriHelper.getUriForAllowedFile(activity, file);
            String mime = guessMimeType(file.getName());
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mime);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(Intent.createChooser(view, "פתיחה באמצעות"));
        } catch (IllegalArgumentException scopeEx) {
            ShareUriHelper.notifyShareUnavailable(activity);
        } catch (Throwable t) {
            Toast.makeText(activity, "אין אפליקציית מערכת מתאימה לסוג קובץ זה", Toast.LENGTH_SHORT).show();
        }
    }

    public static String guessMimeType(String fileName) {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (MediaFormatHelper.isVideoFile(lower) && !MediaFormatHelper.isMpegTsAmbiguousExtension(lower)) return "video/*";
        if (MediaFormatHelper.isImageFile(lower)) return "image/*";
        if (MediaFormatHelper.isAudioFile(lower)) return "audio/*";
        if (MediaFormatHelper.isPdfFile(lower)) return "application/pdf";
        if (MediaFormatHelper.isContactFile(lower)) return "text/vcard";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".otf")) return "font/otf";
        if (MediaFormatHelper.isTextFile(lower)) return "text/plain";
        int dot = lower.lastIndexOf('.');
        if (dot > 0 && dot < lower.length() - 1) {
            String ext = lower.substring(dot + 1);
            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (m != null) return m;
        }
        return "*/*";
    }
}
