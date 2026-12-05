package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * דיאלוג אחיד לפתרון התנגשויות קבצים/תיקיות בהעתקה, העברה, חילוץ ארכיונים וייצוא GIF/וידאו.
 */
public final class FileConflictDialogHelper {

    public enum Resolution {
        REPLACE,
        RENAME,
        SKIP,
        CANCEL
    }

    public static final class Decision {
        public final Resolution resolution;
        public final boolean applyToAll;

        public Decision(Resolution resolution, boolean applyToAll) {
            this.resolution = resolution == null ? Resolution.CANCEL : resolution;
            this.applyToAll = applyToAll;
        }
    }

    public static final class ConflictState {
        public boolean applyToAll = false;
        public Resolution remembered = null;
    }

    public interface Callback {
        void onDecision(Decision decision);
    }

    private FileConflictDialogHelper() {
    }

    /**
     * הצגה אסינכרונית מ-UI Thread (שימושי לפני התחלת פעולת רקע כגון פירוק/יצירת GIF).
     */
    public static void showAsync(
            Activity activity,
            File existingTarget,
            boolean isDirectory,
            boolean allowSkipAndApplyAll,
            Callback callback
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            if (callback != null) callback.onDecision(new Decision(Resolution.CANCEL, false));
            return;
        }
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        float d = Math.max(1f, activity.getResources().getDisplayMetrics().density);
        int dp12 = Math.round(12 * d);
        int dp16 = Math.round(16 * d);
        int dp8 = Math.round(8 * d);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp16, dp16, dp16, dp12);
        box.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(activity.getString(R.string.conflict_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, 16f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        box.addView(tvTitle);

        String targetName = existingTarget != null ? existingTarget.getName() : "";
        String kindLabel = activity.getString(isDirectory
                ? R.string.conflict_kind_folder
                : R.string.conflict_kind_file);
        String meta = "";
        if (existingTarget != null && existingTarget.exists()) {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM/yy HH:mm", Locale.US);
            String dateStr = fmt.format(Instant.ofEpochMilli(existingTarget.lastModified()).atZone(ZoneId.systemDefault()));
            if (isDirectory) {
                meta = "\n" + dateStr;
            } else {
                meta = "\n" + StorageUtils.formatSize(existingTarget.length()) + "  •  " + dateStr;
            }
        }
        String parentName = (existingTarget != null && existingTarget.getParentFile() != null)
                ? existingTarget.getParentFile().getName()
                : "";

        TextView tvDesc = new TextView(activity);
        tvDesc.setText(ThemeHelper.formatBidiRtlText(
                kindLabel + " \"" + targetName + "\" כבר קיים בתיקייה \"" + parentName + "\"." + meta));
        tvDesc.setTextColor(textSecondary);
        tvDesc.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvDesc.setLineSpacing(Math.round(2 * d), 1.15f);
        tvDesc.setPadding(0, dp8, 0, dp12);
        ThemeHelper.applySmartRtlText(tvDesc);
        box.addView(tvDesc);

        final CheckBox cbAll = new CheckBox(activity);
        if (allowSkipAndApplyAll) {
            cbAll.setText(activity.getString(R.string.conflict_apply_all));
            cbAll.setTextColor(textPrimary);
            cbAll.setTextSize(ThemeHelper.spScaled(activity, 13f));
            cbAll.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cbLp.bottomMargin = dp12;
            box.addView(cbAll, cbLp);
        }

        final boolean[] delivered = new boolean[]{false};
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(true)
                .create();

        dialog.setOnCancelListener(d1 -> {
            if (!delivered[0]) {
                delivered[0] = true;
                if (callback != null) callback.onDecision(new Decision(Resolution.CANCEL, false));
            }
        });

        LinearLayout actionsPrimary = new LinearLayout(activity);
        actionsPrimary.setOrientation(LinearLayout.HORIZONTAL);
        actionsPrimary.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        actionsPrimary.setGravity(Gravity.CENTER_VERTICAL);

        Button btnReplace = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.conflict_replace), theme, true, false);
        Button btnRename = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.conflict_rename), theme, false, false);

        LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpA.setMarginEnd(dp8);
        LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        actionsPrimary.addView(btnReplace, lpA);
        actionsPrimary.addView(btnRename, lpB);
        box.addView(actionsPrimary);

        LinearLayout actionsSecondary = new LinearLayout(activity);
        actionsSecondary.setOrientation(LinearLayout.HORIZONTAL);
        actionsSecondary.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        actionsSecondary.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secLp.topMargin = dp8;
        actionsSecondary.setLayoutParams(secLp);

        Button btnCancel = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.btn_cancel), theme, false, false);
        if (allowSkipAndApplyAll) {
            Button btnSkip = ThemedDialogHelper.createThemedButton(
                    activity, activity.getString(R.string.conflict_skip), theme, false, false);
            LinearLayout.LayoutParams lpS = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lpS.setMarginEnd(dp8);
            LinearLayout.LayoutParams lpC = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            actionsSecondary.addView(btnSkip, lpS);
            actionsSecondary.addView(btnCancel, lpC);
            btnSkip.setOnClickListener(v -> {
                if (!delivered[0]) {
                    delivered[0] = true;
                    boolean all = allowSkipAndApplyAll && cbAll.isChecked();
                    dialog.dismiss();
                    if (callback != null) callback.onDecision(new Decision(Resolution.SKIP, all));
                }
            });
        } else {
            actionsSecondary.addView(btnCancel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        box.addView(actionsSecondary);

        btnReplace.setTextColor(ThemeHelper.getOnAccentTextColor(accent));
        btnRename.setTextColor(textPrimary);
        btnCancel.setTextColor(ColorUtils.setAlphaComponent(textPrimary, 220));

        btnReplace.setOnClickListener(v -> {
            if (!delivered[0]) {
                delivered[0] = true;
                boolean all = allowSkipAndApplyAll && cbAll.isChecked();
                dialog.dismiss();
                if (callback != null) callback.onDecision(new Decision(Resolution.REPLACE, all));
            }
        });
        btnRename.setOnClickListener(v -> {
            if (!delivered[0]) {
                delivered[0] = true;
                boolean all = allowSkipAndApplyAll && cbAll.isChecked();
                dialog.dismiss();
                if (callback != null) callback.onDecision(new Decision(Resolution.RENAME, all));
            }
        });
        btnCancel.setOnClickListener(v -> {
            if (!delivered[0]) {
                delivered[0] = true;
                dialog.dismiss();
                if (callback != null) callback.onDecision(new Decision(Resolution.CANCEL, false));
            }
        });

        dialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, dialog);
    }

    /**
     * חסימה בטוחה מ-Worker Thread עד לבחירת המשתמש ב-UI Thread (כולל שמירת "החל על הכל").
     */
    public static Resolution promptSync(
            Activity activity,
            File existingTarget,
            boolean isDirectory,
            boolean allowSkipAndApplyAll,
            ConflictState state
    ) {
        if (state != null && state.applyToAll && state.remembered != null) {
            return state.remembered;
        }
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return Resolution.CANCEL;
        }
        if (OperationProgressHelper.isCurrentThreadCancelled()) {
            return Resolution.CANCEL;
        }
        final AtomicReference<Decision> ref = new AtomicReference<>(new Decision(Resolution.CANCEL, false));
        final CountDownLatch latch = new CountDownLatch(1);
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                latch.countDown();
                return;
            }
            showAsync(activity, existingTarget, isDirectory, allowSkipAndApplyAll, decision -> {
                ref.set(decision);
                latch.countDown();
            });
        });
        try {
            latch.await();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return Resolution.CANCEL;
        }
        Decision res = ref.get();
        if (state != null && res != null && res.applyToAll
                && (res.resolution == Resolution.REPLACE
                || res.resolution == Resolution.RENAME
                || res.resolution == Resolution.SKIP)) {
            state.applyToAll = true;
            state.remembered = res.resolution;
        }
        return res != null ? res.resolution : Resolution.CANCEL;
    }
}
