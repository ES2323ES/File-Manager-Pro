package com.aishhatorah.filemanagerpro;

import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class StorageAnalyzerActivity extends AppCompatActivity {

    private static final int TOP_FILES_LIMIT = 50;

    private static final class SizedFile {
        final File file;
        final long size;

        SizedFile(File file, long size) {
            this.file = file;
            this.size = size;
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicInteger scanGen = new AtomicInteger(0);
    private final List<SizedFile> largestFiles = new ArrayList<>();

    private LinearLayout rootContainer;
    private TextView tvStatusSummary;
    private ProgressBar scanSpinner;
    private HeavyAdapter adapter;
    private AudioPlayerManager.PlaybackListener miniAudioListener;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);

        int bgColor = ThemeHelper.getBgColor(this, theme);
        int cardColor = ThemeHelper.getCardColor(this, theme);
        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);
        boolean dark = ThemeHelper.isDarkSurface(this, theme);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rootContainer = root;
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(10), dp(8), dp(12), dp(10));
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, "חזרה", 40, 8, v -> finish());
        topBar.addView(btnBack);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("ניתוח — הקבצים הגדולים ביותר");
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 16.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(textPrimary);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpTitle.setMarginStart(dp(6));
        topBar.addView(tvTitle, lpTitle);

        Button btnRescan = ThemedDialogHelper.createThemedButton(this, "סריקה עמוקה", theme, true, false);
        btnRescan.setOnClickListener(v -> runHeavyFilesScan(true));
        topBar.addView(btnRescan);

        root.addView(topBar);

        tvStatusSummary = new TextView(this);
        tvStatusSummary.setTextColor(ThemeHelper.hasWallpaper(this) ? textPrimary : textSecondary);
        tvStatusSummary.setTextSize(ThemeHelper.spScaled(this, 13f));
        tvStatusSummary.setPadding(dp(16), dp(10), dp(16), dp(8));
        root.addView(tvStatusSummary);

        scanSpinner = new ProgressBar(this);
        root.addView(scanSpinner);

        RecyclerView rv = new RecyclerView(this);
        rv.setClipToPadding(false);
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setItemAnimator(null);
        if (ThemeHelper.hasWallpaper(this)) {
            rv.setBackgroundColor(ColorUtils.setAlphaComponent(bgColor, dark ? 136 : 156));
        }
        final int divColor = ThemeHelper.getDividerColor(this, theme);
        final float density = getResources().getDisplayMetrics().density;
        rv.addItemDecoration(new RecyclerView.ItemDecoration() {
            private final Paint paint = new Paint();

            @Override
            public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                paint.setColor(divColor);
                paint.setStrokeWidth(Math.max(1f, density));
                int count = parent.getChildCount();
                int left = parent.getPaddingLeft();
                int right = parent.getWidth() - parent.getPaddingRight();
                for (int i = 0; i < count; i++) {
                    View child = parent.getChildAt(i);
                    float y = child.getBottom();
                    c.drawLine(left, y, right, y, paint);
                }
            }
        });
        adapter = new HeavyAdapter(cardColor, textPrimary, textSecondary, accent);
        rv.setAdapter(adapter);

        FrameLayout overlayHost = new FrameLayout(this);
        overlayHost.addView(rv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        miniAudioListener = MiniAudioBarHelper.attachOverlay(this, overlayHost, rv);

        root.addView(overlayHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        runHeavyFilesScan(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        StoragePermissionHelper.onActivityResumed(this, rootContainer, 1, () -> runHeavyFilesScan(false));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        StoragePermissionHelper.onRequestPermissionsResult(
                this, rootContainer, 1, requestCode, () -> runHeavyFilesScan(false));
    }

    private void runHeavyFilesScan(final boolean forceDeepScan) {
        final int gen = scanGen.incrementAndGet();
        scanSpinner.setVisibility(View.VISIBLE);
        tvStatusSummary.setText(forceDeepScan
                ? "מבצע סריקה מקבילית עמוקה באחסון הפנימי ובכרטיס ה-SD..."
                : "טוען נתוני אחסון והקבצים הכבדים מהאינדקס...");

        executor.execute(() -> {
            long startNs = System.nanoTime();
            boolean showHidden = PrefsManager.isShowHidden(this);
            StorageUtils.StorageStat st = StorageUtils.getInternalStorageStat();
            String alertNote = StorageUtils.checkAndNotify96Threshold(this);

            List<SizedFile> quickTop = new ArrayList<>();
            if (!forceDeepScan) {
                Map<String, SizedFile> merged = new HashMap<>();
                List<FileIndexDatabase.IndexedFileRecord> dbRecs = FileIndexDatabase.getInstance(this)
                        .queryLargestFiles(showHidden, TOP_FILES_LIMIT);
                for (FileIndexDatabase.IndexedFileRecord rec : dbRecs) {
                    merged.put(rec.file.getAbsolutePath(), new SizedFile(rec.file, rec.sizeBytes));
                }
                List<FileIndexDatabase.IndexedFileRecord> msRecs = StorageUtils
                        .queryLargestMediaStoreFiles(this, showHidden, TOP_FILES_LIMIT);
                for (FileIndexDatabase.IndexedFileRecord rec : msRecs) {
                    merged.putIfAbsent(rec.file.getAbsolutePath(), new SizedFile(rec.file, rec.sizeBytes));
                }
                quickTop.addAll(merged.values());
                Collections.sort(quickTop, (a, b) -> Long.compare(b.size, a.size));
                if (quickTop.size() > TOP_FILES_LIMIT) {
                    quickTop = new ArrayList<>(quickTop.subList(0, TOP_FILES_LIMIT));
                }
            }

            if (scanGen.get() != gen) return;

            if (!forceDeepScan && !quickTop.isEmpty()) {
                long instantMs = (System.nanoTime() - startNs) / 1_000_000L;
                AppLogger.info(this, "ScanTiming", "analyzer_instant_ms=" + instantMs + " count=" + quickTop.size());
                final List<SizedFile> readyQuick = quickTop;
                runOnUiThread(() -> publishHeavyResult(gen, readyQuick, st, alertNote, false));
                return;
            }

            // סריקה עמוקה מקבילית (2-4 תהליכונים) תוך דילוג על Android/data, Android/obb, .thumbnails ו-cache
            final AtomicBoolean cancelFlag = new AtomicBoolean(false);
            final PriorityQueue<SizedFile> minHeap = new PriorityQueue<>(TOP_FILES_LIMIT + 1,
                    (a, b) -> Long.compare(a.size, b.size));
            final Object heapLock = new Object();

            List<Path> roots = new ArrayList<>();
            File internalRoot = Environment.getExternalStorageDirectory();
            if (internalRoot != null && internalRoot.exists()) roots.add(internalRoot.toPath());
            StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
            if (sd.available && sd.root != null && sd.root.exists()) roots.add(sd.root.toPath());

            FileIndexDatabase.scanRootsParallel(
                    roots,
                    8,
                    FileIndexDatabase.recommendedWorkerThreads(),
                    cancelFlag,
                    batch -> {
                        if (scanGen.get() != gen) {
                            cancelFlag.set(true);
                            return;
                        }
                        synchronized (heapLock) {
                            for (FileIndexDatabase.ScannedEntry e : batch) {
                                if (e.isDir || e.sizeBytes <= 1024L * 100L) continue;
                                if (!showHidden && e.isHidden) continue;
                                if (minHeap.size() < TOP_FILES_LIMIT) {
                                    minHeap.offer(new SizedFile(new File(e.path), e.sizeBytes));
                                } else if (!minHeap.isEmpty() && e.sizeBytes > minHeap.peek().size) {
                                    minHeap.poll();
                                    minHeap.offer(new SizedFile(new File(e.path), e.sizeBytes));
                                }
                            }
                        }
                    }
            );
            if (scanGen.get() != gen) return;

            List<SizedFile> top = new ArrayList<>(minHeap);
            Collections.sort(top, (a, b) -> Long.compare(b.size, a.size));
            long deepMs = (System.nanoTime() - startNs) / 1_000_000L;
            AppLogger.info(this, "ScanTiming", "analyzer_deep_parallel_ms=" + deepMs + " count=" + top.size());

            runOnUiThread(() -> publishHeavyResult(gen, top, st, alertNote, true));
        });
    }

    private void publishHeavyResult(
            int gen,
            List<SizedFile> top,
            StorageUtils.StorageStat st,
            String alertNote,
            boolean fromDeepScan
    ) {
        if (isFinishing() || isDestroyed() || scanGen.get() != gen) return;
        scanSpinner.setVisibility(View.GONE);
        largestFiles.clear();
        largestFiles.addAll(top);
        adapter.notifyDataSetChanged();

        String suffix = fromDeepScan ? " (סריקה עמוקה)" : " (תצוגה מיידית מהאינדקס)";
        String header = String.format(Locale.US,
                "אחסון ראשי: %.1f%% תפוס (%s פנויים) • נמצאו %d קבצים מובילים%s",
                st.usedPercent, StorageUtils.formatSize(st.freeBytes), top.size(), suffix);
        if (alertNote != null) {
            header = "אזהרה: התפוסה מעל 96%! מומלץ לפנות קבצים כבדים:\n" + header;
            tvStatusSummary.setTextColor(Color.parseColor("#DC2626"));
        }
        tvStatusSummary.setText(ThemeHelper.formatBidiRtlText(header));
    }

    private void showHeavyFileActions(File f, View anchor) {
        List<String> options = Arrays.asList(
                "פתיחה בתוך האפליקציה",
                "העבר לסל המיחזור (" + StorageUtils.formatSize(f.length()) + ")",
                "מחק לצמיתות"
        );
        ThemedDialogHelper.showThemedMenu(
                this,
                anchor,
                f.getName(),
                "משקל: " + StorageUtils.formatSize(f.length()) + "\n" + f.getAbsolutePath(),
                options,
                index -> {
                    if (index == 0) {
                        if (BuildConfig.KOSHER && MediaFormatHelper.isVideoFile(f)) {
                            Toast.makeText(this, R.string.kosher_video_blocked_msg, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Intent viewer = new Intent(this, BuiltInViewerActivity.class);
                        viewer.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, f.getAbsolutePath());
                        startActivity(viewer);
                    } else if (index == 1) {
                        if (RecycleBinManager.moveToTrash(this, f)) {
                            FileIndexDatabase.getInstance(this).removePath(f.getAbsolutePath());
                            FileScanCache.onPathRemoved(this, f.getAbsolutePath());
                            Toast.makeText(this, "הועבר לסל המיחזור", Toast.LENGTH_SHORT).show();
                            runHeavyFilesScan(false);
                        }
                    } else if (index == 2) {
                        ThemedDialogHelper.showCustomDialog(
                                this,
                                "מחיקה לצמיתות",
                                "האם למחוק לצמיתות את הקובץ \"" + f.getName() + "\" ולפנות " + StorageUtils.formatSize(f.length()) + "?",
                                null,
                                "מחק לצמיתות",
                                () -> {
                                    if (StorageUtils.deleteRecursively(f)) {
                                        FileIndexDatabase.getInstance(this).removePath(f.getAbsolutePath());
                                        FileScanCache.onPathRemoved(this, f.getAbsolutePath());
                                        Toast.makeText(this, "נמחק לצמיתות ופינה מקום", Toast.LENGTH_SHORT).show();
                                        runHeavyFilesScan(false);
                                    }
                                },
                                "סגור",
                                null,
                                true
                        );
                    }
                }
        );
    }

    private class HeavyAdapter extends RecyclerView.Adapter<HeavyAdapter.VH> {
        private final int cardBg;
        private final int textPrimary;
        private final int textSecondary;
        private final int accent;

        HeavyAdapter(int cardBg, int textPrimary, int textSecondary, int accent) {
            this.cardBg = cardBg;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.accent = accent;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_file_row, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            SizedFile entry = largestFiles.get(position);
            File f = entry.file;
            h.rowCard.setCardBackgroundColor(Color.TRANSPARENT);
            h.tvName.setText(ThemeHelper.formatBidiRtlText("#" + (position + 1) + "  " + f.getName()));
            h.tvName.setTextColor(textPrimary);
            ThemeHelper.applySmartRtlText(h.tvName);
            h.tvMeta.setText(ThemeHelper.formatBidiRtlText(StorageUtils.formatSize(entry.size) + "  •  " + f.getParent()));
            h.tvMeta.setTextColor(textSecondary);
            ThemeHelper.applySmartRtlText(h.tvMeta);
            // סעיף ד + סעיף ח: האייקון האמיתי משמאל פותח בלחיצה את אפשרויות העריכה
            FileThumbnailLoader.bindFileIcon(StorageAnalyzerActivity.this, f, h.ivIcon);

            View.OnClickListener openMenu = v -> showHeavyFileActions(f, v);
            h.ivIcon.setOnClickListener(openMenu);
            h.rowCard.setOnClickListener(openMenu);
            h.rowCard.setOnLongClickListener(v -> {
                showHeavyFileActions(f, v);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return largestFiles.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final CardView rowCard;
            final ImageView ivIcon;
            final TextView tvName;
            final TextView tvMeta;
            final TextView tvHint;

            VH(@NonNull View itemView) {
                super(itemView);
                rowCard = itemView.findViewById(R.id.rowCard);
                ivIcon = itemView.findViewById(R.id.ivFileIcon);
                tvName = itemView.findViewById(R.id.tvFileName);
                tvMeta = itemView.findViewById(R.id.tvFileMeta);
                tvHint = itemView.findViewById(R.id.tvFileActionHint);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        scanGen.incrementAndGet();
        if (miniAudioListener != null) {
            AudioPlayerManager.getInstance().removeListener(miniAudioListener);
        }
        executor.shutdownNow();
    }
}
