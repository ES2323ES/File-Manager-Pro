package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.os.Environment;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.util.Locale;

/**
 * דיאלוגים מעוצבים (מבוססי DialogScaffold) לקביעת הגדרות יצירת GIF וחילוץ פריימים מ-GIF ומסרטונים,
 * עם שמירת בחירות המשתמש ב-PrefsManager, תצוגת הערכת גודל ופריימים חיה, ובדיקת התנגשות יעד.
 */
public final class GifToolsDialogHelper {

    public interface CreationConfirmCallback {
        void onConfirmed(File resolvedOutGif, GifToolsHelper.CreationOptions options, int maxImagesCount);
    }

    public interface ExtractionConfirmCallback {
        void onConfirmed(File resolvedOutDir, GifToolsHelper.ExtractionOptions options);
    }

    private GifToolsDialogHelper() {
    }

    public static void showImagesToGifDialog(
            Activity activity,
            File anchorImageFile,
            int availableImagesCount,
            CreationConfirmCallback callback
    ) {
        File parent = resolveWritableParent(activity, anchorImageFile, Environment.DIRECTORY_PICTURES);
        String stem = stripExt(anchorImageFile != null ? anchorImageFile.getName() : "animation");
        String defaultName = (stem.isEmpty() ? "animation" : stem) + ".gif";
        showCreationDialogInternal(
                activity,
                activity.getString(R.string.gif_dialog_images_to_gif_title),
                parent,
                defaultName,
                false,
                0L,
                availableImagesCount,
                640,
                480,
                callback
        );
    }

    public static void showVideoToGifDialog(
            Activity activity,
            File videoFile,
            long initialStartMs,
            long initialEndMs,
            float initialSpeed,
            CreationConfirmCallback callback
    ) {
        File parent = resolveWritableParent(activity, videoFile, Environment.DIRECTORY_PICTURES);
        String stem = stripExt(videoFile != null ? videoFile.getName() : "clip");
        String defaultName = (stem.isEmpty() ? "clip" : stem) + ".gif";

        long[] videoMeta = probeVideoDurationAndSize(videoFile);
        long durMs = videoMeta[0] > 0 ? videoMeta[0] : Math.max(4000L, initialEndMs);
        int origW = (int) (videoMeta[1] > 0 ? videoMeta[1] : 640);
        int origH = (int) (videoMeta[2] > 0 ? videoMeta[2] : 360);

        if (initialSpeed >= 0.25f && initialSpeed <= 4.0f) {
            PrefsManager.setGifCreateSpeed(activity, initialSpeed);
        }

        long startMs = Math.max(0L, initialStartMs);
        long endMs = initialEndMs > startMs ? Math.min(durMs, initialEndMs) : Math.min(durMs, startMs + 10_000L);

        showCreationDialogInternal(
                activity,
                activity.getString(R.string.gif_dialog_video_to_gif_title),
                parent,
                defaultName,
                true,
                durMs,
                0,
                origW,
                origH,
                callback,
                startMs,
                endMs
        );
    }

    public static void showGifToImagesDialog(
            Activity activity,
            File gifFile,
            int knownTotalFrames,
            ExtractionConfirmCallback callback
    ) {
        File parent = resolveWritableParent(activity, gifFile, Environment.DIRECTORY_PICTURES);
        File suggestedDir = GifToolsHelper.findUniqueExtractFolder(parent, gifFile != null ? gifFile.getName() : "frames");
        showExtractionDialogInternal(
                activity,
                activity.getString(R.string.gif_dialog_gif_to_images_title),
                parent,
                suggestedDir.getName(),
                Math.max(1, knownTotalFrames),
                callback
        );
    }

    public static void showVideoToImagesDialog(
            Activity activity,
            File videoFile,
            ExtractionConfirmCallback callback
    ) {
        if (BuildConfig.KOSHER) {
            Toast.makeText(activity, R.string.kosher_video_blocked_msg, Toast.LENGTH_SHORT).show();
            return;
        }
        File parent = resolveWritableParent(activity, videoFile, Environment.DIRECTORY_PICTURES);
        File suggestedDir = GifToolsHelper.findUniqueExtractFolder(parent, videoFile != null ? videoFile.getName() : "frames");
        long[] meta = probeVideoDurationAndSize(videoFile);
        long durMs = meta[0] > 0 ? meta[0] : 5000L;
        int estimatedSlots = Math.max(4, Math.min(1200, (int) Math.ceil(durMs / 500.0)));
        showExtractionDialogInternal(
                activity,
                activity.getString(R.string.gif_dialog_video_to_images_title),
                parent,
                suggestedDir.getName(),
                estimatedSlots,
                callback
        );
    }

    private static void showCreationDialogInternal(
            Activity activity,
            String title,
            File targetParent,
            String defaultFileName,
            boolean isVideoSource,
            long videoDurationMs,
            int availableImagesCount,
            int srcWidth,
            int srcHeight,
            CreationConfirmCallback callback
    ) {
        showCreationDialogInternal(
                activity, title, targetParent, defaultFileName, isVideoSource,
                videoDurationMs, availableImagesCount, srcWidth, srcHeight,
                callback, 0L, Math.min(Math.max(4000L, videoDurationMs), 10_000L)
        );
    }

    private static void showCreationDialogInternal(
            Activity activity,
            String title,
            File targetParent,
            String defaultFileName,
            boolean isVideoSource,
            long videoDurationMs,
            int availableImagesCount,
            int srcWidth,
            int srcHeight,
            CreationConfirmCallback callback,
            long defaultStartMs,
            long defaultEndMs
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);

        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // שם קובץ פלט
        addSectionLabel(activity, form, activity.getString(R.string.gif_output_name_label), textPrimary);
        EditText etName = createStyledInput(activity, theme, defaultFileName, InputType.TYPE_CLASS_TEXT, null);
        form.addView(etName, createFieldLp(activity));

        // FPS Slider (1..30)
        final int[] fpsHolder = new int[]{PrefsManager.getGifCreateFps(activity)};
        TextView tvFps = addSectionLabel(activity, form,
                activity.getString(R.string.gif_fps_label, fpsHolder[0]), textPrimary);
        SeekBar sbFps = new SeekBar(activity);
        sbFps.setMax(29); // 1..30
        sbFps.setProgress(Math.max(0, Math.min(29, fpsHolder[0] - 1)));
        ThemeHelper.applyAccentToSeekBar(sbFps, accent);
        form.addView(sbFps, createFieldLp(activity));

        // רוחב פלט (מקורי / 480 / 320 / מותאם)
        int savedWidth = PrefsManager.getGifCreateWidth(activity);
        int initWidthSel = savedWidth == 0 ? 0 : (savedWidth == 480 ? 1 : (savedWidth == 320 ? 2 : 3));
        final int[] widthSel = new int[]{initWidthSel};
        final int[] widthChoices = new int[]{0, 480, 320, savedWidth > 0 && savedWidth != 480 && savedWidth != 320 ? savedWidth : 600};
        String[] widthLabels = new String[]{
                activity.getString(R.string.gif_width_original),
                "480",
                "320",
                activity.getString(R.string.gif_width_custom)
        };
        addSectionLabel(activity, form, activity.getString(R.string.gif_width_label), textPrimary);
        EditText etCustomWidth = createStyledInput(activity, theme,
                String.valueOf(widthChoices[3]),
                InputType.TYPE_CLASS_NUMBER,
                activity.getString(R.string.gif_width_custom_hint));
        etCustomWidth.setVisibility(initWidthSel == 3 ? View.VISIBLE : View.GONE);

        // כמות צבעים (256 / 128 / 64)
        int savedColors = PrefsManager.getGifCreateColors(activity);
        final int[] colorChoices = new int[]{256, 128, 64};
        final int[] colorSel = new int[]{savedColors == 64 ? 2 : (savedColors == 128 ? 1 : 0)};

        // חזרות (אינסוף / פעם אחת / מותאם)
        int savedLoop = PrefsManager.getGifCreateLoopCount(activity);
        final int[] loopSel = new int[]{savedLoop == 0 ? 0 : (savedLoop < 0 ? 1 : 2)};
        String[] loopLabels = new String[]{
                activity.getString(R.string.gif_loop_forever),
                activity.getString(R.string.gif_loop_once),
                activity.getString(R.string.gif_loop_custom)
        };
        EditText etCustomLoop = createStyledInput(activity, theme,
                String.valueOf(savedLoop > 0 ? savedLoop : 3),
                InputType.TYPE_CLASS_NUMBER,
                activity.getString(R.string.gif_loop_custom_hint));
        etCustomLoop.setVisibility(loopSel[0] == 2 ? View.VISIBLE : View.GONE);

        // מספר תמונות מרבי (לתמונות) או טווח + מהירות (לווידאו)
        final int[] maxImagesSel = new int[]{availableImagesCount <= 12 ? 0 : (availableImagesCount <= 24 ? 1 : 2)};
        final int[] maxImagesChoices = new int[]{
                Math.min(12, Math.max(2, availableImagesCount)),
                Math.min(24, Math.max(2, availableImagesCount)),
                Math.min(GifToolsHelper.SAFE_MAX_GIF_FRAMES, Math.max(2, availableImagesCount))
        };

        final int[] speedSel = new int[]{1};
        final float[] speedChoices = new float[]{0.5f, 1.0f, 1.5f, 2.0f};
        float savedSpeed = PrefsManager.getGifCreateSpeed(activity);
        for (int i = 0; i < speedChoices.length; i++) {
            if (Math.abs(speedChoices[i] - savedSpeed) < 0.1f) {
                speedSel[0] = i;
                break;
            }
        }

        EditText etVideoStart = null;
        EditText etVideoEnd = null;
        if (isVideoSource) {
            etVideoStart = createStyledInput(activity, theme,
                    String.format(Locale.US, "%.1f", defaultStartMs / 1000.0),
                    InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    activity.getString(R.string.gif_video_start_hint));
            etVideoEnd = createStyledInput(activity, theme,
                    String.format(Locale.US, "%.1f", Math.max(1000L, defaultEndMs) / 1000.0),
                    InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    activity.getString(R.string.gif_video_end_hint));
        }

        TextView tvEstimate = new TextView(activity);
        tvEstimate.setTextColor(accent);
        tvEstimate.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvEstimate.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvEstimate);

        final EditText finalEtStart = etVideoStart;
        final EditText finalEtEnd = etVideoEnd;
        final Runnable refreshEstimate = () -> {
            int chosenW = widthSel[0] == 3
                    ? parseIntSafe(etCustomWidth.getText().toString(), 480)
                    : widthChoices[widthSel[0]];
            int estW = GifToolsHelper.computeScaledWidth(srcWidth, chosenW);
            int estH = GifToolsHelper.computeScaledHeight(srcWidth, srcHeight, chosenW);
            int frameCount;
            if (isVideoSource && finalEtStart != null && finalEtEnd != null) {
                double sSec = Math.max(0.0, parseDoubleSafe(finalEtStart.getText().toString(), 0.0));
                double eSec = Math.max(sSec + 0.2, parseDoubleSafe(finalEtEnd.getText().toString(), Math.max(1.0, defaultEndMs / 1000.0)));
                double clipSec = Math.max(0.2, eSec - sSec) / speedChoices[speedSel[0]];
                frameCount = Math.max(2, Math.min(GifToolsHelper.SAFE_MAX_GIF_FRAMES,
                        (int) Math.round(clipSec * fpsHolder[0])));
            } else {
                frameCount = Math.max(2, Math.min(GifToolsHelper.SAFE_MAX_GIF_FRAMES, maxImagesChoices[maxImagesSel[0]]));
            }
            long estBytes = GifToolsHelper.estimateGifBytes(estW, estH, frameCount, colorChoices[colorSel[0]]);
            String estStr = StorageUtils.formatSize(estBytes);
            tvEstimate.setText(ThemeHelper.formatBidiRtlText(activity.getString(
                    R.string.gif_estimate_fmt, frameCount, estStr, GifToolsHelper.SAFE_MAX_GIF_FRAMES)));
        };

        form.addView(buildChipRow(activity, theme, widthLabels, widthSel, idx -> {
            etCustomWidth.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);
            refreshEstimate.run();
        }));
        form.addView(etCustomWidth, createFieldLp(activity));

        addSectionLabel(activity, form, activity.getString(R.string.gif_colors_label), textPrimary);
        form.addView(buildChipRow(activity, theme, new String[]{"256", "128", "64"}, colorSel, idx -> refreshEstimate.run()));

        // מתג החלקת צבעים (Dithering)
        LinearLayout ditherRow = new LinearLayout(activity);
        ditherRow.setOrientation(LinearLayout.HORIZONTAL);
        ditherRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ditherRow.setGravity(Gravity.CENTER_VERTICAL);
        ditherRow.setPadding(0, dp(activity, 6), 0, dp(activity, 6));
        TextView tvDither = new TextView(activity);
        tvDither.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.gif_dither_label)));
        tvDither.setTextColor(textPrimary);
        tvDither.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvDither.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvDither);
        ditherRow.addView(tvDither, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialSwitch swDither = ThemeHelper.createThemedSwitch(activity, theme);
        swDither.setChecked(PrefsManager.isGifCreateDither(activity));
        ditherRow.addView(swDither);
        form.addView(ditherRow);

        addSectionLabel(activity, form, activity.getString(R.string.gif_loop_label), textPrimary);
        form.addView(buildChipRow(activity, theme, loopLabels, loopSel,
                idx -> etCustomLoop.setVisibility(idx == 2 ? View.VISIBLE : View.GONE)));
        form.addView(etCustomLoop, createFieldLp(activity));

        if (isVideoSource && etVideoStart != null && etVideoEnd != null) {
            addSectionLabel(activity, form, activity.getString(R.string.gif_video_range_label), textPrimary);
            LinearLayout rangeRow = new LinearLayout(activity);
            rangeRow.setOrientation(LinearLayout.HORIZONTAL);
            rangeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            r1.setMarginEnd(dp(activity, 8));
            rangeRow.addView(etVideoStart, r1);
            rangeRow.addView(etVideoEnd, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            form.addView(rangeRow, createFieldLp(activity));

            addSectionLabel(activity, form, activity.getString(R.string.gif_video_speed_label), textPrimary);
            form.addView(buildChipRow(activity, theme, new String[]{"0.5x", "1x", "1.5x", "2x"}, speedSel,
                    idx -> refreshEstimate.run()));
        } else {
            addSectionLabel(activity, form, activity.getString(R.string.gif_max_images_label), textPrimary);
            String[] countLabels = new String[]{
                    String.valueOf(maxImagesChoices[0]),
                    String.valueOf(maxImagesChoices[1]),
                    availableImagesCount <= GifToolsHelper.SAFE_MAX_GIF_FRAMES
                            ? activity.getString(R.string.gif_max_images_all)
                            : String.valueOf(maxImagesChoices[2])
            };
            form.addView(buildChipRow(activity, theme, countLabels, maxImagesSel, idx -> refreshEstimate.run()));
        }

        LinearLayout.LayoutParams estLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        estLp.topMargin = dp(activity, 8);
        form.addView(tvEstimate, estLp);

        sbFps.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                fpsHolder[0] = Math.max(1, progress + 1);
                tvFps.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.gif_fps_label, fpsHolder[0])));
                refreshEstimate.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refreshEstimate.run(); }
        };
        etCustomWidth.addTextChangedListener(watcher);
        if (etVideoStart != null) etVideoStart.addTextChangedListener(watcher);
        if (etVideoEnd != null) etVideoEnd.addTextChangedListener(watcher);
        refreshEstimate.run();

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        final AlertDialog[] dlgRef = new AlertDialog[1];
        Button btnCancel = ThemedDialogHelper.createThemedButton(activity, activity.getString(R.string.btn_cancel), theme, false, false);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.setMarginEnd(dp(activity, 8));
        btnCancel.setMinimumHeight(dp(activity, 46));
        btnCancel.setOnClickListener(v -> { if (dlgRef[0] != null) dlgRef[0].dismiss(); });
        footer.addView(btnCancel, cLp);

        Button btnStart = ThemedDialogHelper.createThemedButton(activity, activity.getString(R.string.gif_start_action_btn), theme, true, false);
        btnStart.setMinimumHeight(dp(activity, 46));
        footer.addView(btnStart, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final EditText fEtStart = etVideoStart;
        final EditText fEtEnd = etVideoEnd;
        btnStart.setOnClickListener(v -> {
            String rawName = sanitizeFileName(etName.getText().toString(), defaultFileName);
            if (!rawName.toLowerCase(Locale.ROOT).endsWith(".gif")) {
                rawName = rawName + ".gif";
            }

            int outWidth;
            if (widthSel[0] == 3) {
                Integer parsedW = parseStrictInt(etCustomWidth.getText().toString(), 64, 1920);
                if (parsedW == null) {
                    Toast.makeText(activity, R.string.gif_invalid_input_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                outWidth = parsedW;
            } else {
                outWidth = widthChoices[widthSel[0]];
            }

            int loopCount;
            if (loopSel[0] == 0) loopCount = 0;
            else if (loopSel[0] == 1) loopCount = -1;
            else {
                Integer parsedLoop = parseStrictInt(etCustomLoop.getText().toString(), 1, 999);
                if (parsedLoop == null) {
                    Toast.makeText(activity, R.string.gif_invalid_input_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                loopCount = parsedLoop;
            }

            GifToolsHelper.CreationOptions opts = new GifToolsHelper.CreationOptions(
                    fpsHolder[0],
                    outWidth,
                    colorChoices[colorSel[0]],
                    swDither.isChecked(),
                    loopCount
            );
            if (isVideoSource && fEtStart != null && fEtEnd != null) {
                double sSec = parseDoubleSafe(fEtStart.getText().toString(), -1.0);
                double eSec = parseDoubleSafe(fEtEnd.getText().toString(), -1.0);
                if (sSec < 0 || eSec <= sSec) {
                    Toast.makeText(activity, R.string.gif_invalid_input_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                opts.startMs = Math.round(sSec * 1000.0);
                opts.endMs = Math.round(eSec * 1000.0);
                opts.speedMultiplier = speedChoices[speedSel[0]];
            }

            // שמירת ההעדפות לשימוש הבא
            PrefsManager.setGifCreateFps(activity, opts.fps);
            PrefsManager.setGifCreateWidth(activity, opts.maxWidth);
            PrefsManager.setGifCreateColors(activity, opts.maxColors);
            PrefsManager.setGifCreateDither(activity, opts.dither);
            PrefsManager.setGifCreateLoopCount(activity, opts.loopCount);
            if (isVideoSource) {
                PrefsManager.setGifCreateSpeed(activity, opts.speedMultiplier);
            }

            if (dlgRef[0] != null) dlgRef[0].dismiss();
            int maxImagesCount = isVideoSource ? GifToolsHelper.SAFE_MAX_GIF_FRAMES : maxImagesChoices[maxImagesSel[0]];
            File candidate = new File(targetParent, rawName);
            resolveConflictAndRun(activity, candidate, false, resolved -> callback.onConfirmed(resolved, opts, maxImagesCount));
        });

        dlgRef[0] = DialogScaffold.create(activity)
                .setTitle(title)
                .setSubtitle(targetParent.getAbsolutePath())
                .setNavMode(DialogScaffold.HeaderNavMode.CLOSE)
                .setBody(form)
                .setFooter(footer)
                .show();
    }

    private static void showExtractionDialogInternal(
            Activity activity,
            String title,
            File targetParent,
            String defaultFolderName,
            int knownTotalFrames,
            ExtractionConfirmCallback callback
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);

        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        addSectionLabel(activity, form, activity.getString(R.string.gif_output_name_label), textPrimary);
        EditText etFolderName = createStyledInput(activity, theme, defaultFolderName, InputType.TYPE_CLASS_TEXT, null);
        form.addView(etFolderName, createFieldLp(activity));

        // מצב בחירת פריימים
        final int[] modeSel = new int[]{PrefsManager.getGifExtractSelectionMode(activity)};
        String[] modeLabels = new String[]{
                activity.getString(R.string.gif_extract_mode_all),
                activity.getString(R.string.gif_extract_mode_every_n),
                activity.getString(R.string.gif_extract_mode_range),
                activity.getString(R.string.gif_extract_mode_spread)
        };
        addSectionLabel(activity, form, activity.getString(R.string.gif_extract_mode_label), textPrimary);

        EditText etEveryN = createStyledInput(activity, theme,
                String.valueOf(PrefsManager.getGifExtractEveryN(activity)),
                InputType.TYPE_CLASS_NUMBER,
                activity.getString(R.string.gif_extract_param_every_n_hint));

        LinearLayout rangeRow = new LinearLayout(activity);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        rangeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        EditText etRangeFrom = createStyledInput(activity, theme, "1",
                InputType.TYPE_CLASS_NUMBER, activity.getString(R.string.gif_extract_param_range_from_hint));
        EditText etRangeTo = createStyledInput(activity, theme,
                String.valueOf(Math.min(Math.max(1, knownTotalFrames), GifToolsHelper.SAFE_MAX_EXTRACT_FRAMES)),
                InputType.TYPE_CLASS_NUMBER, activity.getString(R.string.gif_extract_param_range_to_hint));
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rfLp.setMarginEnd(dp(activity, 8));
        rangeRow.addView(etRangeFrom, rfLp);
        rangeRow.addView(etRangeTo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        EditText etMaxCount = createStyledInput(activity, theme,
                String.valueOf(PrefsManager.getGifExtractMaxCount(activity)),
                InputType.TYPE_CLASS_NUMBER,
                activity.getString(R.string.gif_extract_param_max_hint));

        Runnable updateModeVisibility = () -> {
            etEveryN.setVisibility(modeSel[0] == 1 ? View.VISIBLE : View.GONE);
            rangeRow.setVisibility(modeSel[0] == 2 ? View.VISIBLE : View.GONE);
            etMaxCount.setVisibility(modeSel[0] == 3 ? View.VISIBLE : View.GONE);
        };
        updateModeVisibility.run();

        form.addView(buildChipRow(activity, theme, modeLabels, modeSel, idx -> updateModeVisibility.run()));
        form.addView(etEveryN, createFieldLp(activity));
        form.addView(rangeRow, createFieldLp(activity));
        form.addView(etMaxCount, createFieldLp(activity));

        // פורמט פלט (PNG / JPEG / WebP)
        String savedFmt = PrefsManager.getGifExtractFormat(activity);
        final int[] fmtSel = new int[]{"JPEG".equals(savedFmt) ? 1 : ("WEBP".equals(savedFmt) ? 2 : 0)};
        final GifToolsHelper.ImageOutputFormat[] fmtChoices = new GifToolsHelper.ImageOutputFormat[]{
                GifToolsHelper.ImageOutputFormat.PNG,
                GifToolsHelper.ImageOutputFormat.JPEG,
                GifToolsHelper.ImageOutputFormat.WEBP
        };
        addSectionLabel(activity, form, activity.getString(R.string.gif_extract_format_label), textPrimary);

        final int[] qualityHolder = new int[]{PrefsManager.getGifExtractQuality(activity)};
        LinearLayout qualityBox = new LinearLayout(activity);
        qualityBox.setOrientation(LinearLayout.VERTICAL);
        TextView tvQuality = addSectionLabel(activity, qualityBox,
                activity.getString(R.string.gif_extract_quality_label, qualityHolder[0]), textPrimary);
        SeekBar sbQuality = new SeekBar(activity);
        sbQuality.setMax(40); // 60..100
        sbQuality.setProgress(Math.max(0, Math.min(40, qualityHolder[0] - 60)));
        ThemeHelper.applyAccentToSeekBar(sbQuality, accent);
        qualityBox.addView(sbQuality, createFieldLp(activity));
        sbQuality.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                qualityHolder[0] = 60 + progress;
                tvQuality.setText(ThemeHelper.formatBidiRtlText(
                        activity.getString(R.string.gif_extract_quality_label, qualityHolder[0])));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        qualityBox.setVisibility(fmtSel[0] == 0 ? View.GONE : View.VISIBLE);

        form.addView(buildChipRow(activity, theme, new String[]{"PNG", "JPEG", "WebP"}, fmtSel,
                idx -> qualityBox.setVisibility(idx == 0 ? View.GONE : View.VISIBLE)));
        form.addView(qualityBox);

        // שמירה על גודל מקורי
        LinearLayout origRow = new LinearLayout(activity);
        origRow.setOrientation(LinearLayout.HORIZONTAL);
        origRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        origRow.setGravity(Gravity.CENTER_VERTICAL);
        origRow.setPadding(0, dp(activity, 8), 0, dp(activity, 4));
        TextView tvOrig = new TextView(activity);
        tvOrig.setText(ThemeHelper.formatBidiRtlText(activity.getString(R.string.gif_extract_keep_orig_size)));
        tvOrig.setTextColor(textPrimary);
        tvOrig.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvOrig.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvOrig);
        origRow.addView(tvOrig, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialSwitch swKeepOrig = ThemeHelper.createThemedSwitch(activity, theme);
        swKeepOrig.setChecked(PrefsManager.isGifExtractKeepOriginalSize(activity));
        origRow.addView(swKeepOrig);
        form.addView(origRow);

        TextView tvLimitNote = new TextView(activity);
        tvLimitNote.setText(ThemeHelper.formatBidiRtlText(
                activity.getString(R.string.gif_extract_limit_note, GifToolsHelper.SAFE_MAX_EXTRACT_FRAMES)));
        tvLimitNote.setTextColor(textSecondary);
        tvLimitNote.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
        tvLimitNote.setPadding(0, dp(activity, 6), 0, 0);
        ThemeHelper.applySmartRtlText(tvLimitNote);
        form.addView(tvLimitNote);

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        final AlertDialog[] dlgRef = new AlertDialog[1];
        Button btnCancel = ThemedDialogHelper.createThemedButton(activity, activity.getString(R.string.btn_cancel), theme, false, false);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.setMarginEnd(dp(activity, 8));
        btnCancel.setMinimumHeight(dp(activity, 46));
        btnCancel.setOnClickListener(v -> { if (dlgRef[0] != null) dlgRef[0].dismiss(); });
        footer.addView(btnCancel, cLp);

        Button btnStart = ThemedDialogHelper.createThemedButton(activity, activity.getString(R.string.gif_start_action_btn), theme, true, false);
        btnStart.setMinimumHeight(dp(activity, 46));
        footer.addView(btnStart, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnStart.setOnClickListener(v -> {
            String folderName = sanitizeFileName(etFolderName.getText().toString(), defaultFolderName);
            GifToolsHelper.ExtractionOptions opts = new GifToolsHelper.ExtractionOptions();
            opts.mode = GifToolsHelper.ExtractionSelectionMode.fromOrdinal(modeSel[0]);

            if (opts.mode == GifToolsHelper.ExtractionSelectionMode.EVERY_N) {
                Integer val = parseStrictInt(etEveryN.getText().toString(), 1, 100);
                if (val == null) {
                    Toast.makeText(activity, R.string.gif_invalid_input_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                opts.everyN = val;
            } else if (opts.mode == GifToolsHelper.ExtractionSelectionMode.RANGE) {
                Integer fromVal = parseStrictInt(etRangeFrom.getText().toString(), 1, 10000);
                Integer toVal = parseStrictInt(etRangeTo.getText().toString(), 1, 10000);
                if (fromVal == null || toVal == null) {
                    Toast.makeText(activity, R.string.gif_invalid_input_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                opts.rangeStartFrame = fromVal;
                opts.rangeEndFrame = toVal;
            } else if (opts.mode == GifToolsHelper.ExtractionSelectionMode.MAX_COUNT) {
                Integer maxVal = parseStrictInt(etMaxCount.getText().toString(), 1, GifToolsHelper.SAFE_MAX_EXTRACT_FRAMES);
                if (maxVal == null) {
                    Toast.makeText(activity, R.string.gif_invalid_input_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                opts.maxCount = maxVal;
            }

            opts.format = fmtChoices[fmtSel[0]];
            opts.quality = qualityHolder[0];
            opts.keepOriginalSize = swKeepOrig.isChecked();
            opts.maxWidth = 1080;

            PrefsManager.setGifExtractSelectionMode(activity, modeSel[0]);
            PrefsManager.setGifExtractEveryN(activity, opts.everyN);
            PrefsManager.setGifExtractMaxCount(activity, opts.maxCount);
            PrefsManager.setGifExtractFormat(activity, opts.format.name());
            PrefsManager.setGifExtractQuality(activity, opts.quality);
            PrefsManager.setGifExtractKeepOriginalSize(activity, opts.keepOriginalSize);

            if (dlgRef[0] != null) dlgRef[0].dismiss();
            File candidateDir = new File(targetParent, folderName);
            resolveConflictAndRun(activity, candidateDir, true, resolved -> callback.onConfirmed(resolved, opts));
        });

        dlgRef[0] = DialogScaffold.create(activity)
                .setTitle(title)
                .setSubtitle(targetParent.getAbsolutePath())
                .setNavMode(DialogScaffold.HeaderNavMode.CLOSE)
                .setBody(form)
                .setFooter(footer)
                .show();
    }

    public static void resolveConflictAndRun(Activity activity, File candidate, boolean isDir, java.util.function.Consumer<File> onReady) {
        if (candidate == null || onReady == null) return;
        if (!candidate.exists()) {
            onReady.accept(candidate);
            return;
        }
        FileConflictDialogHelper.showAsync(activity, candidate, isDir, false, decision -> {
            FileConflictDialogHelper.Resolution res = decision.resolution;
            if (res == FileConflictDialogHelper.Resolution.CANCEL
                    || res == FileConflictDialogHelper.Resolution.SKIP) {
                return;
            }
            if (res == FileConflictDialogHelper.Resolution.RENAME) {
                File parent = candidate.getParentFile() != null ? candidate.getParentFile() : activity.getFilesDir();
                onReady.accept(StorageUtils.uniqueDestinationFile(parent, candidate.getName()));
            } else {
                StorageUtils.deleteRecursively(candidate);
                onReady.accept(candidate);
            }
        });
    }

    private static View buildChipRow(
            Activity activity,
            int theme,
            String[] labels,
            int[] selectionHolder,
            java.util.function.IntConsumer onSelected
    ) {
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        int cardColor = ThemeHelper.getCardColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        int onAccent = ThemeHelper.getOnAccentTextColor(accent);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = dp(activity, 6);
        row.setLayoutParams(rLp);

        TextView[] chips = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            TextView chip = new TextView(activity);
            chip.setText(ThemeHelper.formatBidiRtlText(labels[i]));
            chip.setGravity(Gravity.CENTER);
            chip.setTextSize(ThemeHelper.spScaled(activity, 12f));
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setPadding(dp(activity, 6), dp(activity, 8), dp(activity, 6), dp(activity, 8));
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < labels.length - 1) lp.setMarginEnd(dp(activity, 6));
            row.addView(chip, lp);
        }

        Runnable styleChips = () -> {
            for (int i = 0; i < chips.length; i++) {
                boolean active = selectionHolder[0] == i;
                GradientDrawable gd = new GradientDrawable();
                gd.setCornerRadius(dp(activity, 10));
                gd.setColor(active ? accent : ColorUtils.setAlphaComponent(cardColor, dark ? 210 : 235));
                gd.setStroke(dp(activity, 1), active ? accent : ColorUtils.setAlphaComponent(accent, 65));
                chips[i].setBackground(gd);
                chips[i].setTextColor(active ? onAccent : textPrimary);
            }
        };
        for (int i = 0; i < chips.length; i++) {
            final int idx = i;
            chips[i].setOnClickListener(v -> {
                selectionHolder[0] = idx;
                styleChips.run();
                if (onSelected != null) onSelected.accept(idx);
            });
        }
        styleChips.run();
        return row;
    }

    private static TextView addSectionLabel(Activity activity, LinearLayout parent, String text, int color) {
        TextView tv = new TextView(activity);
        tv.setText(ThemeHelper.formatBidiRtlText(text));
        tv.setTextColor(color);
        tv.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(activity, 6), 0, dp(activity, 4));
        ThemeHelper.applySmartRtlText(tv);
        parent.addView(tv);
        return tv;
    }

    private static EditText createStyledInput(Activity activity, int theme, String value, int inputType, String hint) {
        EditText et = new EditText(activity);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setText(value);
        if (hint != null) et.setHint(hint);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        et.setTextColor(textPrimary);
        et.setHintTextColor(textSecondary);
        et.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        et.setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9));
        ThemeHelper.applySmartRtlText(et);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 10));
        bg.setColor(ColorUtils.setAlphaComponent(ThemeHelper.getCardColor(activity, theme), dark ? 220 : 245));
        bg.setStroke(dp(activity, 1), ColorUtils.setAlphaComponent(accent, 90));
        et.setBackground(bg);
        return et;
    }

    private static LinearLayout.LayoutParams createFieldLp(Activity activity) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(activity, 6);
        return lp;
    }

    private static File resolveWritableParent(Activity activity, File sourceFile, String fallbackEnvType) {
        if (sourceFile != null && sourceFile.getParentFile() != null && sourceFile.getParentFile().canWrite()) {
            return sourceFile.getParentFile();
        }
        File ext = Environment.getExternalStoragePublicDirectory(fallbackEnvType);
        if (ext != null) return ext;
        return activity.getFilesDir();
    }

    private static String stripExt(String name) {
        if (name == null) return "";
        return name.replaceFirst("\\.[^.]+$", "");
    }

    private static String sanitizeFileName(String raw, String fallback) {
        String s = raw == null ? "" : raw.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        while (s.startsWith(".")) s = s.substring(1);
        return s.isEmpty() ? fallback : s;
    }

    private static long[] probeVideoDurationAndSize(File videoFile) {
        long[] out = new long[]{0L, 640L, 360L};
        if (videoFile == null || !videoFile.isFile()) return out;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(videoFile.getAbsolutePath());
            String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String r = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (dur != null) out[0] = Long.parseLong(dur);
            long lw = w != null ? Long.parseLong(w) : 640L;
            long lh = h != null ? Long.parseLong(h) : 360L;
            int rot = r != null ? Integer.parseInt(r) : 0;
            if (rot == 90 || rot == 270) {
                out[1] = lh;
                out[2] = lw;
            } else {
                out[1] = lw;
                out[2] = lh;
            }
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
        return out;
    }

    private static Integer parseStrictInt(String s, int min, int max) {
        if (s == null) return null;
        try {
            int val = Integer.parseInt(s.trim());
            if (val < min || val > max) return null;
            return val;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseIntSafe(String s, int fallback) {
        if (s == null) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double parseDoubleSafe(String s, double fallback) {
        if (s == null) return fallback;
        try {
            return Double.parseDouble(s.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int dp(Activity activity, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics()));
    }
}
