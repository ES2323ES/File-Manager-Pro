package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.graphics.ColorUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * סעיפים יב, יג:
 * - יב: מתקין אוניברסלי לכל סוגי האפליקציות ללא יוצא מן הכלל:
 *   .apk, .apkx, .apk+, .apks, .apkm, .xapk, .apkp, קובצי APK בודדים ששונו לסיומת apkx / apk+,
 *   חבילות מפוצלות מרובות רכיבים (כולל תיקיות פנימיות או ארכיונים מקוננים), סינון ABI תואם למכשיר והעתקת OBB!
 * - יג: בדיקה מוקדמת מול הגירסה המותקנת במכשיר — אם קיימת במכשיר גירסה חדשה יותר מהקובץ שבאים להתקין,
 *   מוצגת הודעה ברורה ומפורטת עם פרטי האפליקציה המותקנת ופרטי האפליקציה בקובץ ההתקנה!
 */
public final class AppPackageInstaller {

    private static final ExecutorService INSTALL_EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String[] KNOWN_CPU_ABIS = {
            "arm64_v8a", "arm64-v8a",
            "armeabi_v7a", "armeabi-v7a",
            "armeabi",
            "x86_64",
            "x86"
    };

    private static class StagedPackagePlan {
        File stagingDir;
        List<File> apkParts = new ArrayList<>();
        File baseApkFile = null;
        boolean singleDirectApk = false;
        String packageName = "";
        String candidateAppLabel = "";
        String candidateVersionName = "לא צוין";
        long candidateVersionCode = 0L;
    }

    private static class InstalledAppDetails {
        String appLabel;
        String versionName;
        long versionCode;
        int splitCount = 1;
    }

    private AppPackageInstaller() {
    }

    /**
     * סעיפים 15, 16: הצגת פרטי חבילת ההתקנה לפני התקנה + אפשרויות "התקן", "הצג מקור ה-APK" (בסגנון MT Manager)
     * ו"צפה בתוכן הארכיון".
     */
    public static void inspectAndInstall(Activity activity, File packageFile) {
        inspectAndInstall(activity, packageFile, null);
    }

    private static class InspectedPackageMeta {
        String appLabel;
        String packageName = "";
        String versionName = "לא צוין";
        long versionCode = 0L;
        int splitPartsCount = 0;
        boolean splitContainer = false;
        Drawable iconDrawable = null;
    }

    /**
     * השוואת גירסאות בין חבילת מועמד לגירסה מותקנת/מגובה:
     * חיובי => המועמד חדש יותר, 0 => זהה, שלילי => המועמד ישן יותר.
     */
    public static int compareAppVersions(long candidateCode, String candidateName, long installedCode, String installedName) {
        if (candidateCode > 0 && installedCode > 0) {
            if (candidateCode > installedCode) return 1;
            if (candidateCode < installedCode) return -1;
        }
        String cName = normalizeComparableVersion(candidateName);
        String iName = normalizeComparableVersion(installedName);
        if (cName.isEmpty() || iName.isEmpty()) {
            return 0;
        }
        return UpdateChecker.compareSemver(cName, iName);
    }

    private static String normalizeComparableVersion(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.isEmpty() || "לא צוין".equals(t)) return "";
        return t;
    }

    private static Drawable detachDrawableSafe(Activity activity, Drawable src) {
        if (src == null) return null;
        try {
            if (src instanceof BitmapDrawable) {
                Bitmap bmp = ((BitmapDrawable) src).getBitmap();
                if (bmp != null && !bmp.isRecycled()) {
                    return new BitmapDrawable(activity.getResources(), bmp.copy(Bitmap.Config.ARGB_8888, false));
                }
            }
            int w = src.getIntrinsicWidth() > 0 ? Math.min(192, src.getIntrinsicWidth()) : 128;
            int h = src.getIntrinsicHeight() > 0 ? Math.min(192, src.getIntrinsicHeight()) : 128;
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            src.setBounds(0, 0, w, h);
            src.draw(c);
            return new BitmapDrawable(activity.getResources(), out);
        } catch (Throwable ignored) {
            return src;
        }
    }

    private static InspectedPackageMeta inspectPackageMetadata(Activity activity, File packageFile) {
        InspectedPackageMeta meta = new InspectedPackageMeta();
        meta.appLabel = packageFile.getName();
        PackageManager pm = activity.getPackageManager();

        PackageInfo direct = getArchivePackageInfoCompat(pm, packageFile.getAbsolutePath());
        if (direct != null && direct.packageName != null && !hasInnerApkEntries(packageFile)) {
            meta.packageName = direct.packageName;
            meta.versionName = (direct.versionName != null && !direct.versionName.trim().isEmpty())
                    ? direct.versionName.trim() : "לא צוין";
            meta.versionCode = getVersionCodeCompat(direct);
            try {
                if (direct.applicationInfo != null) {
                    direct.applicationInfo.sourceDir = packageFile.getAbsolutePath();
                    direct.applicationInfo.publicSourceDir = packageFile.getAbsolutePath();
                    CharSequence cs = direct.applicationInfo.loadLabel(pm);
                    if (cs != null && cs.length() > 0) meta.appLabel = cs.toString();
                    meta.iconDrawable = direct.applicationInfo.loadIcon(pm);
                }
            } catch (Throwable ignored) {
            }
            return meta;
        }

        // חבילה מפוצלת (.apks / .apkm / .xapk / .apkx / .apk+): חילוץ ממוקד של base.apk לצורך בדיקת פרטי הגירסה
        File tempDir = new File(activity.getCacheDir(), "fmp_inspect_" + System.nanoTime());
        //noinspection ResultOfMethodCallIgnored
        tempDir.mkdirs();
        try {
            List<File> extracted = new ArrayList<>();
            extractBaseAndCountFromArchive(
                    new BufferedInputStream(new FileInputStream(packageFile)),
                    tempDir,
                    extracted,
                    meta,
                    0
            );
            meta.splitContainer = !extracted.isEmpty();
            if (meta.splitPartsCount <= 0) {
                meta.splitPartsCount = extracted.size();
            }
            File chosenBase = null;
            PackageInfo bestInfo = null;
            for (File apk : extracted) {
                PackageInfo pi = getArchivePackageInfoCompat(pm, apk.getAbsolutePath());
                if (pi != null && pi.packageName != null) {
                    String low = apk.getName().toLowerCase(Locale.ROOT);
                    boolean looksBase = low.equals("base.apk")
                            || low.endsWith("_base.apk")
                            || (!low.contains("config.") && !low.startsWith("split_config"));
                    if (chosenBase == null || looksBase) {
                        chosenBase = apk;
                        bestInfo = pi;
                    }
                }
            }
            if (chosenBase != null && bestInfo != null) {
                meta.packageName = bestInfo.packageName;
                meta.versionName = (bestInfo.versionName != null && !bestInfo.versionName.trim().isEmpty())
                        ? bestInfo.versionName.trim() : meta.versionName;
                meta.versionCode = getVersionCodeCompat(bestInfo);
                try {
                    if (bestInfo.applicationInfo != null) {
                        bestInfo.applicationInfo.sourceDir = chosenBase.getAbsolutePath();
                        bestInfo.applicationInfo.publicSourceDir = chosenBase.getAbsolutePath();
                        CharSequence cs = bestInfo.applicationInfo.loadLabel(pm);
                        if (cs != null && cs.length() > 0) meta.appLabel = cs.toString();
                        meta.iconDrawable = detachDrawableSafe(activity, bestInfo.applicationInfo.loadIcon(pm));
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            StorageUtils.deleteRecursively(tempDir);
        }
        return meta;
    }

    private static void extractBaseAndCountFromArchive(
            InputStream rawIn,
            File stageDir,
            List<File> outApks,
            InspectedPackageMeta meta,
            int depth
    ) throws Exception {
        if (depth > 2) return;
        try (ZipInputStream zis = new ZipInputStream(rawIn)) {
            ZipEntry entry;
            int idx = 0;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                String cleanLeaf = new File(entry.getName().replace('\\', '/')).getName();
                String low = cleanLeaf.toLowerCase(Locale.ROOT);
                if (low.endsWith(".apk")) {
                    meta.splitPartsCount++;
                    boolean isLikelyBase = low.equals("base.apk")
                            || low.endsWith("_base.apk")
                            || (!low.contains("config.") && !low.startsWith("split_config"))
                            || outApks.isEmpty();
                    if (isLikelyBase) {
                        String safeName = (idx++) + "_" + cleanLeaf.replaceAll("[^a-zA-Z0-9._-]", "_");
                        File out = new File(stageDir, safeName);
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            copyStream(zis, fos);
                        }
                        if (out.length() > 0) {
                            outApks.add(out);
                        }
                    }
                } else if ("manifest.json".equals(low) || "info.json".equals(low)) {
                    try {
                        byte[] buf = readLimitedEntryBytes(zis, 128 * 1024);
                        String jsonStr = new String(buf, java.nio.charset.StandardCharsets.UTF_8);
                        org.json.JSONObject obj = new org.json.JSONObject(jsonStr);
                        if (meta.packageName.isEmpty()) {
                            String pkg = obj.optString("package_name", obj.optString("pname", ""));
                            if (!pkg.isEmpty()) meta.packageName = pkg;
                        }
                        if ("לא צוין".equals(meta.versionName)) {
                            String vn = obj.optString("version_name", obj.optString("release_version", ""));
                            if (!vn.isEmpty()) meta.versionName = vn;
                        }
                        if (meta.versionCode <= 0L) {
                            long vc = obj.optLong("version_code", obj.optLong("vercode", 0L));
                            if (vc > 0L) meta.versionCode = vc;
                        }
                        if (meta.appLabel.equals(packageFallbackCheckName(meta.appLabel))) {
                            String lbl = obj.optString("name", obj.optString("app_name", ""));
                            if (!lbl.isEmpty()) meta.appLabel = lbl;
                        }
                    } catch (Throwable ignored) {
                    }
                } else if (depth < 2 && (low.endsWith(".apks") || low.endsWith(".xapk")
                        || low.endsWith(".apkm") || low.endsWith(".apkx")
                        || low.endsWith(".apk+") || low.endsWith(".zip"))) {
                    File nested = new File(stageDir, "nested_" + depth + "_" + System.nanoTime() + ".zip");
                    try (FileOutputStream fos = new FileOutputStream(nested)) {
                        copyStream(zis, fos);
                    }
                    try (InputStream nin = new BufferedInputStream(new FileInputStream(nested))) {
                        extractBaseAndCountFromArchive(nin, stageDir, outApks, meta, depth + 1);
                    } catch (Throwable ignored) {
                    }
                    //noinspection ResultOfMethodCallIgnored
                    nested.delete();
                }
                zis.closeEntry();
            }
        }
    }

    private static String packageFallbackCheckName(String s) {
        return s == null ? "" : s;
    }

    private static byte[] readLimitedEntryBytes(InputStream in, int maxBytes) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int total = 0;
        int r;
        while ((r = in.read(buf)) != -1) {
            bos.write(buf, 0, r);
            total += r;
            if (total >= maxBytes) break;
        }
        return bos.toByteArray();
    }

    public static void inspectAndInstall(Activity activity, File packageFile, Runnable onClosedWithoutInstall) {
        if (activity == null || packageFile == null || !packageFile.exists()) {
            if (onClosedWithoutInstall != null) onClosedWithoutInstall.run();
            return;
        }
        INSTALL_EXEC.execute(() -> {
            InspectedPackageMeta inspected = inspectPackageMetadata(activity, packageFile);
            String label = inspected.appLabel;
            String pkgName = !inspected.packageName.isEmpty()
                    ? inspected.packageName : "לא מזוהה (חבילה מפוצלת / ארכיון)";
            String verName = inspected.versionName;
            long verCode = inspected.versionCode;
            String installedText = "לא מותקנת במכשיר";
            int versionCompare = 0;
            boolean hasInstalled = false;

            if (!inspected.packageName.isEmpty()) {
                InstalledAppDetails installed = queryInstalledAppDetails(activity, inspected.packageName);
                if (installed != null) {
                    hasInstalled = true;
                    installedText = installed.versionName + (installed.versionCode > 0 ? " (" + installed.versionCode + ")" : "");
                    if (installed.splitCount > 1) {
                        installedText += " • " + installed.splitCount + " חלקים";
                    }
                    versionCompare = compareAppVersions(verCode, verName, installed.versionCode, installed.versionName);
                }
            }

            final String fLabel = label;
            final String fPkg = pkgName;
            final String fVer = verName + (verCode > 0 ? " (" + verCode + ")" : "")
                    + (inspected.splitContainer && inspected.splitPartsCount > 1
                    ? " • " + inspected.splitPartsCount + " חלקים" : "");
            final String fInstalled = installedText;
            final Drawable fIcon = inspected.iconDrawable;
            final boolean fHasInstalled = hasInstalled;
            final int fCompare = versionCompare;

            MAIN.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                int theme = PrefsManager.getThemeMode(activity);
                int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
                int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
                int accent = ThemeHelper.getAccentColor(activity, theme);
                int dividerColor = ThemeHelper.getDividerColor(activity, theme);
                boolean dark = ThemeHelper.isDarkSurface(activity, theme);
                float d = activity.getResources().getDisplayMetrics().density;

                LinearLayout customBody = new LinearLayout(activity);
                customBody.setOrientation(LinearLayout.VERTICAL);
                customBody.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

                // כותרת האפליקציה עם אייקון החבילה ושם החבילה
                LinearLayout headerRow = new LinearLayout(activity);
                headerRow.setOrientation(LinearLayout.HORIZONTAL);
                headerRow.setGravity(Gravity.CENTER_VERTICAL);
                headerRow.setPadding(Math.round(4 * d), 0, Math.round(4 * d), Math.round(12 * d));

                ImageView ivAppIcon = new ImageView(activity);
                if (fIcon != null) {
                    ivAppIcon.setImageDrawable(fIcon);
                } else {
                    ivAppIcon.setImageResource(R.drawable.ic_apps);
                    ivAppIcon.setColorFilter(accent);
                }
                LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(Math.round(44 * d), Math.round(44 * d));
                icLp.setMarginEnd(Math.round(12 * d));
                headerRow.addView(ivAppIcon, icLp);

                LinearLayout titleCol = new LinearLayout(activity);
                titleCol.setOrientation(LinearLayout.VERTICAL);

                TextView tvAppName = new TextView(activity);
                tvAppName.setText(ThemeHelper.formatBidiRtlText(fLabel));
                tvAppName.setTextColor(textPrimary);
                tvAppName.setTextSize(ThemeHelper.spScaled(activity, 15.5f));
                tvAppName.setTypeface(Typeface.DEFAULT_BOLD);
                tvAppName.setMaxLines(2);
                tvAppName.setEllipsize(TextUtils.TruncateAt.END);
                ThemeHelper.applySmartRtlText(tvAppName);
                titleCol.addView(tvAppName);

                TextView tvPkg = new TextView(activity);
                tvPkg.setText(ThemeHelper.formatBidiRtlText(fPkg));
                tvPkg.setTextColor(textSecondary);
                tvPkg.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
                tvPkg.setSingleLine(true);
                tvPkg.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                ThemeHelper.applySmartRtlText(tvPkg);
                titleCol.addView(tvPkg);

                headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                customBody.addView(headerRow);

                // כרטיסיית פרטים מסודרת
                LinearLayout metaCard = new LinearLayout(activity);
                metaCard.setOrientation(LinearLayout.VERTICAL);
                metaCard.setPadding(Math.round(14 * d), Math.round(6 * d), Math.round(14 * d), Math.round(6 * d));
                metaCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 14f, true, false));

                addApkDetailRow(activity, metaCard, "גירסה בקובץ", fVer, textSecondary, textPrimary, dividerColor, d, true);
                addApkDetailRow(activity, metaCard, "גירסה מותקנת", fInstalled, textSecondary, textPrimary, dividerColor, d, fHasInstalled);
                if (fHasInstalled) {
                    String statusText;
                    int statusColor;
                    if (fCompare > 0) {
                        statusText = "עדכון חדש יותר מהגרסה המותקנת";
                        statusColor = dark ? Color.parseColor("#34D399") : Color.parseColor("#059669");
                    } else if (fCompare < 0) {
                        statusText = "גירסה ישנה יותר מהמותקנת (שנמוך)";
                        statusColor = dark ? Color.parseColor("#F87171") : Color.parseColor("#DC2626");
                    } else {
                        statusText = "זהה לגירסה המותקנת במכשיר";
                        statusColor = accent;
                    }
                    addApkDetailRow(activity, metaCard, "סטטוס גירסה", statusText, textSecondary, statusColor, dividerColor, d, true);
                }
                addApkDetailRow(activity, metaCard, "נפח קובץ", StorageUtils.formatSize(packageFile.length()), textSecondary, textPrimary, dividerColor, d, false);

                customBody.addView(metaCard);

                Button btnViewSource = ThemedDialogHelper.createThemedButton(
                        activity, "הצג מקור", theme, false, false);
                btnViewSource.setOnClickListener(v -> {
                    Intent i = new Intent(activity, ApkSourceInspectorActivity.class);
                    i.putExtra(ApkSourceInspectorActivity.EXTRA_APK_PATH, packageFile.getAbsolutePath());
                    activity.startActivity(i);
                    ThemeHelper.overrideOpenTransition(activity);
                });
                LinearLayout.LayoutParams srcLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                srcLp.topMargin = Math.round(12 * d);
                customBody.addView(btnViewSource, srcLp);

                AlertDialog dlg = ThemedDialogHelper.showCustomDialog(
                        activity,
                        "פרטי חבילת התקנה",
                        null,
                        customBody,
                        "התקן",
                        () -> installAnyPackage(activity, packageFile),
                        "סגור",
                        onClosedWithoutInstall,
                        false
                );
                if (dlg != null && onClosedWithoutInstall != null) {
                    dlg.setOnCancelListener(dlog -> onClosedWithoutInstall.run());
                }
            });
        });
    }

    private static void addApkDetailRow(
            Activity activity, LinearLayout parent, String label, String value,
            int labelColor, int valueColor, int dividerColor, float d, boolean addDivider) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Math.round(8 * d), 0, Math.round(8 * d));

        TextView tvLbl = new TextView(activity);
        tvLbl.setText(label);
        tvLbl.setTextColor(labelColor);
        tvLbl.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        ThemeHelper.applySmartRtlText(tvLbl);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.setMarginEnd(Math.round(10 * d));
        row.addView(tvLbl, lLp);

        TextView tvVal = new TextView(activity);
        tvVal.setText(ThemeHelper.formatBidiRtlText(value));
        tvVal.setTextColor(valueColor);
        tvVal.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);
        tvVal.setTextDirection(View.TEXT_DIRECTION_RTL);
        tvVal.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        row.addView(tvVal, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        parent.addView(row);
        if (addDivider) {
            View div = new View(activity);
            div.setBackgroundColor(ColorUtils.setAlphaComponent(dividerColor, 140));
            parent.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
    }

    public static void installAnyPackage(Activity activity, File packageFile) {
        if (activity == null || packageFile == null || !packageFile.exists()) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, "נא לאשר התקנת אפליקציות עבור File Manager Pro", Toast.LENGTH_LONG).show();
            Intent settingsIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(settingsIntent);
            return;
        }

        AlertDialog progressDialog = showProgressDialog(activity, "בודק ומכין חבילת התקנה (" + packageFile.getName() + ")...");
        TextView tvStatus = progressDialog.findViewById(android.R.id.message);

        INSTALL_EXEC.execute(() -> {
            StagedPackagePlan plan = null;
            try {
                plan = prepareStagedPackagePlan(activity, packageFile, progressMsg -> {
                    if (tvStatus != null) {
                        MAIN.post(() -> tvStatus.setText(progressMsg));
                    }
                });

                if (plan.apkParts.isEmpty()) {
                    throw new IllegalStateException("לא נמצאו רכיבי APK תקינים בתוך הקובץ");
                }

                // סעיף יג: בדיקה האם כבר מותקנת במכשיר גירסה חדשה יותר של אותה אפליקציה
                InstalledAppDetails installed = queryInstalledAppDetails(activity, plan.packageName);
                if (installed != null && isInstalledNewerThanCandidate(installed, plan)) {
                    final StagedPackagePlan finalPlan = plan;
                    final InstalledAppDetails finalInstalled = installed;
                    MAIN.post(() -> {
                        dismissSafely(progressDialog);
                        showNewerVersionAlreadyInstalledDialog(activity, packageFile, finalPlan, finalInstalled);
                    });
                    return;
                }

                commitPackageSession(activity, packageFile, plan, progressDialog);
            } catch (Exception ex) {
                final StagedPackagePlan failedPlan = plan;
                MAIN.post(() -> {
                    dismissSafely(progressDialog);
                    if (trySystemFallbackForSingleApk(activity, packageFile, failedPlan)) {
                        return;
                    }
                    cleanupStagingDir(failedPlan);
                    AppLogger.error(activity, "Installer", "Install failed for " + packageFile.getName(), ex);
                    Toast.makeText(activity, "לא ניתן היה להתקין את החבילה: " + packageFile.getName() + " (" + ex.getMessage() + ")", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private interface StatusUpdater {
        void onStatus(String text);
    }

    private static AlertDialog showProgressDialog(Activity activity, String initialStatus) {
        int theme = PrefsManager.getThemeMode(activity);
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = Math.round(20 * d);
        box.setPadding(pad, pad, pad, Math.round(16 * d));
        box.setBackground(ThemedDialogHelper.createDialogBackground(theme));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText("מתקין אפליקציה...");
        tvTitle.setTextColor(ThemeHelper.getPrimaryTextColor(theme));
        tvTitle.setTextSize(16f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setPadding(0, 0, 0, Math.round(6 * d));
        box.addView(tvTitle);

        TextView tvStatus = new TextView(activity);
        tvStatus.setId(android.R.id.message);
        tvStatus.setText(initialStatus);
        tvStatus.setTextColor(ThemeHelper.getSecondaryTextColor(theme));
        tvStatus.setTextSize(13f);
        tvStatus.setPadding(0, 0, 0, Math.round(12 * d));
        box.addView(tvStatus);

        ProgressBar progress = new ProgressBar(activity);
        box.addView(progress);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(false)
                .create();
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return dialog;
    }

    private static void dismissSafely(AlertDialog dialog) {
        if (dialog != null) {
            try {
                if (dialog.isShowing()) dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * מזהה באופן חכם את סוג החבילה לפי תוכן הקובץ עצמו (ולא רק לפי הסיומת!):
     * 1. אם הקובץ עצמו הוא APK חוקי (אפילו אם הסיומת שלו היא .apkx או .apk+) — מתקין אותו ישירות.
     * 2. אם הקובץ הוא ארכיון חבילה (.apkx, .apk+, .apks, .apkm, .xapk וכו') המכיל קובצי APK (גם בתתי-תיקיות או ארכיון פנימי) —
     *    מחלץ לתיקיית ביניים, מזהה את base.apk ואת פרטי הגירסה, מסנן פיצולי מעבד זרים ומתקין הכל בסשן אחד!
     */
    private static StagedPackagePlan prepareStagedPackagePlan(
            Activity activity,
            File packageFile,
            StatusUpdater updater
    ) throws Exception {
        PackageManager pm = activity.getPackageManager();
        StagedPackagePlan plan = new StagedPackagePlan();

        File pkgStageBase = new File(activity.getCacheDir(), ShareUriHelper.SUBDIR_PKG_STAGE);
        if (!pkgStageBase.exists()) pkgStageBase.mkdirs();
        File stageRoot = new File(pkgStageBase, "stage_" + System.currentTimeMillis());
        if (!stageRoot.exists()) stageRoot.mkdirs();
        plan.stagingDir = stageRoot;

        // בדיקה ראשונה: האם הקובץ עצמו הוא APK ישיר (למשל .apk או .apkx/.apk+ שהוא קובץ APK בודד)?
        PackageInfo directInfo = getArchivePackageInfoCompat(pm, packageFile.getAbsolutePath());
        if (directInfo != null && directInfo.packageName != null && !hasInnerApkEntries(packageFile)) {
            plan.singleDirectApk = true;
            if (packageFile.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                plan.baseApkFile = packageFile;
                plan.apkParts.add(packageFile);
            } else {
                // אם הסיומת היא .apkx או .apk+, ניצור עותק זמני עם סיומת .apk תקינה לתאימות 100% בכל המכשירים
                File normalizedApk = new File(stageRoot, "base_direct.apk");
                try (InputStream in = new BufferedInputStream(new FileInputStream(packageFile));
                     OutputStream out = new FileOutputStream(normalizedApk)) {
                    copyStream(in, out);
                }
                plan.baseApkFile = normalizedApk;
                plan.apkParts.add(normalizedApk);
            }
            populateCandidateMetadata(pm, directInfo, plan.baseApkFile.getAbsolutePath(), packageFile.getName(), plan);
            return plan;
        }

        // אחרת: מדובר בחבילת התקנה מפוצלת / מרובת רכיבים (.apkx, .apk+, .apks, .apkm, .xapk וכו')
        updater.onStatus("פורס רכיבי חבילה מתוך " + packageFile.getName() + "...");
        List<File> extractedApks = new ArrayList<>();
        extractApksAndObbsFromZipStream(
                new BufferedInputStream(new FileInputStream(packageFile)),
                stageRoot,
                extractedApks,
                0
        );

        // אם לא נמצאו קובצי .apk פנימיים אבל יש AndroidManifest.xml בשורש — הקובץ עצמו הוא APK ישיר!
        if (extractedApks.isEmpty() && hasRootAndroidManifest(packageFile)) {
            File normalizedApk = new File(stageRoot, "base_direct.apk");
            try (InputStream in = new BufferedInputStream(new FileInputStream(packageFile));
                 OutputStream out = new FileOutputStream(normalizedApk)) {
                copyStream(in, out);
            }
            plan.singleDirectApk = true;
            plan.baseApkFile = normalizedApk;
            plan.apkParts.add(normalizedApk);
            PackageInfo fallbackInfo = getArchivePackageInfoCompat(pm, normalizedApk.getAbsolutePath());
            if (fallbackInfo != null) {
                populateCandidateMetadata(pm, fallbackInfo, normalizedApk.getAbsolutePath(), packageFile.getName(), plan);
            }
            return plan;
        }

        if (extractedApks.isEmpty()) {
            throw new IllegalStateException("החבילה אינה מכילה קובצי התקנה נתמכים");
        }

        // זיהוי ה-base.apk והפרטים של האפליקציה + סינון פיצולי ABI שאינם מתאימים למעבד המכשיר
        Set<String> deviceAbis = getSupportedNormalizedAbis();
        boolean hasMatchingDeviceAbiSplit = false;
        for (File f : extractedApks) {
            String detectedAbi = detectExplicitCpuAbiInSplitName(f.getName());
            if (detectedAbi != null && deviceAbis.contains(detectedAbi)) {
                hasMatchingDeviceAbiSplit = true;
                break;
            }
        }

        File bestBaseCandidate = null;
        PackageInfo bestBasePkgInfo = null;

        for (File apkPart : extractedApks) {
            String detectedAbi = detectExplicitCpuAbiInSplitName(apkPart.getName());
            if (detectedAbi != null && hasMatchingDeviceAbiSplit && !deviceAbis.contains(detectedAbi)) {
                // דילוג על פיצול של ארכיטקטורת מעבד זרה (למשל x86_64 במכשיר arm64) כדי למנוע שגיאת התאמה
                continue;
            }
            plan.apkParts.add(apkPart);

            PackageInfo info = getArchivePackageInfoCompat(pm, apkPart.getAbsolutePath());
            if (info != null && info.packageName != null) {
                String lowerName = apkPart.getName().toLowerCase(Locale.ROOT);
                boolean looksLikeBase = lowerName.equals("base.apk")
                        || lowerName.endsWith("_base.apk")
                        || (!lowerName.contains("config.") && !lowerName.startsWith("split_config"));
                if (bestBaseCandidate == null || looksLikeBase) {
                    bestBaseCandidate = apkPart;
                    bestBasePkgInfo = info;
                }
            }
        }

        if (plan.apkParts.isEmpty()) {
            plan.apkParts.addAll(extractedApks);
        }

        if (bestBaseCandidate != null && bestBasePkgInfo != null) {
            plan.baseApkFile = bestBaseCandidate;
            populateCandidateMetadata(pm, bestBasePkgInfo, bestBaseCandidate.getAbsolutePath(), packageFile.getName(), plan);
        }

        return plan;
    }

    private static void extractApksAndObbsFromZipStream(
            InputStream rawIn,
            File stageRoot,
            List<File> outApks,
            int depth
    ) throws Exception {
        if (depth > 2) return;
        try (ZipInputStream zis = new ZipInputStream(rawIn)) {
            ZipEntry entry;
            int index = outApks.size();
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                String entryName = entry.getName();
                String cleanLeaf = new File(entryName.replace('\\', '/')).getName();
                String lower = cleanLeaf.toLowerCase(Locale.ROOT);

                if (lower.endsWith(".apk")) {
                    String safeFileName = (index++) + "_" + cleanLeaf.replaceAll("[^a-zA-Z0-9._-]", "_");
                    if (!safeFileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                        safeFileName = safeFileName + ".apk";
                    }
                    File target = new File(stageRoot, safeFileName);
                    try (FileOutputStream fos = new FileOutputStream(target)) {
                        copyStream(zis, fos);
                    }
                    if (target.length() > 0) {
                        outApks.add(target);
                    }
                } else if (lower.endsWith(".obb")) {
                    copyObbEntrySafely(entryName, zis);
                } else if (depth < 2 && (lower.endsWith(".apks") || lower.endsWith(".xapk")
                        || lower.endsWith(".apkm") || lower.endsWith(".apkx")
                        || lower.endsWith(".apk+") || lower.endsWith(".zip"))) {
                    File nestedArchive = new File(stageRoot, "nested_" + depth + "_" + System.nanoTime() + ".zip");
                    try (FileOutputStream fos = new FileOutputStream(nestedArchive)) {
                        copyStream(zis, fos);
                    }
                    try (InputStream nestedIn = new BufferedInputStream(new FileInputStream(nestedArchive))) {
                        extractApksAndObbsFromZipStream(nestedIn, stageRoot, outApks, depth + 1);
                    } catch (Exception ignored) {
                    }
                    //noinspection ResultOfMethodCallIgnored
                    nestedArchive.delete();
                }
                zis.closeEntry();
            }
        }
    }

    private static boolean hasInnerApkEntries(File file) {
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            ZipEntry e;
            int checked = 0;
            while ((e = zis.getNextEntry()) != null && checked < 80) {
                checked++;
                String n = e.getName().toLowerCase(Locale.ROOT);
                if (!e.isDirectory() && (n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk"))) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static boolean hasRootAndroidManifest(File file) {
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            ZipEntry e;
            int checked = 0;
            while ((e = zis.getNextEntry()) != null && checked < 60) {
                checked++;
                if ("AndroidManifest.xml".equals(e.getName())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static Set<String> getSupportedNormalizedAbis() {
        Set<String> set = new HashSet<>();
        if (Build.SUPPORTED_ABIS != null) {
            for (String abi : Build.SUPPORTED_ABIS) {
                if (abi != null) {
                    set.add(abi.toLowerCase(Locale.ROOT).replace('-', '_'));
                }
            }
        }
        return set;
    }

    private static String detectExplicitCpuAbiInSplitName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (String abi : KNOWN_CPU_ABIS) {
            if (lower.contains(abi)) {
                return abi.replace('-', '_');
            }
        }
        return null;
    }

    private static PackageInfo getArchivePackageInfoCompat(PackageManager pm, String apkPath) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0));
            }
            return pm.getPackageArchiveInfo(apkPath, 0);
        } catch (Exception e) {
            return null;
        }
    }

    private static long getVersionCodeCompat(PackageInfo info) {
        if (info == null) return 0L;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return info.getLongVersionCode();
        }
        //noinspection deprecation
        return info.versionCode;
    }

    private static void populateCandidateMetadata(
            PackageManager pm,
            PackageInfo pkgInfo,
            String apkFilePath,
            String fallbackName,
            StagedPackagePlan plan
    ) {
        plan.packageName = pkgInfo.packageName != null ? pkgInfo.packageName : "";
        plan.candidateVersionName = (pkgInfo.versionName != null && !pkgInfo.versionName.trim().isEmpty())
                ? pkgInfo.versionName.trim()
                : "לא צוין";
        plan.candidateVersionCode = getVersionCodeCompat(pkgInfo);

        String resolvedLabel = fallbackName;
        try {
            ApplicationInfo appInfo = pkgInfo.applicationInfo;
            if (appInfo != null) {
                appInfo.sourceDir = apkFilePath;
                appInfo.publicSourceDir = apkFilePath;
                CharSequence cs = appInfo.loadLabel(pm);
                if (cs != null && cs.length() > 0) {
                    resolvedLabel = cs.toString();
                }
            }
        } catch (Exception ignored) {
        }
        plan.candidateAppLabel = resolvedLabel;
    }

    private static InstalledAppDetails queryInstalledAppDetails(Activity activity, String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        try {
            PackageManager pm = activity.getPackageManager();
            PackageInfo installed;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                installed = pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0));
            } else {
                installed = pm.getPackageInfo(packageName, 0);
            }
            if (installed == null) return null;

            InstalledAppDetails details = new InstalledAppDetails();
            details.versionName = (installed.versionName != null && !installed.versionName.trim().isEmpty())
                    ? installed.versionName.trim()
                    : "לא צוין";
            details.versionCode = getVersionCodeCompat(installed);
            String label = packageName;
            if (installed.applicationInfo != null) {
                CharSequence cs = installed.applicationInfo.loadLabel(pm);
                if (cs != null && cs.length() > 0) {
                    label = cs.toString();
                }
                String[] splits = installed.applicationInfo.splitPublicSourceDirs != null
                        ? installed.applicationInfo.splitPublicSourceDirs
                        : installed.applicationInfo.splitSourceDirs;
                if (splits != null && splits.length > 0) {
                    details.splitCount = 1 + splits.length;
                }
            }
            details.appLabel = label;
            return details;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isInstalledNewerThanCandidate(InstalledAppDetails installed, StagedPackagePlan candidate) {
        return compareAppVersions(
                installed.versionCode,
                installed.versionName,
                candidate.candidateVersionCode,
                candidate.candidateVersionName
        ) > 0;
    }

    // סעיף יג: התראה מסודרת ומפורטת כאשר קיימת במכשיר גירסה חדשה יותר של האפליקציה שבאים להתקין
    private static void showNewerVersionAlreadyInstalledDialog(
            Activity activity,
            File packageFile,
            StagedPackagePlan plan,
            InstalledAppDetails installed
    ) {
        String message = "במכשיר כבר קיימת גירסה יותר מעודכנת של אפליקציה זו!\n\n"
                + "פרטי האפליקציה המותקנת במכשיר:\n"
                + "• שם האפליקציה: " + installed.appLabel + "\n"
                + "• גירסה מותקנת: " + installed.versionName + " (קוד גירסה: " + installed.versionCode + ")\n"
                + "• שם חבילה: " + plan.packageName + "\n\n"
                + "פרטי האפליקציה בקובץ ההתקנה:\n"
                + "• שם האפליקציה: " + plan.candidateAppLabel + "\n"
                + "• שם הקובץ: " + packageFile.getName() + "\n"
                + "• גירסה בקובץ: " + plan.candidateVersionName + " (קוד גירסה: " + plan.candidateVersionCode + ")";

        ThemedDialogHelper.showCustomDialog(
                activity,
                "מותקנת גירסה יותר מעודכנת",
                message,
                null,
                "סגור",
                () -> cleanupStagingDir(plan),
                "נסה להתקין בכל זאת",
                () -> {
                    AlertDialog dlg = showProgressDialog(activity, "מבצע ניסיון התקנה...");
                    INSTALL_EXEC.execute(() -> {
                        try {
                            commitPackageSession(activity, packageFile, plan, dlg);
                        } catch (Exception e) {
                            MAIN.post(() -> {
                                dismissSafely(dlg);
                                cleanupStagingDir(plan);
                                Toast.makeText(activity, "ההתקנה נחסמה עקב גירסה חדשה יותר שמותקנת במכשיר", Toast.LENGTH_LONG).show();
                            });
                        }
                    });
                },
                false
        );
    }

    private static void commitPackageSession(
            Activity activity,
            File originalPackageFile,
            StagedPackagePlan plan,
            AlertDialog progressDialog
    ) throws Exception {
        PackageInstaller packageInstaller = activity.getPackageManager().getPackageInstaller();
        int sessionId = -1;
        try {
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (plan.packageName != null && !plan.packageName.isEmpty()) {
                params.setAppPackageName(plan.packageName);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }

            sessionId = packageInstaller.createSession(params);
            try (PackageInstaller.Session session = packageInstaller.openSession(sessionId)) {
                int partIdx = 0;
                for (File apkPart : plan.apkParts) {
                    String writeName = (apkPart == plan.baseApkFile)
                            ? "base.apk"
                            : ("split_" + partIdx + ".apk");
                    partIdx++;
                    long exactLen = apkPart.length() > 0 ? apkPart.length() : -1L;
                    try (InputStream in = new BufferedInputStream(new FileInputStream(apkPart));
                         OutputStream out = session.openWrite(writeName, 0, exactLen)) {
                        copyStream(in, out);
                        session.fsync(out);
                    }
                }

                Intent callbackIntent = new Intent(activity, UpdateInstallReceiver.class);
                callbackIntent.setAction(UpdateInstallReceiver.ACTION_EXTERNAL_APP_INSTALL);
                callbackIntent.setPackage(activity.getPackageName());
                String displayLabel = (plan.candidateAppLabel != null && !plan.candidateAppLabel.isEmpty())
                        ? plan.candidateAppLabel
                        : originalPackageFile.getName();
                callbackIntent.putExtra(UpdateInstallReceiver.EXTRA_APP_LABEL, displayLabel);
                if (plan.singleDirectApk && plan.baseApkFile != null) {
                    callbackIntent.putExtra(UpdateInstallReceiver.EXTRA_APK_FILE_PATH, plan.baseApkFile.getAbsolutePath());
                }

                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    flags |= PendingIntent.FLAG_MUTABLE;
                }

                PendingIntent pendingIntent = PendingIntent.getBroadcast(
                        activity,
                        sessionId,
                        callbackIntent,
                        flags
                );

                MAIN.post(() -> dismissSafely(progressDialog));
                session.commit(pendingIntent.getIntentSender());

                // ניקוי קובצי הביניים לאחר שהסשן הועבר למערכת ההפעלה (השהיה קצרה למקרה של Fallback)
                MAIN.postDelayed(() -> cleanupStagingDir(plan), 45_000L);
            }
        } catch (Exception ex) {
            if (sessionId != -1) {
                try {
                    packageInstaller.abandonSession(sessionId);
                } catch (Exception ignored) {
                }
            }
            throw ex;
        }
    }

    private static boolean trySystemFallbackForSingleApk(
            Activity activity,
            File originalFile,
            StagedPackagePlan plan
    ) {
        try {
            File targetApk = null;
            if (plan != null && plan.singleDirectApk && plan.baseApkFile != null && plan.baseApkFile.exists()) {
                targetApk = plan.baseApkFile;
            } else if (originalFile.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                targetApk = originalFile;
            }
            if (targetApk == null) return false;

            Uri uri = ShareUriHelper.getUriForAllowedFile(activity, targetApk);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(uri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void cleanupStagingDir(StagedPackagePlan plan) {
        if (plan == null || plan.stagingDir == null || !plan.stagingDir.exists()) return;
        INSTALL_EXEC.execute(() -> StorageUtils.deleteRecursively(plan.stagingDir));
    }

    private static void copyObbEntrySafely(String entryName, InputStream in) {
        try {
            String normalized = entryName.replace('\\', '/');
            int obbIdx = normalized.toLowerCase(Locale.ROOT).indexOf("android/obb/");
            File destFile;
            if (obbIdx >= 0) {
                String rel = normalized.substring(obbIdx);
                destFile = new File(Environment.getExternalStorageDirectory(), rel);
            } else {
                String cleanName = new File(normalized).getName();
                File obbRoot = new File(Environment.getExternalStorageDirectory(), "Android/obb");
                destFile = new File(obbRoot, cleanName);
            }
            File parent = destFile.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            try (FileOutputStream fos = new FileOutputStream(destFile)) {
                copyStream(in, fos);
            }
        } catch (Exception ignored) {
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[16 * 1024];
        int read;
        while ((read = in.read(buf)) != -1) {
            out.write(buf, 0, read);
        }
    }
}
