package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

/**
 * רכיב בסיס משותף לדיאלוגים צפים בסגנון זכוכית:
 * כותרת קבועה (שאינה נגללת), אזור תוכן גולל ופס פעולות תחתון קבוע (אופציונלי),
 * עם התאמה חכמה לגובה המסך הפנוי, מסכים קטנים ותצוגה לרוחב בשתי עמודות.
 */
public final class DialogScaffold {

    public enum HeaderNavMode {
        NONE,
        CLOSE,
        BACK
    }

    public interface HeaderFactory {
        View create(Runnable dismissDialog);
    }

    private final Activity activity;
    private final int theme;
    private String title;
    private String subtitle;
    private HeaderNavMode navMode = HeaderNavMode.CLOSE;
    private View customHeader;
    private HeaderFactory customHeaderFactory;
    private View bodyView;
    private View customFooter;
    private boolean allowLandscapeTwoColumn = false;
    private boolean canceledOnTouchOutside = true;
    private int portraitMaxWidthDp = 480;
    private int landscapeMaxWidthDp = 680;
    private int outerPaddingH = -1;
    private int outerPaddingTop = -1;
    private int outerPaddingBottom = -1;

    private DialogScaffold(Activity activity) {
        this.activity = activity;
        this.theme = PrefsManager.getThemeMode(activity);
    }

    public static DialogScaffold create(Activity activity) {
        return new DialogScaffold(activity);
    }

    public DialogScaffold setTitle(String title) {
        this.title = title;
        return this;
    }

    public DialogScaffold setSubtitle(String subtitle) {
        this.subtitle = subtitle;
        return this;
    }

    public DialogScaffold setNavMode(HeaderNavMode navMode) {
        this.navMode = navMode == null ? HeaderNavMode.NONE : navMode;
        return this;
    }

    public DialogScaffold setCustomHeader(View header) {
        this.customHeader = header;
        this.customHeaderFactory = null;
        return this;
    }

    public DialogScaffold setCustomHeader(HeaderFactory factory) {
        this.customHeaderFactory = factory;
        this.customHeader = null;
        return this;
    }

    public DialogScaffold setBody(View body) {
        this.bodyView = body;
        return this;
    }

    public DialogScaffold setFooter(View footer) {
        this.customFooter = footer;
        return this;
    }

    public DialogScaffold setAllowLandscapeTwoColumn(boolean allow) {
        this.allowLandscapeTwoColumn = allow;
        return this;
    }

    public DialogScaffold setCanceledOnTouchOutside(boolean cancel) {
        this.canceledOnTouchOutside = cancel;
        return this;
    }

    public DialogScaffold setMaxWidthsDp(int portraitDp, int landscapeDp) {
        this.portraitMaxWidthDp = portraitDp;
        this.landscapeMaxWidthDp = landscapeDp;
        return this;
    }

    public DialogScaffold setOuterPaddingDp(int horizontalDp, int topDp, int bottomDp) {
        this.outerPaddingH = horizontalDp;
        this.outerPaddingTop = topDp;
        this.outerPaddingBottom = bottomDp;
        return this;
    }

    public AlertDialog show() {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return null;
        }

        final float d = activity.getResources().getDisplayMetrics().density;
        final boolean compactLand = ThemeHelper.isCompactLandscape(activity);
        final boolean smallScr = ThemeHelper.isSmallScreen(activity);
        final boolean useTwoCol = allowLandscapeTwoColumn && compactLand
                && (customHeader != null || customHeaderFactory != null);

        int padH = Math.round((outerPaddingH >= 0 ? outerPaddingH : (smallScr ? 14 : 18)) * d);
        int padTop = Math.round((outerPaddingTop >= 0 ? outerPaddingTop : (compactLand ? 12 : 16)) * d);
        int padBot = Math.round((outerPaddingBottom >= 0 ? outerPaddingBottom : (compactLand ? 12 : 16)) * d);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(useTwoCol ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        container.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        container.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));
        container.setPadding(padH, padTop, padH, padBot);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(container)
                .create();
        dialog.setCanceledOnTouchOutside(canceledOnTouchOutside);

        View headerToAdd = customHeaderFactory != null
                ? customHeaderFactory.create(dialog::dismiss)
                : customHeader;
        if (headerToAdd == null && (navMode != HeaderNavMode.NONE || (title != null && !title.isEmpty()))) {
            headerToAdd = buildDefaultHeader(dialog, d, compactLand);
        }

        final View scrollSection = wrapScrollableBody();

        if (useTwoCol) {
            // עמודת כותרת גוללת בעת הצורך בצד ימין (START) + עמודת תוכן גולל ופס פעולות בצד שמאל (END)
            ScrollView leftScroll = new ScrollView(activity);
            leftScroll.setFillViewport(true);
            leftScroll.setVerticalScrollBarEnabled(false);
            leftScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

            LinearLayout leftColHeader = new LinearLayout(activity);
            leftColHeader.setOrientation(LinearLayout.VERTICAL);
            leftColHeader.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            leftColHeader.setGravity(Gravity.CENTER_HORIZONTAL);
            if (headerToAdd.getParent() instanceof ViewGroup) {
                ((ViewGroup) headerToAdd.getParent()).removeView(headerToAdd);
            }
            leftColHeader.addView(headerToAdd, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            leftScroll.addView(leftColHeader, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout.LayoutParams hdrColLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 0.42f);
            hdrColLp.setMarginEnd(Math.round(12 * d));
            container.addView(leftScroll, hdrColLp);

            View vDiv = new View(activity);
            vDiv.setBackgroundColor(ColorUtils.setAlphaComponent(
                    ThemeHelper.getDividerColor(activity, theme), 95));
            LinearLayout.LayoutParams vDivLp = new LinearLayout.LayoutParams(
                    Math.max(1, Math.round(1 * d)), ViewGroup.LayoutParams.MATCH_PARENT);
            vDivLp.setMarginEnd(Math.round(12 * d));
            container.addView(vDiv, vDivLp);

            LinearLayout rightColContent = new LinearLayout(activity);
            rightColContent.setOrientation(LinearLayout.VERTICAL);
            rightColContent.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            if (scrollSection != null) {
                rightColContent.addView(scrollSection, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
            if (customFooter != null) {
                if (customFooter.getParent() instanceof ViewGroup) {
                    ((ViewGroup) customFooter.getParent()).removeView(customFooter);
                }
                LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                fLp.topMargin = Math.round(10 * d);
                rightColContent.addView(customFooter, fLp);
            }
            container.addView(rightColContent, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 0.58f));
        } else {
            if (headerToAdd != null) {
                if (headerToAdd.getParent() instanceof ViewGroup) {
                    ((ViewGroup) headerToAdd.getParent()).removeView(headerToAdd);
                }
                container.addView(headerToAdd, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            if (scrollSection != null) {
                container.addView(scrollSection, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            if (customFooter != null) {
                if (customFooter.getParent() instanceof ViewGroup) {
                    ((ViewGroup) customFooter.getParent()).removeView(customFooter);
                }
                LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                fLp.topMargin = Math.round(10 * d);
                container.addView(customFooter, fLp);
            }
        }

        FontManager.applyToViewTree(activity, container);
        dialog.show();
        applyScaffoldWindowSizing(dialog, container, scrollSection, useTwoCol);
        return dialog;
    }

    private View buildDefaultHeader(AlertDialog dialog, float d, boolean compact) {
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, Math.round((compact ? 6 : 8) * d));

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        if (title != null && !title.isEmpty()) {
            TextView tvTitle = new TextView(activity);
            tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
            tvTitle.setTextColor(textPrimary);
            tvTitle.setTextSize(ThemeHelper.spScaled(activity, compact ? 15.5f : 16.5f));
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            ThemeHelper.applySmartRtlText(tvTitle);
            titleCol.addView(tvTitle);
        }

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(activity);
            tvSub.setText(ThemeHelper.formatBidiRtlText(subtitle));
            tvSub.setTextColor(textSecondary);
            tvSub.setTextSize(ThemeHelper.spScaled(activity, 12f));
            ThemeHelper.applySmartRtlText(tvSub);
            titleCol.addView(tvSub);
        }

        row.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (navMode != HeaderNavMode.NONE) {
            int iconRes = navMode == HeaderNavMode.BACK ? R.drawable.ic_arrow_back : R.drawable.ic_close;
            int iconTint = navMode == HeaderNavMode.BACK ? accent : textSecondary;
            String cd = activity.getString(navMode == HeaderNavMode.BACK ? R.string.btn_back : R.string.btn_close);
            ImageButton btnNav = ThemeHelper.createBorderlessSvgButton(
                    activity, iconRes, iconTint, cd, 36, 7, v -> dialog.dismiss());
            row.addView(btnNav);
        }
        return row;
    }

    private View wrapScrollableBody() {
        if (bodyView == null) return null;
        if (bodyView.getParent() instanceof ViewGroup) {
            ((ViewGroup) bodyView.getParent()).removeView(bodyView);
        }
        if (bodyView instanceof ScrollView) {
            ScrollView existing = (ScrollView) bodyView;
            existing.setFillViewport(true);
            existing.setVerticalScrollBarEnabled(true);
            return existing;
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.addView(bodyView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void applyScaffoldWindowSizing(AlertDialog dialog, LinearLayout root, View scrollSection, boolean twoCol) {
        if (activity == null || dialog == null || activity.isFinishing() || activity.isDestroyed()) return;
        ThemedDialogHelper.registerShowingDialog(dialog);
        Window window = dialog.getWindow();
        if (window == null) return;

        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams wlp = window.getAttributes();
        if (wlp != null) {
            wlp.dimAmount = 0.44f;
            window.setAttributes(wlp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                window.setBackgroundBlurRadius(30);
            } catch (Throwable ignored) {
            }
        }

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        boolean compactLand = ThemeHelper.isCompactLandscape(activity);
        boolean isWide = (dm.widthPixels / Math.max(1f, dm.density)) >= 600f;
        int maxWidthDp = (compactLand || twoCol || isWide) ? landscapeMaxWidthDp : portraitMaxWidthDp;
        int maxWidthPx = Math.round(maxWidthDp * dm.density);
        float widthRatio = isWide ? 0.86f : 0.94f;
        int targetWidth = Math.min(Math.round(dm.widthPixels * widthRatio), maxWidthPx);

        int availHeight = ThemeHelper.getAvailableDialogHeightPx(activity);
        int maxHeight = Math.round(availHeight * (compactLand ? 0.92f : 0.88f));

        View decor = window.getDecorView();
        if (decor == null) {
            window.setLayout(targetWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
            return;
        }

        root.measure(
                View.MeasureSpec.makeMeasureSpec(targetWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(availHeight * 2, View.MeasureSpec.AT_MOST)
        );
        int desiredH = root.getMeasuredHeight();
        int chromeExtra = Math.max(0, decor.getPaddingTop() + decor.getPaddingBottom());
        if (twoCol || desiredH + chromeExtra >= maxHeight) {
            if (!twoCol && scrollSection != null) {
                scrollSection.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            }
            window.setLayout(targetWidth, maxHeight);
        } else {
            window.setLayout(targetWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
