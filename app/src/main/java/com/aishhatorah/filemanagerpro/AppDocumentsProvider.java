package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Point;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.webkit.MimeTypeMap;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * ספק מסמכים מערכתי (קריאה בלבד) לחשיפת קבצי המשתמש בבוחר הקבצים של אנדרואיד
 * להעלאה ושליחה מאפליקציות אחרות — מאומת קנונית ומוגבל בגישה לגרסה הרגילה והכשרה.
 */
public class AppDocumentsProvider extends DocumentsProvider {

    public static final String DOC_ID_PREFIX = "doc:";
    public static final String ROOT_INTERNAL_ID = "fmp_internal";
    public static final String ROOT_SD_ID = "fmp_sd";
    public static final String ROOT_USB_PREFIX = "fmp_usb_";

    private static final String[] DEFAULT_ROOT_PROJECTION = new String[]{
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES
    };

    private static final String[] DEFAULT_DOCUMENT_PROJECTION = new String[]{
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) throws FileNotFoundException {
        MatrixCursor result = new MatrixCursor(
                projection != null ? projection : DEFAULT_ROOT_PROJECTION);
        Context ctx = getContext();
        if (ctx == null || !StorageUtils.hasAllStoragePermissions(ctx)) {
            return result;
        }

        List<File> allowedRoots = collectAllowedRoots(ctx);
        List<File> forbiddenDirs = collectForbiddenDirs(ctx);

        File internal = Environment.getExternalStorageDirectory();
        if (internal != null && internal.exists() && internal.canRead()) {
            try {
                File safe = resolveAuthorizedFile(encodeDocumentId(internal), allowedRoots, forbiddenDirs);
                if (safe != null) {
                    StorageUtils.StorageStat stat = StorageUtils.getInternalStorageStat();
                    addRootRow(result, ROOT_INTERNAL_ID, safe,
                            ctx.getString(R.string.doc_provider_root_internal),
                            ctx.getString(R.string.doc_provider_summary),
                            stat.available ? stat.freeBytes : -1L,
                            R.drawable.ic_folder);
                }
            } catch (IOException ignored) {
            }
        }

        StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(ctx);
        if (sd.available && sd.root != null && sd.root.exists() && sd.root.canRead()) {
            try {
                File safe = resolveAuthorizedFile(encodeDocumentId(sd.root), allowedRoots, forbiddenDirs);
                if (safe != null) {
                    addRootRow(result, ROOT_SD_ID, safe,
                            ctx.getString(R.string.doc_provider_root_sd),
                            ctx.getString(R.string.doc_provider_summary),
                            sd.freeBytes,
                            R.drawable.ic_sd_card);
                }
            } catch (IOException ignored) {
            }
        }

        List<StorageUtils.StorageStat> otgs = StorageUtils.getConnectedUsbOtgVolumes(ctx);
        for (int i = 0; i < otgs.size(); i++) {
            StorageUtils.StorageStat otg = otgs.get(i);
            if (otg.root == null || !otg.root.exists() || !otg.root.canRead()) continue;
            try {
                File safe = resolveAuthorizedFile(encodeDocumentId(otg.root), allowedRoots, forbiddenDirs);
                if (safe != null) {
                    String title = ctx.getString(R.string.doc_provider_root_usb);
                    if (otgs.size() > 1) {
                        title = title + " (" + otg.root.getName() + ")";
                    }
                    addRootRow(result, ROOT_USB_PREFIX + i, safe,
                            title,
                            ctx.getString(R.string.doc_provider_summary),
                            otg.freeBytes,
                            R.drawable.ic_usb_otg);
                }
            } catch (IOException ignored) {
            }
        }

        return result;
    }

    private static void addRootRow(
            MatrixCursor result,
            String rootId,
            File rootDir,
            String title,
            String summary,
            long availableBytes,
            int iconRes
    ) {
        String docId = encodeCanonicalPath(rootDir.getAbsolutePath());
        MatrixCursor.RowBuilder row = result.newRow();
        row.add(Root.COLUMN_ROOT_ID, rootId);
        row.add(Root.COLUMN_MIME_TYPES, "*/*");
        row.add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_IS_CHILD);
        row.add(Root.COLUMN_ICON, iconRes);
        row.add(Root.COLUMN_TITLE, title);
        row.add(Root.COLUMN_SUMMARY, summary);
        row.add(Root.COLUMN_DOCUMENT_ID, docId);
        if (availableBytes >= 0L) {
            row.add(Root.COLUMN_AVAILABLE_BYTES, availableBytes);
        } else {
            row.add(Root.COLUMN_AVAILABLE_BYTES, null);
        }
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        MatrixCursor result = new MatrixCursor(
                projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
        File file = requireAuthorizedFile(documentId);
        if (!shouldExposeDocument(file.getName(), file.isDirectory(), BuildConfig.KOSHER)) {
            throw new FileNotFoundException("Document blocked: " + documentId);
        }
        includeFile(result, file);
        return result;
    }

    @Override
    public Cursor queryChildDocuments(String parentDocumentId, String[] projection, String sortOrder)
            throws FileNotFoundException {
        MatrixCursor result = new MatrixCursor(
                projection != null ? projection : DEFAULT_DOCUMENT_PROJECTION);
        Context ctx = getContext();
        if (ctx == null || !StorageUtils.hasAllStoragePermissions(ctx)) {
            throw new FileNotFoundException("Storage permission required");
        }
        File parent = requireAuthorizedFile(parentDocumentId);
        if (!parent.isDirectory()) {
            throw new FileNotFoundException("Not a directory: " + parentDocumentId);
        }

        List<File> allowedRoots = collectAllowedRoots(ctx);
        List<File> forbiddenDirs = collectForbiddenDirs(ctx);
        File[] children = parent.listFiles();
        if (children != null && children.length > 0) {
            List<File> visible = new ArrayList<>(children.length);
            boolean showHidden = PrefsManager.isShowHidden(ctx);
            for (File child : children) {
                if (child == null || !child.exists()) continue;
                String name = child.getName();
                if (!showHidden && name.startsWith(".")) continue;
                if (!shouldExposeDocument(name, child.isDirectory(), BuildConfig.KOSHER)) continue;
                File validated = resolveAuthorizedFile(
                        encodeCanonicalPath(child.getAbsolutePath()), allowedRoots, forbiddenDirs);
                if (validated != null) {
                    visible.add(validated);
                }
            }
            Collections.sort(visible, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return StorageUtils.compareHebrewFirst(a.getName(), b.getName());
            });
            for (File f : visible) {
                includeFile(result, f);
            }
        }
        return result;
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode, @Nullable CancellationSignal signal)
            throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("Read-only provider rejects mode: " + mode);
        }
        File file = requireAuthorizedFile(documentId);
        if (!file.isFile()) {
            throw new FileNotFoundException("Not a file: " + documentId);
        }
        if (!shouldExposeDocument(file.getName(), false, BuildConfig.KOSHER)) {
            throw new FileNotFoundException("Blocked in this edition: " + documentId);
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public AssetFileDescriptor openDocumentThumbnail(
            String documentId, Point sizeHint, @Nullable CancellationSignal signal) throws FileNotFoundException {
        File file = requireAuthorizedFile(documentId);
        if (!file.isFile() || !shouldExposeDocument(file.getName(), false, BuildConfig.KOSHER)) {
            throw new FileNotFoundException("Thumbnail unavailable");
        }
        String nameLow = file.getName().toLowerCase(Locale.ROOT);
        if (BuildConfig.KOSHER && MediaFormatHelper.isVideoFile(nameLow)) {
            throw new FileNotFoundException("Video thumbnails disabled in kosher build");
        }
        if (!MediaFormatHelper.isImageFile(nameLow)) {
            throw new FileNotFoundException("Thumbnails supported only for images");
        }

        int reqW = sizeHint != null && sizeHint.x > 0 ? Math.min(512, sizeHint.x) : 256;
        int reqH = sizeHint != null && sizeHint.y > 0 ? Math.min(512, sizeHint.y) : 256;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            throw new FileNotFoundException("Unreadable image");
        }
        int sample = 1;
        while ((opts.outWidth / sample) > reqW * 2 && (opts.outHeight / sample) > reqH * 2) {
            sample *= 2;
        }
        opts.inJustDecodeBounds = false;
        opts.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) {
            throw new FileNotFoundException("Failed to decode thumbnail");
        }

        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            ParcelFileDescriptor readSide = pipe[0];
            ParcelFileDescriptor writeSide = pipe[1];
            Thread writer = new Thread(() -> {
                try (FileOutputStream fos = new FileOutputStream(writeSide.getFileDescriptor())) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, fos);
                    fos.flush();
                } catch (Throwable ignored) {
                } finally {
                    bmp.recycle();
                    try {
                        writeSide.close();
                    } catch (IOException ignored) {
                    }
                }
            }, "DocThumbPipe");
            writer.start();
            return new AssetFileDescriptor(readSide, 0, AssetFileDescriptor.UNKNOWN_LENGTH);
        } catch (IOException e) {
            bmp.recycle();
            throw new FileNotFoundException("Failed opening thumbnail pipe");
        }
    }

    @Override
    public boolean isChildDocument(String parentDocumentId, String documentId) {
        Context ctx = getContext();
        if (ctx == null || !StorageUtils.hasAllStoragePermissions(ctx)) return false;
        List<File> allowedRoots = collectAllowedRoots(ctx);
        List<File> forbiddenDirs = collectForbiddenDirs(ctx);
        File parent = resolveAuthorizedFile(parentDocumentId, allowedRoots, forbiddenDirs);
        File child = resolveAuthorizedFile(documentId, allowedRoots, forbiddenDirs);
        if (parent == null || child == null || !parent.isDirectory()) return false;
        return child.toPath().startsWith(parent.toPath());
    }

    @Override
    public String createDocument(String parentDocumentId, String mimeType, String displayName)
            throws FileNotFoundException {
        throw new UnsupportedOperationException("Read-only DocumentsProvider");
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        throw new UnsupportedOperationException("Read-only DocumentsProvider");
    }

    @Override
    public String renameDocument(String documentId, String displayName) throws FileNotFoundException {
        throw new UnsupportedOperationException("Read-only DocumentsProvider");
    }

    private File requireAuthorizedFile(String documentId) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || !StorageUtils.hasAllStoragePermissions(ctx)) {
            throw new FileNotFoundException("Storage permission required");
        }
        File resolved = resolveAuthorizedFile(
                documentId, collectAllowedRoots(ctx), collectForbiddenDirs(ctx));
        if (resolved == null || !resolved.exists()) {
            throw new FileNotFoundException("Unauthorized or missing document: " + documentId);
        }
        return resolved;
    }

    private static void includeFile(MatrixCursor result, File file) {
        String docId = encodeCanonicalPath(file.getAbsolutePath());
        boolean isDir = file.isDirectory();
        String mimeType = isDir
                ? Document.MIME_TYPE_DIR
                : resolveMimeType(file.getName());
        int flags = 0;
        if (!isDir && MediaFormatHelper.isImageFile(file.getName().toLowerCase(Locale.ROOT))) {
            flags |= Document.FLAG_SUPPORTS_THUMBNAIL;
        }
        MatrixCursor.RowBuilder row = result.newRow();
        row.add(Document.COLUMN_DOCUMENT_ID, docId);
        row.add(Document.COLUMN_MIME_TYPE, mimeType);
        row.add(Document.COLUMN_DISPLAY_NAME, file.getName());
        row.add(Document.COLUMN_LAST_MODIFIED, file.lastModified());
        row.add(Document.COLUMN_FLAGS, flags);
        row.add(Document.COLUMN_SIZE, isDir ? null : file.length());
    }

    private static String resolveMimeType(String fileName) {
        if (fileName == null) return "application/octet-stream";
        int dot = fileName.lastIndexOf('.');
        if (dot > 0 && dot < fileName.length() - 1) {
            String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
            try {
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (mime != null && !mime.isEmpty()) return mime;
            } catch (Throwable ignored) {
            }
        }
        return "application/octet-stream";
    }

    private static List<File> collectAllowedRoots(Context ctx) {
        Set<File> roots = new LinkedHashSet<>();
        File internal = Environment.getExternalStorageDirectory();
        if (internal != null && internal.exists()) roots.add(internal);
        StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(ctx);
        if (sd.available && sd.root != null) roots.add(sd.root);
        for (StorageUtils.StorageStat otg : StorageUtils.getConnectedUsbOtgVolumes(ctx)) {
            if (otg.root != null) roots.add(otg.root);
        }
        return new ArrayList<>(roots);
    }

    private static List<File> collectForbiddenDirs(Context ctx) {
        List<File> out = new ArrayList<>();
        if (ctx == null) return out;
        try {
            if (ctx.getFilesDir() != null) out.add(ctx.getFilesDir());
            if (ctx.getCacheDir() != null) out.add(ctx.getCacheDir());
            if (ctx.getApplicationInfo() != null && ctx.getApplicationInfo().dataDir != null) {
                out.add(new File(ctx.getApplicationInfo().dataDir));
            }
            File[] extFiles = ctx.getExternalFilesDirs(null);
            if (extFiles != null) out.addAll(Arrays.asList(extFiles));
            File[] extCache = ctx.getExternalCacheDirs();
            if (extCache != null) out.addAll(Arrays.asList(extCache));
            File trash = RecycleBinManager.getTrashDir(ctx);
            if (trash != null) out.add(trash);
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static String encodeDocumentId(File file) throws IOException {
        if (file == null) throw new IllegalArgumentException("file == null");
        return encodeCanonicalPath(file.getCanonicalPath());
    }

    public static String encodeCanonicalPath(String canonicalPath) {
        if (canonicalPath == null || canonicalPath.trim().isEmpty()) {
            throw new IllegalArgumentException("Empty canonical path");
        }
        String norm = canonicalPath.replace('\\', '/').trim();
        if (norm.contains("\0") || containsDotDotSegment(norm)) {
            throw new SecurityException("Traversal segment forbidden in documentId");
        }
        return DOC_ID_PREFIX + norm;
    }

    @Nullable
    public static String decodeDocumentId(@Nullable String documentId) {
        if (documentId == null || documentId.trim().isEmpty()) return null;
        String raw = documentId.trim();
        if (raw.startsWith(DOC_ID_PREFIX)) {
            raw = raw.substring(DOC_ID_PREFIX.length());
        }
        if (raw.isEmpty() || raw.contains("\0") || raw.contains("\\")) {
            return null;
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 32 || c == 127) return null;
        }
        if (!raw.startsWith("/") || containsDotDotSegment(raw)) {
            return null;
        }
        return raw;
    }

    private static boolean containsDotDotSegment(String pathStr) {
        String[] parts = pathStr.split("/");
        for (String p : parts) {
            if ("..".equals(p)) return true;
        }
        return false;
    }

    @Nullable
    public static File resolveAuthorizedFile(
            @Nullable String documentId,
            @Nullable List<File> allowedRoots,
            @Nullable List<File> forbiddenDirs
    ) {
        String rawPath = decodeDocumentId(documentId);
        if (rawPath == null || allowedRoots == null || allowedRoots.isEmpty()) return null;
        try {
            File targetRaw = new File(rawPath);
            // בדיקה מוקדמת גם לפני פתרון סימבוליות כדי לדחות ניסיונות גישה מחוץ לשורש
            Path rawNorm = targetRaw.toPath().toAbsolutePath().normalize();
            File targetCanonical = targetRaw.getCanonicalFile();
            Path canonPath = targetCanonical.toPath();

            boolean rawInsideRoot = false;
            boolean canonInsideRoot = false;
            for (File root : allowedRoots) {
                if (root == null) continue;
                Path rootCanon = root.getCanonicalFile().toPath();
                Path rootRawNorm = root.toPath().toAbsolutePath().normalize();
                if (rawNorm.startsWith(rootRawNorm) || rawNorm.startsWith(rootCanon)) {
                    rawInsideRoot = true;
                }
                if (canonPath.startsWith(rootCanon)) {
                    canonInsideRoot = true;
                }
            }
            if (!rawInsideRoot || !canonInsideRoot) {
                return null;
            }
            // אם המטרה או אב שלה הם קישור סימבולי היוצא מהשורשים, canonPath כבר מחוץ לשורשים ונדחה;
            // בנוסף נבדוק אם יש קישור סימבולי שיוצא לתיקיות פרטיות/אסורות:
            if (Files.isSymbolicLink(targetRaw.toPath())) {
                Path linkedCanon = targetCanonical.toPath();
                boolean linkTargetAllowed = false;
                for (File root : allowedRoots) {
                    if (root == null) continue;
                    if (linkedCanon.startsWith(root.getCanonicalFile().toPath())) {
                        linkTargetAllowed = true;
                        break;
                    }
                }
                if (!linkTargetAllowed) return null;
            }

            String canonStr = canonPath.toString().replace('\\', '/');
            if (canonStr.endsWith("/Android/data") || canonStr.contains("/Android/data/")
                    || canonStr.endsWith("/Android/obb") || canonStr.contains("/Android/obb/")
                    || canonStr.endsWith("/.FileManagerPro_Trash")
                    || canonStr.contains("/.FileManagerPro_Trash/")
                    || canonStr.endsWith("/.thumbnails")
                    || canonStr.contains("/.thumbnails/")) {
                return null;
            }

            if (forbiddenDirs != null) {
                for (File fDir : forbiddenDirs) {
                    if (fDir == null) continue;
                    try {
                        Path forbiddenCanon = fDir.getCanonicalFile().toPath();
                        if (canonPath.startsWith(forbiddenCanon) || rawNorm.startsWith(forbiddenCanon)) {
                            return null;
                        }
                    } catch (IOException ignored) {
                    }
                }
            }
            return targetCanonical;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean shouldExposeDocument(@Nullable String fileName, boolean isDir, boolean isKosher) {
        if (fileName == null || fileName.isEmpty() || ".".equals(fileName) || "..".equals(fileName)) {
            return false;
        }
        if (".FileManagerPro_Trash".equals(fileName) || ".thumbnails".equalsIgnoreCase(fileName)) {
            return false;
        }
        if (isKosher && !isDir && MediaFormatHelper.isVideoFile(fileName)) {
            return false;
        }
        return true;
    }
}
