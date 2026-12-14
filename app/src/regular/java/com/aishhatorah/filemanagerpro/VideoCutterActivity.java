package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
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
import android.util.SparseIntArray;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ExtractorsFactory;

import java.io.Closeable;
import java.io.File;
import java.nio.file.Files;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

public class VideoCutterActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_PATH = "extra_initial_path";
    private static final int REQ_PICK_VIDEO = 3001;
    private static final int FILMSTRIP_FRAMES = 9;
    private static final int INITIAL_MUX_BUFFER_BYTES = 2 * 1024 * 1024;
    private static final int MAX_MUX_BUFFER_BYTES = 16 * 1024 * 1024;

    private final ExecutorService loadExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService thumbExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService cutExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private Future<?> currentLoadTask = null;
    private Future<?> currentThumbTask = null;

    private Uri selectedVideoUri = null;
    private File resolvedSourceFile = null;
    private File tempCopiedCacheFile = null;
    private String resolvedDisplayName = "";
    private long sourceSizeBytes = 0L;
    private boolean isMtsOrTsSource = false;

    private File lastCutVideoFile = null;
    private long durationMs = 0L;
    private long startMs = 0L;
    private long endMs = 0L;
    private boolean playingSelection = false;
    private boolean preciseMode = false;

    private TextureView previewTextureView;
    private ImageButton btnPreviewToggle;
    private TextView tvPreviewOverlay;
    private Surface previewSurface;
    private ExoPlayer previewPlayer;
    private VlcMtsPlayerHelper vlcPreviewPlayer;
    private boolean previewAudioDisabled = false;
    private int previewVideoWidth = 0;
    private int previewVideoHeight = 0;
    private float previewPixelRatio = 1.0f;
    private long lastPreviewSeekMs = 0L;

    private TextView tvSelectedVideo;
    private LinearLayout loadingStrip;
    private ProgressBar loadingProgressBar;
    private TextView tvLoadingStatus;
    private LinearLayout errorCard;
    private TextView tvErrorText;

    private RangeWaveformTrimView rangeTrimView;
    private Button btnStartChip;
    private Button btnEndChip;
    private TextView tvClipDuration;
    private ImageButton btnPlaySelection;

    private Button btnModeFast;
    private Button btnModePrecise;
    private TextView tvCompressionEstimate;
    private VideoCompressor.QualityPreset selectedPreset = VideoCompressor.QualityPreset.ORIGINAL;
    private final Button[] presetButtons = new Button[4];

    private LinearLayout rootContainer;
    private ImageButton btnProEditorHeader;
    private Button btnCutSave;
    private Button btnShareCutVideo;

    private final Runnable playheadTicker = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (vlcPreviewPlayer != null) {
                long pos = Math.max(0L, vlcPreviewPlayer.getCurrentPositionMs());
                if (rangeTrimView != null) {
                    rangeTrimView.setPlayheadMs(pos);
                }
                if (playingSelection && endMs > startMs && pos >= endMs) {
                    try {
                        vlcPreviewPlayer.pause();
                        vlcPreviewPlayer.seekTo((int) Math.min(Integer.MAX_VALUE, Math.max(0L, startMs)));
                    } catch (Throwable ignored) {
                    }
                    playingSelection = false;
                    if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                    syncPlayButtons();
                    return;
                }
                if (vlcPreviewPlayer.isPlaying()) {
                    uiHandler.postDelayed(this, 60L);
                }
            } else if (previewPlayer != null) {
                long pos = Math.max(0L, previewPlayer.getCurrentPosition());
                if (rangeTrimView != null) {
                    rangeTrimView.setPlayheadMs(pos);
                }
                if (playingSelection && endMs > startMs && pos >= endMs) {
                    try {
                        previewPlayer.pause();
                        previewPlayer.seekTo(startMs);
                    } catch (Throwable ignored) {
                    }
                    playingSelection = false;
                    if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                    syncPlayButtons();
                    return;
                }
                if (previewPlayer.isPlaying()) {
                    uiHandler.postDelayed(this, 60L);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (BuildConfig.KOSHER) {
            Toast.makeText(this, R.string.kosher_video_blocked_msg, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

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
        tvTitle.setText(getString(R.string.cutter_video_title));
        tvTitle.setTextSize(ThemeHelper.spScaled(this, compactLand ? 15.5f : 17f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(textPrimary);
        ThemeHelper.applySmartRtlText(tvTitle);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpTitle.setMarginStart(ThemeHelper.dpScaled(this, 6));
        topBar.addView(tvTitle, lpTitle);

        btnProEditorHeader = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_filters, accent, getString(R.string.cutter_pro_editor_btn),
                36, 7, v -> {
                    if (resolvedSourceFile != null && resolvedSourceFile.exists()) {
                        Intent ei = new Intent(this, ProVideoEditorActivity.class);
                        ei.putExtra(ProVideoEditorActivity.EXTRA_VIDEO_PATH, resolvedSourceFile.getAbsolutePath());
                        startActivity(ei);
                    } else {
                        Toast.makeText(this, R.string.cutter_err_pro_editor_need_file, Toast.LENGTH_SHORT).show();
                    }
                });
        btnProEditorHeader.setAlpha(0.45f);
        topBar.addView(btnProEditorHeader);

        ImageButton btnHeaderPick = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_video, accent, getString(R.string.cutter_pick_video),
                36, 7, v -> openVideoPicker());
        topBar.addView(btnHeaderPick);

        root.addView(topBar);

        // בניית כרטיס תצוגה + ציר זמן + כוונון עדין
        LinearLayout previewStageCard = buildPreviewAndTimelineCard(theme, textPrimary, textSecondary, accent, dark, compactLand, smallScr, d);
        LinearLayout optionsCard = buildOptionsAndActionCard(theme, textPrimary, textSecondary, accent, dark, compactLand, smallScr, d);

        int outerPad = Math.round((compactLand ? 8 : (smallScr ? 10 : 14)) * d);

        if (compactLand) {
            LinearLayout landSplit = new LinearLayout(this);
            landSplit.setOrientation(LinearLayout.HORIZONTAL);
            landSplit.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            landSplit.setPadding(outerPad, Math.round(6 * d), outerPad, Math.round(6 * d));

            ScrollView leftScroll = new ScrollView(this);
            leftScroll.setFillViewport(true);
            leftScroll.addView(previewStageCard);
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

            body.addView(previewStageCard);
            LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            optLp.topMargin = Math.round(10 * d);
            body.addView(optionsCard, optLp);

            scroll.addView(scrollHost);
            root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        // פס פעולות תחתון קבוע
        root.addView(buildFixedBottomBar(theme, compactLand, d));
        setContentView(root);

        refreshModeAndPresetStyles(theme);
        syncActionButtonsEnabled();

        String initialPath = getIntent().getStringExtra(EXTRA_INITIAL_PATH);
        if (initialPath != null && !initialPath.isEmpty()) {
            File initialFile = new File(initialPath);
            if (initialFile.exists()) {
                selectedVideoUri = Uri.fromFile(initialFile);
                loadSelectedVideo(selectedVideoUri, initialFile.getName(), initialFile);
            }
        }
    }

    private LinearLayout buildPreviewAndTimelineCard(
            int theme, int textPrimary, int textSecondary, int accent, boolean dark,
            boolean compactLand, boolean smallScr, float d) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int cPad = Math.round((compactLand ? 10 : (smallScr ? 12 : 14)) * d);
        card.setPadding(cPad, cPad, cPad, cPad);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, false, false));

        tvSelectedVideo = new TextView(this);
        tvSelectedVideo.setText(ThemeHelper.formatBidiRtlText(getString(R.string.cutter_video_hint)));
        tvSelectedVideo.setTextColor(textPrimary);
        tvSelectedVideo.setTextSize(ThemeHelper.spScaled(this, compactLand ? 13.5f : 14.5f));
        tvSelectedVideo.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvSelectedVideo);
        card.addView(tvSelectedVideo);

        // סרגל טעינה מובנה
        loadingStrip = new LinearLayout(this);
        loadingStrip.setOrientation(LinearLayout.VERTICAL);
        loadingStrip.setVisibility(View.GONE);
        loadingStrip.setPadding(0, Math.round(6 * d), 0, Math.round(4 * d));
        tvLoadingStatus = new TextView(this);
        tvLoadingStatus.setTextColor(accent);
        tvLoadingStatus.setTextSize(ThemeHelper.spScaled(this, 12f));
        ThemeHelper.applySmartRtlText(tvLoadingStatus);
        loadingStrip.addView(tvLoadingStatus);
        loadingProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadingProgressBar.setMax(100);
        ThemeHelper.styleHorizontalProgressBar(loadingProgressBar, accent);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(6 * d));
        pbLp.topMargin = Math.round(4 * d);
        loadingStrip.addView(loadingProgressBar, pbLp);
        card.addView(loadingStrip);

        // כרטיס שגיאה עם פעולה ברורה (במקום מסך תקוע/כבוי)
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
            if (selectedVideoUri != null) {
                loadSelectedVideo(selectedVideoUri, resolvedDisplayName, resolvedSourceFile);
            }
        });
        Button btnPickErr = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_pick_another), theme, true, false);
        btnPickErr.setOnClickListener(v -> openVideoPicker());
        LinearLayout.LayoutParams ep1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ep1.setMarginEnd(Math.round(8 * d));
        errBtns.addView(btnRetry, ep1);
        errBtns.addView(btnPickErr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        errorCard.addView(errBtns);
        card.addView(errorCard, errLp);

        // מסגרת תצוגה מקדימה
        FrameLayout previewBox = new FrameLayout(this);
        GradientDrawable previewFrameBg = new GradientDrawable();
        previewFrameBg.setCornerRadius(14f * d);
        previewFrameBg.setColor(Color.BLACK);
        previewBox.setBackground(previewFrameBg);
        previewBox.setClipToOutline(true);

        previewTextureView = new TextureView(this);
        previewTextureView.setOpaque(true);
        previewBox.addView(previewTextureView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        tvPreviewOverlay = new TextView(this);
        tvPreviewOverlay.setTextColor(Color.WHITE);
        tvPreviewOverlay.setTextSize(ThemeHelper.spScaled(this, 12f));
        tvPreviewOverlay.setGravity(Gravity.CENTER);
        tvPreviewOverlay.setBackgroundColor(Color.argb(175, 10, 15, 28));
        tvPreviewOverlay.setPadding(Math.round(14 * d), Math.round(10 * d), Math.round(14 * d), Math.round(10 * d));
        tvPreviewOverlay.setVisibility(View.GONE);
        previewBox.addView(tvPreviewOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        btnPreviewToggle = new ImageButton(this);
        btnPreviewToggle.setImageResource(R.drawable.ic_play);
        btnPreviewToggle.setColorFilter(Color.WHITE);
        btnPreviewToggle.setContentDescription(getString(R.string.cutter_play_preview));
        GradientDrawable toggleBg = new GradientDrawable();
        toggleBg.setShape(GradientDrawable.OVAL);
        toggleBg.setColor(Color.argb(165, 10, 15, 28));
        toggleBg.setStroke(Math.max(1, Math.round(1f * d)), Color.argb(110, 255, 255, 255));
        btnPreviewToggle.setBackground(toggleBg);
        int toggleSize = ThemeHelper.dpScaled(this, 48);
        int togglePad = ThemeHelper.dpScaled(this, 13);
        btnPreviewToggle.setPadding(togglePad, togglePad, togglePad, togglePad);
        btnPreviewToggle.setVisibility(View.GONE);
        FrameLayout.LayoutParams toggleLp = new FrameLayout.LayoutParams(
                toggleSize, toggleSize, Gravity.BOTTOM | Gravity.START);
        toggleLp.setMargins(Math.round(8 * d), 0, Math.round(8 * d), Math.round(8 * d));
        btnPreviewToggle.setOnClickListener(v -> togglePlayPause(false));
        previewBox.addView(btnPreviewToggle, toggleLp);

        previewTextureView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int nw = right - left;
            int nh = bottom - top;
            if (nw != (oldRight - oldLeft) || nh != (oldBottom - oldTop)) {
                if (vlcPreviewPlayer != null && nw > 0 && nh > 0) {
                    vlcPreviewPlayer.updateWindowSize(nw, nh);
                }
                updatePreviewTransform();
            }
        });
        previewTextureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                previewSurface = new Surface(surface);
                if (vlcPreviewPlayer != null) {
                    vlcPreviewPlayer.attachSurfaceTexture(surface, previewSurface, width, height);
                    updatePreviewTransform();
                } else if (previewPlayer != null) {
                    previewPlayer.setVideoSurface(previewSurface);
                } else if (selectedVideoUri != null) {
                    startPreviewExoPlayer(false);
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                if (vlcPreviewPlayer != null && width > 0 && height > 0) {
                    vlcPreviewPlayer.updateWindowSize(width, height);
                }
                updatePreviewTransform();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                if (vlcPreviewPlayer != null) {
                    vlcPreviewPlayer.detachSurface();
                }
                if (previewPlayer != null) {
                    previewPlayer.setVideoSurface(null);
                }
                previewSurface = null;
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                if (vlcPreviewPlayer != null) {
                    vlcPreviewPlayer.notifyExternalFrameRendered();
                }
            }
        });

        int previewH = Math.round((compactLand ? 132 : (smallScr ? 156 : 188)) * d);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, previewH);
        vLp.topMargin = Math.round(8 * d);
        card.addView(previewBox, vLp);

        // שורת זמני התחלה / משך קטע / סיום (צ'יפים ניתנים ללחיצה + עריכה)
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

        // ציר זמן Filmstrip + ידיות
        rangeTrimView = new RangeWaveformTrimView(this);
        rangeTrimView.setAccentColor(accent);
        rangeTrimView.setTrackSurfaceColors(
                dark ? Color.parseColor("#11192A") : Color.parseColor("#D6E0EB"),
                dark ? Color.parseColor("#64748B") : Color.parseColor("#64748B"));
        rangeTrimView.setFilmstripMode(true);
        rangeTrimView.setEnabled(false);
        rangeTrimView.setOnRangeChangedListener((s, e, movingStart) -> {
            startMs = s;
            endMs = e;
            playingSelection = false;
            if (vlcPreviewPlayer != null || previewPlayer != null) {
                long now = System.currentTimeMillis();
                if (now - lastPreviewSeekMs >= 160L) {
                    lastPreviewSeekMs = now;
                    try {
                        long target = movingStart ? startMs : endMs;
                        if (vlcPreviewPlayer != null) {
                            vlcPreviewPlayer.seekTo((int) Math.min(Integer.MAX_VALUE, Math.max(0L, target)));
                        } else {
                            previewPlayer.seekTo(target);
                        }
                        rangeTrimView.setPlayheadMs(target);
                    } catch (Throwable ignored) {
                    }
                }
            }
            updateRangeUi();
            updateCompressionEstimateLabel();
        });
        card.addView(rangeTrimView);

        // כפתורי כוונון עדין ±100ms + נגן את הנבחר
        LinearLayout nudgeRow = new LinearLayout(this);
        nudgeRow.setOrientation(LinearLayout.HORIZONTAL);
        nudgeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        nudgeRow.setGravity(Gravity.CENTER_VERTICAL);
        nudgeRow.setPadding(0, Math.round(6 * d), 0, 0);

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
        btnPlaySelection.setOnClickListener(v -> togglePlayPause(true));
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

    private LinearLayout buildOptionsAndActionCard(
            int theme, int textPrimary, int textSecondary, int accent, boolean dark,
            boolean compactLand, boolean smallScr, float d) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int cPad = Math.round((compactLand ? 10 : (smallScr ? 12 : 14)) * d);
        card.setPadding(cPad, cPad, cPad, cPad);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, false, false));

        Button btnPick = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_pick_video), theme, false, false);
        btnPick.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnPick.setOnClickListener(v -> openVideoPicker());
        card.addView(btnPick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvModeHdr = new TextView(this);
        tvModeHdr.setText(getString(R.string.cutter_mode_header));
        tvModeHdr.setTextColor(textPrimary);
        tvModeHdr.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvModeHdr.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvModeHdr);
        tvModeHdr.setPadding(0, Math.round(12 * d), 0, Math.round(6 * d));
        card.addView(tvModeHdr);

        btnModeFast = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_mode_fast_keyframe), theme, !preciseMode, false);
        btnModeFast.setTextSize(ThemeHelper.spScaled(this, 12f));
        btnModeFast.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnModeFast.setOnClickListener(v -> {
            preciseMode = false;
            selectedPreset = VideoCompressor.QualityPreset.ORIGINAL;
            refreshModeAndPresetStyles(theme);
            updateCompressionEstimateLabel();
        });
        card.addView(btnModeFast, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnModePrecise = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_mode_precise_reencode), theme, preciseMode, false);
        btnModePrecise.setTextSize(ThemeHelper.spScaled(this, 12f));
        btnModePrecise.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = Math.round(6 * d);
        btnModePrecise.setOnClickListener(v -> {
            preciseMode = true;
            refreshModeAndPresetStyles(theme);
            updateCompressionEstimateLabel();
        });
        card.addView(btnModePrecise, pLp);

        TextView tvCompressHeader = new TextView(this);
        tvCompressHeader.setText(getString(R.string.cutter_video_quality_header));
        tvCompressHeader.setTextColor(textPrimary);
        tvCompressHeader.setTextSize(ThemeHelper.spScaled(this, 13f));
        tvCompressHeader.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvCompressHeader);
        tvCompressHeader.setPadding(0, Math.round(12 * d), 0, Math.round(6 * d));
        card.addView(tvCompressHeader);

        HorizontalScrollView presetScroll = new HorizontalScrollView(this);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        VideoCompressor.QualityPreset[] presets = VideoCompressor.QualityPreset.values();
        for (int i = 0; i < presets.length; i++) {
            final VideoCompressor.QualityPreset preset = presets[i];
            Button chip = ThemedDialogHelper.createThemedButton(this, preset.labelHe, theme, preset == selectedPreset, false);
            chip.setTextSize(ThemeHelper.spScaled(this, 12f));
            chip.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
            chip.setPadding(Math.round(14 * d), Math.round(8 * d), Math.round(14 * d), Math.round(8 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(Math.round(8 * d));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                selectedPreset = preset;
                if (preset != VideoCompressor.QualityPreset.ORIGINAL) {
                    preciseMode = true;
                }
                refreshModeAndPresetStyles(theme);
                updateCompressionEstimateLabel();
            });
            presetButtons[i] = chip;
            presetRow.addView(chip);
        }
        presetScroll.addView(presetRow);
        card.addView(presetScroll);

        tvCompressionEstimate = new TextView(this);
        tvCompressionEstimate.setText(getString(R.string.cutter_estimate_empty));
        tvCompressionEstimate.setTextColor(accent);
        tvCompressionEstimate.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvCompressionEstimate.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvCompressionEstimate);
        tvCompressionEstimate.setPadding(0, Math.round(10 * d), 0, Math.round(2 * d));
        card.addView(tvCompressionEstimate);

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
        btnCutSave.setOnClickListener(v -> executeVideoCut());

        btnShareCutVideo = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_share_output), theme, false, false);
        btnShareCutVideo.setMinimumHeight(ThemeHelper.dpScaled(this, 48));
        btnShareCutVideo.setOnClickListener(v -> {
            if (lastCutVideoFile != null && lastCutVideoFile.exists()) {
                shareVideoFile(lastCutVideoFile);
            } else {
                Toast.makeText(this, R.string.cutter_err_share_first, Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout.LayoutParams cutLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f);
        cutLp.setMarginEnd(Math.round(8 * d));
        bar.addView(btnCutSave, cutLp);
        bar.addView(btnShareCutVideo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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

    private void openVideoPicker() {
        CategoryMediaPickerDialog.show(
                this,
                FileBrowserActivity.MODE_VIDEOS,
                getString(R.string.cutter_pick_video),
                file -> {
                    if (file == null || !file.exists()) return;
                    selectedVideoUri = Uri.fromFile(file);
                    loadSelectedVideo(selectedVideoUri, file.getName(), file);
                },
                () -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("*/*");
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "video/*", "video/mp2ts", "video/mp2t", "application/octet-stream"
                    });
                    try {
                        startActivityForResult(pick, REQ_PICK_VIDEO);
                    } catch (ActivityNotFoundException anf) {
                        try {
                            Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                            fallback.setType("video/*");
                            startActivityForResult(fallback, REQ_PICK_VIDEO);
                        } catch (Throwable err) {
                            Toast.makeText(this, R.string.cutter_err_no_picker, Toast.LENGTH_SHORT).show();
                        }
                    }
                }
        );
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
        updateCompressionEstimateLabel();
        if (vlcPreviewPlayer != null || previewPlayer != null) {
            try {
                long target = isStart ? startMs : endMs;
                if (vlcPreviewPlayer != null) {
                    vlcPreviewPlayer.seekTo((int) Math.min(Integer.MAX_VALUE, Math.max(0L, target)));
                } else {
                    previewPlayer.seekTo(target);
                }
                rangeTrimView.setPlayheadMs(target);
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
            updateCompressionEstimateLabel();
            if (vlcPreviewPlayer != null || previewPlayer != null) {
                try {
                    long seekTo = editStart ? startMs : endMs;
                    if (vlcPreviewPlayer != null) {
                        vlcPreviewPlayer.seekTo((int) Math.min(Integer.MAX_VALUE, Math.max(0L, seekTo)));
                    } else {
                        previewPlayer.seekTo(seekTo);
                    }
                    rangeTrimView.setPlayheadMs(seekTo);
                } catch (Throwable ignored) {
                }
            }
            dlg.dismiss();
        });
    }

    private void togglePlayPause(boolean selectionMode) {
        if ((vlcPreviewPlayer == null && previewPlayer == null) || selectedVideoUri == null) return;
        try {
            if (vlcPreviewPlayer != null) {
                if (vlcPreviewPlayer.isPlaying()) {
                    vlcPreviewPlayer.pause();
                    playingSelection = false;
                    uiHandler.removeCallbacks(playheadTicker);
                } else {
                    playingSelection = selectionMode;
                    if (selectionMode) {
                        vlcPreviewPlayer.seekTo((int) Math.min(Integer.MAX_VALUE, Math.max(0L, startMs)));
                        if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                    }
                    vlcPreviewPlayer.play();
                    uiHandler.removeCallbacks(playheadTicker);
                    uiHandler.post(playheadTicker);
                }
            } else if (previewPlayer.isPlaying()) {
                previewPlayer.pause();
                playingSelection = false;
                uiHandler.removeCallbacks(playheadTicker);
            } else {
                playingSelection = selectionMode;
                if (selectionMode) {
                    previewPlayer.seekTo(startMs);
                    if (rangeTrimView != null) rangeTrimView.setPlayheadMs(startMs);
                } else if (previewPlayer.getPlaybackState() == Player.STATE_ENDED) {
                    previewPlayer.seekTo(startMs);
                }
                previewPlayer.play();
                uiHandler.removeCallbacks(playheadTicker);
                uiHandler.post(playheadTicker);
            }
            syncPlayButtons();
        } catch (Throwable t) {
            AppLogger.error(VideoCutterActivity.this, "VideoCutter", "togglePlayPause failed", t);
        }
    }

    private void syncPlayButtons() {
        boolean isPlaying = (vlcPreviewPlayer != null && vlcPreviewPlayer.isPlaying())
                || (previewPlayer != null && previewPlayer.isPlaying());
        if (btnPreviewToggle != null) {
            btnPreviewToggle.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        }
        if (btnPlaySelection != null) {
            boolean selPlaying = isPlaying && playingSelection;
            btnPlaySelection.setImageResource(selPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
            btnPlaySelection.setContentDescription(getString(selPlaying
                    ? R.string.cutter_stop_selection
                    : R.string.cutter_play_selection));
        }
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

    private void refreshModeAndPresetStyles(int theme) {
        if (btnModeFast != null) {
            Button styled = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_mode_fast_keyframe), theme, !preciseMode, false);
            btnModeFast.setBackground(styled.getBackground());
            btnModeFast.setTextColor(styled.getTextColors());
        }
        if (btnModePrecise != null) {
            Button styled = ThemedDialogHelper.createThemedButton(this, getString(R.string.cutter_mode_precise_reencode), theme, preciseMode, false);
            btnModePrecise.setBackground(styled.getBackground());
            btnModePrecise.setTextColor(styled.getTextColors());
        }
        VideoCompressor.QualityPreset[] presets = VideoCompressor.QualityPreset.values();
        for (int i = 0; i < presets.length; i++) {
            Button chip = presetButtons[i];
            if (chip == null) continue;
            Button styled = ThemedDialogHelper.createThemedButton(
                    this, presets[i].labelHe, theme, presets[i] == selectedPreset, false);
            chip.setBackground(styled.getBackground());
            chip.setTextColor(styled.getTextColors());
        }
    }

    private void updateCompressionEstimateLabel() {
        if (tvCompressionEstimate == null) return;
        if (durationMs <= 0L) {
            tvCompressionEstimate.setText(getString(R.string.cutter_estimate_empty));
            return;
        }
        long origBytes = sourceSizeBytes > 0L ? sourceSizeBytes
                : (resolvedSourceFile != null && resolvedSourceFile.exists() ? resolvedSourceFile.length() : 0L);
        long clipMs = Math.max(500L, endMs - startMs);
        long estBytes;
        if (!preciseMode && selectedPreset == VideoCompressor.QualityPreset.ORIGINAL) {
            estBytes = MediaTrimPlanner.estimateOutputBytes(clipMs, durationMs, origBytes, 0, true);
            tvCompressionEstimate.setText(ThemeHelper.formatBidiRtlText(
                    getString(R.string.cutter_estimate_fast,
                            StorageUtils.formatSize(estBytes),
                            StorageUtils.formatSize(origBytes))));
        } else if (selectedPreset == VideoCompressor.QualityPreset.ORIGINAL) {
            estBytes = MediaTrimPlanner.estimateOutputBytes(clipMs, durationMs, origBytes, 0, true);
            int savedPct = origBytes > 0 ? Math.max(0, (int) Math.round(((origBytes - estBytes) * 100.0) / origBytes)) : 0;
            tvCompressionEstimate.setText(ThemeHelper.formatBidiRtlText(
                    getString(R.string.cutter_estimate_precise,
                            StorageUtils.formatSize(estBytes),
                            StorageUtils.formatSize(origBytes),
                            savedPct)));
        } else {
            estBytes = VideoCompressor.estimateCompressedBytes(
                    clipMs, selectedPreset, origBytes, durationMs, false, 1.0f);
            int savedPct = origBytes > 0
                    ? Math.max(0, (int) Math.round(((origBytes - estBytes) * 100.0) / origBytes))
                    : 0;
            tvCompressionEstimate.setText(ThemeHelper.formatBidiRtlText(
                    getString(R.string.cutter_estimate_precise,
                            StorageUtils.formatSize(estBytes),
                            StorageUtils.formatSize(origBytes),
                            savedPct)));
        }
    }

    private void syncActionButtonsEnabled() {
        boolean ready = selectedVideoUri != null && durationMs > 0L;
        if (rangeTrimView != null) rangeTrimView.setEnabled(ready);
        if (btnPlaySelection != null) {
            boolean hasPreview = previewPlayer != null || vlcPreviewPlayer != null;
            btnPlaySelection.setEnabled(ready && hasPreview);
            btnPlaySelection.setAlpha((ready && hasPreview) ? 1.0f : 0.55f);
        }
        if (btnCutSave != null) {
            btnCutSave.setEnabled(ready);
            btnCutSave.setAlpha(ready ? 1.0f : 0.55f);
        }
        boolean canShare = lastCutVideoFile != null && lastCutVideoFile.exists();
        if (btnShareCutVideo != null) {
            btnShareCutVideo.setEnabled(canShare);
            btnShareCutVideo.setAlpha(canShare ? 1.0f : 0.55f);
        }
        boolean canPro = resolvedSourceFile != null && resolvedSourceFile.exists();
        if (btnProEditorHeader != null) {
            btnProEditorHeader.setEnabled(canPro);
            btnProEditorHeader.setAlpha(canPro ? 1.0f : 0.45f);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            selectedVideoUri = data.getData();
            String name = queryDisplayName(selectedVideoUri);
            File directFile = "file".equalsIgnoreCase(selectedVideoUri.getScheme()) && selectedVideoUri.getPath() != null
                    ? new File(selectedVideoUri.getPath()) : null;
            loadSelectedVideo(selectedVideoUri, name, directFile);
        }
    }

    private String queryDisplayName(Uri uri) {
        if (uri == null) return "video";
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
        return last != null ? last : "video";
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

    private static long getAvailableBytes(File dir) {
        if (dir == null) return -1L;
        try {
            File target = dir.exists() ? dir : dir.getParentFile();
            if (target == null) return -1L;
            StatFs sf = new StatFs(target.getAbsolutePath());
            return sf.getAvailableBytes();
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private void loadSelectedVideo(Uri uri, String displayName, @Nullable File directFile) {
        if (uri == null) return;
        final int gen = loadGeneration.incrementAndGet();
        if (currentLoadTask != null) {
            currentLoadTask.cancel(true);
            currentLoadTask = null;
        }
        if (currentThumbTask != null) {
            currentThumbTask.cancel(true);
            currentThumbTask = null;
        }
        uiHandler.removeCallbacks(playheadTicker);
        releasePreviewPlayer();
        cleanupTempCacheCopy();

        resolvedDisplayName = (displayName != null && !displayName.trim().isEmpty()) ? displayName : "video.mp4";
        resolvedSourceFile = directFile;
        durationMs = 0L;
        startMs = 0L;
        endMs = 0L;
        playingSelection = false;
        previewAudioDisabled = false;
        sourceSizeBytes = 0L;

        if (rangeTrimView != null) {
            rangeTrimView.setFilmstripThumbnails(null);
            rangeTrimView.setPlayheadMs(-1L);
        }
        if (tvPreviewOverlay != null) tvPreviewOverlay.setVisibility(View.GONE);
        if (btnPreviewToggle != null) btnPreviewToggle.setVisibility(View.GONE);
        if (errorCard != null) errorCard.setVisibility(View.GONE);

        isMtsOrTsSource = MpegTsNormalizer.isLikelyMpegTsName(resolvedDisplayName)
                || (directFile != null && MpegTsNormalizer.detectTsLayoutCached(directFile).packetStride > 0);

        tvSelectedVideo.setText(ThemeHelper.formatBidiRtlText(
                getString(R.string.cutter_loading_media, resolvedDisplayName)));
        if (loadingStrip != null) {
            loadingStrip.setVisibility(View.VISIBLE);
            loadingProgressBar.setIndeterminate(true);
            tvLoadingStatus.setText(getString(R.string.cutter_loading_media, resolvedDisplayName));
        }
        syncActionButtonsEnabled();

        currentLoadTask = loadExecutor.submit(() -> {
            try {
                long estSize = queryUriSizeBytes(uri, directFile);
                File usableFile = directFile;
                boolean needsCacheCopyForMts = (usableFile == null && "content".equalsIgnoreCase(uri.getScheme()) && isMtsOrTsSource);
                if (needsCacheCopyForMts) {
                    long freeCache = getAvailableBytes(getCacheDir());
                    if (!MediaTrimPlanner.hasEnoughStorage(freeCache, estSize, MediaTrimPlanner.DEFAULT_SAFETY_MARGIN_BYTES)) {
                        runOnUiThread(() -> showLoadError(gen, getString(R.string.cutter_err_no_space)));
                        return;
                    }
                    MediaUriCopyHelper.sweepStaleCacheFiles(getCacheDir());
                    String ext = resolvedDisplayName.contains(".")
                            ? resolvedDisplayName.substring(resolvedDisplayName.lastIndexOf('.'))
                            : ".mts";
                    if (ext.length() > 10 || ext.contains("/")) ext = ".mts";
                    File cached = new File(getCacheDir(), MediaUriCopyHelper.CACHE_PREFIX + System.currentTimeMillis() + ext);
                    final long[] uiLastTs = new long[]{0L};
                    MediaUriCopyHelper.copyUriAtomically(
                            VideoCutterActivity.this,
                            uri,
                            cached,
                            estSize,
                            () -> gen != loadGeneration.get() || Thread.currentThread().isInterrupted(),
                            (copied, total) -> {
                                if (total <= 0L) return;
                                long now = System.currentTimeMillis();
                                if (now - uiLastTs[0] < 90L) return;
                                uiLastTs[0] = now;
                                int pct = (int) Math.min(99L, (copied * 100L) / total);
                                runOnUiThread(() -> {
                                    if (gen == loadGeneration.get() && loadingStrip != null && !isFinishing() && !isDestroyed()) {
                                        loadingProgressBar.setIndeterminate(false);
                                        loadingProgressBar.setProgress(pct);
                                        tvLoadingStatus.setText(getString(R.string.cutter_copying_media, resolvedDisplayName, pct));
                                    }
                                });
                            });
                    if (cached.exists() && cached.length() > 0L) {
                        tempCopiedCacheFile = cached;
                        usableFile = cached;
                        estSize = cached.length();
                    }
                }

                if (gen != loadGeneration.get() || Thread.currentThread().isInterrupted()) return;

                final boolean mtsFlag = isMtsOrTsSource
                        || (usableFile != null && MpegTsNormalizer.detectTsLayoutCached(usableFile).packetStride > 0);
                long resolvedDur = extractDurationMsSafe(uri, usableFile, mtsFlag);

                final long finalDur = resolvedDur;
                final long finalSize = estSize;
                final File finalUsable = usableFile;
                runOnUiThread(() -> {
                    if (gen != loadGeneration.get() || isFinishing() || isDestroyed()) return;
                    if (loadingStrip != null) loadingStrip.setVisibility(View.GONE);
                    resolvedSourceFile = finalUsable;
                    sourceSizeBytes = finalSize;
                    isMtsOrTsSource = mtsFlag;
                    if (finalUsable != null) {
                        selectedVideoUri = Uri.fromFile(finalUsable);
                    }
                    if (finalDur > 0L) {
                        applyLoadedDuration(finalDur);
                    } else {
                        tvSelectedVideo.setText(ThemeHelper.formatBidiRtlText(
                                getString(R.string.cutter_loading_media, resolvedDisplayName)));
                    }
                    startPreviewExoPlayer(false);
                    if (finalDur > 0L) {
                        loadFilmstripThumbnailsAsync(gen, uri, finalUsable, finalDur, mtsFlag);
                    }
                });
            } catch (Throwable e) {
                AppLogger.error(VideoCutterActivity.this, "VideoCutter", "loadSelectedVideo error", e);
                runOnUiThread(() -> showLoadError(gen, getString(R.string.cutter_err_load_duration)));
            }
        });
    }

    private long extractDurationMsSafe(Uri uri, @Nullable File usableFile, boolean mtsFlag) {
        long resolvedDur = 0L;
        if (usableFile != null) {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            Closeable tsDs = null;
            try {
                tsDs = MpegTsNormalizer.setMediaMetadataRetrieverSource(mmr, usableFile);
                String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (dur != null) resolvedDur = Long.parseLong(dur.trim());
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
                if (tsDs != null) try { tsDs.close(); } catch (Throwable ignored) {}
            }
            if (resolvedDur <= 0L && mtsFlag) {
                resolvedDur = MpegTsNormalizer.extractTsDurationMs(usableFile);
            }
        } else if (uri != null) {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
                if (pfd != null) {
                    mmr.setDataSource(pfd.getFileDescriptor());
                } else {
                    mmr.setDataSource(this, uri);
                }
                String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (dur != null) resolvedDur = Long.parseLong(dur.trim());
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
        }
        return Math.max(0L, resolvedDur);
    }

    private void loadFilmstripThumbnailsAsync(int gen, Uri uri, @Nullable File usableFile, long durMs, boolean mtsFlag) {
        if (durMs <= 0L || mtsFlag) return;
        currentThumbTask = thumbExecutor.submit(() -> {
            List<Bitmap> thumbs = new ArrayList<>();
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            ParcelFileDescriptor pfd = null;
            try {
                if (usableFile != null && usableFile.isFile()) {
                    mmr.setDataSource(usableFile.getAbsolutePath());
                } else if (uri != null) {
                    pfd = getContentResolver().openFileDescriptor(uri, "r");
                    if (pfd != null) {
                        mmr.setDataSource(pfd.getFileDescriptor());
                    } else {
                        mmr.setDataSource(this, uri);
                    }
                } else {
                    return;
                }
                for (int i = 0; i < FILMSTRIP_FRAMES; i++) {
                    if (gen != loadGeneration.get() || Thread.currentThread().isInterrupted()) return;
                    long timeUs = Math.round(((i + 0.5) / FILMSTRIP_FRAMES) * durMs * 1000.0);
                    Bitmap raw = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (raw != null) {
                        Bitmap scaled = Bitmap.createScaledBitmap(raw, 96, 72, true);
                        if (scaled != raw) raw.recycle();
                        thumbs.add(scaled);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
                if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
            }
            if (!thumbs.isEmpty()) {
                runOnUiThread(() -> {
                    if (gen == loadGeneration.get() && !isFinishing() && !isDestroyed() && rangeTrimView != null) {
                        rangeTrimView.setFilmstripThumbnails(thumbs);
                    }
                });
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
        tvSelectedVideo.setText(ThemeHelper.formatBidiRtlText(getString(R.string.cutter_no_video_selected)));
    }

    private void applyLoadedDuration(long durMs) {
        if (durMs > 0L) {
            durationMs = durMs;
            startMs = 0L;
            endMs = Math.max(MediaTrimPlanner.DEFAULT_MIN_SPAN_MS, durationMs);
            rangeTrimView.setDurationAndRange(durationMs, startMs, endMs);
            rangeTrimView.setPlayheadMs(startMs);
            updateRangeUi();
            if (errorCard != null) errorCard.setVisibility(View.GONE);
        }
        if (btnPreviewToggle != null) {
            btnPreviewToggle.setVisibility(View.VISIBLE);
        }
        tvSelectedVideo.setText(ThemeHelper.formatBidiRtlText(
                getString(R.string.cutter_selected_label, resolvedDisplayName)
                        + (isMtsOrTsSource ? " (MTS/TS)" : "")));
        updateCompressionEstimateLabel();
        syncActionButtonsEnabled();
        syncPlayButtons();
    }

    @OptIn(markerClass = UnstableApi.class)
    private void startPreviewExoPlayer(boolean disableAudioTrack) {
        if (!disableAudioTrack && isMtsOrTsSource && resolvedSourceFile != null && resolvedSourceFile.exists()) {
            startPreviewVlcPlayer();
            return;
        }
        startPreviewExoInternal(disableAudioTrack);
    }

    private void startPreviewVlcPlayer() {
        releasePreviewPlayer();
        if (resolvedSourceFile == null || !resolvedSourceFile.exists()) return;
        final int activeGen = loadGeneration.get();
        try {
            vlcPreviewPlayer = new VlcMtsPlayerHelper(this, new VlcMtsPlayerHelper.Callback() {
                @Override
                public void onPrepared(int durMs) {
                    if (vlcPreviewPlayer == null || activeGen != loadGeneration.get()
                            || isFinishing() || isDestroyed()) return;
                    if (tvPreviewOverlay != null) tvPreviewOverlay.setVisibility(View.GONE);
                    if (durMs > 0 && durationMs <= 0L) {
                        applyLoadedDuration(durMs);
                    } else if (btnPreviewToggle != null && durationMs > 0L) {
                        btnPreviewToggle.setVisibility(View.VISIBLE);
                    }
                    syncActionButtonsEnabled();
                    syncPlayButtons();
                }

                @Override
                public void onVideoSizeChanged(int width, int height, float pixelRatio) {
                    if (vlcPreviewPlayer == null || width <= 0 || height <= 0) return;
                    previewVideoWidth = width;
                    previewVideoHeight = height;
                    previewPixelRatio = pixelRatio > 0f ? pixelRatio : 1.0f;
                    updatePreviewTransform();
                }

                @Override
                public void onFirstFrameRendered() {
                    if (tvPreviewOverlay != null) tvPreviewOverlay.setVisibility(View.GONE);
                }

                @Override
                public void onPlayingChanged(boolean isPlaying) {
                    if (vlcPreviewPlayer == null || activeGen != loadGeneration.get()) return;
                    if (isPlaying) {
                        uiHandler.removeCallbacks(playheadTicker);
                        uiHandler.post(playheadTicker);
                    } else {
                        uiHandler.removeCallbacks(playheadTicker);
                    }
                    syncPlayButtons();
                }

                @Override
                public void onEndReached() {
                    playingSelection = false;
                    uiHandler.removeCallbacks(playheadTicker);
                    syncPlayButtons();
                }

                @Override
                public void onError() {
                    if (vlcPreviewPlayer != null && activeGen == loadGeneration.get()
                            && !isFinishing() && !isDestroyed()) {
                        startPreviewExoInternal(false);
                    }
                }
            });
            vlcPreviewPlayer.setLooping(true);
            MpegTsNormalizer.TsVideoInfo tsInfo = MpegTsNormalizer.probeTsVideoInfoCached(resolvedSourceFile);
            if (tsInfo != null && tsInfo.width > 0 && tsInfo.height > 0) {
                vlcPreviewPlayer.preApplyVideoGeometry(tsInfo.width, tsInfo.height, tsInfo.sar, tsInfo.interlaced);
                previewVideoWidth = tsInfo.width;
                previewVideoHeight = tsInfo.height;
                previewPixelRatio = tsInfo.sar > 0f ? tsInfo.sar : 1.0f;
            } else if (tsInfo != null && tsInfo.interlaced) {
                vlcPreviewPlayer.setStreamInterlacedHint(true);
            }
            if (previewSurface != null && previewTextureView != null) {
                vlcPreviewPlayer.attachSurfaceTexture(previewTextureView.getSurfaceTexture(),
                        previewSurface, previewTextureView.getWidth(), previewTextureView.getHeight());
                updatePreviewTransform();
            }
            vlcPreviewPlayer.load(resolvedSourceFile, true, false);
            syncPlayButtons();
        } catch (Throwable ignored) {
            startPreviewExoInternal(false);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void startPreviewExoInternal(boolean disableAudioTrack) {
        releasePreviewPlayer();
        if (selectedVideoUri == null) return;
        final int activeGen = loadGeneration.get();
        try {
            boolean useMtsWorkaround = isMtsOrTsSource && PrefsManager.isMtsWorkaroundEnabled(this);
            ExtractorsFactory extractorsFactory = useMtsWorkaround
                    ? SeekableTsExtractor.createExtractorsFactory(true, () -> {
                        if (durationMs > 0L) return durationMs;
                        if (resolvedSourceFile != null) {
                            long tsDur = MpegTsNormalizer.extractTsDurationMs(resolvedSourceFile);
                            if (tsDur > 0L) return tsDur;
                        }
                        return 0L;
                    })
                    : new DefaultExtractorsFactory();
            DataSource.Factory dataSourceFactory = useMtsWorkaround
                    ? new NormalizedTsExoDataSource.Factory(this)
                    : new DefaultDataSource.Factory(this);

            DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(
                    dataSourceFactory, extractorsFactory);

            DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this)
                    .setEnableDecoderFallback(true);

            previewPlayer = new ExoPlayer.Builder(this, renderersFactory)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .build();
            previewPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC);
            if (disableAudioTrack) {
                previewPlayer.setTrackSelectionParameters(
                        previewPlayer.getTrackSelectionParameters()
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                                .build());
            }
            if (previewSurface != null) {
                previewPlayer.setVideoSurface(previewSurface);
            }
            previewPlayer.addListener(new Player.Listener() {
                @Override
                public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        previewVideoWidth = videoSize.width;
                        previewVideoHeight = videoSize.height;
                        previewPixelRatio = videoSize.pixelWidthHeightRatio > 0f ? videoSize.pixelWidthHeightRatio : 1.0f;
                        updatePreviewTransform();
                    }
                }

                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    if (previewPlayer == null || activeGen != loadGeneration.get()) return;
                    if (playbackState == Player.STATE_READY) {
                        if (tvPreviewOverlay != null) tvPreviewOverlay.setVisibility(View.GONE);
                        long d = previewPlayer.getDuration();
                        if (d > 0L && d != C.TIME_UNSET && durationMs <= 0L) {
                            applyLoadedDuration(d);
                            loadFilmstripThumbnailsAsync(activeGen, selectedVideoUri, resolvedSourceFile, d, isMtsOrTsSource);
                        }
                        syncActionButtonsEnabled();
                    } else if (playbackState == Player.STATE_ENDED) {
                        playingSelection = false;
                        uiHandler.removeCallbacks(playheadTicker);
                    }
                    syncPlayButtons();
                }

                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (isPlaying) {
                        uiHandler.removeCallbacks(playheadTicker);
                        uiHandler.post(playheadTicker);
                    } else {
                        uiHandler.removeCallbacks(playheadTicker);
                    }
                    syncPlayButtons();
                }

                @Override
                public void onPlayerError(@NonNull PlaybackException error) {
                    AppLogger.error(VideoCutterActivity.this, "VideoCutter", "ExoPlayer preview error", error);
                    if (!previewAudioDisabled && isMtsOrTsSource) {
                        previewAudioDisabled = true;
                        startPreviewExoInternal(true);
                        return;
                    }
                    if (tvPreviewOverlay != null) {
                        tvPreviewOverlay.setText(ThemeHelper.formatBidiRtlText(
                                getString(R.string.cutter_preview_unavailable)));
                        tvPreviewOverlay.setVisibility(View.VISIBLE);
                    }
                    if (btnPreviewToggle != null) btnPreviewToggle.setVisibility(View.GONE);
                    if (durationMs <= 0L) {
                        showLoadError(activeGen, getString(R.string.cutter_err_load_duration));
                    } else {
                        syncActionButtonsEnabled();
                    }
                }
            });

            MediaItem.Builder item = new MediaItem.Builder().setUri(selectedVideoUri);
            if (isMtsOrTsSource) {
                item.setMimeType(MimeTypes.VIDEO_MP2T);
            }
            previewPlayer.setMediaItem(item.build());
            previewPlayer.prepare();
            syncPlayButtons();
        } catch (Throwable t) {
            AppLogger.error(VideoCutterActivity.this, "VideoCutter", "startPreviewExoPlayer failed", t);
            if (tvPreviewOverlay != null) {
                tvPreviewOverlay.setText(ThemeHelper.formatBidiRtlText(getString(R.string.cutter_preview_unavailable)));
                tvPreviewOverlay.setVisibility(View.VISIBLE);
            }
            if (durationMs <= 0L) {
                showLoadError(activeGen, getString(R.string.cutter_err_load_duration));
            }
        }
    }

    private void updatePreviewTransform() {
        if (previewTextureView == null) return;
        int vw = previewTextureView.getWidth();
        int vh = previewTextureView.getHeight();
        if (vw <= 0 || vh <= 0 || previewVideoWidth <= 0 || previewVideoHeight <= 0) return;
        float viewRatio = (float) vw / (float) vh;
        float videoRatio = (previewVideoWidth * previewPixelRatio) / (float) previewVideoHeight;
        float sx = videoRatio > viewRatio ? 1.0f : videoRatio / viewRatio;
        float sy = videoRatio > viewRatio ? viewRatio / videoRatio : 1.0f;
        Matrix m = new Matrix();
        m.setScale(sx, sy, vw * 0.5f, vh * 0.5f);
        previewTextureView.setTransform(m);
    }

    private void releasePreviewPlayer() {
        uiHandler.removeCallbacks(playheadTicker);
        if (vlcPreviewPlayer != null) {
            try { vlcPreviewPlayer.release(); } catch (Throwable ignored) {}
            vlcPreviewPlayer = null;
        }
        if (previewPlayer != null) {
            try { previewPlayer.release(); } catch (Throwable ignored) {}
            previewPlayer = null;
        }
    }

    private void executeVideoCut() {
        if (selectedVideoUri == null || endMs <= startMs) return;
        final VideoCompressor.QualityPreset preset = selectedPreset;
        final boolean compress = preciseMode || preset != VideoCompressor.QualityPreset.ORIGINAL;
        btnCutSave.setEnabled(false);
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this,
                getString(compress ? R.string.cutter_cut_compressing
                        : (isMtsOrTsSource ? R.string.cutter_cut_mts : R.string.cutter_cut_saving_video)),
                resolvedSourceFile != null ? resolvedSourceFile.getName() : getString(R.string.cutter_progress_preparing),
                true);

        final long startUs = startMs * 1000L;
        final long endUs = (durationMs > 0L && endMs >= durationMs - 250L) ? Long.MAX_VALUE : (endMs * 1000L);

        cutExecutor.execute(() -> {
            File moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
            if (!moviesDir.exists()) moviesDir.mkdirs();

            long neededOutBytes = MediaTrimPlanner.estimateOutputBytes(
                    endMs - startMs, durationMs, sourceSizeBytes, preset.targetBitrateBps, !compress);
            if (!MediaTrimPlanner.hasEnoughStorage(getAvailableBytes(moviesDir), neededOutBytes,
                    MediaTrimPlanner.DEFAULT_SAFETY_MARGIN_BYTES)) {
                progress.finish();
                runOnUiThread(() -> {
                    syncActionButtonsEnabled();
                    Toast.makeText(this, R.string.cutter_err_no_space, Toast.LENGTH_LONG).show();
                });
                return;
            }

            String prefix = compress ? (preset == VideoCompressor.QualityPreset.ORIGINAL ? "VideoExact_" : "VideoCompact_") : "VideoCut_";
            File outFile = new File(moviesDir, prefix + System.currentTimeMillis() + ".mp4");

            if (compress) {
                File tempSrcCopy = null;
                File tempRemuxMp4 = null;
                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                    File compressInput = resolvedSourceFile;
                    long compStartUs = startUs;
                    long compEndUs = endUs == Long.MAX_VALUE
                            ? Math.max(startUs + 500_000L, durationMs * 1000L)
                            : endUs;

                    if (compressInput == null || !compressInput.isFile()) {
                        progress.updateIndeterminate(outFile.getName(), getString(R.string.cutter_progress_preparing));
                        tempSrcCopy = new File(getCacheDir(), "cut_comp_src_" + System.currentTimeMillis() + ".mp4");
                        copyUriToFile(selectedVideoUri, tempSrcCopy);
                        compressInput = tempSrcCopy;
                    }

                    if (isMtsOrTsSource) {
                        tempRemuxMp4 = new File(getCacheDir(), "mts_pre_comp_" + System.currentTimeMillis() + ".mp4");
                        TsToMp4Remuxer.remuxToMp4(
                                compressInput,
                                tempRemuxMp4,
                                startUs,
                                endUs,
                                pct -> progress.updatePercent(outFile.getName(), pct / 2, getString(R.string.cutter_cut_mts))
                        );
                        compressInput = tempRemuxMp4;
                        compStartUs = 0L;
                        compEndUs = Math.max(500_000L, endMs - startMs) * 1000L;
                    }

                    VideoCompressor.compressVideo(
                            compressInput,
                            outFile,
                            compStartUs,
                            compEndUs,
                            0,
                            false,
                            1.0f,
                            preset,
                            true,
                            pct -> progress.updatePercent(outFile.getName(), Math.min(99, pct), preset.labelHe)
                    );
                    progress.updatePercent(outFile.getName(), 100, "");
                    progress.finish();
                    registerSavedVideo(outFile);

                    long newLen = outFile.length();
                    String sizeNote = sourceSizeBytes > 0L
                            ? ("\n" + StorageUtils.formatSize(newLen) + " / " + StorageUtils.formatSize(sourceSizeBytes))
                            : ("\n" + StorageUtils.formatSize(newLen));
                    showCutCompletionOnUi(outFile, getString(R.string.cutter_cut_success_video_msg, outFile.getName()) + sizeNote);
                } catch (Exception e) {
                    progress.finish();
                    deleteQuietlyLogged(outFile, "failed compressed output");
                    final boolean cancelled = OperationProgressHelper.isCancellationException(e);
                    AppLogger.error(VideoCutterActivity.this, "VideoCutter", "Precise/compress cut failed", e);
                    runOnUiThread(() -> {
                        syncActionButtonsEnabled();
                        Toast.makeText(this, cancelled ? R.string.cutter_cut_cancelled : R.string.cutter_err_cut_failed, Toast.LENGTH_LONG).show();
                    });
                } finally {
                    deleteQuietlyLogged(tempRemuxMp4, "temp remux");
                    deleteQuietlyLogged(tempSrcCopy, "temp src copy");
                }
                return;
            }

            if (isMtsOrTsSource && resolvedSourceFile != null && resolvedSourceFile.isFile()) {
                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                    TsToMp4Remuxer.RemuxResult res = TsToMp4Remuxer.remuxToMp4(
                            resolvedSourceFile,
                            outFile,
                            startUs,
                            endUs,
                            pct -> progress.updatePercent(outFile.getName(), Math.min(99, pct), getString(R.string.cutter_cut_mts))
                    );
                    progress.updatePercent(outFile.getName(), 100, "");
                    progress.finish();
                    registerSavedVideo(outFile);
                    String extraNote = res.droppedUnsupportedAudio
                            ? ("\n" + getString(R.string.cutter_err_audio_dropped_note))
                            : "";
                    showCutCompletionOnUi(outFile, getString(R.string.cutter_cut_success_video_msg, outFile.getName()) + extraNote);
                } catch (Exception e) {
                    progress.finish();
                    deleteQuietlyLogged(outFile, "failed MTS remux output");
                    final boolean cancelled = OperationProgressHelper.isCancellationException(e);
                    AppLogger.error(VideoCutterActivity.this, "VideoCutter", "MTS cut failed", e);
                    runOnUiThread(() -> {
                        syncActionButtonsEnabled();
                        Toast.makeText(this, cancelled ? R.string.cutter_cut_cancelled : R.string.cutter_err_cut_failed, Toast.LENGTH_LONG).show();
                    });
                }
                return;
            }

            MediaExtractor extractor = new MediaExtractor();
            MediaMuxer muxer = null;
            ParcelFileDescriptor srcPfd = null;
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                if (resolvedSourceFile != null && resolvedSourceFile.isFile()) {
                    extractor.setDataSource(resolvedSourceFile.getAbsolutePath());
                } else {
                    srcPfd = getContentResolver().openFileDescriptor(selectedVideoUri, "r");
                    if (srcPfd != null) {
                        extractor.setDataSource(srcPfd.getFileDescriptor());
                    } else {
                        extractor.setDataSource(this, selectedVideoUri, null);
                    }
                }

                int trackCount = extractor.getTrackCount();
                muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int rotationDeg = readVideoRotationDegrees(selectedVideoUri, resolvedSourceFile);
                if (rotationDeg != 0) {
                    muxer.setOrientationHint(rotationDeg);
                }

                SparseIntArray indexMap = new SparseIntArray(trackCount);
                int maxBufferSize = INITIAL_MUX_BUFFER_BYTES;
                int primaryVideoSrcTrack = -1;
                boolean droppedAudio = false;

                for (int i = 0; i < trackCount; i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    String mime = format.getString(MediaFormat.KEY_MIME);
                    if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) {
                        try {
                            extractor.selectTrack(i);
                            int dstIndex = muxer.addTrack(format);
                            indexMap.put(i, dstIndex);
                            if (primaryVideoSrcTrack < 0 && mime.startsWith("video/")) {
                                primaryVideoSrcTrack = i;
                            }
                            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                                maxBufferSize = Math.max(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                            }
                        } catch (Throwable trackErr) {
                            extractor.unselectTrack(i);
                            if (mime.startsWith("audio/")) {
                                droppedAudio = true;
                            }
                        }
                    }
                }

                if (indexMap.size() == 0) {
                    throw new IllegalStateException(getString(R.string.cutter_err_no_supported_tracks));
                }

                // תיקון Keyframe: דילוג ל-Keyframe הקודם ויישור PTS אחיד לכל הערוצים
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                muxer.start();

                ByteBuffer buffer = ByteBuffer.allocate(Math.min(MAX_MUX_BUFFER_BYTES, maxBufferSize));
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                long effectiveEndUs = endUs == Long.MAX_VALUE ? Math.max(startUs + 500_000L, durationMs * 1000L) : endUs;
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
                        } catch (IllegalArgumentException sizeOverflow) {
                            int nextCap = buffer.capacity() * 2;
                            if (nextCap > MAX_MUX_BUFFER_BYTES) {
                                throw sizeOverflow;
                            }
                            buffer = ByteBuffer.allocate(nextCap);
                        }
                    }
                    if (sampleSize < 0) break;

                    long sampleTime = extractor.getSampleTime();
                    if (sampleTime > endUs) break;

                    int trackIndex = extractor.getSampleTrackIndex();
                    if (indexMap.indexOfKey(trackIndex) >= 0) {
                        int flags = extractor.getSampleFlags();
                        boolean isSync = (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                        if (syncBaseStartUs < 0L) {
                            if (primaryVideoSrcTrack >= 0) {
                                if (trackIndex == primaryVideoSrcTrack && isSync) {
                                    syncBaseStartUs = Math.max(0L, sampleTime);
                                } else {
                                    extractor.advance();
                                    continue;
                                }
                            } else {
                                syncBaseStartUs = Math.max(0L, sampleTime);
                            }
                        }

                        long relPts = MediaTrimPlanner.computeUnifiedRelativePtsUs(sampleTime, syncBaseStartUs);
                        long totalSpanUs = Math.max(1L, effectiveEndUs - syncBaseStartUs);
                        info.offset = 0;
                        info.size = sampleSize;
                        info.presentationTimeUs = relPts;
                        info.flags = isSync ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                        muxer.writeSampleData(indexMap.get(trackIndex), buffer, info);
                        samplesWritten++;

                        int pct = (int) Math.min(99L, (relPts * 100L) / totalSpanUs);
                        if (pct != lastPct) {
                            lastPct = pct;
                            progress.updatePercent(outFile.getName(), pct, "");
                        }
                    }
                    extractor.advance();
                }

                if (!MediaTrimPlanner.isMuxerOutputValid(indexMap.size(), samplesWritten)) {
                    throw new IllegalStateException(getString(R.string.cutter_err_no_samples_written));
                }

                muxer.stop();
                muxer.release();
                muxer = null;

                progress.updatePercent(outFile.getName(), 100, "");
                progress.finish();
                registerSavedVideo(outFile);

                String extraNote = droppedAudio ? ("\n" + getString(R.string.cutter_err_audio_dropped_note)) : "";
                showCutCompletionOnUi(outFile, getString(R.string.cutter_cut_success_video_msg, outFile.getName()) + extraNote);
            } catch (Exception e) {
                progress.finish();
                if (outFile.exists()) outFile.delete();
                final boolean cancelled = OperationProgressHelper.isCancellationException(e);
                AppLogger.error(VideoCutterActivity.this, "VideoCutter", "Lossless cut failed", e);
                runOnUiThread(() -> {
                    syncActionButtonsEnabled();
                    Toast.makeText(this, cancelled ? R.string.cutter_cut_cancelled : R.string.cutter_err_cut_failed, Toast.LENGTH_LONG).show();
                });
            } finally {
                try { extractor.release(); } catch (Exception ignored) {}
                if (muxer != null) try { muxer.release(); } catch (Exception ignored) {}
                if (srcPfd != null) try { srcPfd.close(); } catch (Exception ignored) {}
            }
        });
    }

    private void copyUriToFile(Uri uri, File dst) throws Exception {
        long est = queryUriSizeBytes(uri, null);
        MediaUriCopyHelper.copyUriAtomically(this, uri, dst, est, null, null);
    }

    private int readVideoRotationDegrees(Uri uri, @Nullable File directFile) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        ParcelFileDescriptor pfd = null;
        try {
            if (directFile != null && directFile.isFile()) {
                mmr.setDataSource(directFile.getAbsolutePath());
            } else if (uri != null) {
                pfd = getContentResolver().openFileDescriptor(uri, "r");
                if (pfd != null) {
                    mmr.setDataSource(pfd.getFileDescriptor());
                } else {
                    mmr.setDataSource(this, uri);
                }
            } else {
                return 0;
            }
            String rotStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if (rotStr != null) {
                int rot = Integer.parseInt(rotStr.trim());
                return ((rot % 360) + 360) % 360;
            }
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Throwable ignored) {}
        }
        return 0;
    }

    private void registerSavedVideo(File outFile) {
        if (outFile == null || !outFile.exists()) return;
        try {
            MediaScannerConnection.scanFile(
                    getApplicationContext(),
                    new String[]{outFile.getAbsolutePath()},
                    new String[]{"video/mp4"},
                    null);
        } catch (Throwable ignored) {
        }
        try {
            FileIndexDatabase.getInstance(getApplicationContext()).upsertFile(outFile);
            FileScanCache.onFileAdded(getApplicationContext(), outFile);
        } catch (Throwable ignored) {
        }
    }

    private void showCutCompletionOnUi(File finalOut, String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            lastCutVideoFile = finalOut;
            syncActionButtonsEnabled();

            int theme = PrefsManager.getThemeMode(this);
            float d = getResources().getDisplayMetrics().density;

            TextView tvMsg = new TextView(this);
            tvMsg.setText(ThemeHelper.formatBidiRtlText(message));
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
                openCutVideo(finalOut);
            });
            btnShare.setOnClickListener(v -> {
                dlg.dismiss();
                shareVideoFile(finalOut);
            });
        });
    }

    private void openCutVideo(File file) {
        try {
            Intent viewIntent = new Intent(this, BuiltInViewerActivity.class);
            viewIntent.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, file.getAbsolutePath());
            startActivity(viewIntent);
        } catch (Throwable t) {
            AppLogger.error(VideoCutterActivity.this, "VideoCutter", "openCutVideo failed", t);
        }
    }

    private void shareVideoFile(File file) {
        try {
            Uri uri = ShareUriHelper.getUriForAllowedFile(this, file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("video/mp4");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.cutter_share_output)));
        } catch (IllegalArgumentException scopeEx) {
            ShareUriHelper.notifyShareUnavailable(this);
        } catch (Throwable e) {
            AppLogger.error(VideoCutterActivity.this, "VideoCutter", "shareVideoFile failed", e);
            Toast.makeText(this, R.string.cutter_err_share_first, Toast.LENGTH_SHORT).show();
        }
    }

    private void cleanupTempCacheCopy() {
        deleteQuietlyLogged(tempCopiedCacheFile, "temp cache copy");
        tempCopiedCacheFile = null;
    }

    private void deleteQuietlyLogged(@Nullable File target, String contextLabel) {
        if (target == null) return;
        try {
            Files.deleteIfExists(target.toPath());
        } catch (Throwable e) {
            AppLogger.warn(VideoCutterActivity.this, "VideoCutter",
                    "Failed deleting " + contextLabel + ": " + e.getMessage());
        }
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
        if (vlcPreviewPlayer != null) {
            try { vlcPreviewPlayer.pause(); } catch (Throwable ignored) {}
        }
        if (previewPlayer != null) {
            try { previewPlayer.pause(); } catch (Throwable ignored) {}
        }
        syncPlayButtons();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        if (currentLoadTask != null) currentLoadTask.cancel(true);
        if (currentThumbTask != null) currentThumbTask.cancel(true);
        releasePreviewPlayer();
        cleanupTempCacheCopy();
        loadExecutor.shutdownNow();
        thumbExecutor.shutdownNow();
        cutExecutor.shutdownNow();
    }
}
