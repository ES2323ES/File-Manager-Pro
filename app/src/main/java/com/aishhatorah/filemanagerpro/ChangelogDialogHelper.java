package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * יומן שינויים דינאמי הנטען מתוך assets/changelog.json (המיוצר אוטומטית מתוך CHANGELOG.md).
 * במצב מקופל מוצגים מספר הגירסה ותיאור מקוצר; בפתיחה מוצגים התיאור הכללי והתגיות
 * "תכונות חדשות" ו-"תיקוני באגים" עם אייקון SVG ופירוט מסודר.
 */
public class ChangelogDialogHelper {

    public static final class ChangelogEntry {
        public final String version;
        public final String shortSummary;
        public final String overview;
        public final List<String> features;
        public final List<String> fixes;

        public ChangelogEntry(String version, String shortSummary, String overview,
                              List<String> features, List<String> fixes) {
            this.version = version;
            this.shortSummary = shortSummary;
            this.overview = overview;
            this.features = features;
            this.fixes = fixes;
        }
    }

    private static int dp(Activity activity, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                activity.getResources().getDisplayMetrics()
        ));
    }

    public static List<ChangelogEntry> loadEntriesFromAssets(Context context) {
        List<ChangelogEntry> list = new ArrayList<>();
        if (context == null) return list;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("changelog.json"), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            JSONObject root = new JSONObject(sb.toString());
            JSONArray arr = root.optJSONArray("versions");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    String ver = obj.optString("version", "").trim();
                    if (ver.isEmpty()) continue;
                    String shortSum = obj.optString("short_summary", "").trim();
                    String overview = obj.optString("overview", "").trim();
                    List<String> feats = toStringList(obj.optJSONArray("features"));
                    List<String> fixes = toStringList(obj.optJSONArray("fixes"));
                    list.add(new ChangelogEntry(ver, shortSum, overview, feats, fixes));
                }
            }
        } catch (Exception e) {
            AppLogger.warn(context, "Changelog", "Failed loading changelog.json: " + e.getMessage());
        }
        return list;
    }

    public static ChangelogEntry findEntryByVersion(Context context, String targetVersion) {
        List<ChangelogEntry> all = loadEntriesFromAssets(context);
        if (all.isEmpty()) return null;
        String normTarget = normalizeVersion(targetVersion);
        if (normTarget.isEmpty()) return all.get(0);
        for (ChangelogEntry entry : all) {
            if (normalizeVersion(entry.version).equalsIgnoreCase(normTarget)) {
                return entry;
            }
        }
        return null;
    }

    public static String normalizeVersion(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        while (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1).trim();
        }
        return t;
    }

    public static ChangelogEntry findEntryInChangelogMarkdown(String mdText, String targetVersion) {
        List<ChangelogEntry> entries = parseChangelogMarkdown(mdText);
        if (entries.isEmpty()) return null;
        String norm = normalizeVersion(targetVersion);
        if (norm.isEmpty()) return entries.get(0);
        for (ChangelogEntry e : entries) {
            if (normalizeVersion(e.version).equalsIgnoreCase(norm)) {
                return e;
            }
        }
        return null;
    }

    public static List<ChangelogEntry> parseChangelogMarkdown(String mdText) {
        List<ChangelogEntry> versions = new ArrayList<>();
        if (mdText == null || mdText.trim().isEmpty()) return versions;

        String curVer = null;
        StringBuilder shortBuf = new StringBuilder();
        StringBuilder overviewBuf = new StringBuilder();
        List<String> curFeatures = new ArrayList<>();
        List<String> curFixes = new ArrayList<>();
        String section = null;

        java.util.regex.Pattern verPattern = java.util.regex.Pattern.compile("^##\\s+v?([0-9]+(?:\\.[0-9]+)+)\\s*$");
        String[] lines = mdText.split("\\r?\\n");
        for (String rawLine : lines) {
            String stripped = rawLine.trim();
            java.util.regex.Matcher mVer = verPattern.matcher(stripped);
            if (mVer.matches()) {
                if (curVer != null) {
                    versions.add(new ChangelogEntry(
                            curVer,
                            shortBuf.toString().trim(),
                            overviewBuf.toString().trim(),
                            curFeatures,
                            curFixes
                    ));
                }
                curVer = mVer.group(1);
                shortBuf = new StringBuilder();
                overviewBuf = new StringBuilder();
                curFeatures = new ArrayList<>();
                curFixes = new ArrayList<>();
                section = null;
                continue;
            }
            if (curVer == null) continue;
            if ("---".equals(stripped)) {
                section = null;
                continue;
            }
            if (stripped.startsWith("### ")) {
                String heading = stripped.substring(4).trim();
                if ("תיאור מקוצר".equals(heading)) {
                    section = "short";
                } else if ("תיאור כללי".equals(heading)) {
                    section = "overview";
                } else if ("תכונות חדשות".equals(heading)) {
                    section = "features";
                } else if ("תיקוני באגים".equals(heading)) {
                    section = "fixes";
                } else {
                    section = null;
                }
                continue;
            }
            if (stripped.isEmpty()) continue;

            if ("short".equals(section)) {
                if (shortBuf.length() > 0) shortBuf.append(' ');
                shortBuf.append(stripped);
            } else if ("overview".equals(section)) {
                if (overviewBuf.length() > 0) overviewBuf.append(' ');
                overviewBuf.append(stripped);
            } else if ("features".equals(section)) {
                if (stripped.startsWith("- ") || stripped.startsWith("* ")) {
                    curFeatures.add(stripped.substring(2).trim());
                } else if (!curFeatures.isEmpty()) {
                    int last = curFeatures.size() - 1;
                    curFeatures.set(last, curFeatures.get(last) + " " + stripped);
                }
            } else if ("fixes".equals(section)) {
                if (stripped.startsWith("- ") || stripped.startsWith("* ")) {
                    curFixes.add(stripped.substring(2).trim());
                } else if (!curFixes.isEmpty()) {
                    int last = curFixes.size() - 1;
                    curFixes.set(last, curFixes.get(last) + " " + stripped);
                }
            }
        }
        if (curVer != null) {
            versions.add(new ChangelogEntry(
                    curVer,
                    shortBuf.toString().trim(),
                    overviewBuf.toString().trim(),
                    curFeatures,
                    curFixes
            ));
        }
        return versions;
    }

    /**
     * מפענח גוף הערות שחרור שמגיע מ-GitHub Release (המיוצר מתוך CHANGELOG.md ע"י changelog_tool.py)
     * לרשומת ChangelogEntry מלאה עם תיאור כללי, תכונות חדשות ותיקוני באגים.
     */
    public static ChangelogEntry parseSingleReleaseMarkdown(String rawMarkdown, String fallbackVersion) {
        String ver = normalizeVersion(fallbackVersion);
        if (rawMarkdown == null || rawMarkdown.trim().isEmpty()) {
            return new ChangelogEntry(ver, "", "", new ArrayList<>(), new ArrayList<>());
        }

        // אם הטקסט הוא קטע בפורמט CHANGELOG.md המלא עם תיאור מקוצר/כללי
        List<ChangelogEntry> directFull = parseChangelogMarkdown(rawMarkdown);
        if (!directFull.isEmpty()) {
            ChangelogEntry first = directFull.get(0);
            if (!first.overview.isEmpty() || !first.features.isEmpty() || !first.fixes.isEmpty()) {
                return first;
            }
        }

        StringBuilder overviewBuf = new StringBuilder();
        List<String> features = new ArrayList<>();
        List<String> fixes = new ArrayList<>();
        List<String> fallbackBullets = new ArrayList<>();
        String section = "overview";

        String[] lines = rawMarkdown.split("\\r?\\n");
        for (String rawLine : lines) {
            String stripped = rawLine.trim();
            if (stripped.isEmpty() || "---".equals(stripped)) continue;
            if (stripped.contains("SHA-256") || stripped.contains("Source.zip")
                    || stripped.contains("הורדה ישירה") || stripped.contains("פרטים טכניים")
                    || stripped.contains("פיתוח והנדסה") || stripped.contains("VersionCode:")) {
                continue;
            }
            if (stripped.startsWith("## ")) {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("v?([0-9]+(?:\\.[0-9]+)+)")
                        .matcher(stripped);
                if (m.find() && ver.isEmpty()) {
                    ver = m.group(1);
                }
                section = "overview";
                continue;
            }
            if (stripped.startsWith("### ")) {
                String heading = stripped.substring(4).trim();
                if (heading.contains("תכונות")) {
                    section = "features";
                } else if (heading.contains("תיקוני") || heading.contains("באגים")) {
                    section = "fixes";
                } else if (heading.contains("תיאור מקוצר")) {
                    section = "ignore";
                } else if (heading.contains("תיאור")) {
                    section = "overview";
                } else {
                    section = "other";
                }
                continue;
            }
            if ("ignore".equals(section)) continue;

            boolean isBullet = stripped.startsWith("- ") || stripped.startsWith("* ") || stripped.startsWith("• ");
            String bulletText = isBullet ? stripped.substring(2).trim() : stripped;
            if ("features".equals(section)) {
                if (isBullet) features.add(bulletText);
                else if (!features.isEmpty()) {
                    int last = features.size() - 1;
                    features.set(last, features.get(last) + " " + stripped);
                }
            } else if ("fixes".equals(section)) {
                if (isBullet) fixes.add(bulletText);
                else if (!fixes.isEmpty()) {
                    int last = fixes.size() - 1;
                    fixes.set(last, fixes.get(last) + " " + stripped);
                }
            } else if ("overview".equals(section) && !isBullet) {
                if (overviewBuf.length() > 0) overviewBuf.append(' ');
                overviewBuf.append(stripped);
            } else if (isBullet) {
                fallbackBullets.add(bulletText);
            }
        }

        if (features.isEmpty() && fixes.isEmpty() && !fallbackBullets.isEmpty()) {
            features.addAll(fallbackBullets);
        }
        return new ChangelogEntry(ver, "", overviewBuf.toString().trim(), features, fixes);
    }

    private static List<String> toStringList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            String item = arr.optString(i, "").trim();
            if (!item.isEmpty()) {
                out.add(item);
            }
        }
        return out;
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);

        LinearLayout listBody = new LinearLayout(activity);
        listBody.setOrientation(LinearLayout.VERTICAL);
        listBody.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        listBody.setPadding(0, dp(activity, 4), 0, dp(activity, 4));

        List<ChangelogEntry> entries = loadEntriesFromAssets(activity);
        if (entries.isEmpty()) {
            TextView tvEmpty = new TextView(activity);
            tvEmpty.setText("לא נמצאו רשומות ביומן השינויים.");
            tvEmpty.setTextColor(textSecondary);
            tvEmpty.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
            tvEmpty.setGravity(Gravity.CENTER);
            tvEmpty.setPadding(dp(activity, 12), dp(activity, 24), dp(activity, 12), dp(activity, 24));
            listBody.addView(tvEmpty);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                addCollapsibleVersionCard(
                        listBody,
                        activity,
                        i == 0,
                        entries.get(i),
                        accent,
                        textPrimary,
                        textSecondary,
                        dark
                );
            }
        }

        DialogScaffold.create(activity)
                .setCustomHeader(dismissDialog -> {
                    LinearLayout headerRow = new LinearLayout(activity);
                    headerRow.setOrientation(LinearLayout.HORIZONTAL);
                    headerRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                    headerRow.setGravity(Gravity.CENTER_VERTICAL);
                    headerRow.setPadding(dp(activity, 2), 0, dp(activity, 4), dp(activity, 10));

                    ImageButton btnBackTopLeft = ThemeHelper.createBorderlessSvgButton(
                            activity, R.drawable.ic_arrow_back, accent,
                            activity.getString(R.string.cd_back_to_about), 38, 8, v -> dismissDialog.run());
                    btnBackTopLeft.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                    headerRow.addView(btnBackTopLeft);

                    LinearLayout rightTitleGroup = new LinearLayout(activity);
                    rightTitleGroup.setOrientation(LinearLayout.HORIZONTAL);
                    rightTitleGroup.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    rightTitleGroup.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);

                    ImageView heroIcon = new ImageView(activity);
                    heroIcon.setImageResource(R.drawable.ic_app_logo);
                    int iconPx = dp(activity, 34);
                    LinearLayout.LayoutParams hIcLp = new LinearLayout.LayoutParams(iconPx, iconPx);
                    hIcLp.setMarginEnd(dp(activity, 10));
                    rightTitleGroup.addView(heroIcon, hIcLp);

                    LinearLayout headerText = new LinearLayout(activity);
                    headerText.setOrientation(LinearLayout.VERTICAL);
                    TextView tvHeader = new TextView(activity);
                    tvHeader.setText(activity.getString(R.string.about_changelog));
                    tvHeader.setTextSize(ThemeHelper.spScaled(activity, 17f));
                    tvHeader.setTypeface(Typeface.DEFAULT_BOLD);
                    tvHeader.setTextColor(textPrimary);
                    ThemeHelper.applySmartRtlText(tvHeader);
                    headerText.addView(tvHeader);

                    TextView tvSub = new TextView(activity);
                    tvSub.setText(ThemeHelper.formatBidiRtlText(
                            activity.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME));
                    tvSub.setTextSize(ThemeHelper.spScaled(activity, 12.2f));
                    tvSub.setTextColor(textSecondary);
                    ThemeHelper.applySmartRtlText(tvSub);
                    headerText.addView(tvSub);

                    rightTitleGroup.addView(headerText);
                    LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    rightLp.setMarginStart(dp(activity, 8));
                    headerRow.addView(rightTitleGroup, rightLp);
                    return headerRow;
                })
                .setBody(listBody)
                .show();
    }

    private static void addCollapsibleVersionCard(
            LinearLayout parent,
            Activity activity,
            boolean initiallyExpanded,
            ChangelogEntry entry,
            int accentColor,
            int textPrimary,
            int textSecondary,
            boolean dark
    ) {
        int theme = PrefsManager.getThemeMode(activity);
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(activity, 13), dp(activity, 11), dp(activity, 13), dp(activity, 11));
        card.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 14f, true, initiallyExpanded));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(activity, 8);
        card.setLayoutParams(lp);

        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvVer = new TextView(activity);
        String verLabel = "גירסה v" + entry.version;
        tvVer.setText(ThemeHelper.formatBidiRtlText(verLabel));
        tvVer.setTextSize(ThemeHelper.spScaled(activity, 14.5f));
        tvVer.setTypeface(Typeface.DEFAULT_BOLD);
        tvVer.setTextColor(initiallyExpanded ? accentColor : textPrimary);
        ThemeHelper.applySmartRtlText(tvVer);
        titleCol.addView(tvVer);

        TextView tvBadge = new TextView(activity);
        tvBadge.setText(ThemeHelper.formatBidiRtlText(entry.shortSummary));
        tvBadge.setTextSize(ThemeHelper.spScaled(activity, 11.8f));
        tvBadge.setTextColor(textSecondary);
        ThemeHelper.applySmartRtlText(tvBadge);
        titleCol.addView(tvBadge);

        headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ivChevron = new ImageView(activity);
        ivChevron.setImageResource(initiallyExpanded ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
        ivChevron.setColorFilter(initiallyExpanded ? accentColor : textSecondary);
        int chevPx = dp(activity, 22);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(chevPx, chevPx);
        chevLp.setMarginStart(dp(activity, 6));
        headerRow.addView(ivChevron, chevLp);

        card.addView(headerRow);

        // גוף הגירסה בפתיחה: תיאור כללי + תגיות "תכונות חדשות" ו-"תיקוני באגים" עם אייקון SVG
        LinearLayout bodyContainer = new LinearLayout(activity);
        bodyContainer.setOrientation(LinearLayout.VERTICAL);
        bodyContainer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bodyContainer.setPadding(0, dp(activity, 10), 0, dp(activity, 2));
        bodyContainer.setVisibility(initiallyExpanded ? View.VISIBLE : View.GONE);

        populateEntryDetails(activity, bodyContainer, entry, accentColor, textPrimary, dark);

        card.addView(bodyContainer);

        headerRow.setOnClickListener(v -> {
            boolean open = bodyContainer.getVisibility() != View.VISIBLE;
            bodyContainer.setVisibility(open ? View.VISIBLE : View.GONE);
            tvVer.setTextColor(open ? accentColor : textPrimary);
            ivChevron.setImageResource(open ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
            ivChevron.setColorFilter(open ? accentColor : textSecondary);
        });

        parent.addView(card);
    }

    public static void populateEntryDetails(
            Activity activity,
            LinearLayout bodyContainer,
            ChangelogEntry entry,
            int accentColor,
            int textPrimary,
            boolean dark
    ) {
        if (activity == null || bodyContainer == null || entry == null) return;
        if (!entry.overview.isEmpty()) {
            TextView tvOverview = new TextView(activity);
            tvOverview.setText(ThemeHelper.formatBidiRtlText(entry.overview));
            tvOverview.setTextSize(ThemeHelper.spScaled(activity, 12.8f));
            tvOverview.setTextColor(textPrimary);
            tvOverview.setLineSpacing(dp(activity, 2), 1.16f);
            tvOverview.setPadding(0, 0, 0, dp(activity, 8));
            ThemeHelper.applySmartRtlText(tvOverview);
            bodyContainer.addView(tvOverview);
        }

        if (!entry.features.isEmpty()) {
            addTagSection(
                    activity, bodyContainer,
                    activity.getString(R.string.changelog_tag_features),
                    R.drawable.ic_add,
                    accentColor,
                    textPrimary,
                    dark,
                    entry.features
            );
        }

        if (!entry.fixes.isEmpty()) {
            int fixBadgeColor = dark ? Color.parseColor("#38BDF8") : Color.parseColor("#0284C7");
            int subtleFixColor = ColorUtils.blendARGB(accentColor, fixBadgeColor, 0.45f);
            addTagSection(
                    activity, bodyContainer,
                    activity.getString(R.string.changelog_tag_fixes),
                    R.drawable.ic_tune,
                    subtleFixColor,
                    textPrimary,
                    dark,
                    entry.fixes
            );
        }
    }

    private static void addTagSection(
            Activity activity,
            LinearLayout parent,
            String tagTitle,
            int iconRes,
            int tagColor,
            int textPrimary,
            boolean dark,
            List<String> items
    ) {
        LinearLayout tagChip = new LinearLayout(activity);
        tagChip.setOrientation(LinearLayout.HORIZONTAL);
        tagChip.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        tagChip.setGravity(Gravity.CENTER_VERTICAL);
        tagChip.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setCornerRadius(dp(activity, 10));
        chipBg.setColor(ColorUtils.setAlphaComponent(tagColor, dark ? 34 : 20));
        chipBg.setStroke(Math.max(1, dp(activity, 0.8f)), ColorUtils.setAlphaComponent(tagColor, 90));
        tagChip.setBackground(chipBg);

        ImageView ivIcon = new ImageView(activity);
        ivIcon.setImageResource(iconRes);
        ivIcon.setColorFilter(tagColor);
        int icSz = dp(activity, 15);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(icSz, icSz);
        icLp.setMarginEnd(dp(activity, 6));
        tagChip.addView(ivIcon, icLp);

        TextView tvTag = new TextView(activity);
        tvTag.setText(tagTitle);
        tvTag.setTextSize(ThemeHelper.spScaled(activity, 12.2f));
        tvTag.setTypeface(Typeface.DEFAULT_BOLD);
        tvTag.setTextColor(tagColor);
        tagChip.addView(tvTag);

        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = dp(activity, 4);
        chipLp.bottomMargin = dp(activity, 6);
        parent.addView(tagChip, chipLp);

        for (String item : items) {
            TextView tvItem = new TextView(activity);
            tvItem.setText(formatBulletItem(item, tagColor, textPrimary));
            tvItem.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
            tvItem.setLineSpacing(dp(activity, 2), 1.15f);
            tvItem.setPadding(dp(activity, 4), 0, dp(activity, 4), dp(activity, 6));
            ThemeHelper.applySmartRtlText(tvItem);
            parent.addView(tvItem);
        }
    }

    private static CharSequence formatBulletItem(String markdownItem, int accentColor, int bodyColor) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append("• ");
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(accentColor), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        // המרת סימוני **טקסט** להדגשה נקייה
        int idx = 0;
        String safe = markdownItem == null ? "" : markdownItem;
        while (idx < safe.length()) {
            int open = safe.indexOf("**", idx);
            if (open < 0) {
                appendColoredSegment(sb, safe.substring(idx), bodyColor, false);
                break;
            }
            if (open > idx) {
                appendColoredSegment(sb, safe.substring(idx, open), bodyColor, false);
            }
            int close = safe.indexOf("**", open + 2);
            if (close < 0) {
                appendColoredSegment(sb, safe.substring(open), bodyColor, false);
                break;
            }
            appendColoredSegment(sb, safe.substring(open + 2, close), accentColor, true);
            idx = close + 2;
        }
        return ThemeHelper.formatBidiRtlText(sb.toString()).equals(sb.toString())
                ? sb : rebuildSpansWithBidi(safe, accentColor, bodyColor);
    }

    private static void appendColoredSegment(SpannableStringBuilder sb, String segment, int color, boolean bold) {
        if (segment.isEmpty()) return;
        String cleaned = segment.replace("`", "");
        int start = sb.length();
        sb.append(cleaned);
        int end = sb.length();
        if (bold) {
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static CharSequence rebuildSpansWithBidi(String raw, int accentColor, int bodyColor) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append("• ");
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(accentColor), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        int idx = 0;
        while (idx < raw.length()) {
            int open = raw.indexOf("**", idx);
            if (open < 0) {
                appendColoredSegment(sb, ThemeHelper.formatBidiRtlText(raw.substring(idx)), bodyColor, false);
                break;
            }
            if (open > idx) {
                appendColoredSegment(sb, ThemeHelper.formatBidiRtlText(raw.substring(idx, open)), bodyColor, false);
            }
            int close = raw.indexOf("**", open + 2);
            if (close < 0) {
                appendColoredSegment(sb, ThemeHelper.formatBidiRtlText(raw.substring(open)), bodyColor, false);
                break;
            }
            appendColoredSegment(sb, ThemeHelper.formatBidiRtlText(raw.substring(open + 2, close)), accentColor, true);
            idx = close + 2;
        }
        return sb;
    }
}
