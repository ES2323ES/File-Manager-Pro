package com.aishhatorah.filemanagerpro;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.media.MediaPlayer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioCutterActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_PATH = "extra_initial_path";
    private static final int REQ_PICK_AUDIO = 2001;
    private static final int WAVEFORM_BAR_COUNT = 56;
    private static final int INITIAL_AUDIO_BUFFER_BYTES = 512 * 1024;
    private static final int MAX_AUDIO_BUFFER_BYTES = 4 * 1024 * 1024;
    private static final int AAC_REENCODE_BITRATE_BPS = 192_000;

    private final ExecutorService loadExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService waveExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService cutExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private Future<?> currentLoadTask = null;
    private Future<?> currentWaveTask = null;

    private Uri selectedAudioUri = null;
    private File resolvedSourceFile = null;
    private File tempCopiedCacheFile = null;
    private String resolvedDisplayName = "";
    private String sourceMimeType = "";
    private long sourceSizeBytes = 0L;

    private File lastCutOutputFile = null;
    private long durationMs = 0L;
    private long startMs = 0L;
    private long endMs = 0L;
    private boolean reencodeAacMode = false;
    private boolean fadeInOutEnabled = false;
    private boolean playingSelection = false;

    private MediaPlayer mediaPlayer = null;
    private boolean mediaPlayerPrepared = false;

    private TextView tvSelectedFile;
    private LinearLayout loadingStrip;
    private LinearLayout errorCard;
    private TextView tvErrorText;

    private RangeWaveformTrimView rangeTrimView;
    private Button btnStartChip;
    private Button btnEndChip;
    private TextView tvClipDuration;
    private ImageButton btnPlaySelection;

    private Button btnFormatLossless;
    private Button btnFormatAac;
    private MaterialSwitch switchFade;
    private TextView tvOutputEstimate;

    private LinearLayout rootContainer;
    private Button btnCutSave;
    private Button btnShareCut;

    private final Runnable playheadTicker = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (mediaPlayer != null && mediaPlayerPrepared) {
                try {
                    long pos = Math.max(0L, mediaPlayer.getCurrentPosition());
                    if (rangeTrimView != null) {
                        rangeTrimView.setPlayheadMs(pos);
                    }
                    if (playingSelection && endMs > startMs && pos >= endMs) {
                        mediaPlayer.pause();
                        mediaPlayer.seekTo((int) startMs);
                        playingSelection = false;
                        if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                        syncPlayButton();
                        return;
                    }
                    if (mediaPlayer.isPlaying()) {
                        uiHandler.postDelayed(this, 55L);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);

        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);
        boolean dark = ThemeHelper.isDarkSurface(this, theme);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rootContainer = root;
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        boolean compactLand = ThemeHelper.isCompactLandscape(this);
        boolean smallScr = ThemeHelper.isSmallScreen(this);
        float d = Math.max(1f, getResources().getDisplayMetrics().density);
        float widthDp = getResources().getDisplayMetrics().widthPixels / d;

        // כותרת עליונה קבועה
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);
        topBar.setPadding(ThemeHelper.dpScaled(this, 8), ThemeHelper.dpScaled(this, compactLand ? 4 : 8),
                ThemeHelper.dpScaled(this, 10), ThemeHelper.dpScaled(this, compactLand ? 4 : 8));

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, getString(R.string.btn_back),
                compactLand ? 36 : 40, 8, v -> finish());
        topBar.addView(btnBack);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(getString(R.string.cutter_audio_title));
        tvTitle.setTextSize(ThemeHelper.spScaled(this, compactLand ? 15.5f : 17f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(textPrimary);
        ThemeHelper.applySmartRtlText(tvTitle);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpTitle.setMarginStart(ThemeHelper.dpScaled(this, 8));
        topBar.addView(tvTitle, lpTitle);

        ImageButton btnHeaderPick = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_audio, accent, getString(R.string.cutter_pick_audio),
                36, 7, v -> openAudioPicker());
        topBar.addView(btnHeaderPick);

        root.addView(topBar);

        LinearLayout waveCard = buildWaveformCard(theme, textPrimary, accent, dark, compactLand, smallScr, d);
        LinearLayout optionsCard = buildOptionsCard(theme, textPrimary, textSecondary, accent, compactLand, smallScr, d);

        int outerPad = Math.round((compactLand ? 8 : (smallScr ? 10 : 14)) * d);
        if (compactLand) {
            LinearLayout landSplit = new LinearLayout(this);
            landSplit.setOrientation(LinearLayout.HORIZONTAL);
            landSplit.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            landSplit.setPadding(outerPad, Math.round(6 * d), outerPad, Math.round(6 * d));

            ScrollView leftScroll = new ScrollView(this);
            leftScroll.setFillViewport(true);
            leftScroll.addView(waveCard);
            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.52f);
            leftLp.setMarginEnd(Math.round(8 * d));
            landSplit.addView(leftScroll, leftLp);

            ScrollView rightScroll = new ScrollView(this);
            rightScroll.setFillViewport(true);
            rightScroll.addView(optionsCard);
            landSplit.addView(rightScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.48f));

            root.addView(landSplit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            FrameLayout scrollHost = new FrameLayout(this);
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(outerPad, outerPad, outerPad, Math.round(12 * d));
            int bodyW = widthDp > 700f ? Math.round(680 * d) : ViewGroup.LayoutParams.MATCH_PARENT;
            scrollHost.addView(body, new FrameLayout.LayoutParams(bodyW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

            body.addView(waveCard);
            LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            optLp.topMargin = Math.round(10 * d);
            body.addView(optionsCard, optLp);

            scroll.addView(scrollHost);
            root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        root.addView(buildFixedBottomBar(theme, compactLand, d));
        setContentView(root);

        refreshFormatButtons(theme);
        syncActionButtonsEnabled();

        String initialPath = getIntent().getStringExtra(EXTRA_INITIAL_PATH);
        if (initialPath != null && !initialPath.isEmpty()) {
            File initialFile = new File(initialPath);
            if (initialFile.exists()) {
                selectedAudioUri = Uri.fromFile(initialFile);
                loadAudioMetadata(selectedAudioUri, initialFile.getName(), initialFile);
            }
        }
    }

    private LinearLayout buildWaveformCard(
            int theme, int textPrimary, int accent, boolean dark,
            boolean compactLand, boolean smallScr, float d) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int cPad = Math.round((compactLand ? 10 : (smallScr ? 12 : 14)) * d);
        card.setPadding(cPad, cPad, cPad, cPad);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, false, false));

        tvSelectedFile = new TextView(this);
        tvSelectedFile.setText(ThemeHelper.formatBidiRtlText(getString(R.string.cutter_audio_hint)));
        tvSelectedFile.setTextColor(textPrimary);
        tvSelectedFile.setTextSize(ThemeHelper.spScaled(this, compactLand ? 13.5f : 14.5f));
        tvSelectedFile.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvSelectedFile);
        card.addView(tvSelectedFile);

        loadingStrip = new LinearLayout(this);
        loadingStrip.setOrientation(LinearLayout.HORIZONTAL);
        loadingStrip.setGravity(Gravity.CENTER_VERTICAL);
        loadingStrip.setVisibility(View.GONE);
        loadingStrip.setPadding(0, Math.round(8 * d), 0, Math.round(4 * d));
        ProgressBar spinner = new ProgressBar(this);
        loadingStrip.addView(spinner, new LinearLayout.LayoutParams(Math.round(20 * d), Math.round(20 * d)));
        TextView tvLoad = new TextView(this);
        tvLoad.setText(getString(R.string.cutter_progress_preparing));
        tvLoad.setTextColor(accent);
        tvLoad.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvLoad.setPadding(Math.round(8 * d), 0, Math.round(8 * d), 0);
        loadingStrip.addView(tvLoad);
        card.addView(loadingStrip);

        errorCard = new LinearLayout(this);
        errorCard.setOrientation(LinearLayout.VERTICAL);
        errorCard.setVisibility(View.GONE);
        int dangerBg = ColorUtils.setAlphaComponent(ThemeHelper.getDangerColor(this, theme), dark ? 35 : 20);
        GradientDrawable errBg = new GradientDrawable();
        errBg.setCornerRadius(14f * d);
        errBg.setColor(dangerBg);
        errBg.setStroke(Math.max(1, Math.round(1 * d)), ColorUtils.setAlphaComponent(ThemeHelper.getDangerColor(this, theme), 120));
        errorCard.setBackground(errBg);
        errorCard.setPadding(Math.round(12 * d), Math.round(10 * d), Math.round(12 * d), Math.round(10 * d));
        LinearLayout.LayoutParams errLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        errLp.topMargin = Math.round(8 * d);

        tvErrorText = new TextView(this);
        tvErrorText.setTextColor(ThemeHelper.getDangerColor(this, theme));
        tvErrorText.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        ThemeHelper.applySmartRtlText(tvErrorText);
        errorCard.addView(tvErrorText);

        LinearLayout errBtns = new LinearLayout(this);
        errBtns.setOrientation(LinearLayout.HORIZONTAL);
        errBtns.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        errBtns.setPadding(0, Math.round(8 * d), 0, 0);
        Button btnRetry = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_retry), theme, false, false);
        btnRetry.setOnClickListener(v -> {
            if (selectedAudioUri != null) {
                loadAudioMetadata(selectedAudioUri, resolvedDisplayName, resolvedSourceFile);
            }
        });
        Button btnPickErr = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_pick_another), theme, true, false);
        btnPickErr.setOnClickListener(v -> openAudioPicker());
        LinearLayout.LayoutParams ep1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ep1.setMarginEnd(Math.round(8 * d));
        errBtns.addView(btnRetry, ep1);
        errBtns.addView(btnPickErr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        errorCard.addView(errBtns);
        card.addView(errorCard, errLp);

        // שורת זמני התחלה / אורך / סיום
        LinearLayout chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        chipsRow.setGravity(Gravity.CENTER_VERTICAL);
        chipsRow.setPadding(0, Math.round(10 * d), 0, Math.round(4 * d));

        btnStartChip = createCompactChipButton(theme, smallScr, v -> showEditTimeDialog(true));
        btnEndChip = createCompactChipButton(theme, smallScr, v -> showEditTimeDialog(false));
        tvClipDuration = new TextView(this);
        tvClipDuration.setTextColor(accent);
        tvClipDuration.setTextSize(ThemeHelper.spScaled(this, smallScr ? 10.8f : 11.8f));
        tvClipDuration.setTypeface(Typeface.DEFAULT_BOLD);
        tvClipDuration.setGravity(Gravity.CENTER);
        tvClipDuration.setSingleLine(true);
        tvClipDuration.setEllipsize(TextUtils.TruncateAt.END);

        chipsRow.addView(btnStartChip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chipsRow.addView(tvClipDuration, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));
        chipsRow.addView(btnEndChip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(chipsRow);

        // גל שמע משולב
        rangeTrimView = new RangeWaveformTrimView(this);
        rangeTrimView.setAccentColor(accent);
        rangeTrimView.setTrackSurfaceColors(
                dark ? Color.parseColor("#11192A") : Color.parseColor("#DCE6EE"),
                dark ? Color.parseColor("#64748B") : Color.parseColor("#64748B"));
        rangeTrimView.setFilmstripMode(false);
        rangeTrimView.setEnabled(false);
        rangeTrimView.setOnRangeChangedListener((s, e, movingStart) -> {
            startMs = s;
            endMs = e;
            playingSelection = false;
            if (mediaPlayer != null && mediaPlayerPrepared) {
                try {
                    long seek = movingStart ? startMs : endMs;
                    mediaPlayer.seekTo((int) seek);
                    rangeTrimView.setPlayheadMs(seek);
                } catch (Throwable ignored) {
                }
            }
            updateRangeUi();
            updateEstimateLabel();
        });
        card.addView(rangeTrimView);

        // כפתורי כוונון עדין ±100ms + נגן את הנבחר
        LinearLayout nudgeRow = new LinearLayout(this);
        nudgeRow.setOrientation(LinearLayout.HORIZONTAL);
        nudgeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        nudgeRow.setGravity(Gravity.CENTER_VERTICAL);
        nudgeRow.setPadding(0, Math.round(8 * d), 0, 0);

        ImageButton btnStartMinus = createNudgeButton(R.drawable.ic_chevron_right, getString(R.string.cutter_nudge_minus), theme, v -> nudgeRange(true, -100L));
        ImageButton btnStartPlus = createNudgeButton(R.drawable.ic_chevron_left, getString(R.string.cutter_nudge_plus), theme, v -> nudgeRange(true, 100L));
        btnPlaySelection = new ImageButton(this);
        btnPlaySelection.setImageResource(R.drawable.ic_play);
        btnPlaySelection.setColorFilter(accent);
        btnPlaySelection.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btnPlaySelection.setContentDescription(getString(R.string.cutter_play_selection));
        btnPlaySelection.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 14f, false, false));
        btnPlaySelection.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnPlaySelection.setPadding(ThemeHelper.dpScaled(this, 12), ThemeHelper.dpScaled(this, 12),
                ThemeHelper.dpScaled(this, 12), ThemeHelper.dpScaled(this, 12));
        btnPlaySelection.setOnClickListener(v -> togglePlaySelection());
        ImageButton btnEndMinus = createNudgeButton(R.drawable.ic_chevron_right, getString(R.string.cutter_nudge_minus), theme, v -> nudgeRange(false, -100L));
        ImageButton btnEndPlus = createNudgeButton(R.drawable.ic_chevron_left, getString(R.string.cutter_nudge_plus), theme, v -> nudgeRange(false, 100L));

        int gap = Math.round(4 * d);
        LinearLayout.LayoutParams np1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np1.setMarginEnd(gap);
        nudgeRow.addView(btnStartMinus, np1);
        LinearLayout.LayoutParams np2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np2.setMarginEnd(gap);
        nudgeRow.addView(btnStartPlus, np2);

        LinearLayout.LayoutParams pSelLp = new LinearLayout.LayoutParams(0, ThemeHelper.dpScaled(this, 48), 1f);
        pSelLp.setMarginEnd(gap);
        nudgeRow.addView(btnPlaySelection, pSelLp);

        LinearLayout.LayoutParams np3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np3.setMarginEnd(gap);
        nudgeRow.addView(btnEndMinus, np3);
        nudgeRow.addView(btnEndPlus, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(nudgeRow);

        updateRangeUi();
        return card;
    }

    private LinearLayout buildOptionsCard(
            int theme, int textPrimary, int textSecondary, int accent,
            boolean compactLand, boolean smallScr, float d) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int cPad = Math.round((compactLand ? 10 : (smallScr ? 12 : 14)) * d);
        card.setPadding(cPad, cPad, cPad, cPad);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, false, false));

        Button btnPick = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_pick_audio), theme, false, false);
        btnPick.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnPick.setOnClickListener(v -> openAudioPicker());
        card.addView(btnPick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvHdr = new TextView(this);
        tvHdr.setText(getString(R.string.cutter_mode_header));
        tvHdr.setTextColor(textPrimary);
        tvHdr.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvHdr.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvHdr);
        tvHdr.setPadding(0, Math.round(12 * d), 0, Math.round(6 * d));
        card.addView(tvHdr);

        btnFormatLossless = ThemedDialogHelper.createThemedButton(
                this, getString(R.string.cutter_audio_format_m4a_lossless), theme, !reencodeAacMode, false);
        btnFormatLossless.setTextSize(ThemeHelper.spScaled(this, 12f));
        btnFormatLossless.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnFormatLossless.setOnClickListener(v -> {
            if (!isLosslessAudioMuxerSupported(sourceMimeType)) {
                reencodeAacMode = true;
            } else {
                reencodeAacMode = false;
                if (fadeInOutEnabled && switchFade != null) {
                    fadeInOutEnabled = false;
                    switchFade.setChecked(false);
                }
            }
            refreshFormatButtons(theme);
            updateEstimateLabel();
        });
        card.addView(btnFormatLossless, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnFormatAac = ThemedDialogHelper.createThemedButton(
                this, getString(R.string.cutter_audio_format_m4a_reencode), theme, reencodeAacMode, false);
        btnFormatAac.setTextSize(ThemeHelper.spScaled(this, 12f));
        btnFormatAac.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        LinearLayout.LayoutParams f2Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        f2Lp.topMargin = Math.round(6 * d);
        btnFormatAac.setOnClickListener(v -> {
            reencodeAacMode = true;
            refreshFormatButtons(theme);
            updateEstimateLabel();
        });
        card.addView(btnFormatAac, f2Lp);

        // מתג Fade In / Fade Out מבוסס MaterialSwitch
        LinearLayout fadeRow = new LinearLayout(this);
        fadeRow.setOrientation(LinearLayout.HORIZONTAL);
        fadeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        fadeRow.setGravity(Gravity.CENTER_VERTICAL);
        fadeRow.setPadding(0, Math.round(12 * d), 0, Math.round(4 * d));

        LinearLayout fadeTextCol = new LinearLayout(this);
        fadeTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvFadeTitle = new TextView(this);
        tvFadeTitle.setText(getString(R.string.cutter_audio_fade_label));
        tvFadeTitle.setTextColor(textPrimary);
        tvFadeTitle.setTextSize(ThemeHelper.spScaled(this, 13f));
        tvFadeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvFadeTitle);
        fadeTextCol.addView(tvFadeTitle);

        TextView tvFadeSub = new TextView(this);
        tvFadeSub.setText(getString(R.string.cutter_audio_fade_sub));
        tvFadeSub.setTextColor(textSecondary);
        tvFadeSub.setTextSize(ThemeHelper.spScaled(this, 11.5f));
        ThemeHelper.applySmartRtlText(tvFadeSub);
        fadeTextCol.addView(tvFadeSub);

        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.setMarginEnd(Math.round(8 * d));
        fadeRow.addView(fadeTextCol, colLp);

        switchFade = ThemeHelper.createThemedSwitch(this, theme);
        switchFade.setChecked(fadeInOutEnabled);
        switchFade.setOnCheckedChangeListener((buttonView, isChecked) -> {
            fadeInOutEnabled = isChecked;
            if (isChecked) {
                reencodeAacMode = true;
                refreshFormatButtons(theme);
            }
            updateEstimateLabel();
        });
        fadeRow.addView(switchFade);
        card.addView(fadeRow);

        tvOutputEstimate = new TextView(this);
        tvOutputEstimate.setText(getString(R.string.cutter_estimate_empty));
        tvOutputEstimate.setTextColor(accent);
        tvOutputEstimate.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvOutputEstimate.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvOutputEstimate);
        tvOutputEstimate.setPadding(0, Math.round(8 * d), 0, Math.round(2 * d));
        card.addView(tvOutputEstimate);

        return card;
    }

    private LinearLayout buildFixedBottomBar(int theme, boolean compactLand, float d) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 0f, false, false));
        int hPad = ThemeHelper.dpScaled(this, 12);
        int vPad = ThemeHelper.dpScaled(this, compactLand ? 6 : 10);
        bar.setPadding(hPad, vPad, hPad, vPad);

        btnCutSave = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_cut_save_primary), theme, true, false);
        btnCutSave.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnCutSave.setOnClickListener(v -> performAudioCut());

        btnShareCut = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_share_output), theme, false, false);
        btnShareCut.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnShareCut.setOnClickListener(v -> {
            if (lastCutOutputFile != null && lastCutOutputFile.exists()) {
                shareAudioFile(lastCutOutputFile);
            } else {
                Toast.makeText(this, R.string.cutter_err_share_first, Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout.LayoutParams cutLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f);
        cutLp.setMarginEnd(Math.round(8 * d));
        bar.addView(btnCutSave, cutLp);
        bar.addView(btnShareCut, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    private Button createCompactChipButton(int theme, boolean smallScr, View.OnClickListener l) {
        Button b = ThemedDialogHelper.createThemedButton(this, "00:00.0", theme, false, false);
        b.setTextSize(ThemeHelper.spScaled(this, smallScr ? 10.8f : 11.8f));
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        int hPad = ThemeHelper.dpScaled(this, smallScr ? 5 : 8);
        b.setPadding(hPad, ThemeHelper.dpScaled(this, 6), hPad, ThemeHelper.dpScaled(this, 6));
        b.setOnClickListener(l);
        return b;
    }

    private ImageButton createNudgeButton(int iconRes, String contentDesc, int theme, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(iconRes);
        b.setColorFilter(ThemeHelper.getPrimaryTextColor(this, theme));
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setContentDescription(contentDesc);
        b.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 12f, false, false));
        int size = ThemeHelper.dpScaled(this, 48);
        int pad = ThemeHelper.dpScaled(this, 12);
        b.setMinimumHeight(size);
        b.setMinimumWidth(size);
        b.setLayoutParams(new ViewGroup.LayoutParams(size, size));
        b.setPadding(pad, pad, pad, pad);
        b.setOnClickListener(l);
        return b;
    }

    private void openAudioPicker() {
        CategoryMediaPickerDialog.show(
                this,
                FileBrowserActivity.MODE_AUDIO,
                getString(R.string.cutter_pick_audio),
                file -> {
                    if (file == null || !file.exists()) return;
                    selectedAudioUri = Uri.fromFile(file);
                    loadAudioMetadata(selectedAudioUri, file.getName(), file);
                },
                () -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("audio/*");
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivityForResult(pick, REQ_PICK_AUDIO);
                    } catch (ActivityNotFoundException anf) {
                        try {
                            Intent fb = new Intent(Intent.ACTION_GET_CONTENT);
                            fb.setType("audio/*");
                            startActivityForResult(fb, REQ_PICK_AUDIO);
                        } catch (Throwable err) {
                            Toast.makeText(this, R.string.cutter_err_no_picker, Toast.LENGTH_SHORT).show();
                        }
                    }
                }
        );
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            selectedAudioUri = data.getData();
            String name = queryDisplayName(selectedAudioUri);
            File directFile = "file".equalsIgnoreCase(selectedAudioUri.getScheme()) && selectedAudioUri.getPath() != null
                    ? new File(selectedAudioUri.getPath()) : null;
            loadAudioMetadata(selectedAudioUri, name, directFile);
        }
    }

    private String queryDisplayName(Uri uri) {
        if (uri == null) return "audio";
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).getName();
        }
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = cursor.getString(idx);
                    if (n != null && !n.isEmpty()) return n;
                }
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "audio";
    }

    private long queryUriSizeBytes(Uri uri, @Nullable File directFile) {
        if (directFile != null && directFile.isFile()) return directFile.length();
        if (uri == null) return 0L;
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) {
                    long sz = cursor.getLong(idx);
                    if (sz > 0L) return sz;
                }
            }
        } catch (Throwable ignored) {
        }
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd != null && pfd.getStatSize() > 0L) return pfd.getStatSize();
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    private void loadAudioMetadata(Uri uri, String displayName, @Nullable File directFile) {
        if (uri == null) return;
        final int gen = loadGeneration.incrementAndGet();
        if (currentLoadTask != null) {
            currentLoadTask.cancel(true);
            currentLoadTask = null;
        }
        if (currentWaveTask != null) {
            currentWaveTask.cancel(true);
            currentWaveTask = null;
        }
        releaseMediaPlayer();
        cleanupTempCacheCopy();

        resolvedSourceFile = directFile;
        resolvedDisplayName = (displayName != null && !displayName.trim().isEmpty()) ? displayName : "audio";
        durationMs = 0L;
        startMs = 0L;
        endMs = 0L;
        sourceSizeBytes = 0L;
        sourceMimeType = "";
        playingSelection = false;

        if (rangeTrimView != null) {
            rangeTrimView.setWaveformAmplitudes(null);
            rangeTrimView.setPlayheadMs(-1L);
        }
        if (errorCard != null) errorCard.setVisibility(View.GONE);
        if (loadingStrip != null) loadingStrip.setVisibility(View.VISIBLE);
        tvSelectedFile.setText(ThemeHelper.formatBidiRtlText(
                getString(R.string.cutter_loading_media, resolvedDisplayName)));
        syncActionButtonsEnabled();

        currentLoadTask = loadExecutor.submit(() -> {
            long parsedDur = 0L;
            String detectedMime = "";
            long detectedSize = queryUriSizeBytes(uri, directFile);
            File usableFile = directFile;
            Uri effectiveUri = uri;

            long[] durOut = new long[1];
            String[] mimeOut = new String[1];
            probeAudioMetadata(uri, directFile, durOut, mimeOut);
            parsedDur = durOut[0];
            detectedMime = mimeOut[0];

            // אם ספק Content אינו מאפשר קריאה ישירה או גישה אקראית (SAF/ענן/OTG) - נכין עותק מטמון עמיד ומהיר
            if (usableFile == null && "content".equalsIgnoreCase(uri.getScheme()) && parsedDur <= 0L) {
                try {
                    MediaUriCopyHelper.sweepStaleCacheFiles(getCacheDir());
                    String ext = resolvedDisplayName.contains(".")
                            ? resolvedDisplayName.substring(resolvedDisplayName.lastIndexOf('.'))
                            : ".m4a";
                    if (ext.length() > 10 || ext.contains("/")) ext = ".m4a";
                    File cached = new File(getCacheDir(), MediaUriCopyHelper.CACHE_PREFIX + System.currentTimeMillis() + ext);
                    MediaUriCopyHelper.copyUriAtomically(
                            AudioCutterActivity.this,
                            uri,
                            cached,
                            detectedSize,
                            () -> gen != loadGeneration.get() || Thread.currentThread().isInterrupted(),
                            null);
                    if (cached.exists() && cached.length() > 0L) {
                        tempCopiedCacheFile = cached;
                        usableFile = cached;
                        effectiveUri = Uri.fromFile(cached);
                        detectedSize = cached.length();
                        probeAudioMetadata(effectiveUri, usableFile, durOut, mimeOut);
                        parsedDur = durOut[0];
                        if (!mimeOut[0].isEmpty()) detectedMime = mimeOut[0];
                    }
                } catch (Throwable copyErr) {
                    AppLogger.warn(AudioCutterActivity.this, "AudioCutter", "Cache fallback copy skipped: " + copyErr.getMessage());
                }
            }

            if (gen != loadGeneration.get() || Thread.currentThread().isInterrupted()) return;
            final long finalDur = Math.max(0L, parsedDur);
            final String finalMime = detectedMime;
            final long finalSize = detectedSize;
            final File finalUsable = usableFile;
            final Uri finalUri = effectiveUri;

            runOnUiThread(() -> {
                if (gen != loadGeneration.get() || isFinishing() || isDestroyed()) return;
                if (loadingStrip != null) loadingStrip.setVisibility(View.GONE);
                resolvedSourceFile = finalUsable;
                selectedAudioUri = finalUri;
                sourceMimeType = finalMime;
                sourceSizeBytes = finalSize;
                if (!isLosslessAudioMuxerSupported(sourceMimeType)) {
                    reencodeAacMode = true;
                    refreshFormatButtons(PrefsManager.getThemeMode(this));
                }
                if (finalDur > 0L) {
                    applyLoadedDuration(finalDur);
                    preparePreviewAsync(gen, finalUri);
                    extractWaveformAsync(gen, finalUri, finalUsable, finalDur);
                } else {
                    // ניסיון הכנה אסינכרוני של MediaPlayer לקבלת משך אם נכשל קודם
                    preparePreviewAsync(gen, finalUri);
                }
            });
        });
    }

    private void probeAudioMetadata(Uri uri, @Nullable File file, long[] durOut, String[] mimeOut) {
        long parsedDur = 0L;
        String detectedMime = "";

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        ParcelFileDescriptor pfd = null;
        try {
            if (file != null && file.isFile()) {
                mmr.setDataSource(file.getAbsolutePath());
            } else {
                pfd = getContentResolver().openFileDescriptor(uri, "r");
                if (pfd != null) {
                    mmr.setDataSource(pfd.getFileDescriptor());
                } else {
                    mmr.setDataSource(this, uri);
                }
            }
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (durStr != null) parsedDur = Long.parseLong(durStr.trim());
            String mimeStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            if (mimeStr != null) detectedMime = mimeStr;
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
        }

        // גיבוי דרך MediaExtractor אם MMR החזיר 0 או לא זיהה MIME
        MediaExtractor ext = new MediaExtractor();
        ParcelFileDescriptor extPfd = null;
        try {
            if (file != null && file.isFile()) {
                ext.setDataSource(file.getAbsolutePath());
            } else {
                extPfd = getContentResolver().openFileDescriptor(uri, "r");
                if (extPfd != null) {
                    ext.setDataSource(extPfd.getFileDescriptor());
                } else {
                    ext.setDataSource(this, uri, null);
                }
            }
            for (int i = 0; i < ext.getTrackCount(); i++) {
                MediaFormat fmt = ext.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    detectedMime = mime;
                    if (parsedDur <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        parsedDur = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L;
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { ext.release(); } catch (Throwable ignored) {}
            if (extPfd != null) try { extPfd.close(); } catch (Throwable ignored) {}
        }
        durOut[0] = Math.max(0L, parsedDur);
        mimeOut[0] = detectedMime != null ? detectedMime : "";
    }

    private void preparePreviewAsync(int gen, Uri uri) {
        releaseMediaPlayer();
        if (uri == null) return;
        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(this, uri);
            mediaPlayer.setOnPreparedListener(mp -> {
                if (gen != loadGeneration.get() || isFinishing() || isDestroyed()) return;
                mediaPlayerPrepared = true;
                if (durationMs <= 0L) {
                    int mpDur = mp.getDuration();
                    if (mpDur > 0) {
                        applyLoadedDuration(mpDur);
                        extractWaveformAsync(gen, uri, resolvedSourceFile, mpDur);
                    } else {
                        showLoadError(gen, getString(R.string.cutter_err_load_duration));
                        return;
                    }
                }
                syncActionButtonsEnabled();
            });
            mediaPlayer.setOnCompletionListener(mp -> {
                playingSelection = false;
                uiHandler.removeCallbacks(playheadTicker);
                if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                syncPlayButton();
            });
            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                AppLogger.error(AudioCutterActivity.this, "AudioCutter", "MediaPlayer error what=" + what + " extra=" + extra);
                mediaPlayerPrepared = false;
                if (durationMs <= 0L) {
                    showLoadError(gen, getString(R.string.cutter_err_load_duration));
                } else {
                    syncActionButtonsEnabled();
                }
                return true;
            });
            mediaPlayer.prepareAsync();
        } catch (Throwable t) {
            AppLogger.error(AudioCutterActivity.this, "AudioCutter", "preparePreviewAsync failed", t);
            if (durationMs <= 0L) {
                showLoadError(gen, getString(R.string.cutter_err_load_duration));
            }
        }
    }

    private void extractWaveformAsync(int gen, Uri uri, @Nullable File directFile, long durMs) {
        if (durMs <= 0L) return;
        currentWaveTask = waveExecutor.submit(() -> {
            float[] bars = new float[WAVEFORM_BAR_COUNT];
            MediaExtractor extractor = new MediaExtractor();
            MediaCodec decoder = null;
            ParcelFileDescriptor pfd = null;
            try {
                if (directFile != null && directFile.isFile()) {
                    extractor.setDataSource(directFile.getAbsolutePath());
                } else {
                    pfd = getContentResolver().openFileDescriptor(uri, "r");
                    if (pfd != null) {
                        extractor.setDataSource(pfd.getFileDescriptor());
                    } else {
                        extractor.setDataSource(this, uri, null);
                    }
                }
                int trackIdx = -1;
                MediaFormat fmt = null;
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat f = extractor.getTrackFormat(i);
                    String mime = f.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("audio/")) {
                        trackIdx = i;
                        fmt = f;
                        break;
                    }
                }
                if (trackIdx < 0 || fmt == null) return;
                extractor.selectTrack(trackIdx);
                decoder = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
                decoder.configure(fmt, null, null, 0);
                decoder.start();

                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                float maxSeen = 0.05f;
                for (int bar = 0; bar < WAVEFORM_BAR_COUNT; bar++) {
                    if (gen != loadGeneration.get() || Thread.currentThread().isInterrupted()) return;
                    long sampleUs = Math.round(((bar + 0.5) / WAVEFORM_BAR_COUNT) * durMs * 1000.0);
                    extractor.seekTo(sampleUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);

                    int inIdx = decoder.dequeueInputBuffer(8_000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = decoder.getInputBuffer(inIdx);
                        if (inBuf != null) {
                            int sz = extractor.readSampleData(inBuf, 0);
                            if (sz > 0) {
                                decoder.queueInputBuffer(inIdx, 0, sz, extractor.getSampleTime(), 0);
                                extractor.advance();
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, 0);
                            }
                        }
                    }

                    double peak = 0.0;
                    for (int tries = 0; tries < 4; tries++) {
                        int outIdx = decoder.dequeueOutputBuffer(info, 8_000);
                        if (outIdx >= 0) {
                            ByteBuffer outBuf = decoder.getOutputBuffer(outIdx);
                            if (outBuf != null && info.size > 1) {
                                outBuf.position(info.offset);
                                outBuf.limit(info.offset + info.size);
                                ShortBuffer sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                                double sumSq = 0.0;
                                int cnt = Math.min(256, sb.remaining());
                                for (int k = 0; k < cnt; k++) {
                                    float v = sb.get() / 32768f;
                                    sumSq += v * v;
                                }
                                if (cnt > 0) peak = Math.max(peak, Math.sqrt(sumSq / cnt));
                            }
                            decoder.releaseOutputBuffer(outIdx, false);
                            if (peak > 0.0) break;
                        }
                    }
                    bars[bar] = (float) peak;
                    if (bars[bar] > maxSeen) maxSeen = bars[bar];
                }
                for (int i = 0; i < bars.length; i++) {
                    bars[i] = Math.max(0.14f, Math.min(1.0f, bars[i] / maxSeen));
                }
                runOnUiThread(() -> {
                    if (gen == loadGeneration.get() && !isFinishing() && !isDestroyed() && rangeTrimView != null) {
                        rangeTrimView.setWaveformAmplitudes(bars);
                    }
                });
            } catch (Throwable ignored) {
            } finally {
                if (decoder != null) {
                    try { decoder.stop(); } catch (Throwable ignored) {}
                    try { decoder.release(); } catch (Throwable ignored) {}
                }
                try { extractor.release(); } catch (Throwable ignored) {}
                if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
            }
        });
    }

    private void showLoadError(int gen, String msg) {
        if (gen != loadGeneration.get() || isFinishing() || isDestroyed()) return;
        if (loadingStrip != null) loadingStrip.setVisibility(View.GONE);
        durationMs = 0L;
        syncActionButtonsEnabled();
        if (errorCard != null && tvErrorText != null) {
            tvErrorText.setText(ThemeHelper.formatBidiRtlText(msg));
            errorCard.setVisibility(View.VISIBLE);
        }
        tvSelectedFile.setText(ThemeHelper.formatBidiRtlText(getString(R.string.cutter_no_audio_selected)));
    }

    private void applyLoadedDuration(long parsedDur) {
        durationMs = parsedDur;
        startMs = 0L;
        endMs = Math.max(MediaTrimPlanner.DEFAULT_MIN_SPAN_MS, durationMs);
        rangeTrimView.setDurationAndRange(durationMs, startMs, endMs);
        rangeTrimView.setPlayheadMs(startMs);
        if (errorCard != null) errorCard.setVisibility(View.GONE);
        tvSelectedFile.setText(ThemeHelper.formatBidiRtlText(
                getString(R.string.cutter_selected_label, resolvedDisplayName)));
        updateRangeUi();
        updateEstimateLabel();
        syncActionButtonsEnabled();
    }

    private void nudgeRange(boolean isStart, long deltaMs) {
        if (durationMs <= 0L) return;
        MediaTrimPlanner.TrimRange updated = isStart
                ? MediaTrimPlanner.nudgeStart(durationMs, startMs, endMs, deltaMs, MediaTrimPlanner.DEFAULT_MIN_SPAN_MS)
                : MediaTrimPlanner.nudgeEnd(durationMs, startMs, endMs, deltaMs, MediaTrimPlanner.DEFAULT_MIN_SPAN_MS);
        startMs = updated.startMs;
        endMs = updated.endMs;
        rangeTrimView.setDurationAndRange(durationMs, startMs, endMs);
        updateRangeUi();
        updateEstimateLabel();
        if (mediaPlayer != null && mediaPlayerPrepared) {
            try {
                long seek = isStart ? startMs : endMs;
                mediaPlayer.seekTo((int) seek);
                rangeTrimView.setPlayheadMs(seek);
            } catch (Throwable ignored) {
            }
        }
    }

    private void showEditTimeDialog(boolean editStart) {
        if (durationMs <= 0L) return;
        int theme = PrefsManager.getThemeMode(this);
        float d = getResources().getDisplayMetrics().density;

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView tvHint = new TextView(this);
        tvHint.setText(getString(R.string.cutter_edit_time_hint));
        tvHint.setTextColor(ThemeHelper.getSecondaryTextColor(this, theme));
        tvHint.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        ThemeHelper.applySmartRtlText(tvHint);
        body.addView(tvHint);

        EditText input = new EditText(this);
        input.setText(MediaTrimPlanner.formatTimeMs(editStart ? startMs : endMs, true));
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setTextColor(ThemeHelper.getPrimaryTextColor(this, theme));
        input.setTextSize(ThemeHelper.spScaled(this, 16f));
        input.setPadding(Math.round(12 * d), Math.round(10 * d), Math.round(12 * d), Math.round(10 * d));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setCornerRadius(12f * d);
        inBg.setColor(ColorUtils.setAlphaComponent(ThemeHelper.getAccentColor(this, theme), 18));
        inBg.setStroke(Math.max(1, Math.round(1 * d)), ThemeHelper.getDividerColor(this, theme));
        input.setBackground(inBg);
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.topMargin = Math.round(10 * d);
        body.addView(input, inLp);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Button btnCancel = ThemedDialogHelper.createThemedButton(this, getString(R.string.btn_cancel), theme, false, false);
        Button btnOk = ThemedDialogHelper.createThemedButton(this, getString(R.string.btn_save), theme, true, false);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMarginEnd(Math.round(8 * d));
        footer.addView(btnCancel, lp1);
        footer.addView(btnOk, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final android.app.AlertDialog dlg = DialogScaffold.create(this)
                .setTitle(getString(editStart ? R.string.cutter_edit_time_title_start : R.string.cutter_edit_time_title_end))
                .setNavMode(DialogScaffold.HeaderNavMode.CLOSE)
                .setBody(body)
                .setFooter(footer)
                .show();
        if (dlg == null) return;

        btnCancel.setOnClickListener(v -> dlg.dismiss());
        btnOk.setOnClickListener(v -> {
            long parsed = MediaTrimPlanner.parseTimeMs(input.getText() != null ? input.getText().toString() : "");
            if (parsed < 0L || parsed > durationMs) {
                Toast.makeText(this, R.string.cutter_edit_time_invalid, Toast.LENGTH_SHORT).show();
                return;
            }
            MediaTrimPlanner.TrimRange clamped = editStart
                    ? MediaTrimPlanner.clampRange(durationMs, parsed, endMs, MediaTrimPlanner.DEFAULT_MIN_SPAN_MS)
                    : MediaTrimPlanner.clampRange(durationMs, startMs, parsed, MediaTrimPlanner.DEFAULT_MIN_SPAN_MS);
            startMs = clamped.startMs;
            endMs = clamped.endMs;
            rangeTrimView.setDurationAndRange(durationMs, startMs, endMs);
            updateRangeUi();
            updateEstimateLabel();
            if (mediaPlayer != null && mediaPlayerPrepared) {
                try {
                    long seek = editStart ? startMs : endMs;
                    mediaPlayer.seekTo((int) seek);
                    rangeTrimView.setPlayheadMs(seek);
                } catch (Throwable ignored) {
                }
            }
            dlg.dismiss();
        });
    }

    private void togglePlaySelection() {
        if (mediaPlayer == null || !mediaPlayerPrepared || selectedAudioUri == null) return;
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                playingSelection = false;
                uiHandler.removeCallbacks(playheadTicker);
            } else {
                playingSelection = true;
                mediaPlayer.seekTo((int) startMs);
                if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                mediaPlayer.start();
                uiHandler.removeCallbacks(playheadTicker);
                uiHandler.post(playheadTicker);
            }
            syncPlayButton();
        } catch (Throwable e) {
            AppLogger.error(AudioCutterActivity.this, "AudioCutter", "togglePlaySelection error", e);
        }
    }

    private void syncPlayButton() {
        if (btnPlaySelection == null) return;
        boolean playing = mediaPlayer != null && mediaPlayerPrepared && mediaPlayer.isPlaying();
        btnPlaySelection.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        btnPlaySelection.setContentDescription(getString(playing
                ? R.string.cutter_stop_selection
                : R.string.cutter_play_selection));
    }

    private void updateRangeUi() {
        if (btnStartChip != null) {
            btnStartChip.setText(getString(R.string.cutter_start_chip,
                    MediaTrimPlanner.formatTimeMs(startMs, true)));
        }
        if (btnEndChip != null) {
            btnEndChip.setText(getString(R.string.cutter_end_chip,
                    MediaTrimPlanner.formatTimeMs(endMs, true)));
        }
        if (tvClipDuration != null) {
            tvClipDuration.setText(getString(R.string.cutter_clip_duration,
                    MediaTrimPlanner.formatTimeMs(Math.max(0L, endMs - startMs), true)));
        }
    }

    private void refreshFormatButtons(int theme) {
        boolean losslessAllowed = isLosslessAudioMuxerSupported(sourceMimeType);
        if (btnFormatLossless != null) {
            Button styled = ThemedDialogHelper.createThemedButton(
                    this, getString(R.string.cutter_audio_format_m4a_lossless), theme, !reencodeAacMode, false);
            btnFormatLossless.setBackground(styled.getBackground());
            btnFormatLossless.setTextColor(styled.getTextColors());
            btnFormatLossless.setEnabled(losslessAllowed);
            btnFormatLossless.setAlpha(losslessAllowed ? 1.0f : 0.45f);
        }
        if (btnFormatAac != null) {
            Button styled = ThemedDialogHelper.createThemedButton(
                    this, getString(R.string.cutter_audio_format_m4a_reencode), theme, reencodeAacMode, false);
            btnFormatAac.setBackground(styled.getBackground());
            btnFormatAac.setTextColor(styled.getTextColors());
        }
    }

    private void updateEstimateLabel() {
        if (tvOutputEstimate == null) return;
        if (durationMs <= 0L) {
            tvOutputEstimate.setText(getString(R.string.cutter_estimate_empty));
            return;
        }
        long clipMs = Math.max(500L, endMs - startMs);
        boolean lossless = !reencodeAacMode && !fadeInOutEnabled && isLosslessAudioMuxerSupported(sourceMimeType);
        long estBytes = MediaTrimPlanner.estimateOutputBytes(
                clipMs, durationMs, sourceSizeBytes, AAC_REENCODE_BITRATE_BPS, lossless);
        if (lossless) {
            tvOutputEstimate.setText(ThemeHelper.formatBidiRtlText(
                    getString(R.string.cutter_estimate_fast,
                            StorageUtils.formatSize(estBytes),
                            StorageUtils.formatSize(sourceSizeBytes))));
        } else {
            int savedPct = sourceSizeBytes > 0L
                    ? Math.max(0, (int) Math.round(((sourceSizeBytes - estBytes) * 100.0) / sourceSizeBytes))
                    : 0;
            tvOutputEstimate.setText(ThemeHelper.formatBidiRtlText(
                    getString(R.string.cutter_estimate_precise,
                            StorageUtils.formatSize(estBytes),
                            StorageUtils.formatSize(sourceSizeBytes),
                            savedPct)));
        }
    }

    private void syncActionButtonsEnabled() {
        boolean ready = selectedAudioUri != null && durationMs > 0L;
        if (rangeTrimView != null) rangeTrimView.setEnabled(ready);
        if (btnPlaySelection != null) {
            btnPlaySelection.setEnabled(ready && mediaPlayerPrepared);
            btnPlaySelection.setAlpha((ready && mediaPlayerPrepared) ? 1.0f : 0.55f);
        }
        if (btnCutSave != null) {
            btnCutSave.setEnabled(ready);
            btnCutSave.setAlpha(ready ? 1.0f : 0.55f);
        }
        boolean canShare = lastCutOutputFile != null && lastCutOutputFile.exists();
        if (btnShareCut != null) {
            btnShareCut.setEnabled(canShare);
            btnShareCut.setAlpha(canShare ? 1.0f : 0.55f);
        }
    }

    private static boolean isLosslessAudioMuxerSupported(@Nullable String mime) {
        if (mime == null || mime.isEmpty()) return true;
        return MediaFormat.MIMETYPE_AUDIO_AAC.equalsIgnoreCase(mime)
                || "audio/mp4a-latm".equalsIgnoreCase(mime);
    }

    private static long getAvailableBytes(File dir) {
        if (dir == null) return -1L;
        try {
            File target = dir.exists() ? dir : dir.getParentFile();
            if (target == null) return -1L;
            return new StatFs(target.getAbsolutePath()).getAvailableBytes();
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private void performAudioCut() {
        if (selectedAudioUri == null || endMs <= startMs) return;
        btnCutSave.setEnabled(false);
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this,
                getString(R.string.cutter_cut_saving_audio),
                resolvedDisplayName,
                true);

        final long startUs = startMs * 1000L;
        final long endUs = endMs * 1000L;
        final boolean needTranscode = reencodeAacMode || fadeInOutEnabled || !isLosslessAudioMuxerSupported(sourceMimeType);

        cutExecutor.execute(() -> {
            File musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
            if (!musicDir.exists()) musicDir.mkdirs();

            long estOut = MediaTrimPlanner.estimateOutputBytes(
                    endMs - startMs, durationMs, sourceSizeBytes, AAC_REENCODE_BITRATE_BPS, !needTranscode);
            if (!MediaTrimPlanner.hasEnoughStorage(getAvailableBytes(musicDir), estOut,
                    MediaTrimPlanner.DEFAULT_SAFETY_MARGIN_BYTES)) {
                progress.finish();
                runOnUiThread(() -> {
                    syncActionButtonsEnabled();
                    Toast.makeText(this, R.string.cutter_err_no_space, Toast.LENGTH_LONG).show();
                });
                return;
            }

            File outFile = new File(musicDir, "AudioCut_" + System.currentTimeMillis() + ".m4a");
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                if (!needTranscode) {
                    try {
                        cutAudioLosslessM4a(selectedAudioUri, resolvedSourceFile, outFile, startUs, endUs, progress);
                    } catch (OperationProgressHelper.OperationCancelledException cancelEx) {
                        throw cancelEx;
                    } catch (Throwable fallbackTrigger) {
                        if (outFile.exists()) outFile.delete();
                        AppLogger.error(AudioCutterActivity.this, "AudioCutter", "Lossless audio cut fallback to AAC encode", fallbackTrigger);
                        cutAndEncodeAacM4a(selectedAudioUri, resolvedSourceFile, outFile, startUs, endUs, fadeInOutEnabled, progress);
                    }
                } else {
                    cutAndEncodeAacM4a(selectedAudioUri, resolvedSourceFile, outFile, startUs, endUs, fadeInOutEnabled, progress);
                }

                progress.updatePercent(outFile.getName(), 100, "");
                progress.finish();
                registerSavedAudio(outFile);
                showCutCompletionOnUi(outFile);
            } catch (Exception e) {
                progress.finish();
                if (outFile.exists()) outFile.delete();
                final boolean cancelled = OperationProgressHelper.isCancellationException(e);
                AppLogger.error(AudioCutterActivity.this, "AudioCutter", "performAudioCut failed", e);
                runOnUiThread(() -> {
                    syncActionButtonsEnabled();
                    Toast.makeText(this, cancelled ? R.string.cutter_cut_cancelled : R.string.cutter_err_cut_failed, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void cutAudioLosslessM4a(
            Uri uri,
            @Nullable File directFile,
            File outFile,
            long startUs,
            long endUs,
            OperationProgressHelper.Handle progress
    ) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        ParcelFileDescriptor pfd = null;
        try {
            if (directFile != null && directFile.isFile()) {
                extractor.setDataSource(directFile.getAbsolutePath());
            } else {
                pfd = getContentResolver().openFileDescriptor(uri, "r");
                if (pfd != null) {
                    extractor.setDataSource(pfd.getFileDescriptor());
                } else {
                    extractor.setDataSource(this, uri, null);
                }
            }

            int audioTrackIndex = -1;
            MediaFormat selectedFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIndex = i;
                    selectedFormat = format;
                    break;
                }
            }
            if (audioTrackIndex < 0 || selectedFormat == null) {
                throw new IllegalStateException(getString(R.string.cutter_err_no_supported_tracks));
            }

            extractor.selectTrack(audioTrackIndex);
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int dstTrack = muxer.addTrack(selectedFormat);
            muxer.start();

            int bufCap = selectedFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)
                    ? Math.max(INITIAL_AUDIO_BUFFER_BYTES, selectedFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    : INITIAL_AUDIO_BUFFER_BYTES;
            ByteBuffer buffer = ByteBuffer.allocate(Math.min(MAX_AUDIO_BUFFER_BYTES, bufCap));
            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
            int lastPct = -1;
            long syncBaseStartUs = -1L;
            int samplesWritten = 0;

            while (true) {
                OperationProgressHelper.throwIfCancelled();
                int sampleSize;
                while (true) {
                    try {
                        buffer.clear();
                        sampleSize = extractor.readSampleData(buffer, 0);
                        break;
                    } catch (IllegalArgumentException overflow) {
                        int nextCap = buffer.capacity() * 2;
                        if (nextCap > MAX_AUDIO_BUFFER_BYTES) throw overflow;
                        buffer = ByteBuffer.allocate(nextCap);
                    }
                }
                if (sampleSize < 0) break;
                long sampleTime = extractor.getSampleTime();
                if (sampleTime > endUs) break;

                if (syncBaseStartUs < 0L) {
                    syncBaseStartUs = Math.max(0L, sampleTime);
                }
                long relPts = MediaTrimPlanner.computeUnifiedRelativePtsUs(sampleTime, syncBaseStartUs);
                long spanUs = Math.max(1L, endUs - syncBaseStartUs);

                bufferInfo.offset = 0;
                bufferInfo.size = sampleSize;
                bufferInfo.presentationTimeUs = relPts;
                int sampleFlags = extractor.getSampleFlags();
                bufferInfo.flags = (sampleFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(dstTrack, buffer, bufferInfo);
                samplesWritten++;

                int pct = (int) Math.min(99L, (relPts * 100L) / spanUs);
                if (pct != lastPct) {
                    lastPct = pct;
                    progress.updatePercent(outFile.getName(), pct, "");
                }
                extractor.advance();
            }

            if (!MediaTrimPlanner.isMuxerOutputValid(1, samplesWritten)) {
                throw new IllegalStateException(getString(R.string.cutter_err_no_samples_written));
            }
            muxer.stop();
            muxer.release();
            muxer = null;
        } finally {
            try { extractor.release(); } catch (Throwable ignored) {}
            if (muxer != null) try { muxer.release(); } catch (Throwable ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private void cutAndEncodeAacM4a(
            Uri uri,
            @Nullable File directFile,
            File outFile,
            long startUs,
            long endUs,
            boolean applyFade,
            OperationProgressHelper.Handle progress
    ) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        ParcelFileDescriptor pfd = null;
        try {
            if (directFile != null && directFile.isFile()) {
                extractor.setDataSource(directFile.getAbsolutePath());
            } else {
                pfd = getContentResolver().openFileDescriptor(uri, "r");
                if (pfd != null) {
                    extractor.setDataSource(pfd.getFileDescriptor());
                } else {
                    extractor.setDataSource(this, uri, null);
                }
            }

            int audioTrackIdx = -1;
            MediaFormat srcFmt = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIdx = i;
                    srcFmt = f;
                    break;
                }
            }
            if (audioTrackIdx < 0 || srcFmt == null) {
                throw new IllegalStateException(getString(R.string.cutter_err_no_supported_tracks));
            }

            extractor.selectTrack(audioTrackIdx);
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            String srcMime = srcFmt.getString(MediaFormat.KEY_MIME);
            int sampleRate = srcFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? srcFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = srcFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? Math.max(1, Math.min(2, srcFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))) : 2;

            decoder = MediaCodec.createDecoderByType(srcMime);
            decoder.configure(srcFmt, null, null, 0);
            decoder.start();

            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo decInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo encInfo = new MediaCodec.BufferInfo();

            boolean extractorDone = false;
            boolean decoderDone = false;
            boolean encoderDone = false;
            boolean muxerStarted = false;
            int muxTrackIdx = -1;
            int samplesWritten = 0;
            int lastPct = -1;
            long clipUs = Math.max(1L, endUs - startUs);
            long fadeUs = applyFade ? Math.min(1_200_000L, clipUs / 3L) : 0L;

            while (!encoderDone) {
                OperationProgressHelper.throwIfCancelled();

                if (!extractorDone) {
                    int inIdx = decoder.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = decoder.getInputBuffer(inIdx);
                        if (inBuf != null) {
                            int sz = extractor.readSampleData(inBuf, 0);
                            long pts = extractor.getSampleTime();
                            if (sz < 0 || pts > endUs) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                extractorDone = true;
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sz, pts, 0);
                                extractor.advance();
                            }
                        }
                    }
                }

                while (!decoderDone) {
                    int outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000);
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        break;
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat pcmFmt = decoder.getOutputFormat();
                        if (pcmFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = pcmFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        }
                        if (pcmFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = Math.max(1, Math.min(2, pcmFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)));
                        }
                        if (encoder == null) {
                            encoder = createConfiguredAacEncoder(sampleRate, channels);
                        }
                    } else if (outIdx >= 0) {
                        if (encoder == null) {
                            encoder = createConfiguredAacEncoder(sampleRate, channels);
                        }
                        boolean isEos = (decInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        ByteBuffer pcmBuf = decoder.getOutputBuffer(outIdx);
                        if (pcmBuf != null && decInfo.size > 0
                                && decInfo.presentationTimeUs >= startUs && decInfo.presentationTimeUs <= endUs) {
                            pcmBuf.position(decInfo.offset);
                            pcmBuf.limit(decInfo.offset + decInfo.size);
                            long relPtsUs = decInfo.presentationTimeUs - startUs;
                            byte[] pcmBytes = new byte[decInfo.size];
                            pcmBuf.get(pcmBytes);

                            if (fadeUs > 0L) {
                                applyLinearFade16BitPcm(pcmBytes, sampleRate, channels, relPtsUs, clipUs, fadeUs);
                            }

                            int offset = 0;
                            while (offset < pcmBytes.length) {
                                int encInIdx = encoder.dequeueInputBuffer(20_000);
                                if (encInIdx >= 0) {
                                    ByteBuffer encIn = encoder.getInputBuffer(encInIdx);
                                    if (encIn != null) {
                                        encIn.clear();
                                        int chunk = Math.min(encIn.remaining(), pcmBytes.length - offset);
                                        encIn.put(pcmBytes, offset, chunk);
                                        long chunkPts = relPtsUs + ((long) (offset / (2 * channels)) * 1_000_000L) / Math.max(8000, sampleRate);
                                        encoder.queueInputBuffer(encInIdx, 0, chunk, chunkPts, 0);
                                        offset += chunk;
                                    }
                                }
                            }

                            int pct = (int) Math.min(96L, (relPtsUs * 96L) / clipUs);
                            if (pct != lastPct) {
                                lastPct = pct;
                                progress.updatePercent(outFile.getName(), pct, "");
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false);
                        if (isEos) {
                            decoderDone = true;
                            int encInIdx = encoder.dequeueInputBuffer(20_000);
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, Math.max(0L, endUs - startUs),
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            }
                        }
                    }
                }

                if (encoder != null) {
                    while (true) {
                        int encOutIdx = encoder.dequeueOutputBuffer(encInfo, 10_000);
                        if (encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                            break;
                        } else if (encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            if (!muxerStarted) {
                                muxTrackIdx = muxer.addTrack(encoder.getOutputFormat());
                                muxer.start();
                                muxerStarted = true;
                            }
                        } else if (encOutIdx >= 0) {
                            ByteBuffer encOut = encoder.getOutputBuffer(encOutIdx);
                            if (encOut != null && (encInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                                    && encInfo.size > 0 && muxerStarted) {
                                encOut.position(encInfo.offset);
                                encOut.limit(encInfo.offset + encInfo.size);
                                muxer.writeSampleData(muxTrackIdx, encOut, encInfo);
                                samplesWritten++;
                            }
                            encoder.releaseOutputBuffer(encOutIdx, false);
                            if ((encInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true;
                                break;
                            }
                        }
                    }
                }
            }

            if (!muxerStarted || !MediaTrimPlanner.isMuxerOutputValid(1, samplesWritten)) {
                throw new IOException(getString(R.string.cutter_err_no_samples_written));
            }
            muxer.stop();
            muxer.release();
            muxer = null;
        } finally {
            if (decoder != null) {
                try { decoder.stop(); } catch (Throwable ignored) {}
                try { decoder.release(); } catch (Throwable ignored) {}
            }
            if (encoder != null) {
                try { encoder.stop(); } catch (Throwable ignored) {}
                try { encoder.release(); } catch (Throwable ignored) {}
            }
            try { extractor.release(); } catch (Throwable ignored) {}
            if (muxer != null) try { muxer.release(); } catch (Throwable ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private static MediaCodec createConfiguredAacEncoder(int sampleRate, int channels) throws IOException {
        MediaFormat encFmt = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, Math.max(8000, sampleRate), Math.max(1, Math.min(2, channels)));
        encFmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        encFmt.setInteger(MediaFormat.KEY_BIT_RATE, AAC_REENCODE_BITRATE_BPS);
        encFmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536);
        MediaCodec encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        encoder.configure(encFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        encoder.start();
        return encoder;
    }

    private static void applyLinearFade16BitPcm(
            byte[] pcmBytes, int sampleRate, int channels,
            long chunkRelStartUs, long totalClipUs, long fadeUs) {
        if (fadeUs <= 0L || pcmBytes.length < 2) return;
        int frameCount = pcmBytes.length / (2 * channels);
        int sr = Math.max(8000, sampleRate);
        ByteBuffer bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < frameCount; f++) {
            long frameUs = chunkRelStartUs + ((long) f * 1_000_000L) / sr;
            float gain = 1.0f;
            if (frameUs < fadeUs) {
                gain = Math.max(0f, Math.min(1f, (float) frameUs / (float) fadeUs));
            } else if (frameUs > totalClipUs - fadeUs) {
                gain = Math.max(0f, Math.min(1f, (float) (totalClipUs - frameUs) / (float) fadeUs));
            }
            if (gain < 0.999f) {
                for (int ch = 0; ch < channels; ch++) {
                    int idx = (f * channels + ch) * 2;
                    short s = bb.getShort(idx);
                    short scaled = (short) Math.round(s * gain);
                    bb.putShort(idx, scaled);
                }
            }
        }
    }

    private void registerSavedAudio(File outFile) {
        if (outFile == null || !outFile.exists()) return;
        try {
            MediaScannerConnection.scanFile(
                    getApplicationContext(),
                    new String[]{outFile.getAbsolutePath()},
                    new String[]{"audio/mp4"},
                    null);
        } catch (Throwable ignored) {
        }
        try {
            FileIndexDatabase.getInstance(getApplicationContext()).upsertFile(outFile);
            FileScanCache.onFileAdded(getApplicationContext(), outFile);
        } catch (Throwable ignored) {
        }
    }

    private void showCutCompletionOnUi(File finalOut) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            lastCutOutputFile = finalOut;
            syncActionButtonsEnabled();

            int theme = PrefsManager.getThemeMode(this);
            float d = getResources().getDisplayMetrics().density;

            TextView tvMsg = new TextView(this);
            tvMsg.setText(ThemeHelper.formatBidiRtlText(
                    getString(R.string.cutter_cut_success_audio_msg, finalOut.getName())));
            tvMsg.setTextColor(ThemeHelper.getSecondaryTextColor(this, theme));
            tvMsg.setTextSize(ThemeHelper.spScaled(this, 14f));
            ThemeHelper.applySmartRtlText(tvMsg);

            LinearLayout footer = new LinearLayout(this);
            footer.setOrientation(LinearLayout.HORIZONTAL);
            footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            Button btnOpen = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_open_output), theme, true, false);
            Button btnShare = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_share_output), theme, false, false);
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp1.setMarginEnd(Math.round(8 * d));
            footer.addView(btnOpen, lp1);
            footer.addView(btnShare, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final android.app.AlertDialog dlg = DialogScaffold.create(this)
                    .setTitle(getString(R.string.cutter_cut_success_title))
                    .setNavMode(DialogScaffold.HeaderNavMode.CLOSE)
                    .setBody(tvMsg)
                    .setFooter(footer)
                    .show();
            if (dlg == null) return;

            btnOpen.setOnClickListener(v -> {
                dlg.dismiss();
                openCutAudio(finalOut);
            });
            btnShare.setOnClickListener(v -> {
                dlg.dismiss();
                shareAudioFile(finalOut);
            });
        });
    }

    private void openCutAudio(File file) {
        try {
            Intent viewIntent = new Intent(this, BuiltInViewerActivity.class);
            viewIntent.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, file.getAbsolutePath());
            startActivity(viewIntent);
        } catch (Throwable t) {
            AppLogger.error(AudioCutterActivity.this, "AudioCutter", "openCutAudio failed", t);
        }
    }

    private void shareAudioFile(File file) {
        try {
            Uri uri = ShareUriHelper.getUriForAllowedFile(this, file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("audio/*");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.cutter_share_output)));
        } catch (IllegalArgumentException scopeEx) {
            ShareUriHelper.notifyShareUnavailable(this);
        } catch (Throwable e) {
            AppLogger.error(AudioCutterActivity.this, "AudioCutter", "shareAudioFile failed", e);
            Toast.makeText(this, R.string.cutter_err_share_first, Toast.LENGTH_SHORT).show();
        }
    }

    private void releaseMediaPlayer() {
        uiHandler.removeCallbacks(playheadTicker);
        mediaPlayerPrepared = false;
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Throwable ignored) {}
            try { mediaPlayer.release(); } catch (Throwable ignored) {}
            mediaPlayer = null;
        }
        syncPlayButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        StoragePermissionHelper.onActivityResumed(this, rootContainer, 1, null);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        StoragePermissionHelper.onRequestPermissionsResult(this, rootContainer, 1, requestCode, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(playheadTicker);
        playingSelection = false;
        if (mediaPlayer != null && mediaPlayerPrepared) {
            try {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                }
            } catch (Throwable ignored) {
            }
        }
        syncPlayButton();
    }

    private void cleanupTempCacheCopy() {
        MediaUriCopyHelper.deleteQuietly(tempCopiedCacheFile);
        tempCopiedCacheFile = null;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        if (currentLoadTask != null) currentLoadTask.cancel(true);
        if (currentWaveTask != null) currentWaveTask.cancel(true);
        releaseMediaPlayer();
        cleanupTempCacheCopy();
        loadExecutor.shutdownNow();
        waveExecutor.shutdownNow();
        cutExecutor.shutdownNow();
    }
}
