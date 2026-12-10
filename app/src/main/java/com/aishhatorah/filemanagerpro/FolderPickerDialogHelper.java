package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * בורר תיקיות מעוצב (למשל לבחירת יעד לחילוץ ארכיון) התומך באחסון הפנימי, SD ו-USB OTG וביצירת תיקייה חדשה.
 */
public final class FolderPickerDialogHelper {

    public interface OnFolderSelectedListener {
        void onFolderSelected(File folder);
    }

    private FolderPickerDialogHelper() {
    }

    public static void show(Activity activity, String title, File initialDir, OnFolderSelectedListener listener) {
        show(activity, title, initialDir, listener, null);
    }

    public static void show(
            Activity activity,
            String title,
            File initialDir,
            OnFolderSelectedListener listener,
            Runnable onCancelListener
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            if (onCancelListener != null) onCancelListener.run();
            return;
        }

        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        int divider = ThemeHelper.getDividerColor(activity, theme);
        int cardColor = ThemeHelper.getCardColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);

        File internalRoot = Environment.getExternalStorageDirectory();
        final File[] currentDir = new File[]{
                (initialDir != null && initialDir.exists() && initialDir.isDirectory())
                        ? initialDir
                        : (internalRoot != null ? internalRoot : activity.getFilesDir())
        };

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));
        box.setBackground(ThemedDialogHelper.createDialogBackground(activity, theme));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title != null ? title : activity.getString(R.string.folder_picker_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(activity, 16f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(tvTitle);

        // קיצורי אחסון זמינים (פנימי / SD / USB OTG)
        HorizontalScrollView chipsScroll = new HorizontalScrollView(activity);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipsRow = new LinearLayout(activity);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        chipsRow.setPadding(0, dp(activity, 8), 0, dp(activity, 6));
        chipsScroll.addView(chipsRow);
        box.addView(chipsScroll);

        // שורת נתיב נוכחי + חזרה + יצירת תיקייה
        LinearLayout pathBar = new LinearLayout(activity);
        pathBar.setOrientation(LinearLayout.HORIZONTAL);
        pathBar.setGravity(Gravity.CENTER_VERTICAL);
        pathBar.setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6));
        pathBar.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 12f, false, false));

        ImageButton btnUp = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_arrow_back, accent,
                activity.getString(R.string.folder_picker_up_cd), 34, 6, null);
        pathBar.addView(btnUp);

        TextView tvPath = new TextView(activity);
        tvPath.setTextColor(textPrimary);
        tvPath.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvPath.setSingleLine(true);
        tvPath.setEllipsize(TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pathLp.setMarginStart(dp(activity, 6));
        pathLp.setMarginEnd(dp(activity, 6));
        pathBar.addView(tvPath, pathLp);

        ImageButton btnNewFolder = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_add, accent,
                activity.getString(R.string.folder_picker_new_cd), 34, 6, null);
        pathBar.addView(btnNewFolder);

        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.bottomMargin = dp(activity, 8);
        box.addView(pathBar, pbLp);

        ScrollView folderScroll = new ScrollView(activity);
        LinearLayout folderList = new LinearLayout(activity);
        folderList.setOrientation(LinearLayout.VERTICAL);
        folderScroll.addView(folderList);
        int listHeight = ThemeHelper.isCompactLandscape(activity) ? dp(activity, 150) : dp(activity, 240);
        box.addView(folderScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        footer.setGravity(Gravity.END);
        footer.setPadding(0, dp(activity, 12), 0, 0);

        Button btnCancel = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.btn_cancel), theme, false, false);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelLp.setMarginEnd(dp(activity, 8));
        footer.addView(btnCancel, cancelLp);

        Button btnConfirm = ThemedDialogHelper.createThemedButton(
                activity, activity.getString(R.string.folder_picker_select_this), theme, true, false);
        footer.addView(btnConfirm, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(footer);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(true)
                .create();

        final boolean[] confirmed = new boolean[]{false};

        final Runnable[] refreshUi = new Runnable[1];
        refreshUi[0] = () -> {
            File dir = currentDir[0];
            tvPath.setText(dir != null ? dir.getAbsolutePath() : "");
            boolean hasParent = dir != null && dir.getParentFile() != null && dir.getParentFile().canRead();
            btnUp.setAlpha(hasParent ? 1f : 0.35f);
            btnUp.setEnabled(hasParent);

            folderList.removeAllViews();
            File[] raw = dir != null ? dir.listFiles() : null;
            List<File> subDirs = new ArrayList<>();
            boolean showHidden = PrefsManager.isShowHidden(activity);
            if (raw != null) {
                for (File f : raw) {
                    if (f != null && f.isDirectory() && (showHidden || !f.isHidden())) {
                        subDirs.add(f);
                    }
                }
            }
            Collections.sort(subDirs, (a, b) -> StorageUtils.compareHebrewFirst(a.getName(), b.getName()));

            if (subDirs.isEmpty()) {
                TextView empty = new TextView(activity);
                empty.setText(R.string.folder_picker_empty);
                empty.setTextColor(textSecondary);
                empty.setTextSize(ThemeHelper.spScaled(activity, 13f));
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(activity, 12), dp(activity, 28), dp(activity, 12), dp(activity, 12));
                folderList.addView(empty);
            } else {
                for (File sub : subDirs) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10));
                    row.setClickable(true);
                    row.setFocusable(true);

                    ImageView iv = new ImageView(activity);
                    iv.setImageResource(R.drawable.ic_folder);
                    iv.setColorFilter(accent);
                    LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22));
                    ivLp.setMarginEnd(dp(activity, 10));
                    row.addView(iv, ivLp);

                    TextView tv = new TextView(activity);
                    tv.setText(ThemeHelper.formatBidiRtlText(sub.getName()));
                    tv.setTextColor(textPrimary);
                    tv.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
                    tv.setSingleLine(true);
                    tv.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    row.setOnClickListener(v -> {
                        currentDir[0] = sub;
                        refreshUi[0].run();
                    });
                    folderList.addView(row);

                    View div = new View(activity);
                    div.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 90));
                    folderList.addView(div, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(activity, 0.7f))));
                }
            }
            folderScroll.scrollTo(0, 0);
        };

        // הוספת צ'יפים לכוננים הזמינים
        List<File> storageRoots = new ArrayList<>();
        List<String> storageLabels = new ArrayList<>();
        if (internalRoot != null && internalRoot.exists()) {
            storageRoots.add(internalRoot);
            storageLabels.add(activity.getString(R.string.folder_picker_root_internal));
        }
        StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(activity);
        if (sd.available && sd.root != null) {
            storageRoots.add(sd.root);
            storageLabels.add(activity.getString(R.string.folder_picker_root_sd));
        }
        List<StorageUtils.StorageStat> otgs = StorageUtils.getConnectedUsbOtgVolumes(activity);
        for (int i = 0; i < otgs.size(); i++) {
            StorageUtils.StorageStat otg = otgs.get(i);
            if (otg.root != null) {
                storageRoots.add(otg.root);
                storageLabels.add(otgs.size() == 1 ? "USB OTG" : ("USB " + (i + 1)));
            }
        }
        for (int i = 0; i < storageRoots.size(); i++) {
            File targetRoot = storageRoots.get(i);
            String label = storageLabels.get(i);
            TextView chip = new TextView(activity);
            chip.setText(label);
            chip.setTextColor(textPrimary);
            chip.setTextSize(ThemeHelper.spScaled(activity, 12f));
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setPadding(dp(activity, 11), dp(activity, 6), dp(activity, 11), dp(activity, 6));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setCornerRadius(dp(activity, 10));
            cBg.setColor(ColorUtils.setAlphaComponent(cardColor, dark ? 215 : 235));
            cBg.setStroke(dp(activity, 1), ColorUtils.setAlphaComponent(accent, 95));
            chip.setBackground(cBg);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.setMarginEnd(dp(activity, 6));
            chip.setOnClickListener(v -> {
                currentDir[0] = targetRoot;
                refreshUi[0].run();
            });
            chipsRow.addView(chip, cLp);
        }

        btnUp.setOnClickListener(v -> {
            File p = currentDir[0] != null ? currentDir[0].getParentFile() : null;
            if (p != null && p.exists() && p.canRead()) {
                currentDir[0] = p;
                refreshUi[0].run();
            }
        });

        btnNewFolder.setOnClickListener(v -> {
            EditText etName = new EditText(activity);
            etName.setHint(R.string.folder_picker_new_hint);
            etName.setTextColor(textPrimary);
            etName.setHintTextColor(textSecondary);
            etName.setSingleLine(true);
            ThemedDialogHelper.showCustomDialog(
                    activity,
                    activity.getString(R.string.folder_picker_new_title),
                    activity.getString(R.string.folder_picker_new_prompt, currentDir[0].getName()),
                    etName,
                    activity.getString(R.string.folder_picker_create_btn),
                    () -> {
                        String name = etName.getText() != null ? etName.getText().toString().trim() : "";
                        if (!name.isEmpty()) {
                            File created = new File(currentDir[0], name);
                            if (created.exists() || created.mkdirs()) {
                                currentDir[0] = created;
                                refreshUi[0].run();
                            } else {
                                Toast.makeText(activity, R.string.folder_picker_create_err, Toast.LENGTH_SHORT).show();
                            }
                        }
                    },
                    activity.getString(R.string.btn_cancel),
                    null,
                    false
            );
        });

        dialog.setOnCancelListener(d -> {
            if (!confirmed[0] && onCancelListener != null) {
                onCancelListener.run();
            }
        });
        btnCancel.setOnClickListener(v -> {
            dialog.dismiss();
            if (!confirmed[0] && onCancelListener != null) {
                onCancelListener.run();
            }
        });
        btnConfirm.setOnClickListener(v -> {
            confirmed[0] = true;
            dialog.dismiss();
            if (listener != null) listener.onFolderSelected(currentDir[0]);
        });

        refreshUi[0].run();
        dialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(activity, dialog);
    }

    private static int dp(Activity act, float v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }
}
