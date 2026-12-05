package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * חלונית התקדמות זכוכיתית מרכזית לכלל פעולות הקבצים והמדיה:
 * - מציגה התקדמות בזמן אמת עד לסיום הפעולה.
 * - כוללת כפתור "ביטול" לעצירה מסודרת של הפעולה לצד כפתור "הסתר" להמשך ברקע.
 * - תומכת בפתיחה מחדש של החלונית בעת לחיצה על התראת ההתקדמות.
 */
public final class OperationProgressHelper {

    public static final class OperationCancelledException extends IOException {
        public OperationCancelledException() {
            super("הפעולה בוטלה");
        }
    }

    public static final class ThreadScope implements AutoCloseable {
        private final Handle previous;

        private ThreadScope(Handle handle) {
            this.previous = CURRENT_THREAD_HANDLE.get();
            CURRENT_THREAD_HANDLE.set(handle);
        }

        @Override
        public void close() {
            CURRENT_THREAD_HANDLE.set(previous);
            Thread.interrupted(); // ניקוי דגל הפרעה כדי לשמור על Worker נקי למשימות הבאות
        }
    }

    private static final AtomicInteger NEXT_OP_ID = new AtomicInteger(100);
    private static final ConcurrentHashMap<Integer, Handle> ACTIVE_HANDLES = new ConcurrentHashMap<>();
    private static final ThreadLocal<Handle> CURRENT_THREAD_HANDLE = new ThreadLocal<>();
    private static volatile int pendingReopenOpId = -1;

    private OperationProgressHelper() {
    }

    public static Handle show(Activity activity, String title, String initialDetail, boolean determinate) {
        return new Handle(activity, title, initialDetail, determinate);
    }

    public static boolean isCurrentThreadCancelled() {
        Handle h = CURRENT_THREAD_HANDLE.get();
        return (h != null && h.isCancelled()) || Thread.currentThread().isInterrupted();
    }

    public static void throwIfCancelled() throws IOException {
        if (isCurrentThreadCancelled()) {
            throw new OperationCancelledException();
        }
    }

    public static boolean isCancellationException(Throwable t) {
        while (t != null) {
            if (t instanceof OperationCancelledException) return true;
            t = t.getCause();
        }
        return false;
    }

    public static void requestReopen(int opId) {
        pendingReopenOpId = opId;
    }

    public static void onActivityResumed(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        int opId = pendingReopenOpId;
        if (opId <= 0) return;
        pendingReopenOpId = -1;
        Handle handle = ACTIVE_HANDLES.get(opId);
        if (handle == null && !ACTIVE_HANDLES.isEmpty()) {
            handle = ACTIVE_HANDLES.values().iterator().next();
        }
        if (handle != null && !handle.isFinished() && !handle.isCancelled()) {
            handle.showAgain(activity);
        }
    }

    public static final class Handle {
        private final Context appContext;
        private final int opId;
        private final String baseTitle;

        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private volatile boolean hiddenByUser = false;
        private volatile boolean finished = false;
        private volatile Runnable onCancelCallback;
        private long lastUiUpdateMs = 0L;

        // מצב אחרון לשחזור החלונית לאחר הסתרה
        private volatile String latestDetail;
        private volatile String latestLeftStat;
        private volatile String latestRightStat = "";
        private volatile int latestPermille = 0;
        private volatile boolean latestIndeterminate;

        private Activity currentHostActivity;
        private AlertDialog dialog;
        private TextView tvDetail;
        private ProgressBar progressBar;
        private TextView tvLeftStat;
        private TextView tvRightStat;
        private Button btnCancel;
        private Button btnHide;

        private Handle(Activity activity, String title, String initialDetail, boolean determinate) {
            this.appContext = activity.getApplicationContext();
            this.opId = NEXT_OP_ID.incrementAndGet() % 8000 + 200;
            this.baseTitle = title != null ? title : "מבצע פעולה...";
            this.latestDetail = initialDetail != null ? initialDetail : "מתחיל...";
            this.latestIndeterminate = !determinate;
            this.latestLeftStat = determinate ? "0%" : "בתהליך...";

            ACTIVE_HANDLES.put(this.opId, this);
            FileOperationNotificationHelper.begin(appContext, opId, this.baseTitle, this.latestDetail);
            buildAndShowDialog(activity);
        }

        private synchronized void buildAndShowDialog(Activity activity) {
            if (finished || activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            safeDismiss();
            this.currentHostActivity = activity;

            int theme = PrefsManager.getThemeMode(activity);
            int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
            int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
            int accent = ThemeHelper.getAccentColor(activity, theme);
            int divider = ThemeHelper.getDividerColor(activity, theme);
            boolean dark = ThemeHelper.isDarkSurface(activity, theme);

            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            box.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 16));
            box.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

            TextView tvTitle = new TextView(activity);
            tvTitle.setText(this.baseTitle);
            tvTitle.setTextColor(textPrimary);
            tvTitle.setTextSize(ThemeHelper.spScaled(activity, 16f));
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            box.addView(tvTitle);

            tvDetail = new TextView(activity);
            tvDetail.setText(cancelled.get() ? "מבטל פעולה..." : latestDetail);
            tvDetail.setTextColor(textSecondary);
            tvDetail.setTextSize(ThemeHelper.spScaled(activity, 13f));
            tvDetail.setSingleLine(true);
            tvDetail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            tvDetail.setPadding(0, dp(activity, 8), 0, dp(activity, 10));
            box.addView(tvDetail);

            progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            progressBar.setIndeterminate(latestIndeterminate);
            progressBar.setMax(1000);
            progressBar.setProgress(latestPermille);
            progressBar.setProgressTintList(ColorStateList.valueOf(accent));
            progressBar.setIndeterminateTintList(ColorStateList.valueOf(accent));
            progressBar.setProgressBackgroundTintList(ColorStateList.valueOf(divider));
            box.addView(progressBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout statsRow = new LinearLayout(activity);
            statsRow.setOrientation(LinearLayout.HORIZONTAL);
            statsRow.setPadding(0, dp(activity, 8), 0, dp(activity, 12));

            tvLeftStat = new TextView(activity);
            tvLeftStat.setText(latestLeftStat);
            tvLeftStat.setTextColor(textPrimary);
            tvLeftStat.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
            statsRow.addView(tvLeftStat, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            tvRightStat = new TextView(activity);
            tvRightStat.setText(latestRightStat);
            tvRightStat.setTextColor(accent);
            tvRightStat.setTypeface(Typeface.DEFAULT_BOLD);
            tvRightStat.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
            tvRightStat.setGravity(Gravity.END);
            statsRow.addView(tvRightStat);
            box.addView(statsRow);

            LinearLayout btnRow = new LinearLayout(activity);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

            int redColor = dark ? Color.parseColor("#FB7185") : Color.parseColor("#DC2626");
            btnCancel = ThemedDialogHelper.createThemedButton(activity, "ביטול", theme, false, false);
            btnCancel.setTextColor(redColor);
            if (cancelled.get()) {
                btnCancel.setEnabled(false);
                btnCancel.setAlpha(0.5f);
            }
            LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cancelLp.setMarginEnd(dp(activity, 8));
            btnRow.addView(btnCancel, cancelLp);

            btnHide = ThemedDialogHelper.createThemedButton(activity, "הסתר", theme, false, false);
            btnRow.addView(btnHide, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            box.addView(btnRow);

            AlertDialog dlg = new AlertDialog.Builder(activity)
                    .setView(box)
                    .setCancelable(true)
                    .create();
            dlg.setCanceledOnTouchOutside(true);

            Runnable moveToBackground = () -> {
                if (!hiddenByUser && !finished) {
                    hiddenByUser = true;
                    FileOperationNotificationHelper.forceShowNow(appContext, opId);
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        Toast.makeText(activity, "הפעולה ממשיכה ברקע • לחץ על ההתראה להצגה מחדש", Toast.LENGTH_SHORT).show();
                    }
                }
            };

            btnCancel.setOnClickListener(v -> requestCancel());
            btnHide.setOnClickListener(v -> {
                moveToBackground.run();
                safeDismiss();
            });
            dlg.setOnCancelListener(d -> moveToBackground.run());

            this.dialog = dlg;
            dlg.show();
            ThemedDialogHelper.applyResponsiveDialogWindow(activity, dlg);
        }

        private static int dp(Activity act, float v) {
            return Math.round(v * act.getResources().getDisplayMetrics().density);
        }

        public ThreadScope bindWorkerThread() {
            return new ThreadScope(this);
        }

        public Handle setOnCancel(Runnable onCancel) {
            this.onCancelCallback = onCancel;
            return this;
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        public boolean isFinished() {
            return finished;
        }

        public void requestCancel() {
            if (finished) return;
            if (cancelled.compareAndSet(false, true)) {
                latestDetail = "מבטל פעולה...";
                FileOperationNotificationHelper.cancel(appContext, opId);
                Runnable cb = onCancelCallback;
                if (cb != null) {
                    try {
                        cb.run();
                    } catch (Throwable ignored) {
                    }
                }
                Activity host = currentHostActivity;
                if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                    host.runOnUiThread(() -> {
                        if (tvDetail != null) tvDetail.setText("מבטל פעולה...");
                        if (btnCancel != null) {
                            btnCancel.setEnabled(false);
                            btnCancel.setAlpha(0.5f);
                        }
                    });
                }
            }
        }

        public void showAgain(Activity activity) {
            if (finished || cancelled.get() || activity == null || activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            hiddenByUser = false;
            activity.runOnUiThread(() -> {
                if (finished || cancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                if (dialog != null && dialog.isShowing() && currentHostActivity == activity) {
                    return;
                }
                buildAndShowDialog(activity);
            });
        }

        public void updatePercent(String detail, int percent, String rightStat) {
            int clamped = Math.max(0, Math.min(100, percent));
            int permille = clamped * 10;
            String pctText = clamped + "%";
            String notifText = (detail != null && !detail.isEmpty())
                    ? (detail + " • " + pctText)
                    : pctText;
            updateCustom(detail, pctText, rightStat != null ? rightStat : "", permille, notifText);
        }

        public void updateCounts(String detail, int done, int total, String rightStat) {
            int safeTotal = Math.max(1, total);
            int safeDone = Math.max(0, Math.min(done, safeTotal));
            int permille = (int) Math.round((safeDone * 1000.0) / safeTotal);
            int pct = (int) Math.round((safeDone * 100.0) / safeTotal);
            String left = safeDone + " / " + safeTotal + " (" + pct + "%)";
            String notif = (detail != null && !detail.isEmpty() ? detail + " • " : "") + left;
            updateCustom(detail, left, rightStat != null ? rightStat : "", permille, notif);
        }

        public void updateIndeterminate(String detail, String statusLabel) {
            if (finished || cancelled.get()) return;
            latestIndeterminate = true;
            if (detail != null) latestDetail = detail;
            if (statusLabel != null) latestLeftStat = statusLabel;
            FileOperationNotificationHelper.updateProgress(appContext, opId, baseTitle,
                    detail != null ? detail : statusLabel, 0, 0);
            Activity host = currentHostActivity;
            if (hiddenByUser || host == null || host.isFinishing() || host.isDestroyed()) return;
            host.runOnUiThread(() -> {
                if (finished || hiddenByUser || host.isFinishing() || host.isDestroyed()) return;
                if (progressBar != null) progressBar.setIndeterminate(true);
                if (detail != null && tvDetail != null) tvDetail.setText(detail);
                if (statusLabel != null && tvLeftStat != null) tvLeftStat.setText(statusLabel);
            });
        }

        public void updateCustom(String detail, String leftStat, String rightStat, int permille, String notifDetail) {
            if (finished || cancelled.get()) return;
            int clampedPermille = Math.max(0, Math.min(1000, permille));
            latestIndeterminate = false;
            latestPermille = clampedPermille;
            if (detail != null) latestDetail = detail;
            if (leftStat != null) latestLeftStat = leftStat;
            if (rightStat != null) latestRightStat = rightStat;

            FileOperationNotificationHelper.updateProgress(
                    appContext, opId, baseTitle,
                    notifDetail != null ? notifDetail : (detail != null ? detail : ""),
                    clampedPermille, 1000);

            Activity host = currentHostActivity;
            if (hiddenByUser || host == null || host.isFinishing() || host.isDestroyed()) return;
            long now = System.currentTimeMillis();
            if (now - lastUiUpdateMs < 55L && clampedPermille < 1000) return;
            lastUiUpdateMs = now;

            host.runOnUiThread(() -> {
                if (finished || hiddenByUser || host.isFinishing() || host.isDestroyed()) return;
                if (progressBar != null) {
                    if (progressBar.isIndeterminate()) {
                        progressBar.setIndeterminate(false);
                    }
                    progressBar.setProgress(clampedPermille);
                }
                if (detail != null && tvDetail != null) tvDetail.setText(detail);
                if (leftStat != null && tvLeftStat != null) tvLeftStat.setText(leftStat);
                if (rightStat != null && tvRightStat != null) tvRightStat.setText(rightStat);
            });
        }

        public void finish() {
            if (finished) return;
            finished = true;
            ACTIVE_HANDLES.remove(opId);
            FileOperationNotificationHelper.finish(appContext, opId, baseTitle, "");
            Activity host = currentHostActivity;
            if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                host.runOnUiThread(this::safeDismiss);
            }
        }

        private void safeDismiss() {
            try {
                Activity host = currentHostActivity;
                if (dialog != null && dialog.isShowing() && host != null && !host.isFinishing() && !host.isDestroyed()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            dialog = null;
        }
    }
}
