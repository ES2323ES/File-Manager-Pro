package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.graphics.ColorUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * בודק ומתקין עדכונים ישירות מ-GitHub תוך תמיכה מלאה בסינון אינטרנט (נטפרי)
 * באמצעות GitHubTrustHelper המוגבל אך ורק לדומיינים הרשמיים של GitHub.
 *
 * שדרוגי ממשק ותוכן:
 * - כותרת צפה עליונה וכפתורי פעולה תחתונים קבועים (גלילה פנימית לפירוט בלבד ללא צורך לגלול לכפתור העדכון)
 * - משיכת פירוט השינויים המובנה מתוך CHANGELOG.md (כולל תיאור כללי, תכונות חדשות ותיקוני באגים)
 * - דיאלוג התקדמות הורדה מעוצב בסגנון הזכוכית של האפליקציה עם כפתור ביטול
 */
public class UpdateChecker {

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Pattern SEMVER_PATTERN = Pattern.compile("\\bv?(\\d+(?:\\.\\d+)+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern VERSION_CODE_PATTERN = Pattern.compile("VersionCode:\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_NUM_PATTERN = Pattern.compile("^v(\\d+)$", Pattern.CASE_INSENSITIVE);

    public static void checkForUpdates(Activity activity, boolean manualTrigger) {
        if (BuildConfig.KOSHER) return;
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final String repoSlug = PrefsManager.getGithubRepo(activity);
        if (manualTrigger) {
            Toast.makeText(activity, activity.getString(R.string.update_checking), Toast.LENGTH_SHORT).show();
        }

        EXECUTOR.execute(() -> {
            try {
                String apiUrl = "https://api.github.com/repos/" + repoSlug + "/releases/latest";
                if (!GitHubTrustHelper.isAllowedInitialRepoUrl(apiUrl)) {
                    throw new SecurityException("Blocked non-repository update URL");
                }
                HttpURLConnection conn = GitHubTrustHelper.openRedirectAwareConnection(activity, apiUrl, "application/vnd.github+json");

                int status = conn.getResponseCode();
                if (status != 200) {
                    AppLogger.warn(activity, "Updater", "GitHub API returned status " + status);
                    if (manualTrigger) {
                        MAIN.post(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            if (status == 404) {
                                showUpToDateDialog(activity);
                            } else {
                                Toast.makeText(activity,
                                        activity.getString(R.string.update_check_retry, status),
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                    return;
                }

                String releaseJson = readResponseBody(conn);
                JSONObject release = new JSONObject(releaseJson);
                String tagName = release.optString("tag_name", "");
                String releaseTitle = release.optString("name", tagName);
                String body = release.optString("body", "");

                String remoteVersion = extractRemoteSemver(tagName, releaseTitle, body);
                int remoteVersionCode = extractRemoteVersionCode(body);
                boolean semverNewer = remoteVersion != null && compareSemver(remoteVersion, BuildConfig.VERSION_NAME) > 0;
                boolean codeNewer = remoteVersionCode > BuildConfig.VERSION_CODE;
                boolean tagOnlyNewer = false;
                if (remoteVersion == null && remoteVersionCode <= 0) {
                    int tagNum = extractTagSequenceNumber(tagName);
                    tagOnlyNewer = tagNum > BuildConfig.VERSION_CODE;
                }
                boolean isNewer = semverNewer || codeNewer || tagOnlyNewer;

                final String finalRemoteVer = ChangelogDialogHelper.normalizeVersion(
                        remoteVersion != null ? remoteVersion
                                : (tagName != null && !tagName.isEmpty() ? tagName : BuildConfig.VERSION_NAME));
                JSONArray assets = release.optJSONArray("assets");
                final JSONObject apkAsset = resolveReleaseApkAsset(assets, finalRemoteVer);
                final String finalApkUrl = apkAsset != null ? apkAsset.optString("browser_download_url", null) : null;
                final String finalApkName = apkAsset != null ? apkAsset.optString("name", "") : "";
                final String finalSumsUrl = resolveReleaseSha256SumsUrl(assets);

                final ChangelogDialogHelper.ChangelogEntry resolvedEntry = isNewer
                        ? resolveStructuredChangelogEntry(activity, repoSlug, tagName, finalRemoteVer, body)
                        : null;

                MAIN.post(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (isNewer) {
                        showUpdateAvailableDialog(activity, finalRemoteVer, resolvedEntry, finalApkUrl, finalApkName, finalSumsUrl);
                    } else if (manualTrigger) {
                        showUpToDateDialog(activity);
                    }
                });
            } catch (Exception e) {
                AppLogger.warn(activity, "Updater", "Update check error: " + e.getMessage());
                if (manualTrigger) {
                    MAIN.post(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        Toast.makeText(activity,
                                activity.getString(R.string.update_connect_error),
                                Toast.LENGTH_LONG).show();
                    });
                }
            }
        });
    }

    private static void showUpToDateDialog(Activity activity) {
        ThemedDialogHelper.showCustomDialog(
                activity,
                activity.getString(R.string.update_up_to_date_title),
                activity.getString(R.string.update_up_to_date_msg, formatOfficialVer(BuildConfig.VERSION_NAME)),
                null,
                activity.getString(R.string.btn_close),
                null,
                null,
                null,
                false
        );
    }

    private static String readResponseBody(HttpURLConnection conn) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } finally {
            conn.disconnect();
        }
        return sb.toString();
    }

    private static JSONObject resolveReleaseApkAsset(JSONArray assets, String remoteVer) {
        return resolveReleaseApkAssetForAbis(assets, remoteVer, Build.SUPPORTED_ABIS);
    }

    private static String resolveReleaseSha256SumsUrl(JSONArray assets) {
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "").trim();
            if ("SHA256SUMS".equalsIgnoreCase(name)
                    || "SHA256SUMS.txt".equalsIgnoreCase(name)
                    || name.toLowerCase(Locale.ROOT).endsWith(".sha256")) {
                return asset.optString("browser_download_url", null);
            }
        }
        return null;
    }

    /**
     * מושך את פירוט השינויים מתוך CHANGELOG.md ישירות (ברמת התגית או מ-main),
     * ובמידת הצורך משלב מול הערות השחרור הרשמיות (שמיוצרות גם הן מ-CHANGELOG.md) ומול assets/changelog.json.
     */
    private static ChangelogDialogHelper.ChangelogEntry resolveStructuredChangelogEntry(
            Activity activity,
            String repoSlug,
            String tagName,
            String remoteVersion,
            String releaseBody
    ) {
        // 1. ניסיון למשוך ישירות מקובץ CHANGELOG.md של הגירסה ב-GitHub (תגית השחרור ואז ענף main)
        String[] candidateRefs = (tagName != null && !tagName.trim().isEmpty())
                ? new String[]{tagName.trim(), "main"}
                : new String[]{"main"};
        for (String ref : candidateRefs) {
            try {
                String rawUrl = "https://raw.githubusercontent.com/" + repoSlug + "/" + ref + "/CHANGELOG.md";
                if (!GitHubTrustHelper.isAllowedInitialRepoUrl(rawUrl)) {
                    continue;
                }
                HttpURLConnection rawConn = GitHubTrustHelper.openRedirectAwareConnection(activity, rawUrl, "text/plain");
                if (rawConn.getResponseCode() == 200) {
                    String md = readResponseBody(rawConn);
                    ChangelogDialogHelper.ChangelogEntry fromFile =
                            ChangelogDialogHelper.findEntryInChangelogMarkdown(md, remoteVersion);
                    if (fromFile != null && (!fromFile.overview.isEmpty()
                            || !fromFile.features.isEmpty()
                            || !fromFile.fixes.isEmpty())) {
                        return fromFile;
                    }
                } else {
                    rawConn.disconnect();
                }
            } catch (Throwable t) {
                AppLogger.warn(activity, "Updater", "CHANGELOG fetch fallback for " + ref + ": " + t.getMessage());
            }
        }

        // 2. פענוח מובנה מגוף השחרור ב-GitHub (מיוצר מתוך CHANGELOG.md ב-release.yml)
        ChangelogDialogHelper.ChangelogEntry fromBody =
                ChangelogDialogHelper.parseSingleReleaseMarkdown(releaseBody, remoteVersion);
        if (fromBody != null && (!fromBody.overview.isEmpty()
                || !fromBody.features.isEmpty()
                || !fromBody.fixes.isEmpty())) {
            return fromBody;
        }

        // 3. חלופה מתוך assets/changelog.json (מיוצר מ-CHANGELOG.md) אם הגירסה קיימת מקומית
        ChangelogDialogHelper.ChangelogEntry localMatch =
                ChangelogDialogHelper.findEntryByVersion(activity, remoteVersion);
        if (localMatch != null) {
            return localMatch;
        }

        return new ChangelogDialogHelper.ChangelogEntry(
                remoteVersion,
                "",
                activity.getString(R.string.update_default_summary),
                Collections.emptyList(),
                Collections.emptyList()
        );
    }

    public static String formatOfficialVer(String ver) {
        return ver == null ? "" : ver;
    }

    static String extractRemoteSemver(String tag, String title, String body) {
        String[] sources = {title, tag, body};
        for (String src : sources) {
            if (src == null) continue;
            Matcher m = SEMVER_PATTERN.matcher(src);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    static int extractRemoteVersionCode(String body) {
        if (body == null) return -1;
        Matcher m = VERSION_CODE_PATTERN.matcher(body);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    private static int extractTagSequenceNumber(String tag) {
        if (tag == null) return -1;
        Matcher m = TAG_NUM_PATTERN.matcher(tag.trim());
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    public static int compareSemver(String v1, String v2) {
        int[] p1 = normalizeVersionParts(v1);
        int[] p2 = normalizeVersionParts(v2);
        int len = Math.max(p1.length, p2.length);
        for (int i = 0; i < len; i++) {
            int n1 = i < p1.length ? p1[i] : 0;
            int n2 = i < p2.length ? p2[i] : 0;
            if (n1 != n2) return Integer.compare(n1, n2);
        }
        return 0;
    }

    private static int[] normalizeVersionParts(String rawVersion) {
        if (rawVersion == null || rawVersion.trim().isEmpty()) {
            return new int[]{0};
        }
        String clean = rawVersion.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) {
            clean = clean.substring(1);
        }
        String[] split = clean.split("\\.");
        int[] raw = new int[split.length];
        for (int i = 0; i < split.length; i++) {
            raw[i] = parseSafe(split[i]);
        }
        if (raw.length == 4 && raw[0] == 0 && raw[1] == 3 && raw[2] >= 7 && raw[2] <= 9 && raw[3] >= 0 && raw[3] < 10) {
            return new int[]{raw[0], raw[1], raw[2] * 10 + raw[3]};
        }
        if (raw.length == 3 && raw[0] == 0 && raw[1] == 3 && raw[2] >= 0 && raw[2] <= 9) {
            return new int[]{raw[0], raw[1], raw[2] * 10};
        }
        return raw;
    }

    private static int parseSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private static void showUpdateAvailableDialog(
            Activity activity,
            String remoteVersion,
            ChangelogDialogHelper.ChangelogEntry entry,
            String apkUrl,
            String apkAssetName,
            String sha256SumsUrl
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        int dividerColor = ThemeHelper.getDividerColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        boolean compact = ThemeHelper.isCompactLandscape(activity) || ThemeHelper.isSmallScreen(activity);
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout outer = new LinearLayout(activity);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int hPad = Math.round((compact ? 14 : 18) * d);
        int vPad = Math.round((compact ? 12 : 16) * d);
        outer.setPadding(hPad, vPad, hPad, Math.round((compact ? 12 : 14) * d));
        outer.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(outer)
                .create();
        dialog.setCanceledOnTouchOutside(true);

        // 1. כותרת צפה קבועה למעלה בסגנון הזכוכית של האפליקציה (ללא גלילה)
        LinearLayout headerCard = new LinearLayout(activity);
        headerCard.setOrientation(LinearLayout.VERTICAL);
        headerCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int hcPad = Math.round((compact ? 10 : 12) * d);
        headerCard.setPadding(hcPad, hcPad, hcPad, hcPad);
        headerCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 16f, true, true));

        LinearLayout headerTopRow = new LinearLayout(activity);
        headerTopRow.setOrientation(LinearLayout.HORIZONTAL);
        headerTopRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        headerTopRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView heroIcon = new ImageView(activity);
        heroIcon.setImageResource(R.drawable.ic_app_logo);
        int iconPx = ThemeHelper.dpScaled(activity, compact ? 36 : 42);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        icLp.setMarginEnd(Math.round(10 * d));
        headerTopRow.addView(heroIcon, icLp);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout titleBadgeRow = new LinearLayout(activity);
        titleBadgeRow.setOrientation(LinearLayout.HORIZONTAL);
        titleBadgeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        titleBadgeRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(activity.getString(R.string.update_available_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 14.5f : 15.8f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvTitle);
        titleBadgeRow.addView(tvTitle);

        TextView tvVerBadge = new TextView(activity);
        tvVerBadge.setText(ThemeHelper.formatBidiRtlText("v" + formatOfficialVer(remoteVersion)));
        tvVerBadge.setTextColor(ThemeHelper.getOnAccentTextColor(accent));
        tvVerBadge.setTextSize(ThemeHelper.spScaled(activity, 11.2f));
        tvVerBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvVerBadge.setPadding(Math.round(8 * d), Math.round(2 * d), Math.round(8 * d), Math.round(2 * d));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(999f);
        badgeBg.setColor(accent);
        tvVerBadge.setBackground(badgeBg);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.setMarginStart(Math.round(8 * d));
        titleBadgeRow.addView(tvVerBadge, badgeLp);
        titleCol.addView(titleBadgeRow);

        TextView tvTransition = new TextView(activity);
        String verCompare = activity.getString(
                R.string.update_version_transition,
                "v" + formatOfficialVer(BuildConfig.VERSION_NAME),
                "v" + formatOfficialVer(remoteVersion)
        );
        tvTransition.setText(ThemeHelper.formatBidiRtlText(verCompare));
        tvTransition.setTextColor(textSecondary);
        tvTransition.setTextSize(ThemeHelper.spScaled(activity, 11.8f));
        tvTransition.setPadding(0, Math.round(2 * d), 0, 0);
        ThemeHelper.applySmartRtlText(tvTransition);
        titleCol.addView(tvTransition);

        headerTopRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton btnCloseTop = ThemeHelper.createBorderlessSvgButton(
                activity,
                R.drawable.ic_close,
                textSecondary,
                activity.getString(R.string.btn_close),
                compact ? 30 : 34,
                6,
                v -> dialog.dismiss()
        );
        headerTopRow.addView(btnCloseTop);
        headerCard.addView(headerTopRow);

        if (entry != null && !entry.shortSummary.isEmpty()) {
            TextView tvShort = new TextView(activity);
            tvShort.setText(ThemeHelper.formatBidiRtlText(entry.shortSummary));
            tvShort.setTextColor(textSecondary);
            tvShort.setTextSize(ThemeHelper.spScaled(activity, 12f));
            tvShort.setPadding(0, Math.round(6 * d), 0, 0);
            tvShort.setMaxLines(2);
            tvShort.setEllipsize(TextUtils.TruncateAt.END);
            ThemeHelper.applySmartRtlText(tvShort);
            headerCard.addView(tvShort);
        }

        LinearLayout.LayoutParams hcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hcLp.bottomMargin = Math.round((compact ? 8 : 10) * d);
        outer.addView(headerCard, hcLp);

        // 2. כרטיסיית פירוט השינויים מתוך CHANGELOG.md עם גלילה פנימית מוגבלת בגובה
        LinearLayout notesCard = new LinearLayout(activity);
        notesCard.setOrientation(LinearLayout.VERTICAL);
        notesCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        notesCard.setPadding(Math.round(12 * d), Math.round(10 * d), Math.round(12 * d), Math.round(10 * d));
        notesCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 16f, true, false));

        LinearLayout cardHeaderRow = new LinearLayout(activity);
        cardHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        cardHeaderRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        cardHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        cardHeaderRow.setPadding(0, Math.round(2 * d), 0, Math.round(2 * d));

        ImageView ivNotesIcon = new ImageView(activity);
        ivNotesIcon.setImageResource(R.drawable.ic_documents);
        ivNotesIcon.setColorFilter(accent);
        int notesIcSz = ThemeHelper.dpScaled(activity, 18);
        LinearLayout.LayoutParams nIcLp = new LinearLayout.LayoutParams(notesIcSz, notesIcSz);
        nIcLp.setMarginEnd(Math.round(8 * d));
        cardHeaderRow.addView(ivNotesIcon, nIcLp);

        TextView tvCardHeader = new TextView(activity);
        tvCardHeader.setText(ThemeHelper.formatBidiRtlText(
                activity.getString(R.string.update_whats_new_header, formatOfficialVer(remoteVersion))));
        tvCardHeader.setTextColor(accent);
        tvCardHeader.setTextSize(ThemeHelper.spScaled(activity, 13.8f));
        tvCardHeader.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvCardHeader);
        cardHeaderRow.addView(tvCardHeader, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvToggle = new TextView(activity);
        tvToggle.setText(activity.getString(R.string.update_toggle_collapse));
        tvToggle.setTextColor(textSecondary);
        tvToggle.setTextSize(ThemeHelper.spScaled(activity, 12f));
        cardHeaderRow.addView(tvToggle);

        ImageView ivChevron = new ImageView(activity);
        ivChevron.setImageResource(R.drawable.ic_chevron_up);
        ivChevron.setColorFilter(textSecondary);
        int chevPx = ThemeHelper.dpScaled(activity, 18);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(chevPx, chevPx);
        chevLp.setMarginStart(Math.round(4 * d));
        cardHeaderRow.addView(ivChevron, chevLp);

        notesCard.addView(cardHeaderRow);

        LinearLayout collapsibleWrap = new LinearLayout(activity);
        collapsibleWrap.setOrientation(LinearLayout.VERTICAL);
        collapsibleWrap.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        View divider = new View(activity);
        divider.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(0.8f * d)));
        divLp.topMargin = Math.round(8 * d);
        divLp.bottomMargin = Math.round(6 * d);
        collapsibleWrap.addView(divider, divLp);

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        final int maxNotesHeightPx = Math.max(
                ThemeHelper.dpScaled(activity, 120),
                Math.round(dm.heightPixels * (compact ? 0.31f : 0.40f))
        );

        ScrollView innerNotesScroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                int size = MeasureSpec.getSize(heightMeasureSpec);
                int limit = (mode == MeasureSpec.UNSPECIFIED || size <= 0)
                        ? maxNotesHeightPx
                        : Math.min(size, maxNotesHeightPx);
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        innerNotesScroll.setVerticalFadingEdgeEnabled(true);
        innerNotesScroll.setFadingEdgeLength(ThemeHelper.dpScaled(activity, 12));
        innerNotesScroll.setScrollbarFadingEnabled(false);

        LinearLayout detailsContainer = new LinearLayout(activity);
        detailsContainer.setOrientation(LinearLayout.VERTICAL);
        detailsContainer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        detailsContainer.setPadding(Math.round(2 * d), Math.round(2 * d), Math.round(2 * d), Math.round(4 * d));

        ChangelogDialogHelper.ChangelogEntry displayEntry = entry != null
                ? entry
                : new ChangelogDialogHelper.ChangelogEntry(
                        remoteVersion,
                        "",
                        activity.getString(R.string.update_default_summary),
                        Collections.emptyList(),
                        Collections.emptyList()
                );
        ChangelogDialogHelper.populateEntryDetails(activity, detailsContainer, displayEntry, accent, textPrimary, dark);
        if (detailsContainer.getChildCount() == 0) {
            TextView tvFallback = new TextView(activity);
            tvFallback.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.update_default_summary)));
            tvFallback.setTextColor(textPrimary);
            tvFallback.setTextSize(ThemeHelper.spScaled(activity, 12.6f));
            ThemeHelper.applySmartRtlText(tvFallback);
            detailsContainer.addView(tvFallback);
        }

        innerNotesScroll.addView(detailsContainer);
        collapsibleWrap.addView(innerNotesScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        notesCard.addView(collapsibleWrap);

        cardHeaderRow.setOnClickListener(v -> {
            boolean showing = collapsibleWrap.getVisibility() == View.VISIBLE;
            collapsibleWrap.setVisibility(showing ? View.GONE : View.VISIBLE);
            tvToggle.setText(showing
                    ? activity.getString(R.string.update_toggle_expand)
                    : activity.getString(R.string.update_toggle_collapse));
            ivChevron.setImageResource(showing ? R.drawable.ic_chevron_down : R.drawable.ic_chevron_up);
        });

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = Math.round((compact ? 10 : 12) * d);
        outer.addView(notesCard, cardLp);

        // 3. אזור כפתורי פעולה קבוע בתחתית: הורד והתקן + סגור בלבד (ללא קישורי ריפו חיצוניים)
        boolean hasApk = apkUrl != null && !apkUrl.isEmpty();
        Button btnDirectInstall = ThemedDialogHelper.createThemedButton(
                activity,
                activity.getString(R.string.update_btn_direct_install),
                theme,
                true,
                false
        );
        LinearLayout.LayoutParams installLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        installLp.bottomMargin = Math.round(8 * d);
        btnDirectInstall.setLayoutParams(installLp);
        btnDirectInstall.setOnClickListener(v -> {
            dialog.dismiss();
            if (hasApk) {
                downloadAndAutoUpdateApk(activity, apkUrl, apkAssetName, sha256SumsUrl, remoteVersion);
            } else {
                showUpdateDownloadErrorDialog(
                        activity,
                        remoteVersion,
                        null,
                        null,
                        null,
                        activity.getString(R.string.update_no_apk_available)
                );
            }
        });
        outer.addView(btnDirectInstall);

        Button btnClose = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.btn_close), theme, false, false);
        btnClose.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnClose.setOnClickListener(v -> dialog.dismiss());
        outer.addView(btnClose);

        dialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, dialog);
    }

    private static void showUpdateDownloadErrorDialog(
            Activity activity,
            String remoteVersion,
            String apkUrl,
            String apkAssetName,
            String sha256SumsUrl,
            String errorMessage
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final boolean canRetryDirect = apkUrl != null && !apkUrl.isEmpty();
        ThemedDialogHelper.showCustomDialog(
                activity,
                activity.getString(R.string.update_download_failed_title),
                errorMessage != null && !errorMessage.isEmpty()
                        ? errorMessage
                        : activity.getString(R.string.update_download_failed),
                null,
                activity.getString(R.string.btn_retry),
                () -> {
                    if (canRetryDirect) {
                        downloadAndAutoUpdateApk(activity, apkUrl, apkAssetName, sha256SumsUrl, remoteVersion);
                    } else {
                        checkForUpdates(activity, true);
                    }
                },
                activity.getString(R.string.btn_close),
                null,
                false
        );
    }

    private static void downloadAndAutoUpdateApk(
            Activity activity,
            String apkUrl,
            String apkAssetName,
            String sha256SumsUrl,
            String remoteVersion
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(Math.round(18 * d), Math.round(16 * d), Math.round(18 * d), Math.round(14 * d));
        box.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        LinearLayout topHdr = new LinearLayout(activity);
        topHdr.setOrientation(LinearLayout.HORIZONTAL);
        topHdr.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        topHdr.setGravity(Gravity.CENTER_VERTICAL);
        topHdr.setPadding(0, 0, 0, Math.round(8 * d));

        ImageView ivDl = new ImageView(activity);
        ivDl.setImageResource(R.drawable.ic_downloads);
        ivDl.setColorFilter(accent);
        int icSz = ThemeHelper.dpScaled(activity, 22);
        LinearLayout.LayoutParams dlIcLp = new LinearLayout.LayoutParams(icSz, icSz);
        dlIcLp.setMarginEnd(Math.round(8 * d));
        topHdr.addView(ivDl, dlIcLp);

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(
                activity.getString(R.string.update_progress_title, formatOfficialVer(remoteVersion))));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, 15.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        topHdr.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(topHdr);

        TextView tvStatus = new TextView(activity);
        tvStatus.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.update_progress_connecting)));
        tvStatus.setTextColor(textSecondary);
        tvStatus.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvStatus.setPadding(0, 0, 0, Math.round(12 * d));
        ThemeHelper.applySmartRtlText(tvStatus);
        box.addView(tvStatus);

        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bar.setMax(100);
        ThemeHelper.styleHorizontalProgressBar(bar, accent);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dpScaled(activity, 9));
        barLp.bottomMargin = Math.round(14 * d);
        box.addView(bar, barLp);

        AtomicBoolean cancelled = new AtomicBoolean(false);
        AlertDialog progressDialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(false)
                .create();

        Button btnCancel = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.btn_cancel), theme, false, false);
        btnCancel.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnCancel.setOnClickListener(v -> {
            cancelled.set(true);
            progressDialog.dismiss();
            Toast.makeText(activity, activity.getString(R.string.update_download_cancelled), Toast.LENGTH_SHORT).show();
        });
        box.addView(btnCancel);

        progressDialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, progressDialog);

        EXECUTOR.execute(() -> {
            File apkFile = null;
            try {
                if (!GitHubTrustHelper.isAllowedGitHubHttpsUrl(apkUrl)) {
                    throw new SecurityException("Blocked non-GitHub APK URL");
                }
                HttpURLConnection conn = GitHubTrustHelper.openRedirectAwareConnection(activity, apkUrl, "application/octet-stream");
                int respCode = conn.getResponseCode();
                if (respCode != 200) throw new IllegalStateException("HTTP " + respCode);

                int fileLength = conn.getContentLength();
                File baseCache = activity.getExternalCacheDir() != null ? activity.getExternalCacheDir() : activity.getCacheDir();
                File updatesDir = new File(baseCache, ShareUriHelper.SUBDIR_UPDATES);
                if (!updatesDir.exists() && !updatesDir.mkdirs()) {
                    throw new IllegalStateException("Unable to create updates cache dir");
                }
                apkFile = new File(updatesDir, "FileManagerPro-" + remoteVersion + ".apk");

                try (InputStream input = conn.getInputStream();
                     FileOutputStream output = new FileOutputStream(apkFile)) {
                    byte[] data = new byte[8192];
                    long total = 0;
                    int count;
                    while ((count = input.read(data)) != -1) {
                        if (cancelled.get()) {
                            break;
                        }
                        total += count;
                        output.write(data, 0, count);
                        if (fileLength > 0) {
                            int pct = (int) ((total * 100L) / fileLength);
                            long finalTotal = total;
                            MAIN.post(() -> {
                                if (!cancelled.get() && !activity.isFinishing() && !activity.isDestroyed()) {
                                    bar.setProgress(pct);
                                    tvStatus.setText(ThemeHelper.formatBidiRtlText(
                                            activity.getString(R.string.update_progress_status, pct, StorageUtils.formatSize(finalTotal))));
                                }
                            });
                        }
                    }
                } finally {
                    conn.disconnect();
                }

                if (cancelled.get()) {
                    deleteQuietlyLogged(activity, apkFile);
                    return;
                }

                if (!apkFile.exists() || apkFile.length() < 100_000L) {
                    throw new IllegalStateException("Incomplete APK download");
                }

                MAIN.post(() -> {
                    if (!cancelled.get() && !activity.isFinishing() && !activity.isDestroyed()) {
                        bar.setIndeterminate(true);
                        tvStatus.setText(activity.getString(R.string.update_progress_verifying));
                    }
                });

                if (sha256SumsUrl == null || sha256SumsUrl.trim().isEmpty()) {
                    throw new SecurityException(activity.getString(R.string.update_verify_missing_sums));
                }
                if (!GitHubTrustHelper.isAllowedGitHubHttpsUrl(sha256SumsUrl)) {
                    throw new SecurityException("Blocked non-GitHub SHA256SUMS URL");
                }
                HttpURLConnection sumConn = GitHubTrustHelper.openRedirectAwareConnection(activity, sha256SumsUrl, "text/plain");
                if (sumConn.getResponseCode() != 200) {
                    sumConn.disconnect();
                    throw new SecurityException(activity.getString(R.string.update_verify_missing_sums));
                }
                String sumsBody = readResponseBody(sumConn);
                String expectedHash = ApkSecurityVerifier.parseExpectedSha256(sumsBody, apkAssetName);
                if (expectedHash == null || expectedHash.trim().isEmpty()) {
                    throw new SecurityException(activity.getString(R.string.update_verify_missing_asset_hash, apkAssetName));
                }
                if (!ApkSecurityVerifier.verifyFileSha256(apkFile, expectedHash)) {
                    throw new SecurityException(activity.getString(R.string.update_verify_failed));
                }

                if (!ApkSecurityVerifier.verifyApkMatchesCurrentAppSignature(activity, apkFile)) {
                    throw new SecurityException(activity.getString(R.string.update_verify_failed));
                }

                final File readyApk = apkFile;
                MAIN.post(() -> {
                    if (!cancelled.get() && !activity.isFinishing() && !activity.isDestroyed()) {
                        progressDialog.dismiss();
                        installApkAutomatically(activity, readyApk);
                    }
                });
            } catch (Exception e) {
                deleteQuietlyLogged(activity, apkFile);
                if (cancelled.get()) return;
                final boolean securityError = e instanceof SecurityException;
                final String userErrMsg;
                if (securityError) {
                    String m = e.getMessage();
                    userErrMsg = (m != null && !m.startsWith("Blocked ") && !m.startsWith("APK "))
                            ? m
                            : activity.getString(R.string.update_verify_failed);
                } else {
                    userErrMsg = activity.getString(R.string.update_download_failed);
                }
                AppLogger.error(activity, "Updater", securityError ? "Update verification failed" : "Download failed", e);
                MAIN.post(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        progressDialog.dismiss();
                        showUpdateDownloadErrorDialog(
                                activity,
                                remoteVersion,
                                apkUrl,
                                apkAssetName,
                                sha256SumsUrl,
                                userErrMsg
                        );
                    }
                });
            }
        });
    }

    private static void installApkAutomatically(Activity activity, File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                Toast.makeText(activity, activity.getString(R.string.update_permission_required), Toast.LENGTH_LONG).show();
                Intent settingsIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(settingsIntent);
                return;
            }
        }

        PackageInstaller packageInstaller = activity.getPackageManager().getPackageInstaller();
        int sessionId = -1;
        try {
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(activity.getPackageName());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try { params.setRequestUpdateOwnership(true); } catch (Throwable ignored) {}
            }

            sessionId = packageInstaller.createSession(params);
            try (PackageInstaller.Session session = packageInstaller.openSession(sessionId)) {
                try (OutputStream out = session.openWrite("base.apk", 0, apkFile.length());
                     InputStream in = new FileInputStream(apkFile)) {
                    byte[] buffer = new byte[16 * 1024];
                    int c;
                    while ((c = in.read(buffer)) != -1) out.write(buffer, 0, c);
                    session.fsync(out);
                }

                Intent callbackIntent = new Intent(activity, UpdateInstallReceiver.class);
                callbackIntent.setAction(UpdateInstallReceiver.ACTION_SELF_UPDATE_COMMIT);
                callbackIntent.setPackage(activity.getPackageName());
                callbackIntent.putExtra(UpdateInstallReceiver.EXTRA_APK_FILE_PATH, apkFile.getAbsolutePath());

                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;

                PendingIntent pendingIntent = PendingIntent.getBroadcast(
                        activity, sessionId, callbackIntent, flags);
                session.commit(pendingIntent.getIntentSender());
            }
        } catch (Exception fallbackEx) {
            if (sessionId != -1) {
                try { packageInstaller.abandonSession(sessionId); } catch (Exception ignored) {}
            }
            try {
                Uri apkUri = ShareUriHelper.getUriForAllowedFile(activity, apkFile);
                Intent installIntent = new Intent(Intent.ACTION_VIEW);
                installIntent.setDataAndType(apkUri, "application/vnd.android.package-archive");
                installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(installIntent);
            } catch (Exception shareEx) {
                AppLogger.error(activity, "Updater", "Fallback APK install launch failed", shareEx);
                Toast.makeText(activity, activity.getString(R.string.update_download_failed), Toast.LENGTH_LONG).show();
            }
        }
    }

    static JSONObject resolveReleaseApkAssetForAbis(JSONArray assets, String remoteVer, String[] supportedAbis) {
        if (assets == null) return null;
        List<String> names = new ArrayList<>(assets.length());
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            names.add(asset != null ? asset.optString("name", "") : "");
        }
        String chosen = selectPreferredApkAssetName(names, remoteVer, supportedAbis);
        if (chosen == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset != null && chosen.equals(asset.optString("name", ""))) {
                return asset;
            }
        }
        return null;
    }

    static String selectPreferredApkAssetName(List<String> assetNames, String remoteVer, String[] supportedAbis) {
        if (assetNames == null || assetNames.isEmpty()) return null;
        boolean supportsArm64 = false;
        boolean supportsArm32 = false;
        if (supportedAbis != null) {
            for (String abi : supportedAbis) {
                if ("arm64-v8a".equalsIgnoreCase(abi)) {
                    supportsArm64 = true;
                } else if ("armeabi-v7a".equalsIgnoreCase(abi)) {
                    supportsArm32 = true;
                }
            }
        }
        boolean preferArm32Only = supportsArm32 && !supportsArm64;
        if (preferArm32Only) {
            String arm32Versioned = "File-Manager-Pro-v" + remoteVer + "-armeabi-v7a.apk";
            for (String name : assetNames) {
                if (name == null || name.toLowerCase(Locale.ROOT).contains("kosher")) continue;
                if (arm32Versioned.equalsIgnoreCase(name)) {
                    return name;
                }
            }
            for (String name : assetNames) {
                if (name == null) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.contains("kosher") && lower.endsWith(".apk") && lower.contains("armeabi-v7a")) {
                    return name;
                }
            }
        }

        String arm64Versioned = "File-Manager-Pro-v" + remoteVer + "-arm64-v8a.apk";
        String versionedName = "File-Manager-Pro-v" + remoteVer + ".apk";
        for (String name : assetNames) {
            if (name == null || name.toLowerCase(Locale.ROOT).contains("kosher")) continue;
            if (versionedName.equalsIgnoreCase(name) || arm64Versioned.equalsIgnoreCase(name)) {
                return name;
            }
        }
        for (String name : assetNames) {
            if (name == null || name.toLowerCase(Locale.ROOT).contains("kosher")) continue;
            if ("File-Manager-Pro.apk".equalsIgnoreCase(name)) {
                return name;
            }
        }
        for (String name : assetNames) {
            if (name == null) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.contains("kosher") && lower.endsWith(".apk") && !lower.contains("armeabi-v7a")) {
                return name;
            }
        }
        for (String name : assetNames) {
            if (name == null) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.contains("kosher") && lower.endsWith(".apk")) {
                return name;
            }
        }
        return null;
    }

    private static void deleteQuietlyLogged(Activity activity, File file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file.toPath());
        } catch (Exception e) {
            AppLogger.warn(activity, "Updater", "Could not delete temp APK: " + e.getMessage());
        }
    }
}
