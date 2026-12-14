package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * סעיפים ד, ט, יא, יב, 2, 23, 40, 41:
 * טוען אייקונים ותמונות ממוזערות עבור כל סוגי הקבצים:
 * - תמונות מכל הפורמטים (כולל GIF, HEIC, AVIF, WEBP, ICO; SVG ללא קריסה)
 * - עטיפת אלבום מוטמעת לכל פורמטי השמע
 * - פריים מקדים לכל פורמטי הוידאו
 * - אייקון אפליקציה מקורי עבור APK וכן לחבילות APKS / APKM / XAPK
 * - אייקונים ייחודיים לארכיונים (ZIP/TAR/GZ), לקוד תכנות, לגיבויי .bak ולטקסט
 */
public class FileThumbnailLoader {

    private static final ExecutorService THUMB_EXECUTOR = Executors.newFixedThreadPool(4);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static final LruCache<String, Bitmap> BITMAP_CACHE = new LruCache<String, Bitmap>(
            (int) Math.max(4096, Runtime.getRuntime().maxMemory() / 1024 / 8)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private static final Set<String> NO_EMBEDDED_ICON_KEYS = ConcurrentHashMap.newKeySet();

    public static void clearMemoryCache() {
        try {
            BITMAP_CACHE.evictAll();
            NO_EMBEDDED_ICON_KEYS.clear();
        } catch (Throwable ignored) {
        }
    }

    public static void bindFileIcon(Context context, File file, ImageView targetView) {
        if (file == null || targetView == null) return;

        if (file.isDirectory()) {
            targetView.setTag(null);
            targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            targetView.setImageResource(R.drawable.ic_folder);
            int accent = ThemeHelper.getAccentColor(context, PrefsManager.getThemeMode(context));
            targetView.setColorFilter(accent);
            return;
        }

        final String nameLower = file.getName().toLowerCase(Locale.ROOT);
        final boolean isTsFile = MediaFormatHelper.isMpegTsAmbiguousExtension(nameLower);
        MpegTsNormalizer.TsFormatInfo cachedTsInfo = isTsFile ? MpegTsNormalizer.getCachedTsLayoutIfPresent(file) : null;
        final int fallbackRes;
        if (isTsFile) {
            if (cachedTsInfo != null && cachedTsInfo.packetStride > 0) {
                fallbackRes = BuildConfig.KOSHER ? R.drawable.ic_video_blocked : R.drawable.ic_video;
            } else {
                fallbackRes = R.drawable.ic_code;
            }
        } else {
            fallbackRes = resolveFallbackDrawable(nameLower);
        }
        final String cacheKey = file.getAbsolutePath() + "@" + file.lastModified() + "@" + file.length();

        targetView.setTag(cacheKey);
        targetView.clearColorFilter();

        if (!PrefsManager.isShowThumbnails(context)) {
            targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            targetView.setImageResource(fallbackRes);
            applyFallbackTintIfNeeded(context, targetView, fallbackRes);
            return;
        }

        if (BuildConfig.KOSHER && MediaFormatHelper.isVideoFile(nameLower) && !isTsFile) {
            targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            targetView.setImageResource(R.drawable.ic_video_blocked);
            return;
        }

        Bitmap cached = BITMAP_CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            targetView.setImageBitmap(cached);
            return;
        }

        targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        targetView.setImageResource(fallbackRes);
        applyFallbackTintIfNeeded(context, targetView, fallbackRes);

        if (NO_EMBEDDED_ICON_KEYS.contains(cacheKey)) {
            return;
        }

        if (!supportsRealIconExtraction(nameLower, isTsFile)) {
            return;
        }

        final Context appCtx = context.getApplicationContext();
        THUMB_EXECUTOR.execute(() -> {
            if (!cacheKey.equals(targetView.getTag())) {
                return;
            }
            if (isTsFile) {
                boolean tsIsVideo = MediaFormatHelper.isVideoFile(file);
                if (!tsIsVideo) {
                    if (NO_EMBEDDED_ICON_KEYS.size() > 4000) {
                        NO_EMBEDDED_ICON_KEYS.clear();
                    }
                    NO_EMBEDDED_ICON_KEYS.add(cacheKey);
                    return;
                }
                if (BuildConfig.KOSHER) {
                    MAIN_HANDLER.post(() -> {
                        if (cacheKey.equals(targetView.getTag())) {
                            targetView.clearColorFilter();
                            targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            targetView.setImageResource(R.drawable.ic_video_blocked);
                        }
                    });
                    return;
                }
            }
            Bitmap extracted = extractRealFileBitmap(appCtx, file, nameLower, 224);
            if (extracted != null) {
                Bitmap rounded = createRoundedSquareBitmap(extracted, 224, 30f);
                if (rounded != extracted && !extracted.isRecycled()) {
                    extracted.recycle();
                }
                BITMAP_CACHE.put(cacheKey, rounded);
                MAIN_HANDLER.post(() -> {
                    if (cacheKey.equals(targetView.getTag())) {
                        targetView.clearColorFilter();
                        targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        targetView.setImageBitmap(rounded);
                    }
                });
            } else {
                if (isTsFile) {
                    MAIN_HANDLER.post(() -> {
                        if (cacheKey.equals(targetView.getTag())) {
                            targetView.clearColorFilter();
                            targetView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            targetView.setImageResource(BuildConfig.KOSHER
                                    ? R.drawable.ic_video_blocked
                                    : R.drawable.ic_video);
                        }
                    });
                }
                if (NO_EMBEDDED_ICON_KEYS.size() > 4000) {
                    NO_EMBEDDED_ICON_KEYS.clear();
                }
                NO_EMBEDDED_ICON_KEYS.add(cacheKey);
            }
        });
    }

    private static void applyFallbackTintIfNeeded(Context context, ImageView targetView, int fallbackRes) {
        if (context == null || targetView == null) return;
        if (fallbackRes == R.drawable.ic_code) {
            boolean dark = ThemeHelper.isDarkSurface(context, PrefsManager.getThemeMode(context));
            int codeTint = android.graphics.Color.parseColor(dark ? "#38BDF8" : "#0284C7");
            targetView.setColorFilter(codeTint);
        }
    }

    public static Bitmap extractAudioEmbeddedArt(File audioFile, int targetSizePx) {
        if (audioFile == null || !audioFile.exists()) return null;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(audioFile.getAbsolutePath());
            byte[] artBytes = retriever.getEmbeddedPicture();
            if (artBytes != null && artBytes.length > 0) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length, bounds);
                int sample = 1;
                while (bounds.outWidth / sample > targetSizePx * 2 || bounds.outHeight / sample > targetSizePx * 2) {
                    sample *= 2;
                }
                BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
                decodeOpts.inSampleSize = sample;
                return BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length, decodeOpts);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Bitmap extractRealFileBitmap(Context context, File file, String lower, int sizePx) {
        String path = file.getAbsolutePath();
        try {
            if (MediaFormatHelper.isSvgFile(lower)) {
                return SvgThumbnailRenderer.renderFileThumbnail(file, sizePx);
            }
            if (MediaFormatHelper.isImageFile(lower)) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, bounds);
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    int sample = 1;
                    while (bounds.outWidth / sample > sizePx * 2 || bounds.outHeight / sample > sizePx * 2) {
                        sample *= 2;
                    }
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    Bitmap decoded = BitmapFactory.decodeFile(path, opts);
                    if (decoded != null) return decoded;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.Source src = ImageDecoder.createSource(file);
                    return ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setTargetSize(sizePx, sizePx);
                    });
                }
                return null;
            }

            if (MediaFormatHelper.isAudioFile(lower)) {
                return extractAudioEmbeddedArt(file, sizePx);
            }

            if (MediaFormatHelper.isVideoFile(file)) {
                if (BuildConfig.KOSHER) return null;
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                Closeable normalizedDs = null;
                try {
                    normalizedDs = MpegTsNormalizer.setMediaMetadataRetrieverSource(retriever, file);
                    Bitmap frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (frame == null) {
                        frame = retriever.getFrameAtTime();
                    }
                    if (frame != null) {
                        return ThumbnailUtils.extractThumbnail(frame, sizePx, sizePx);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        retriever.release();
                    } catch (Throwable ignored) {
                    }
                    if (normalizedDs != null) {
                        try {
                            normalizedDs.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                return ThumbnailUtils.createVideoThumbnail(path, MediaStore.Images.Thumbnails.MINI_KIND);
            }

            if (MediaFormatHelper.isInstallableAppPackage(lower)) {
                Bitmap directApkIcon = extractApkArchiveIcon(context, path, sizePx);
                if (directApkIcon != null) return directApkIcon;
                return extractBundleIcon(context, file, sizePx);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Bitmap extractApkArchiveIcon(Context context, String apkPath, int sizePx) {
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo pkgInfo = pm.getPackageArchiveInfo(apkPath, 0);
            if (pkgInfo != null && pkgInfo.applicationInfo != null) {
                ApplicationInfo appInfo = pkgInfo.applicationInfo;
                appInfo.sourceDir = apkPath;
                appInfo.publicSourceDir = apkPath;
                Drawable iconDrawable = appInfo.loadIcon(pm);
                if (iconDrawable != null) {
                    return drawableToBitmap(iconDrawable, sizePx);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Bitmap extractBundleIcon(Context context, File bundleFile, int sizePx) {
        File tempBaseApk = null;
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(bundleFile)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (name.equals("icon.png") || name.endsWith("/icon.png")) {
                    java.io.ByteArrayOutputStream iconBaos = new java.io.ByteArrayOutputStream();
                    byte[] iBuf = new byte[8192];
                    int ir;
                    int total = 0;
                    while ((ir = zis.read(iBuf)) != -1 && total < 2 * 1024 * 1024) {
                        iconBaos.write(iBuf, 0, ir);
                        total += ir;
                    }
                    byte[] iconData = iconBaos.toByteArray();
                    BitmapFactory.Options ib = new BitmapFactory.Options();
                    ib.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(iconData, 0, iconData.length, ib);
                    int iSample = 1;
                    while (ib.outWidth / iSample > sizePx * 2 || ib.outHeight / iSample > sizePx * 2) {
                        iSample *= 2;
                    }
                    BitmapFactory.Options iOpts = new BitmapFactory.Options();
                    iOpts.inSampleSize = iSample;
                    Bitmap b = BitmapFactory.decodeByteArray(iconData, 0, iconData.length, iOpts);
                    if (b != null) return b;
                } else if (tempBaseApk == null && (name.equals("base.apk") || name.endsWith("/base.apk") || name.endsWith(".apk"))) {
                    tempBaseApk = File.createTempFile("bundle_icon_", ".apk", context.getCacheDir());
                    try (FileOutputStream fos = new FileOutputStream(tempBaseApk)) {
                        byte[] buf = new byte[8192];
                        int r;
                        while ((r = zis.read(buf)) != -1) fos.write(buf, 0, r);
                    }
                }
            }
            if (tempBaseApk != null) {
                return extractApkArchiveIcon(context, tempBaseApk.getAbsolutePath(), sizePx);
            }
        } catch (Throwable ignored) {
        } finally {
            if (tempBaseApk != null) {
                //noinspection ResultOfMethodCallIgnored
                tempBaseApk.delete();
            }
        }
        return null;
    }

    private static Bitmap drawableToBitmap(Drawable drawable, int sizePx) {
        if (drawable instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) drawable).getBitmap();
            if (b != null && !b.isRecycled()) {
                return Bitmap.createScaledBitmap(b, sizePx, sizePx, true);
            }
        }
        int w = drawable.getIntrinsicWidth() > 0 ? drawable.getIntrinsicWidth() : sizePx;
        int h = drawable.getIntrinsicHeight() > 0 ? drawable.getIntrinsicHeight() : sizePx;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);
        return bmp;
    }

    public static Bitmap createRoundedSquareBitmap(Bitmap src, int sizePx, float radiusPx) {
        Bitmap scaled = ThumbnailUtils.extractThumbnail(src, sizePx, sizePx);
        if (scaled == null) return src;
        Bitmap output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(new BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        RectF rect = new RectF(0f, 0f, sizePx, sizePx);
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint);
        if (scaled != src && !scaled.isRecycled()) {
            scaled.recycle();
        }
        return output;
    }

    public static int resolveFallbackDrawable(String lower) {
        if (MediaFormatHelper.isImageFile(lower)) return R.drawable.ic_images;
        if (MediaFormatHelper.isAudioFile(lower)) return R.drawable.ic_audio;
        if (MediaFormatHelper.isVideoFile(lower) && !MediaFormatHelper.isMpegTsAmbiguousExtension(lower)) {
            return BuildConfig.KOSHER ? R.drawable.ic_video_blocked : R.drawable.ic_video;
        }
        if (MediaFormatHelper.isInstallableAppPackage(lower)) return R.drawable.ic_apps;
        if (MediaFormatHelper.isContactFile(lower)) return R.drawable.ic_contacts;
        if (MediaFormatHelper.isFontFile(lower)) {
            return R.drawable.ic_file_font;
        }
        if (endsWithAny(lower, ".bin", ".img", ".iso", ".rom", ".nrg", ".mdf", ".vmdk", ".ova", ".dmg")) {
            return R.drawable.ic_file_drive;
        }
        if (endsWithAny(lower, ".exe", ".msi", ".dll", ".so", ".elf", ".deb", ".rpm", ".appimage", ".sys")) {
            return R.drawable.ic_file_exe;
        }
        if (endsWithAny(lower, ".db", ".sqlite", ".sqlite3", ".mdb", ".accdb")) {
            return R.drawable.ic_file_database;
        }
        if (MediaFormatHelper.isZipOrArchiveFile(lower)
                || endsWithAny(lower, ".rar", ".7z", ".tar", ".gz", ".bz2", ".xz")) {
            return R.drawable.ic_zip_archive;
        }
        if (MediaFormatHelper.isBackupFile(lower)) {
            return R.drawable.ic_text_file;
        }
        if (MediaFormatHelper.isTokDocument(lower)) {
            return R.drawable.ic_documents;
        }
        if (MediaFormatHelper.isCodeOrSyntaxFile(lower)) {
            return R.drawable.ic_code;
        }
        if (MediaFormatHelper.isTextFile(lower)) {
            return R.drawable.ic_text_file;
        }
        if (MediaFormatHelper.isDocumentFile(lower)) {
            return R.drawable.ic_documents;
        }
        return R.drawable.ic_file_generic;
    }

    private static boolean supportsRealIconExtraction(String lower, boolean isTsFile) {
        if (BuildConfig.KOSHER && MediaFormatHelper.isVideoFile(lower) && !isTsFile) {
            return false;
        }
        return MediaFormatHelper.isImageFile(lower)
                || MediaFormatHelper.isAudioFile(lower)
                || MediaFormatHelper.isVideoFile(lower)
                || MediaFormatHelper.isInstallableAppPackage(lower);
    }

    private static boolean endsWithAny(String name, String... exts) {
        for (String e : exts) {
            if (name.endsWith(e)) return true;
        }
        return false;
    }
}
