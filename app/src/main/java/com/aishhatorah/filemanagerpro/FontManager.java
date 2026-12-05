package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * מנהל גופנים גלובלי: תומך בגופני עברית מובנים (SIL OFL) ובטעינת קובץ גופן חיצוני (.ttf / .otf),
 * תוך שמירה על משקלי Bold/Italic ועל טקסטי קוד ב-Monospace.
 */
public final class FontManager {

    public static final String KEY_SYSTEM = "system";
    public static final String KEY_HEEBO = "heebo";
    public static final String KEY_FRANK = "frank";
    public static final String KEY_ASSISTANT = "assistant";
    public static final String KEY_VARELA = "varela";
    public static final String KEY_RUBIK = "rubik";
    public static final String KEY_CUSTOM = "custom";

    public static final String TAG_KEEP_FONT = "keep_font";
    public static final String TAG_KEEP_MONOSPACE = "keep_monospace";

    private static final long MAX_CUSTOM_FONT_BYTES = 12L * 1024L * 1024L;

    public static final class FontOption {
        public final String key;
        public final String assetPath;
        public final int titleRes;
        public final String shortNameHe;

        FontOption(String key, String assetPath, int titleRes, String shortNameHe) {
            this.key = key;
            this.assetPath = assetPath;
            this.titleRes = titleRes;
            this.shortNameHe = shortNameHe;
        }
    }

    private static final List<FontOption> BUILT_IN_OPTIONS = Collections.unmodifiableList(Arrays.asList(
            new FontOption(KEY_SYSTEM, null, R.string.settings_font_system, "מערכת"),
            new FontOption(KEY_HEEBO, "fonts/heebo.ttf", R.string.settings_font_heebo, "מודרני"),
            new FontOption(KEY_FRANK, "fonts/frank.ttf", R.string.settings_font_frank, "קלאסי"),
            new FontOption(KEY_ASSISTANT, "fonts/assistant.ttf", R.string.settings_font_assistant, "אלגנטי"),
            new FontOption(KEY_VARELA, "fonts/varela.ttf", R.string.settings_font_varela, "עגול"),
            new FontOption(KEY_RUBIK, "fonts/rubik.ttf", R.string.settings_font_rubik, "גיאומטרי")
    ));

    private static volatile boolean hasAppliedCustomInProcess = false;
    private static String cachedSignature = null;
    private static Typeface cachedRegular = null;
    private static Typeface cachedBold = null;
    private static Typeface cachedItalic = null;
    private static Typeface cachedBoldItalic = null;

    private FontManager() {
    }

    public static List<FontOption> getBuiltInOptions() {
        return BUILT_IN_OPTIONS;
    }

    public static boolean isSupportedFontFileName(String name) {
        if (name == null) return false;
        String lower = name.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".ttf") || lower.endsWith(".otf");
    }

    public static boolean isValidFontHeader(byte[] header) {
        if (header == null || header.length < 4) return false;
        int b0 = header[0] & 0xFF;
        int b1 = header[1] & 0xFF;
        int b2 = header[2] & 0xFF;
        int b3 = header[3] & 0xFF;
        // TrueType 0x00010000
        if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true;
        // OpenType CFF 'OTTO'
        if (b0 == 'O' && b1 == 'T' && b2 == 'T' && b3 == 'O') return true;
        // Apple/AAT 'true'
        if (b0 == 't' && b1 == 'r' && b2 == 'u' && b3 == 'e') return true;
        // Type1 'typ1'
        return b0 == 't' && b1 == 'y' && b2 == 'p' && b3 == '1';
    }

    public static void invalidateCache() {
        synchronized (FontManager.class) {
            cachedSignature = null;
            cachedRegular = null;
            cachedBold = null;
            cachedItalic = null;
            cachedBoldItalic = null;
        }
    }

    public static String getActiveFontDisplayName(Context ctx) {
        if (ctx == null) return "מערכת";
        String key = PrefsManager.getAppFontKey(ctx);
        if (KEY_CUSTOM.equals(key)) {
            String customPath = PrefsManager.getCustomFontPath(ctx);
            if (!customPath.isEmpty() && new File(customPath).exists()) {
                String name = PrefsManager.getCustomFontDisplayName(ctx);
                if (name.isEmpty()) {
                    name = new File(customPath).getName();
                }
                return ctx.getString(R.string.settings_font_custom_prefix, name);
            }
            return ctx.getString(R.string.settings_font_system);
        }
        for (FontOption opt : BUILT_IN_OPTIONS) {
            if (opt.key.equals(key)) {
                return opt.shortNameHe;
            }
        }
        return ctx.getString(R.string.settings_font_system);
    }

    public static Typeface getBaseTypefaceForOption(Context ctx, String key) {
        if (ctx == null || key == null || KEY_SYSTEM.equals(key)) {
            return Typeface.DEFAULT;
        }
        if (KEY_CUSTOM.equals(key)) {
            String path = PrefsManager.getCustomFontPath(ctx);
            if (!path.isEmpty()) {
                File f = new File(path);
                if (f.exists() && f.isFile()) {
                    try {
                        Typeface tf = Typeface.createFromFile(f);
                        if (tf != null) return tf;
                    } catch (Throwable ignored) {
                    }
                }
            }
            return Typeface.DEFAULT;
        }
        for (FontOption opt : BUILT_IN_OPTIONS) {
            if (opt.key.equals(key) && opt.assetPath != null) {
                try {
                    return Typeface.createFromAsset(ctx.getAssets(), opt.assetPath);
                } catch (Throwable ignored) {
                    return Typeface.DEFAULT;
                }
            }
        }
        return Typeface.DEFAULT;
    }

    public static Typeface getActiveTypeface(Context ctx, int style) {
        if (ctx == null) return null;
        String key = PrefsManager.getAppFontKey(ctx);
        if (KEY_SYSTEM.equals(key)) return null;
        String customPath = KEY_CUSTOM.equals(key) ? PrefsManager.getCustomFontPath(ctx) : "";
        String sig = key + "|" + customPath;
        synchronized (FontManager.class) {
            if (!sig.equals(cachedSignature) || cachedRegular == null) {
                Typeface base = getBaseTypefaceForOption(ctx, key);
                if (base == null || base == Typeface.DEFAULT) {
                    cachedSignature = sig;
                    cachedRegular = null;
                    cachedBold = null;
                    cachedItalic = null;
                    cachedBoldItalic = null;
                    return null;
                }
                cachedSignature = sig;
                cachedRegular = Typeface.create(base, Typeface.NORMAL);
                cachedBold = Typeface.create(base, Typeface.BOLD);
                cachedItalic = Typeface.create(base, Typeface.ITALIC);
                cachedBoldItalic = Typeface.create(base, Typeface.BOLD_ITALIC);
            }
            switch (normalizeTypefaceStyle(style)) {
                case Typeface.BOLD:
                    return cachedBold;
                case Typeface.ITALIC:
                    return cachedItalic;
                case Typeface.BOLD_ITALIC:
                    return cachedBoldItalic;
                default:
                    return cachedRegular;
            }
        }
    }

    private static int normalizeTypefaceStyle(int rawStyle) {
        boolean bold = (rawStyle & Typeface.BOLD) != 0;
        boolean italic = (rawStyle & Typeface.ITALIC) != 0;
        if (bold && italic) return Typeface.BOLD_ITALIC;
        if (bold) return Typeface.BOLD;
        if (italic) return Typeface.ITALIC;
        return Typeface.NORMAL;
    }

    public static void applyToActivity(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || activity.getWindow() == null) {
            return;
        }
        View decor = activity.getWindow().getDecorView();
        if (decor == null) return;
        applyToViewTree(activity, decor);
    }

    public static void applyToViewTree(Context ctx, View root) {
        if (ctx == null || root == null) return;
        String key = PrefsManager.getAppFontKey(ctx);
        boolean isSystem = KEY_SYSTEM.equals(key);
        if (isSystem && !hasAppliedCustomInProcess) {
            return;
        }
        String customPath = KEY_CUSTOM.equals(key) ? PrefsManager.getCustomFontPath(ctx) : "";
        String sig = isSystem ? KEY_SYSTEM : (key + "|" + customPath);
        if (!isSystem) {
            Typeface probe = getActiveTypeface(ctx, Typeface.NORMAL);
            if (probe == null) {
                if (!hasAppliedCustomInProcess) return;
                sig = KEY_SYSTEM;
            } else {
                hasAppliedCustomInProcess = true;
            }
        }
        applyRecursive(ctx, root, sig);
    }

    public static void applyToTextView(Context ctx, TextView tv) {
        if (ctx == null || tv == null) return;
        String key = PrefsManager.getAppFontKey(ctx);
        if (KEY_SYSTEM.equals(key) && !hasAppliedCustomInProcess) return;
        String customPath = KEY_CUSTOM.equals(key) ? PrefsManager.getCustomFontPath(ctx) : "";
        applySingleTextView(ctx, tv, KEY_SYSTEM.equals(key) ? KEY_SYSTEM : (key + "|" + customPath));
    }

    private static void applyRecursive(Context ctx, View view, String sig) {
        if (view instanceof TextView) {
            applySingleTextView(ctx, (TextView) view, sig);
        } else if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            installHierarchyHook(vg);
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                applyRecursive(ctx, vg.getChildAt(i), sig);
            }
        }
    }

    private static void installHierarchyHook(ViewGroup vg) {
        if (vg.getTag(R.id.tag_font_hierarchy_hooked) != null) return;
        vg.setTag(R.id.tag_font_hierarchy_hooked, Boolean.TRUE);
        vg.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {
                applyToViewTree(parent.getContext(), child);
            }

            @Override
            public void onChildViewRemoved(View parent, View child) {
            }
        });
    }

    private static void applySingleTextView(Context ctx, TextView tv, String sig) {
        Object userTag = tv.getTag();
        if (TAG_KEEP_FONT.equals(userTag) || TAG_KEEP_MONOSPACE.equals(userTag)) {
            return;
        }
        Typeface cur = tv.getTypeface();
        if (cur == Typeface.MONOSPACE || (cur != null && cur.equals(Typeface.MONOSPACE))) {
            return;
        }
        Object appliedSig = tv.getTag(R.id.tag_font_manager_key);
        if (sig.equals(appliedSig)) {
            return;
        }
        int style = cur != null ? normalizeTypefaceStyle(cur.getStyle()) : Typeface.NORMAL;
        if (KEY_SYSTEM.equals(sig)) {
            if (appliedSig == null) return;
            tv.setTypeface(Typeface.create(Typeface.DEFAULT, style));
            tv.setTag(R.id.tag_font_manager_key, null);
            return;
        }
        Typeface target = getActiveTypeface(ctx, style);
        if (target != null) {
            tv.setTypeface(target);
            tv.setTag(R.id.tag_font_manager_key, sig);
        }
    }

    /**
     * מייבא, מאמת ושומר גופן שהמשתמש בחר מקובץ חיצוני.
     *
     * @return שם התצוגה של הגופן אם הייבוא הצליח, או null אם הקובץ לא תקין.
     */
    public static String copyAndValidateCustomFont(Context ctx, Uri uri) {
        if (ctx == null || uri == null) return null;
        ContentResolver cr = ctx.getContentResolver();
        String displayName = queryDisplayName(cr, uri);
        if (displayName == null || displayName.trim().isEmpty()) {
            displayName = "custom_font.ttf";
        }
        String cleanName = displayName.trim();
        File tmpFile = new File(ctx.getCacheDir(), "font_import_" + System.currentTimeMillis() + ".font");
        try (InputStream is = cr.openInputStream(uri)) {
            if (is == null) return null;
            byte[] buf = new byte[16 * 1024];
            byte[] header = new byte[4];
            int headerFilled = 0;
            long total = 0L;
            try (FileOutputStream fos = new FileOutputStream(tmpFile, false)) {
                int n;
                while ((n = is.read(buf)) != -1) {
                    if (headerFilled < 4) {
                        int copyLen = Math.min(n, 4 - headerFilled);
                        System.arraycopy(buf, 0, header, headerFilled, copyLen);
                        headerFilled += copyLen;
                    }
                    total += n;
                    if (total > MAX_CUSTOM_FONT_BYTES) {
                        deleteQuietly(tmpFile);
                        return null;
                    }
                    fos.write(buf, 0, n);
                }
                fos.flush();
            }
            if (headerFilled < 4 || !isValidFontHeader(header)) {
                deleteQuietly(tmpFile);
                return null;
            }
            Typeface parsed = Typeface.createFromFile(tmpFile);
            if (parsed == null) {
                deleteQuietly(tmpFile);
                return null;
            }
            String ext = cleanName.toLowerCase(Locale.ROOT).endsWith(".otf") ? ".otf" : ".ttf";
            File destFile = new File(ctx.getFilesDir(), "user_custom_font" + ext);
            deleteQuietly(new File(ctx.getFilesDir(), "user_custom_font.ttf"));
            deleteQuietly(new File(ctx.getFilesDir(), "user_custom_font.otf"));
            try (InputStream fis = Files.newInputStream(tmpFile.toPath());
                 FileOutputStream fos = new FileOutputStream(destFile, false)) {
                int r;
                while ((r = fis.read(buf)) != -1) {
                    fos.write(buf, 0, r);
                }
                fos.flush();
            }
            deleteQuietly(tmpFile);

            String friendly = cleanName.replaceFirst("(?i)\\.(ttf|otf)$", "");
            if (friendly.isEmpty()) friendly = cleanName;
            PrefsManager.setCustomFontPath(ctx, destFile.getAbsolutePath());
            PrefsManager.setCustomFontDisplayName(ctx, friendly);
            PrefsManager.setAppFontKey(ctx, KEY_CUSTOM);
            invalidateCache();
            return friendly;
        } catch (Throwable t) {
            deleteQuietly(tmpFile);
            return null;
        }
    }

    private static String queryDisplayName(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                return c.getString(0);
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        if (last != null && last.contains("/")) {
            last = last.substring(last.lastIndexOf('/') + 1);
        }
        return last;
    }

    private static void deleteQuietly(File f) {
        if (f == null) return;
        try {
            Files.deleteIfExists(f.toPath());
        } catch (Throwable ignored) {
        }
    }
}
