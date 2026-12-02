package com.aishhatorah.filemanagerpro;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioCutterActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_PATH = "extra_initial_path";
    private static final int REQ_PICK_AUDIO = 2001;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private Uri selectedAudioUri = null;
    private File lastCutOutputFile = null;
    private long durationMs = 0;
    private long startMs = 0;
    private long endMs = 0;
    private MediaPlayer mediaPlayer = null;

    private TextView tvSelectedFile;
    private TextView tvRangeInfo;
    private RangeWaveformTrimView rangeTrimView;
    private Button btnPlayPreview;
    private Button btnCutSave;
    private Button btnShareCut;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);

        int bg = ThemeHelper.getBgColor(this, theme);
        int cardBg = ThemeHelper.getCardColor(this, theme);
        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        boolean compactLand = ThemeHelper.isCompactLandscape(this);
        boolean smallScr = ThemeHelper.isSmallScreen(this);
        float d = Math.max(1f, getResources().getDisplayMetrics().density);
        float widthDp = getResources().getDisplayMetrics().widthPixels / d;

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);
        topBar.setPadding(ThemeHelper.dpScaled(this, 10), ThemeHelper.dpScaled(this, compactLand ? 5 : 8),
                ThemeHelper.dpScaled(this, 12), ThemeHelper.dpScaled(this, compactLand ? 6 : 10));

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, "חזרה", compactLand ? 36 : 40, 8, v -> finish());
        topBar.addView(btnBack);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("חותך אודיו");
        tvTitle.setTextSize(ThemeHelper.spScaled(this, compactLand ? 15.5f : 17f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(textPrimary);
        ThemeHelper.applySmartRtlText(tvTitle);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpTitle.setMarginStart(ThemeHelper.dpScaled(this, 8));
        topBar.addView(tvTitle, lpTitle);
        root.addView(topBar);

        ScrollView scroll = new ScrollView(this);
        android.widget.FrameLayout scrollHost = new android.widget.FrameLayout(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int bPad = Math.round((smallScr ? 10 : 14) * d);
        body.setPadding(bPad, bPad, bPad, Math.round(20 * d));
        int bodyW = widthDp > 700f ? Math.round(680 * d) : ViewGroup.LayoutParams.MATCH_PARENT;
        scrollHost.addView(body, new android.widget.FrameLayout.LayoutParams(bodyW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int cPad = Math.round((smallScr ? 12 : 16) * d);
        card.setPadding(cPad, cPad, cPad, cPad);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, false, false));

        tvSelectedFile = new TextView(this);
        tvSelectedFile.setText("לא נבחר קובץ אודיו עדיין");
        tvSelectedFile.setTextColor(textPrimary);
        tvSelectedFile.setTextSize(ThemeHelper.spScaled(this, 15f));
        tvSelectedFile.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvSelectedFile);
        card.addView(tvSelectedFile);

        Button btnPick = createActionButton(getString(R.string.cutter_pick_audio), theme, true, v ->
                CategoryMediaPickerDialog.show(
                        this,
                        FileBrowserActivity.MODE_AUDIO,
                        getString(R.string.cutter_pick_audio),
                        file -> {
                            if (file == null || !file.exists()) return;
                            selectedAudioUri = Uri.fromFile(file);
                            loadAudioMetadata(selectedAudioUri, file.getName());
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
                                    Toast.makeText(this, "לא נמצא בורר קבצי שמע במכשיר", Toast.LENGTH_SHORT).show();
                                }
                            }
                        }
                ));
        card.addView(btnPick);

        tvRangeInfo = new TextView(this);
        tvRangeInfo.setText(ThemeHelper.formatBidiRtlText("התחלה: 00:00.0  •  סיום: 00:00.0"));
        tvRangeInfo.setTextColor(textSecondary);
        tvRangeInfo.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        ThemeHelper.applySmartRtlText(tvRangeInfo);
        tvRangeInfo.setPadding(0, Math.round(14 * d), 0, Math.round(6 * d));
        card.addView(tvRangeInfo);

        // סעיף 36: פס חיתוך משולב ונוח (התחלה וסיום על גל השמע)
        rangeTrimView = new RangeWaveformTrimView(this);
        rangeTrimView.setAccentColor(accent);
        rangeTrimView.setEnabled(false);
        rangeTrimView.setOnRangeChangedListener((s, e, movingStart) -> {
            startMs = s;
            endMs = e;
            updateRangeLabel();
        });
        card.addView(rangeTrimView);

        btnPlayPreview = createActionButton(getString(R.string.cutter_play_preview), theme, false, v -> togglePreview());
        btnPlayPreview.setEnabled(false);
        btnPlayPreview.setAlpha(0.55f);
        card.addView(btnPlayPreview);

        btnCutSave = createActionButton(getString(R.string.cutter_cut_audio_btn), theme, true, v -> performLosslessAudioCut());
        btnCutSave.setEnabled(false);
        btnCutSave.setAlpha(0.55f);
        card.addView(btnCutSave);

        btnShareCut = createActionButton("שיתוף הקובץ שנחתך", theme, false, v -> {
            if (lastCutOutputFile != null && lastCutOutputFile.exists()) {
                shareAudioFile(lastCutOutputFile);
            } else {
                Toast.makeText(this, "חתוך ושמור קובץ אודיו תחילה כדי לשתף אותו", Toast.LENGTH_SHORT).show();
            }
        });
        btnShareCut.setEnabled(false);
        btnShareCut.setAlpha(0.55f);
        card.addView(btnShareCut);

        body.addView(card);
        scroll.addView(scrollHost);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        String initialPath = getIntent().getStringExtra(EXTRA_INITIAL_PATH);
        if (initialPath != null && !initialPath.isEmpty()) {
            File initialFile = new File(initialPath);
            if (initialFile.exists()) {
                selectedAudioUri = Uri.fromFile(initialFile);
                loadAudioMetadata(selectedAudioUri, initialFile.getName());
            }
        }
    }

    private Button createActionButton(String text, int theme, boolean primary, View.OnClickListener listener) {
        Button b = ThemedDialogHelper.createThemedButton(this, text, theme, primary, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ThemeHelper.dpScaled(this, 10);
        b.setLayoutParams(lp);
        b.setOnClickListener(listener);
        return b;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            selectedAudioUri = data.getData();
            loadAudioMetadata(selectedAudioUri, queryDisplayName(selectedAudioUri));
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

    private void loadAudioMetadata(Uri uri, String displayName) {
        if (uri == null) return;
        final int gen = loadGeneration.incrementAndGet();
        if (mediaPlayer != null) {
            try { mediaPlayer.stop(); } catch (Throwable ignored) {}
            try { mediaPlayer.release(); } catch (Throwable ignored) {}
            mediaPlayer = null;
        }
        final String safeName = (displayName != null && !displayName.trim().isEmpty()) ? displayName : "audio";
        tvSelectedFile.setText(ThemeHelper.formatBidiRtlText("טוען קובץ שמע: " + safeName));
        rangeTrimView.setEnabled(false);
        btnPlayPreview.setEnabled(false);
        btnPlayPreview.setAlpha(0.55f);
        btnPlayPreview.setText(getString(R.string.cutter_play_preview));
        btnCutSave.setEnabled(false);
        btnCutSave.setAlpha(0.55f);

        executor.execute(() -> {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(this, uri);
                String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                final long parsedDur = durStr != null ? Long.parseLong(durStr.trim()) : 0L;
                runOnUiThread(() -> {
                    if (gen != loadGeneration.get() || isFinishing() || isDestroyed()) return;
                    durationMs = parsedDur;
                    startMs = 0L;
                    endMs = Math.max(500L, durationMs);
                    rangeTrimView.setEnabled(durationMs > 0L);
                    rangeTrimView.setDurationAndRange(Math.max(500L, durationMs), startMs, endMs);
                    btnPlayPreview.setEnabled(true);
                    btnPlayPreview.setAlpha(1.0f);
                    btnCutSave.setEnabled(durationMs > 0L);
                    btnCutSave.setAlpha(durationMs > 0L ? 1.0f : 0.55f);
                    tvSelectedFile.setText(ThemeHelper.formatBidiRtlText("קובץ נבחר: " + safeName));
                    updateRangeLabel();
                });
            } catch (Throwable e) {
                runOnUiThread(() -> {
                    if (gen != loadGeneration.get() || isFinishing() || isDestroyed()) return;
                    tvSelectedFile.setText("שגיאה בטעינת קובץ האודיו");
                    Toast.makeText(this, "שגיאה בטעינת קובץ האודיו: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            } finally {
                try { mmr.release(); } catch (Throwable ignored) {}
            }
        });
    }

    private void updateRangeLabel() {
        long clipDur = Math.max(0, endMs - startMs);
        tvRangeInfo.setText(ThemeHelper.formatBidiRtlText(String.format(Locale.US,
                "התחלה: %s  •  סיום: %s  (אורך קטע: %s)",
                formatTime(startMs), formatTime(endMs), formatTime(clipDur))));
    }

    private String formatTime(long ms) {
        long totalSec = ms / 1000;
        long min = totalSec / 60;
        long sec = totalSec % 60;
        long tenths = (ms % 1000) / 100;
        return String.format(Locale.US, "%02d:%02d.%d", min, sec, tenths);
    }

    private void togglePreview() {
        try {
            if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                mediaPlayer.stop();
                mediaPlayer.release();
                mediaPlayer = null;
                btnPlayPreview.setText(getString(R.string.cutter_play_preview));
                return;
            }
            if (selectedAudioUri == null) return;
            if (mediaPlayer != null) {
                try { mediaPlayer.release(); } catch (Throwable ignored) {}
                mediaPlayer = null;
            }
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(this, selectedAudioUri);
            mediaPlayer.prepare();
            mediaPlayer.seekTo((int) startMs);
            mediaPlayer.start();
            btnPlayPreview.setText(getString(R.string.cutter_stop_preview));
            mediaPlayer.setOnCompletionListener(mp -> btnPlayPreview.setText(getString(R.string.cutter_play_preview)));
        } catch (Exception e) {
            Toast.makeText(this, "לא ניתן להשמיע קובץ זה: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void performLosslessAudioCut() {
        if (selectedAudioUri == null || endMs <= startMs) return;
        btnCutSave.setEnabled(false);
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this, "חיתוך ושמירת קובץ שמע", "מעבד שמע...", true);

        final long startUs = startMs * 1000L;
        final long endUs = endMs * 1000L;
        final long spanUs = Math.max(1L, endUs - startUs);

        executor.execute(() -> {
            MediaExtractor extractor = new MediaExtractor();
            MediaMuxer muxer = null;
            File outFile = null;
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                extractor.setDataSource(this, selectedAudioUri, null);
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
                    throw new IllegalStateException("לא נמצא ערוץ אודיו תקני נתמך ל-MediaMuxer");
                }

                File musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
                if (!musicDir.exists()) musicDir.mkdirs();
                outFile = new File(musicDir, "AudioCut_" + System.currentTimeMillis() + ".m4a");

                extractor.selectTrack(audioTrackIndex);
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC);

                muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int dstTrack = muxer.addTrack(selectedFormat);
                muxer.start();

                ByteBuffer buffer = ByteBuffer.allocate(256 * 1024);
                MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
                int lastPct = -1;

                while (true) {
                    OperationProgressHelper.throwIfCancelled();
                    int sampleSize = extractor.readSampleData(buffer, 0);
                    if (sampleSize < 0) break;
                    long presentationTimeUs = extractor.getSampleTime();
                    if (presentationTimeUs > endUs) break;

                    if (presentationTimeUs >= startUs) {
                        bufferInfo.offset = 0;
                        bufferInfo.size = sampleSize;
                        bufferInfo.presentationTimeUs = presentationTimeUs - startUs;
                        int sampleFlags = extractor.getSampleFlags();
                        bufferInfo.flags = (sampleFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                                ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                        muxer.writeSampleData(dstTrack, buffer, bufferInfo);
                        int pct = (int) Math.min(99L, ((presentationTimeUs - startUs) * 100L) / spanUs);
                        if (pct != lastPct) {
                            lastPct = pct;
                            progress.updatePercent(outFile.getName(), pct, "");
                        }
                    }
                    extractor.advance();
                }

                progress.updatePercent(outFile.getName(), 100, "");
                muxer.stop();
                progress.finish();
                final File finalOut = outFile;
                runOnUiThread(() -> {
                    lastCutOutputFile = finalOut;
                    btnCutSave.setEnabled(true);
                    btnShareCut.setEnabled(true);
                    btnShareCut.setAlpha(1.0f);
                    ThemedDialogHelper.showCustomDialog(
                            this,
                            "קובץ השמע נחתך בהצלחה",
                            "הקובץ החדש נשמר בתיקיית המוזיקה:\n" + finalOut.getName(),
                            null,
                            "שיתוף הקובץ שנחתך",
                            () -> shareAudioFile(finalOut),
                            "סגור",
                            null,
                            false
                    );
                });
            } catch (Exception e) {
                progress.finish();
                if (outFile != null && outFile.exists()) outFile.delete();
                final boolean cancelled = OperationProgressHelper.isCancellationException(e);
                runOnUiThread(() -> {
                    btnCutSave.setEnabled(true);
                    Toast.makeText(this, cancelled ? "חיתוך האודיו בוטל" : ("שגיאה בחיתוך אודיו: " + e.getMessage()), Toast.LENGTH_LONG).show();
                });
            } finally {
                try { extractor.release(); } catch (Exception ignored) {}
                if (muxer != null) try { muxer.release(); } catch (Exception ignored) {}
            }
        });
    }

    private void shareAudioFile(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("audio/*");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "שיתוף קובץ האודיו שנחתך"));
        } catch (Exception e) {
            Toast.makeText(this, "שגיאה בשיתוף הקובץ: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mediaPlayer != null) {
            try {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                    if (btnPlayPreview != null) {
                        btnPlayPreview.setText(getString(R.string.cutter_play_preview));
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mediaPlayer != null) {
            try { mediaPlayer.release(); } catch (Exception ignored) {}
            mediaPlayer = null;
        }
        executor.shutdownNow();
    }
}
