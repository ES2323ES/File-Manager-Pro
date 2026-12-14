package com.aishhatorah.filemanagerpro;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.core.content.FileProvider;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * עורך תמונות מקצועי מובנה במסך מלא (Edge-to-Edge):
 * - תצוגת תמונה בגודל מלא מאחורי סרגלי זכוכית שקופים
 * - היסטוריית ביטול / ביצוע מחדש מלאה (Undo / Redo) בסרגל העליון
 * - סרגל כלים תחתון נקי: סיבוב מהיר (90°), מראה (אופקי/אנכי), חיתוך יחס, מכחול + צבעים, פילטרים ובוררי בהירות/ניגודיות/רוויה
 */
public class ProImageEditorActivity extends AppCompatActivity {

    public static final String EXTRA_IMAGE_PATH = "extra_image_path";

    private static final int DRAWER_NONE = 0;
    private static final int DRAWER_MIRROR = 1;
    private static final int DRAWER_CROP = 2;
    private static final int DRAWER_BRUSH = 3;
    private static final int DRAWER_FILTERS = 4;
    private static final int DRAWER_ADJUST = 5;

    private static final String[] CROP_LABELS = {"מקורי", "חופשי", "1:1", "4:3", "16:9", "3:4", "9:16"};
    private static final String[] FILTER_NAMES = {"מקורי", "חד וחי", "חם", "קריר", "שחור-לבן", "ספיה", "וינטג'"};
    private static final int[] BRUSH_COLORS = {
            Color.parseColor("#EF4444"),
            Color.parseColor("#F97316"),
            Color.parseColor("#FACC15"),
            Color.parseColor("#10B981"),
            Color.parseColor("#06B6D4"),
            Color.parseColor("#3B82F6"),
            Color.parseColor("#8B5CF6"),
            Color.WHITE,
            Color.parseColor("#111827")
    };
    private static final float[] BRUSH_WIDTH_FRACTIONS = {0.006f, 0.013f, 0.024f};
    private static final String[] BRUSH_WIDTH_LABELS = {"דק", "בינוני", "עבה"};

    private static class BrushStroke {
        final Path path;
        final int color;
        final float widthFraction;

        BrushStroke(Path path, int color, float widthFraction) {
            this.path = path;
            this.color = color;
            this.widthFraction = widthFraction;
        }

        BrushStroke copy() {
            return new BrushStroke(new Path(path), color, widthFraction);
        }
    }

    private static class EditorState {
        final int rotationDeg;
        final boolean flipH;
        final boolean flipV;
        final int cropMode;
        final RectF appliedCropRect;
        final int presetFilter;
        final float brightnessOffset;
        final float contrastFactor;
        final float saturationFactor;
        final List<BrushStroke> strokes;

        EditorState(
                int rotationDeg,
                boolean flipH,
                boolean flipV,
                int cropMode,
                RectF appliedCropRect,
                int presetFilter,
                float brightnessOffset,
                float contrastFactor,
                float saturationFactor,
                List<BrushStroke> srcStrokes
        ) {
            this.rotationDeg = rotationDeg;
            this.flipH = flipH;
            this.flipV = flipV;
            this.cropMode = cropMode;
            this.appliedCropRect = new RectF(appliedCropRect);
            this.presetFilter = presetFilter;
            this.brightnessOffset = brightnessOffset;
            this.contrastFactor = contrastFactor;
            this.saturationFactor = saturationFactor;
            this.strokes = new ArrayList<>(srcStrokes.size());
            for (BrushStroke s : srcStrokes) {
                this.strokes.add(s.copy());
            }
        }
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<BrushStroke> strokes = new ArrayList<>();
    private final List<EditorState> undoStack = new ArrayList<>();
    private final List<EditorState> redoStack = new ArrayList<>();

    private File sourceFile;
    private Bitmap originalBitmap;
    private Bitmap transformedBitmap;
    private Bitmap filterThumbBitmap;
    private EditorCanvasView canvasView;
    private CropOverlayView cropOverlayView;

    private int rotationDeg = 0;
    private boolean flipH = false;
    private boolean flipV = false;
    private int cropMode = 0;
    private final RectF appliedCropRect = new RectF(0f, 0f, 1f, 1f);
    private int presetFilter = 0;
    private float brightnessOffset = 0f;
    private float contrastFactor = 1f;
    private float saturationFactor = 1f;

    private int activeDrawer = DRAWER_NONE;
    private boolean drawModeEnabled = false;
    private int activeBrushColor = BRUSH_COLORS[0];
    private int activeBrushWidthIdx = 1;
    private File lastSavedFile = null;
    private boolean isSyncingSliders = false;
    private int accent;

    // UI references
    private ImageButton btnUndo;
    private ImageButton btnRedo;
    private ImageButton btnShareSaved;
    private FrameLayout subDrawerContainer;
    private View drawerDivider;
    private LinearLayout panelMirror;
    private LinearLayout panelCrop;
    private LinearLayout panelBrush;
    private HorizontalScrollView panelFilters;
    private LinearLayout panelAdjust;

    private final List<ImageView> navTabIcons = new ArrayList<>();
    private final List<TextView> navTabLabels = new ArrayList<>();
    private final int[] navTabDrawers = {
            DRAWER_NONE, DRAWER_MIRROR, DRAWER_CROP, DRAWER_BRUSH, DRAWER_FILTERS, DRAWER_ADJUST
    };

    private LinearLayout mirrorHChip;
    private LinearLayout mirrorVChip;
    private final List<TextView> cropChips = new ArrayList<>();
    private final List<View> brushColorDots = new ArrayList<>();
    private final List<TextView> brushWidthChips = new ArrayList<>();
    private final List<ImageView> filterThumbViews = new ArrayList<>();
    private final List<TextView> filterLabels = new ArrayList<>();
    private final List<FrameLayout> filterFrames = new ArrayList<>();

    private SeekBar seekBrightness;
    private SeekBar seekContrast;
    private SeekBar seekSaturation;
    private TextView tvBrightnessVal;
    private TextView tvContrastVal;
    private TextView tvSaturationVal;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String path = getIntent().getStringExtra(EXTRA_IMAGE_PATH);
        if (path == null) {
            finish();
            return;
        }
        sourceFile = new File(path);
        if (!sourceFile.exists()) {
            Toast.makeText(this, "קובץ התמונה אינו זמין", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        int theme = PrefsManager.getThemeMode(this);
        accent = ThemeHelper.getAccentColor(this, theme);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        Window w = getWindow();
        if (w != null) {
            w.setStatusBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                w.setNavigationBarColor(Color.TRANSPARENT);
            }
            View decor = w.getDecorView();
            if (decor != null) {
                int vis = decor.getSystemUiVisibility();
                vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vis &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
                decor.setSystemUiVisibility(vis);
            }
        }

        FrameLayout stageRoot = new FrameLayout(this);
        stageRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        stageRoot.setBackgroundColor(Color.parseColor("#080B12"));

        // משטח התצוגה על כל המסך
        canvasView = new EditorCanvasView();
        stageRoot.addView(canvasView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // שכבת חיתוך חופשית באמצעות גרירת קצוות ופינות
        cropOverlayView = new CropOverlayView();
        cropOverlayView.setVisibility(View.GONE);
        stageRoot.addView(cropOverlayView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final boolean compactLand = ThemeHelper.isCompactLandscape(this);

        // סרגל עליון זכוכיתי ומעוגל כלפי מעלה
        float barRadius = dp(compactLand ? 16 : 22);
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setClickable(true);
        GradientDrawable topBarBg = new GradientDrawable();
        topBarBg.setCornerRadii(new float[]{0f, 0f, 0f, 0f, barRadius, barRadius, barRadius, barRadius});
        topBarBg.setColor(Color.argb(182, 16, 23, 40));
        topBarBg.setStroke(Math.max(1, dp(1)), Color.argb(46, 255, 255, 255));
        topBar.setBackground(topBarBg);
        topBar.setPadding(dp(10), dp(compactLand ? 12 : 24), dp(10), dp(compactLand ? 6 : 10));

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, Color.WHITE, "חזרה", 40, 8, v -> finish());
        topBar.addView(btnBack);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("עורך תמונות");
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 15.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp.setMarginStart(dp(6));
        tLp.setMarginEnd(dp(6));
        topBar.addView(tvTitle, tLp);

        btnUndo = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_undo, Color.WHITE, "ביטול פעולה", 38, 8, v -> performUndo());
        topBar.addView(btnUndo);

        btnRedo = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_redo, Color.WHITE, "ביצוע מחדש", 38, 8, v -> performRedo());
        topBar.addView(btnRedo);

        btnShareSaved = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_share, Color.WHITE, "שיתוף תמונה ערוכה", 38, 8, v -> shareSavedFile());
        btnShareSaved.setVisibility(View.GONE);
        topBar.addView(btnShareSaved);

        Button btnSave = new Button(this);
        btnSave.setText("שמור");
        btnSave.setAllCaps(false);
        btnSave.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        btnSave.setTypeface(Typeface.DEFAULT_BOLD);
        btnSave.setTextColor(Color.WHITE);
        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setCornerRadius(dp(18));
        saveBg.setColor(accent);
        btnSave.setBackground(saveBg);
        btnSave.setMinHeight(0);
        btnSave.setMinimumHeight(0);
        btnSave.setMinWidth(0);
        btnSave.setMinimumWidth(0);
        btnSave.setPadding(dp(16), dp(7), dp(16), dp(7));
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saveLp.setMarginStart(dp(4));
        btnSave.setLayoutParams(saveLp);
        btnSave.setOnClickListener(v -> saveEditedImage());
        topBar.addView(btnSave);

        stageRoot.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // פאנל כלים תחתון זכוכיתי ומעוגל כלפי מטה
        LinearLayout bottomDock = new LinearLayout(this);
        bottomDock.setOrientation(LinearLayout.VERTICAL);
        bottomDock.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bottomDock.setClickable(true);
        GradientDrawable bottomDockBg = new GradientDrawable();
        bottomDockBg.setCornerRadii(new float[]{barRadius, barRadius, barRadius, barRadius, 0f, 0f, 0f, 0f});
        bottomDockBg.setColor(Color.argb(192, 14, 21, 38));
        bottomDockBg.setStroke(Math.max(1, dp(1)), Color.argb(46, 255, 255, 255));
        bottomDock.setBackground(bottomDockBg);

        // מגירת אפשרויות נפתחת מעל שורת האייקונים
        subDrawerContainer = new FrameLayout(this);
        subDrawerContainer.setVisibility(View.GONE);
        subDrawerContainer.setPadding(dp(10), dp(compactLand ? 6 : 10), dp(10), dp(compactLand ? 5 : 8));

        buildMirrorDrawer();
        buildCropDrawer();
        buildBrushDrawer();
        buildFiltersDrawer();
        buildAdjustDrawer();

        subDrawerContainer.addView(panelMirror);
        subDrawerContainer.addView(panelCrop);
        subDrawerContainer.addView(panelBrush);
        subDrawerContainer.addView(panelFilters);
        subDrawerContainer.addView(panelAdjust);
        bottomDock.addView(subDrawerContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        drawerDivider = new View(this);
        drawerDivider.setBackgroundColor(Color.argb(30, 255, 255, 255));
        drawerDivider.setVisibility(View.GONE);
        bottomDock.addView(drawerDivider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        // שורת האייקונים התחתונה הראשית
        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);
        iconRow.setPadding(dp(4), dp(compactLand ? 3 : 6), dp(4), dp(compactLand ? 3 : 6));

        addNavTab(iconRow, R.drawable.ic_rotate_right, "סיבוב", 0, () -> {
            if (activeDrawer == DRAWER_BRUSH) {
                setDrawerMode(DRAWER_NONE);
            }
            rotateCropRectAndStrokes90();
            rotationDeg = (rotationDeg + 90) % 360;
            rebuildTransformedBitmap();
            pushHistoryState();
        });
        addNavTab(iconRow, R.drawable.ic_flip_horizontal, "מראה", 1, () -> toggleDrawer(DRAWER_MIRROR));
        addNavTab(iconRow, R.drawable.ic_crop, "חיתוך", 2, () -> toggleDrawer(DRAWER_CROP));
        addNavTab(iconRow, R.drawable.ic_edit_pencil, "מכחול", 3, () -> toggleDrawer(DRAWER_BRUSH));
        addNavTab(iconRow, R.drawable.ic_filters, "פילטרים", 4, () -> toggleDrawer(DRAWER_FILTERS));
        addNavTab(iconRow, R.drawable.ic_tune, "כוונון", 5, () -> toggleDrawer(DRAWER_ADJUST));

        bottomDock.addView(iconRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        stageRoot.addView(bottomDock, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        ViewCompat.setOnApplyWindowInsetsListener(stageRoot, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            topBar.setPadding(dp(10) + sys.left, sys.top + dp(compactLand ? 4 : 6), dp(10) + sys.right, dp(compactLand ? 5 : 8));
            bottomDock.setPadding(sys.left, 0, sys.right, sys.bottom + dp(compactLand ? 2 : 4));
            return insets;
        });

        setContentView(stageRoot);
        pushHistoryState();
        updateAllUiHighlights();
        loadInitialBitmap();
    }

    private void addNavTab(LinearLayout row, int iconRes, String label, int tabIndex, Runnable onTap) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(2), dp(4), dp(2), dp(4));

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setColorFilter(Color.WHITE);
        col.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(9.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = dp(2);
        col.addView(tv, tvLp);

        navTabIcons.add(iv);
        navTabLabels.add(tv);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(lp);
        col.setOnClickListener(v -> onTap.run());
        row.addView(col);
    }

    private void toggleDrawer(int mode) {
        if (activeDrawer == mode) {
            setDrawerMode(DRAWER_NONE);
        } else {
            setDrawerMode(mode);
        }
    }

    private void setDrawerMode(int mode) {
        activeDrawer = mode;
        drawModeEnabled = (mode == DRAWER_BRUSH);

        boolean visible = (mode != DRAWER_NONE);
        subDrawerContainer.setVisibility(visible ? View.VISIBLE : View.GONE);
        drawerDivider.setVisibility(visible ? View.VISIBLE : View.GONE);

        panelMirror.setVisibility(mode == DRAWER_MIRROR ? View.VISIBLE : View.GONE);
        panelCrop.setVisibility(mode == DRAWER_CROP ? View.VISIBLE : View.GONE);
        panelBrush.setVisibility(mode == DRAWER_BRUSH ? View.VISIBLE : View.GONE);
        panelFilters.setVisibility(mode == DRAWER_FILTERS ? View.VISIBLE : View.GONE);
        panelAdjust.setVisibility(mode == DRAWER_ADJUST ? View.VISIBLE : View.GONE);

        if (cropOverlayView != null) {
            if (mode == DRAWER_CROP) {
                if (cropMode == 0) {
                    cropMode = 1; // חופשי
                    updateCropChips();
                }
                cropOverlayView.beginCropSession(cropModeToAspectRatio(cropMode));
                cropOverlayView.setVisibility(View.VISIBLE);
            } else {
                cropOverlayView.setVisibility(View.GONE);
            }
        }

        updateNavHighlight();
    }

    private void updateNavHighlight() {
        for (int i = 0; i < navTabIcons.size(); i++) {
            boolean selected = (navTabDrawers[i] != DRAWER_NONE && navTabDrawers[i] == activeDrawer);
            int c = selected ? accent : Color.WHITE;
            int labelC = selected ? accent : Color.parseColor("#CBD5E1");
            navTabIcons.get(i).setColorFilter(c);
            navTabLabels.get(i).setTextColor(labelC);
        }
    }

    private void buildMirrorDrawer() {
        panelMirror = new LinearLayout(this);
        panelMirror.setOrientation(LinearLayout.HORIZONTAL);
        panelMirror.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panelMirror.setGravity(Gravity.CENTER);
        panelMirror.setVisibility(View.GONE);

        mirrorHChip = createMirrorOptionChip(R.drawable.ic_flip_horizontal, "היפוך אופקי", v -> {
            flipCropRectAndStrokes(true, false);
            flipH = !flipH;
            rebuildTransformedBitmap();
            pushHistoryState();
            updateMirrorChips();
        });
        mirrorVChip = createMirrorOptionChip(R.drawable.ic_flip_vertical, "היפוך אנכי", v -> {
            flipCropRectAndStrokes(false, true);
            flipV = !flipV;
            rebuildTransformedBitmap();
            pushHistoryState();
            updateMirrorChips();
        });

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.setMarginEnd(dp(12));
        panelMirror.addView(mirrorHChip, lp1);
        panelMirror.addView(mirrorVChip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private LinearLayout createMirrorOptionChip(int iconRes, String title, View.OnClickListener l) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(16), dp(8), dp(16), dp(8));

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.WHITE);
        chip.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.setMarginStart(dp(8));
        chip.addView(tv, tLp);

        chip.setOnClickListener(l);
        return chip;
    }

    private void updateMirrorChips() {
        applySelectablePill(mirrorHChip, flipH);
        applySelectablePill(mirrorVChip, flipV);
    }

    private void buildCropDrawer() {
        panelCrop = new LinearLayout(this);
        panelCrop.setOrientation(LinearLayout.HORIZONTAL);
        panelCrop.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panelCrop.setGravity(Gravity.CENTER_VERTICAL);
        panelCrop.setVisibility(View.GONE);

        TextView btnApplyCrop = new TextView(this);
        btnApplyCrop.setText("החל חיתוך");
        btnApplyCrop.setTextSize(12f);
        btnApplyCrop.setTypeface(Typeface.DEFAULT_BOLD);
        btnApplyCrop.setTextColor(ThemeHelper.getOnAccentTextColor(accent));
        btnApplyCrop.setGravity(Gravity.CENTER);
        btnApplyCrop.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable applyBg = new GradientDrawable();
        applyBg.setCornerRadius(dp(16));
        applyBg.setColor(accent);
        btnApplyCrop.setBackground(applyBg);
        LinearLayout.LayoutParams applyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        applyLp.setMarginEnd(dp(8));
        btnApplyCrop.setLayoutParams(applyLp);
        btnApplyCrop.setOnClickListener(v -> commitInteractiveCrop());
        panelCrop.addView(btnApplyCrop);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        cropChips.clear();
        for (int i = 0; i < CROP_LABELS.length; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(CROP_LABELS[i]);
            chip.setTextSize(12.5f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setTextColor(Color.WHITE);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                cropMode = idx;
                updateCropChips();
                if (idx == 0) {
                    resetAllCropToOriginal();
                } else if (cropOverlayView != null) {
                    cropOverlayView.applyAspectRatio(cropModeToAspectRatio(idx));
                }
            });
            cropChips.add(chip);
            row.addView(chip);
        }
        scroll.addView(row);
        panelCrop.addView(scroll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private float cropModeToAspectRatio(int mode) {
        if (mode == 2) return 1f;
        if (mode == 3) return 4f / 3f;
        if (mode == 4) return 16f / 9f;
        if (mode == 5) return 3f / 4f;
        if (mode == 6) return 9f / 16f;
        return 0f; // חופשי
    }

    private void commitInteractiveCrop() {
        if (cropOverlayView == null || transformedBitmap == null) return;
        RectF sel = cropOverlayView.getNormalizedSelection();
        if (sel.width() < 0.05f || sel.height() < 0.05f) return;

        int curW = transformedBitmap.getWidth();
        int curH = transformedBitmap.getHeight();
        float cropPxX = sel.left * curW;
        float cropPxY = sel.top * curH;

        float prevW = appliedCropRect.width();
        float prevH = appliedCropRect.height();
        appliedCropRect.set(
                appliedCropRect.left + sel.left * prevW,
                appliedCropRect.top + sel.top * prevH,
                appliedCropRect.left + sel.right * prevW,
                appliedCropRect.top + sel.bottom * prevH
        );

        if (!strokes.isEmpty()) {
            Matrix shift = new Matrix();
            shift.postTranslate(-cropPxX, -cropPxY);
            for (BrushStroke s : strokes) {
                s.path.transform(shift);
            }
        }

        rebuildTransformedBitmap();
        pushHistoryState();
        cropOverlayView.beginCropSession(cropModeToAspectRatio(cropMode));
        setDrawerMode(DRAWER_NONE);
    }

    private void resetAllCropToOriginal() {
        boolean wasCropped = !isFullCropRect(appliedCropRect);
        if (wasCropped && originalBitmap != null && !strokes.isEmpty()) {
            int[] orientedDims = computeOrientedBitmapSize();
            float offsetX = appliedCropRect.left * orientedDims[0];
            float offsetY = appliedCropRect.top * orientedDims[1];
            Matrix shift = new Matrix();
            shift.postTranslate(offsetX, offsetY);
            for (BrushStroke s : strokes) {
                s.path.transform(shift);
            }
        }
        appliedCropRect.set(0f, 0f, 1f, 1f);
        cropMode = 0;
        updateCropChips();
        rebuildTransformedBitmap();
        if (wasCropped) {
            pushHistoryState();
        }
        if (cropOverlayView != null) {
            cropOverlayView.beginCropSession(0f);
        }
    }

    private static boolean isFullCropRect(RectF r) {
        return r == null || (r.left <= 0.002f && r.top <= 0.002f && r.right >= 0.998f && r.bottom >= 0.998f);
    }

    private int[] computeOrientedBitmapSize() {
        if (originalBitmap == null) return new int[]{1, 1};
        boolean swapped = (rotationDeg % 180) != 0;
        int ow = swapped ? originalBitmap.getHeight() : originalBitmap.getWidth();
        int oh = swapped ? originalBitmap.getWidth() : originalBitmap.getHeight();
        return new int[]{Math.max(1, ow), Math.max(1, oh)};
    }

    private void updateCropChips() {
        for (int i = 0; i < cropChips.size(); i++) {
            applySelectablePill(cropChips.get(i), cropMode == i);
        }
    }

    private void buildBrushDrawer() {
        panelBrush = new LinearLayout(this);
        panelBrush.setOrientation(LinearLayout.VERTICAL);
        panelBrush.setVisibility(View.GONE);

        HorizontalScrollView colorsScroll = new HorizontalScrollView(this);
        colorsScroll.setHorizontalScrollBarEnabled(false);

        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        colorRow.setPadding(dp(2), dp(2), dp(2), dp(2));

        brushColorDots.clear();
        for (int colorVal : BRUSH_COLORS) {
            View dot = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(30), dp(30));
            lp.setMarginEnd(dp(10));
            dot.setLayoutParams(lp);
            dot.setOnClickListener(v -> {
                activeBrushColor = colorVal;
                drawModeEnabled = true;
                updateBrushUi();
            });
            brushColorDots.add(dot);
            colorRow.addView(dot);
        }

        View sep = new View(this);
        sep.setBackgroundColor(Color.argb(60, 255, 255, 255));
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(22));
        sepLp.setMarginStart(dp(4));
        sepLp.setMarginEnd(dp(10));
        colorRow.addView(sep, sepLp);

        brushWidthChips.clear();
        for (int i = 0; i < BRUSH_WIDTH_LABELS.length; i++) {
            final int idx = i;
            TextView wChip = new TextView(this);
            wChip.setText(BRUSH_WIDTH_LABELS[i]);
            wChip.setTextSize(11.5f);
            wChip.setTypeface(Typeface.DEFAULT_BOLD);
            wChip.setTextColor(Color.WHITE);
            wChip.setPadding(dp(11), dp(5), dp(11), dp(5));
            LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wLp.setMarginEnd(dp(6));
            wChip.setLayoutParams(wLp);
            wChip.setOnClickListener(v -> {
                activeBrushWidthIdx = idx;
                updateBrushUi();
            });
            brushWidthChips.add(wChip);
            colorRow.addView(wChip);
        }

        colorsScroll.addView(colorRow);
        panelBrush.addView(colorsScroll);
    }

    private void updateBrushUi() {
        for (int i = 0; i < brushColorDots.size(); i++) {
            int c = BRUSH_COLORS[i];
            boolean sel = (c == activeBrushColor);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(c);
            circle.setStroke(sel ? dp(3) : Math.max(1, dp(1)),
                    sel ? Color.WHITE : Color.argb(120, 255, 255, 255));
            brushColorDots.get(i).setBackground(circle);
            float scale = sel ? 1.15f : 0.94f;
            brushColorDots.get(i).setScaleX(scale);
            brushColorDots.get(i).setScaleY(scale);
        }
        for (int i = 0; i < brushWidthChips.size(); i++) {
            applySelectablePill(brushWidthChips.get(i), activeBrushWidthIdx == i);
        }
    }

    private void buildFiltersDrawer() {
        panelFilters = new HorizontalScrollView(this);
        panelFilters.setHorizontalScrollBarEnabled(false);
        panelFilters.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        filterThumbViews.clear();
        filterLabels.clear();
        filterFrames.clear();

        for (int i = 0; i < FILTER_NAMES.length; i++) {
            final int fIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    dp(68), ViewGroup.LayoutParams.WRAP_CONTENT);
            itemLp.setMarginEnd(dp(6));
            item.setLayoutParams(itemLp);

            FrameLayout thumbFrame = new FrameLayout(this);
            thumbFrame.setPadding(dp(2), dp(2), dp(2), dp(2));
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix(fIdx, 0f, 1f, 1f)));
            thumbFrame.addView(thumb, new FrameLayout.LayoutParams(dp(48), dp(48)));
            item.addView(thumbFrame, new LinearLayout.LayoutParams(dp(52), dp(52)));

            TextView lbl = new TextView(this);
            lbl.setText(FILTER_NAMES[i]);
            lbl.setTextSize(10.5f);
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setTextColor(Color.WHITE);
            lbl.setGravity(Gravity.CENTER);
            lbl.setSingleLine(true);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(5);
            item.addView(lbl, lLp);

            item.setOnClickListener(v -> {
                if (presetFilter != fIdx) {
                    presetFilter = fIdx;
                    canvasView.updateColorFilter();
                    pushHistoryState();
                    updateFilterCards();
                }
            });

            filterThumbViews.add(thumb);
            filterLabels.add(lbl);
            filterFrames.add(thumbFrame);
            row.addView(item);
        }
        panelFilters.addView(row);
    }

    private void updateFilterCards() {
        for (int i = 0; i < filterFrames.size(); i++) {
            boolean sel = (presetFilter == i);
            GradientDrawable border = new GradientDrawable();
            border.setCornerRadius(dp(8));
            border.setColor(Color.argb(60, 255, 255, 255));
            border.setStroke(sel ? dp(2) : Math.max(1, dp(1)),
                    sel ? accent : Color.argb(70, 255, 255, 255));
            filterFrames.get(i).setBackground(border);
            filterLabels.get(i).setTextColor(sel ? accent : Color.parseColor("#E2E8F0"));
        }
    }

    private void populateFilterThumbnails() {
        if (filterThumbBitmap == null) return;
        for (ImageView iv : filterThumbViews) {
            iv.setImageBitmap(filterThumbBitmap);
        }
    }

    private void buildAdjustDrawer() {
        panelAdjust = new LinearLayout(this);
        panelAdjust.setOrientation(LinearLayout.VERTICAL);
        panelAdjust.setVisibility(View.GONE);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), 0, dp(2), dp(4));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("כוונון תאורה וצבע");
        tvTitle.setTextSize(11.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setTextColor(Color.parseColor("#CBD5E1"));
        header.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton btnResetAdj = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_reset, accent, "איפוס כוונון", 28, 4, v -> {
                    brightnessOffset = 0f;
                    contrastFactor = 1f;
                    saturationFactor = 1f;
                    syncAdjustmentSliders();
                    canvasView.updateColorFilter();
                    pushHistoryState();
                });
        header.addView(btnResetAdj);
        panelAdjust.addView(header);

        tvBrightnessVal = new TextView(this);
        seekBrightness = addAdjustmentRow(panelAdjust, "בהירות", 50, tvBrightnessVal, p -> {
            brightnessOffset = (p - 50) * 1.6f;
            tvBrightnessVal.setText(formatSignedInt(p - 50));
            canvasView.updateColorFilter();
        });

        tvContrastVal = new TextView(this);
        seekContrast = addAdjustmentRow(panelAdjust, "ניגודיות", 50, tvContrastVal, p -> {
            contrastFactor = progressToContrast(p);
            tvContrastVal.setText(String.format(Locale.US, "%.1fx", contrastFactor));
            canvasView.updateColorFilter();
        });

        tvSaturationVal = new TextView(this);
        seekSaturation = addAdjustmentRow(panelAdjust, "רוויה", 50, tvSaturationVal, p -> {
            saturationFactor = p / 50f;
            tvSaturationVal.setText(formatSignedInt(p - 50));
            canvasView.updateColorFilter();
        });

        syncAdjustmentSliders();
    }

    private interface SliderCallback {
        void onChanged(int progress);
    }

    private SeekBar addAdjustmentRow(LinearLayout parent, String label, int initial, TextView valueView, SliderCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(2), 0, dp(2));

        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(Color.WHITE);
        tvLabel.setTextSize(12f);
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(tvLabel, new LinearLayout.LayoutParams(dp(58), ViewGroup.LayoutParams.WRAP_CONTENT));

        SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(initial);
        ThemeHelper.applySeekBarTint(sb, accent);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isSyncingSliders) return;
                if (fromUser) cb.onChanged(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!isSyncingSliders) {
                    pushHistoryState();
                }
            }
        });
        row.addView(sb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        valueView.setTextColor(Color.parseColor("#CBD5E1"));
        valueView.setTextSize(11f);
        valueView.setTypeface(Typeface.DEFAULT_BOLD);
        valueView.setGravity(Gravity.END);
        row.addView(valueView, new LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));

        parent.addView(row);
        return sb;
    }

    private static float progressToContrast(int progress) {
        if (progress <= 50) {
            return 0.5f + (progress / 50f) * 0.5f;
        }
        return 1.0f + ((progress - 50) / 50f) * 0.8f;
    }

    private static int contrastToProgress(float contrast) {
        if (contrast <= 1.0f) {
            return Math.max(0, Math.min(50, Math.round(((contrast - 0.5f) / 0.5f) * 50f)));
        }
        return Math.max(50, Math.min(100, 50 + Math.round(((contrast - 1.0f) / 0.8f) * 50f)));
    }

    private static String formatSignedInt(int val) {
        return val > 0 ? ("+" + val) : String.valueOf(val);
    }

    private void syncAdjustmentSliders() {
        isSyncingSliders = true;
        int bProg = Math.max(0, Math.min(100, Math.round(50 + brightnessOffset / 1.6f)));
        int cProg = contrastToProgress(contrastFactor);
        int sProg = Math.max(0, Math.min(100, Math.round(saturationFactor * 50f)));

        seekBrightness.setProgress(bProg);
        seekContrast.setProgress(cProg);
        seekSaturation.setProgress(sProg);

        tvBrightnessVal.setText(formatSignedInt(bProg - 50));
        tvContrastVal.setText(String.format(Locale.US, "%.1fx", contrastFactor));
        tvSaturationVal.setText(formatSignedInt(sProg - 50));
        isSyncingSliders = false;
    }

    private void applySelectablePill(View v, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(selected ? ColorUtils.setAlphaComponent(accent, 85) : Color.argb(45, 255, 255, 255));
        bg.setStroke(Math.max(1, dp(1)), selected ? accent : Color.argb(65, 255, 255, 255));
        v.setBackground(bg);
    }

    private void pushHistoryState() {
        EditorState snap = new EditorState(
                rotationDeg, flipH, flipV, cropMode, appliedCropRect, presetFilter,
                brightnessOffset, contrastFactor, saturationFactor, strokes
        );
        undoStack.add(snap);
        if (undoStack.size() > 35) {
            undoStack.remove(0);
        }
        redoStack.clear();
        updateUndoRedoButtons();
    }

    private void performUndo() {
        if (undoStack.size() <= 1) return;
        EditorState current = undoStack.remove(undoStack.size() - 1);
        redoStack.add(current);
        restoreState(undoStack.get(undoStack.size() - 1));
    }

    private void performRedo() {
        if (redoStack.isEmpty()) return;
        EditorState next = redoStack.remove(redoStack.size() - 1);
        undoStack.add(next);
        restoreState(next);
    }

    private void restoreState(EditorState state) {
        rotationDeg = state.rotationDeg;
        flipH = state.flipH;
        flipV = state.flipV;
        cropMode = state.cropMode;
        appliedCropRect.set(state.appliedCropRect);
        presetFilter = state.presetFilter;
        brightnessOffset = state.brightnessOffset;
        contrastFactor = state.contrastFactor;
        saturationFactor = state.saturationFactor;
        strokes.clear();
        for (BrushStroke s : state.strokes) {
            strokes.add(s.copy());
        }
        rebuildTransformedBitmap();
        if (cropOverlayView != null && activeDrawer == DRAWER_CROP) {
            cropOverlayView.beginCropSession(cropModeToAspectRatio(cropMode));
        }
        updateAllUiHighlights();
    }

    private void updateAllUiHighlights() {
        updateUndoRedoButtons();
        updateMirrorChips();
        updateCropChips();
        updateBrushUi();
        updateFilterCards();
        syncAdjustmentSliders();
        updateNavHighlight();
    }

    private void updateUndoRedoButtons() {
        boolean canUndo = undoStack.size() > 1;
        boolean canRedo = !redoStack.isEmpty();
        if (btnUndo != null) {
            btnUndo.setEnabled(canUndo);
            btnUndo.setAlpha(canUndo ? 1f : 0.32f);
        }
        if (btnRedo != null) {
            btnRedo.setEnabled(canRedo);
            btnRedo.setAlpha(canRedo ? 1f : 0.32f);
        }
    }

    private void rotateCropRectAndStrokes90() {
        float l = appliedCropRect.left;
        float t = appliedCropRect.top;
        float r = appliedCropRect.right;
        float b = appliedCropRect.bottom;
        appliedCropRect.set(1f - b, l, 1f - t, r);

        if (transformedBitmap == null || strokes.isEmpty()) return;
        int w = transformedBitmap.getWidth();
        int h = transformedBitmap.getHeight();
        Matrix m = new Matrix();
        m.postTranslate(-w / 2f, -h / 2f);
        m.postRotate(90f);
        m.postTranslate(h / 2f, w / 2f);
        for (BrushStroke s : strokes) {
            s.path.transform(m);
        }
    }

    private void flipCropRectAndStrokes(boolean horiz, boolean vert) {
        if (horiz) {
            float l = appliedCropRect.left;
            float r = appliedCropRect.right;
            appliedCropRect.left = 1f - r;
            appliedCropRect.right = 1f - l;
        }
        if (vert) {
            float t = appliedCropRect.top;
            float b = appliedCropRect.bottom;
            appliedCropRect.top = 1f - b;
            appliedCropRect.bottom = 1f - t;
        }
        if (transformedBitmap == null || strokes.isEmpty()) return;
        float cx = transformedBitmap.getWidth() / 2f;
        float cy = transformedBitmap.getHeight() / 2f;
        Matrix m = new Matrix();
        m.postScale(horiz ? -1f : 1f, vert ? -1f : 1f, cx, cy);
        for (BrushStroke s : strokes) {
            s.path.transform(m);
        }
    }

    private void loadInitialBitmap() {
        executor.execute(() -> {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(sourceFile.getAbsolutePath(), bounds);
            int sample = 1;
            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            originalBitmap = BitmapFactory.decodeFile(sourceFile.getAbsolutePath(), opts);
            if (originalBitmap != null) {
                int thumbSize = 128;
                int bw = originalBitmap.getWidth();
                int bh = originalBitmap.getHeight();
                float scale = Math.min((float) thumbSize / bw, (float) thumbSize / bh);
                int tw = Math.max(24, Math.round(bw * scale));
                int th = Math.max(24, Math.round(bh * scale));
                filterThumbBitmap = Bitmap.createScaledBitmap(originalBitmap, tw, th, true);
            }
            runOnUiThread(() -> {
                populateFilterThumbnails();
                rebuildTransformedBitmap();
            });
        });
    }

    private void rebuildTransformedBitmap() {
        if (originalBitmap == null || originalBitmap.isRecycled()) return;
        Bitmap oldTransformed = transformedBitmap;

        Matrix m = new Matrix();
        if (rotationDeg != 0) {
            m.postRotate(rotationDeg);
        }
        m.postScale(flipH ? -1f : 1f, flipV ? -1f : 1f);

        Bitmap oriented = Bitmap.createBitmap(
                originalBitmap, 0, 0, originalBitmap.getWidth(), originalBitmap.getHeight(), m, true);
        Bitmap nextTransformed = oriented;

        if (!isFullCropRect(appliedCropRect) && oriented != null) {
            int ow = oriented.getWidth();
            int oh = oriented.getHeight();
            int cx = Math.max(0, Math.min(ow - 1, Math.round(appliedCropRect.left * ow)));
            int cy = Math.max(0, Math.min(oh - 1, Math.round(appliedCropRect.top * oh)));
            int cw = Math.max(1, Math.min(ow - cx, Math.round(appliedCropRect.width() * ow)));
            int ch = Math.max(1, Math.min(oh - cy, Math.round(appliedCropRect.height() * oh)));
            nextTransformed = Bitmap.createBitmap(oriented, cx, cy, cw, ch);
            if (oriented != originalBitmap && oriented != nextTransformed && !oriented.isRecycled()) {
                oriented.recycle();
            }
        }

        transformedBitmap = nextTransformed;
        canvasView.setImageBitmap(transformedBitmap);
        canvasView.updateColorFilter();
        canvasView.invalidate();
        if (cropOverlayView != null) {
            cropOverlayView.invalidate();
        }

        if (oldTransformed != null && oldTransformed != originalBitmap && oldTransformed != nextTransformed && !oldTransformed.isRecycled()) {
            oldTransformed.recycle();
        }
    }

    private static ColorMatrix buildColorMatrix(int preset, float bOffset, float cFactor, float sFactor) {
        ColorMatrix combined = new ColorMatrix();

        float effectiveSat = sFactor;
        if (preset == 1) effectiveSat = sFactor * 1.38f;
        else if (preset == 4) effectiveSat = 0f;
        else if (preset == 5) effectiveSat = sFactor * 0.25f;
        else if (preset == 6) effectiveSat = sFactor * 0.72f;

        ColorMatrix sat = new ColorMatrix();
        sat.setSaturation(effectiveSat);
        combined.postConcat(sat);

        if (preset == 5) { // ספיה
            ColorMatrix sepia = new ColorMatrix(new float[]{
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
            });
            combined.postConcat(sepia);
        }

        float c = cFactor;
        if (preset == 1) c = cFactor * 1.15f;
        else if (preset == 4) c = cFactor * 1.08f;
        else if (preset == 6) c = cFactor * 0.92f;

        float translate = (-0.5f * c + 0.5f) * 255f + bOffset;
        if (preset == 6) translate += 14f;

        float rBoost = preset == 2 ? 18f : (preset == 3 ? -12f : (preset == 6 ? 10f : 0f));
        float gBoost = preset == 2 ? 6f : (preset == 3 ? 2f : (preset == 6 ? 4f : 0f));
        float bBoost = preset == 3 ? 22f : (preset == 2 ? -14f : (preset == 6 ? -8f : 0f));

        ColorMatrix bc = new ColorMatrix(new float[]{
                c, 0, 0, 0, translate + rBoost,
                0, c, 0, 0, translate + gBoost,
                0, 0, c, 0, translate + bBoost,
                0, 0, 0, 1, 0
        });
        combined.postConcat(bc);
        return combined;
    }

    public static final class ExportSpec {
        public final String fileName;
        public final Bitmap.CompressFormat compressFormat;
        public final int quality;

        public ExportSpec(String fileName, Bitmap.CompressFormat compressFormat, int quality) {
            this.fileName = fileName;
            this.compressFormat = compressFormat;
            this.quality = quality;
        }
    }

    public static ExportSpec resolveExportSpec(String originalFileName) {
        String cleanName = (originalFileName == null || originalFileName.trim().isEmpty())
                ? "image.png"
                : originalFileName.trim();
        int dot = cleanName.lastIndexOf('.');
        String baseName = dot > 0 ? cleanName.substring(0, dot) : cleanName;
        String origExt = dot > 0 ? cleanName.substring(dot) : "";
        String extLow = origExt.toLowerCase(Locale.ROOT);
        if (".png".equals(extLow)) {
            return new ExportSpec(cleanName, Bitmap.CompressFormat.PNG, 100);
        }
        if (".webp".equals(extLow)) {
            @SuppressWarnings("deprecation")
            Bitmap.CompressFormat webpFmt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? Bitmap.CompressFormat.WEBP_LOSSY
                    : Bitmap.CompressFormat.WEBP;
            return new ExportSpec(cleanName, webpFmt, 94);
        }
        if (".jpg".equals(extLow) || ".jpeg".equals(extLow) || ".jpe".equals(extLow) || ".jfif".equals(extLow)) {
            return new ExportSpec(cleanName, Bitmap.CompressFormat.JPEG, 94);
        }
        return new ExportSpec(baseName + ".png", Bitmap.CompressFormat.PNG, 100);
    }

    private void saveEditedImage() {
        if (activeDrawer == DRAWER_CROP && cropOverlayView != null && cropOverlayView.getVisibility() == View.VISIBLE) {
            commitInteractiveCrop();
        }
        if (transformedBitmap == null) return;
        final Bitmap base = transformedBitmap;
        final ColorMatrix cm = buildColorMatrix(presetFilter, brightnessOffset, contrastFactor, saturationFactor);
        final List<BrushStroke> strokesCopy = new ArrayList<>(strokes.size());
        for (BrushStroke s : strokes) strokesCopy.add(s.copy());
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this, "שמירת תמונה ערוכה", sourceFile.getName(), true);

        executor.execute(() -> {
            Bitmap outBitmap = null;
            File outFile = null;
            File stagingFile = null;
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                progress.updatePercent(sourceFile.getName(), 20, "מעבד תמונה");
                int w = Math.max(1, base.getWidth());
                int h = Math.max(1, base.getHeight());
                outBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(outBitmap);

                Paint imgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
                imgPaint.setColorFilter(new ColorMatrixColorFilter(cm));
                c.drawBitmap(base, 0f, 0f, imgPaint);

                Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                strokePaint.setStyle(Paint.Style.STROKE);
                strokePaint.setStrokeCap(Paint.Cap.ROUND);
                strokePaint.setStrokeJoin(Paint.Join.ROUND);
                int minDim = Math.min(w, h);
                for (BrushStroke s : strokesCopy) {
                    OperationProgressHelper.throwIfCancelled();
                    strokePaint.setColor(s.color);
                    strokePaint.setStrokeWidth(Math.max(4f, minDim * s.widthFraction));
                    c.drawPath(s.path, strokePaint);
                }

                OperationProgressHelper.throwIfCancelled();
                progress.updatePercent(sourceFile.getName(), 60, "בוחר מיקום שמירה");
                File outDir = sourceFile.getParentFile();
                if (outDir == null || !outDir.canWrite()) {
                    outDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
                }
                if (!outDir.exists()) outDir.mkdirs();

                ExportSpec spec = resolveExportSpec(sourceFile.getName());
                File candidate = new File(outDir, spec.fileName);
                boolean replaceExisting = false;
                if (candidate.exists()) {
                    FileConflictDialogHelper.Resolution decision = FileConflictDialogHelper.promptSync(
                            this, candidate, false, false, null);
                    if (decision == FileConflictDialogHelper.Resolution.CANCEL
                            || decision == FileConflictDialogHelper.Resolution.SKIP) {
                        throw new OperationProgressHelper.OperationCancelledException();
                    } else if (decision == FileConflictDialogHelper.Resolution.RENAME) {
                        outFile = StorageUtils.uniqueDestinationFile(outDir, spec.fileName);
                    } else {
                        replaceExisting = true;
                        outFile = candidate;
                    }
                } else {
                    outFile = candidate;
                }

                OperationProgressHelper.throwIfCancelled();
                progress.updatePercent(outFile.getName(), 80, "שומר לקובץ");
                stagingFile = new File(outDir, "." + outFile.getName() + ".tmp_edit_" + System.currentTimeMillis());
                try (FileOutputStream fos = new FileOutputStream(stagingFile)) {
                    if (!outBitmap.compress(spec.compressFormat, spec.quality, fos)) {
                        throw new IOException("Bitmap compression failed for " + outFile.getName());
                    }
                    fos.flush();
                }
                outBitmap.recycle();
                outBitmap = null;

                OperationProgressHelper.throwIfCancelled();
                if (replaceExisting && outFile.exists()) {
                    Files.deleteIfExists(outFile.toPath());
                }
                if (!stagingFile.renameTo(outFile)) {
                    Files.move(stagingFile.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                stagingFile = null;

                FileIndexDatabase.getInstance(this).upsertFile(outFile);
                FileScanCache.onFileAdded(this, outFile);
                try {
                    MediaScannerConnection.scanFile(
                            getApplicationContext(),
                            new String[]{outFile.getAbsolutePath()},
                            null,
                            null);
                } catch (Throwable ignoredScan) {
                }

                OperationProgressHelper.throwIfCancelled();
                progress.updatePercent(outFile.getName(), 100, "הושלם");
                progress.finish();
                final File finalOut = outFile;
                runOnUiThread(() -> {
                    lastSavedFile = finalOut;
                    btnShareSaved.setVisibility(View.VISIBLE);
                    Toast.makeText(this, "נשמר בהצלחה: " + finalOut.getName(), Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                if (outBitmap != null && !outBitmap.isRecycled()) outBitmap.recycle();
                if (stagingFile != null && stagingFile.exists()) {
                    stagingFile.delete();
                }
                progress.finish();
                final boolean cancelled = OperationProgressHelper.isCancellationException(e);
                runOnUiThread(() -> Toast.makeText(this,
                        cancelled ? "שמירת התמונה בוטלה" : ("שגיאה בשמירה: " + e.getMessage()), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void shareSavedFile() {
        if (lastSavedFile != null && lastSavedFile.exists()) {
            try {
                Uri uri = ShareUriHelper.getUriForAllowedFile(this, lastSavedFile);
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("image/*");
                share.putExtra(Intent.EXTRA_STREAM, uri);
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(share, "שיתוף תמונה ערוכה"));
            } catch (IllegalArgumentException scopeEx) {
                ShareUriHelper.notifyShareUnavailable(this);
            } catch (Exception e) {
                Toast.makeText(this, "שגיאה בשיתוף: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int dp(int v) {
        return ThemeHelper.dpScaled(this, v);
    }

    private class EditorCanvasView extends AppCompatImageView {
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix invMatrix = new Matrix();
        private final float[] ptBuf = new float[2];
        private Path activePath = null;

        EditorCanvasView() {
            super(ProImageEditorActivity.this);
            setScaleType(ScaleType.FIT_CENTER);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
        }

        void updateColorFilter() {
            setColorFilter(new ColorMatrixColorFilter(
                    buildColorMatrix(presetFilter, brightnessOffset, contrastFactor, saturationFactor)));
            invalidate();
        }

        private float[] mapViewToBitmap(float vx, float vy) {
            ptBuf[0] = vx;
            ptBuf[1] = vy;
            if (getImageMatrix().invert(invMatrix)) {
                invMatrix.mapPoints(ptBuf);
            }
            if (transformedBitmap != null) {
                ptBuf[0] = Math.max(0f, Math.min(transformedBitmap.getWidth(), ptBuf[0]));
                ptBuf[1] = Math.max(0f, Math.min(transformedBitmap.getHeight(), ptBuf[1]));
            }
            return ptBuf;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (transformedBitmap == null || strokes.isEmpty()) return;
            canvas.save();
            canvas.concat(getImageMatrix());
            int minDim = Math.min(transformedBitmap.getWidth(), transformedBitmap.getHeight());
            for (BrushStroke s : strokes) {
                strokePaint.setColor(s.color);
                strokePaint.setStrokeWidth(Math.max(4f, minDim * s.widthFraction));
                canvas.drawPath(s.path, strokePaint);
            }
            canvas.restore();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (!drawModeEnabled) {
                if (event.getActionMasked() == MotionEvent.ACTION_UP && activeDrawer != DRAWER_NONE) {
                    setDrawerMode(DRAWER_NONE);
                }
                return true;
            }
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            float[] imgPt = mapViewToBitmap(event.getX(), event.getY());
            float bx = imgPt[0];
            float by = imgPt[1];
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    activePath = new Path();
                    activePath.moveTo(bx, by);
                    activePath.lineTo(bx + 0.1f, by + 0.1f);
                    strokes.add(new BrushStroke(activePath, activeBrushColor, BRUSH_WIDTH_FRACTIONS[activeBrushWidthIdx]));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (activePath != null) {
                        activePath.lineTo(bx, by);
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (activePath != null) {
                        activePath = null;
                        pushHistoryState();
                    }
                    return true;
            }
            return super.onTouchEvent(event);
        }
    }

    /**
     * שכבת חיתוך אינטראקטיבית המאפשרת אחיזה חופשית בפינות, בקצוות האנכיים/אופקיים וגרירת מסגרת החיתוך.
     */
    private class CropOverlayView extends View {
        private static final int HANDLE_NONE = 0;
        private static final int HANDLE_TL = 1;
        private static final int HANDLE_TR = 2;
        private static final int HANDLE_BL = 3;
        private static final int HANDLE_BR = 4;
        private static final int HANDLE_LEFT = 5;
        private static final int HANDLE_RIGHT = 6;
        private static final int HANDLE_TOP = 7;
        private static final int HANDLE_BOTTOM = 8;
        private static final int HANDLE_MOVE = 9;

        private final RectF normRect = new RectF(0.06f, 0.06f, 0.94f, 0.94f);
        private final RectF imgBounds = new RectF();
        private final RectF screenCrop = new RectF();
        private final Paint scrimPaint = new Paint();
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private int activeHandle = HANDLE_NONE;
        private float lastX;
        private float lastY;

        CropOverlayView() {
            super(ProImageEditorActivity.this);
            scrimPaint.setColor(Color.argb(148, 0, 0, 0));
            scrimPaint.setStyle(Paint.Style.FILL);

            borderPaint.setColor(Color.WHITE);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(2f, dp(2)));

            gridPaint.setColor(Color.argb(95, 255, 255, 255));
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1f, dp(1)));

            handlePaint.setColor(accent);
            handlePaint.setStyle(Paint.Style.STROKE);
            handlePaint.setStrokeWidth(Math.max(4f, dp(3)));
            handlePaint.setStrokeCap(Paint.Cap.ROUND);
        }

        void beginCropSession(float aspectRatio) {
            if (aspectRatio > 0f) {
                applyAspectRatio(aspectRatio);
            } else {
                normRect.set(0.06f, 0.06f, 0.94f, 0.94f);
                invalidate();
            }
        }

        void applyAspectRatio(float aspectRatio) {
            if (aspectRatio <= 0f) {
                invalidate();
                return;
            }
            if (transformedBitmap == null) {
                normRect.set(0.1f, 0.1f, 0.9f, 0.9f);
                invalidate();
                return;
            }
            float bw = Math.max(1f, transformedBitmap.getWidth());
            float bh = Math.max(1f, transformedBitmap.getHeight());
            float imgAspect = bw / bh;
            float normW;
            float normH;
            if (aspectRatio >= imgAspect) {
                normW = 0.86f;
                normH = (normW * imgAspect) / aspectRatio;
            } else {
                normH = 0.86f;
                normW = (normH * aspectRatio) / imgAspect;
            }
            float l = (1f - normW) * 0.5f;
            float t = (1f - normH) * 0.5f;
            normRect.set(l, t, l + normW, t + normH);
            invalidate();
        }

        RectF getNormalizedSelection() {
            return new RectF(normRect);
        }

        private boolean updateImageBounds() {
            if (canvasView == null || transformedBitmap == null) return false;
            RectF r = new RectF(0f, 0f, transformedBitmap.getWidth(), transformedBitmap.getHeight());
            canvasView.getImageMatrix().mapRect(r);
            r.offset(canvasView.getPaddingLeft(), canvasView.getPaddingTop());
            if (r.width() < 10f || r.height() < 10f) return false;
            imgBounds.set(r);
            screenCrop.set(
                    imgBounds.left + normRect.left * imgBounds.width(),
                    imgBounds.top + normRect.top * imgBounds.height(),
                    imgBounds.left + normRect.right * imgBounds.width(),
                    imgBounds.top + normRect.bottom * imgBounds.height()
            );
            return true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!updateImageBounds()) return;

            // מעטה כהה מסביב לאזור החיתוך
            canvas.drawRect(imgBounds.left, imgBounds.top, imgBounds.right, screenCrop.top, scrimPaint);
            canvas.drawRect(imgBounds.left, screenCrop.bottom, imgBounds.right, imgBounds.bottom, scrimPaint);
            canvas.drawRect(imgBounds.left, screenCrop.top, screenCrop.left, screenCrop.bottom, scrimPaint);
            canvas.drawRect(screenCrop.right, screenCrop.top, imgBounds.right, screenCrop.bottom, scrimPaint);

            // רשת שלישים
            float cw = screenCrop.width();
            float ch = screenCrop.height();
            canvas.drawLine(screenCrop.left + cw / 3f, screenCrop.top, screenCrop.left + cw / 3f, screenCrop.bottom, gridPaint);
            canvas.drawLine(screenCrop.left + (2f * cw) / 3f, screenCrop.top, screenCrop.left + (2f * cw) / 3f, screenCrop.bottom, gridPaint);
            canvas.drawLine(screenCrop.left, screenCrop.top + ch / 3f, screenCrop.right, screenCrop.top + ch / 3f, gridPaint);
            canvas.drawLine(screenCrop.left, screenCrop.top + (2f * ch) / 3f, screenCrop.right, screenCrop.top + (2f * ch) / 3f, gridPaint);

            canvas.drawRect(screenCrop, borderPaint);

            float arm = Math.min(dp(20), Math.min(cw, ch) * 0.32f);
            float midArm = Math.min(dp(18), Math.min(cw, ch) * 0.28f);
            float l = screenCrop.left, t = screenCrop.top, r = screenCrop.right, b = screenCrop.bottom;

            // 4 פינות L
            canvas.drawLine(l, t, l + arm, t, handlePaint);
            canvas.drawLine(l, t, l, t + arm, handlePaint);
            canvas.drawLine(r - arm, t, r, t, handlePaint);
            canvas.drawLine(r, t, r, t + arm, handlePaint);
            canvas.drawLine(l, b, l + arm, b, handlePaint);
            canvas.drawLine(l, b - arm, l, b, handlePaint);
            canvas.drawLine(r - arm, b, r, b, handlePaint);
            canvas.drawLine(r, b - arm, r, b, handlePaint);

            // 4 קווי אחיזה במרכזי הקצוות
            float cx = screenCrop.centerX();
            float cy = screenCrop.centerY();
            canvas.drawLine(cx - midArm * 0.5f, t, cx + midArm * 0.5f, t, handlePaint);
            canvas.drawLine(cx - midArm * 0.5f, b, cx + midArm * 0.5f, b, handlePaint);
            canvas.drawLine(l, cy - midArm * 0.5f, l, cy + midArm * 0.5f, handlePaint);
            canvas.drawLine(r, cy - midArm * 0.5f, r, cy + midArm * 0.5f, handlePaint);
        }

        private int hitTestHandle(float x, float y) {
            float rad = dp(26);
            float l = screenCrop.left, t = screenCrop.top, r = screenCrop.right, b = screenCrop.bottom;
            if (Math.hypot(x - l, y - t) <= rad) return HANDLE_TL;
            if (Math.hypot(x - r, y - t) <= rad) return HANDLE_TR;
            if (Math.hypot(x - l, y - b) <= rad) return HANDLE_BL;
            if (Math.hypot(x - r, y - b) <= rad) return HANDLE_BR;
            if (Math.abs(x - l) <= rad && y >= t - rad && y <= b + rad) return HANDLE_LEFT;
            if (Math.abs(x - r) <= rad && y >= t - rad && y <= b + rad) return HANDLE_RIGHT;
            if (Math.abs(y - t) <= rad && x >= l - rad && x <= r + rad) return HANDLE_TOP;
            if (Math.abs(y - b) <= rad && x >= l - rad && x <= r + rad) return HANDLE_BOTTOM;
            if (x > l && x < r && y > t && y < b) return HANDLE_MOVE;
            return HANDLE_NONE;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (getVisibility() != View.VISIBLE || !updateImageBounds()) return false;
            float x = event.getX();
            float y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    activeHandle = hitTestHandle(x, y);
                    lastX = x;
                    lastY = y;
                    if (activeHandle != HANDLE_NONE && getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (activeHandle == HANDLE_NONE) return false;
                    float dx = (x - lastX) / Math.max(1f, imgBounds.width());
                    float dy = (y - lastY) / Math.max(1f, imgBounds.height());
                    lastX = x;
                    lastY = y;
                    final float minSize = 0.10f;
                    if (activeHandle == HANDLE_MOVE) {
                        float w = normRect.width();
                        float h = normRect.height();
                        float nl = Math.max(0f, Math.min(1f - w, normRect.left + dx));
                        float nt = Math.max(0f, Math.min(1f - h, normRect.top + dy));
                        normRect.set(nl, nt, nl + w, nt + h);
                    } else {
                        if (activeHandle == HANDLE_TL || activeHandle == HANDLE_BL || activeHandle == HANDLE_LEFT) {
                            normRect.left = Math.max(0f, Math.min(normRect.right - minSize, normRect.left + dx));
                        }
                        if (activeHandle == HANDLE_TR || activeHandle == HANDLE_BR || activeHandle == HANDLE_RIGHT) {
                            normRect.right = Math.min(1f, Math.max(normRect.left + minSize, normRect.right + dx));
                        }
                        if (activeHandle == HANDLE_TL || activeHandle == HANDLE_TR || activeHandle == HANDLE_TOP) {
                            normRect.top = Math.max(0f, Math.min(normRect.bottom - minSize, normRect.top + dy));
                        }
                        if (activeHandle == HANDLE_BL || activeHandle == HANDLE_BR || activeHandle == HANDLE_BOTTOM) {
                            normRect.bottom = Math.min(1f, Math.max(normRect.top + minSize, normRect.bottom + dy));
                        }
                    }
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    activeHandle = HANDLE_NONE;
                    return true;
            }
            return super.onTouchEvent(event);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
        if (canvasView != null) {
            canvasView.setImageDrawable(null);
        }
        if (transformedBitmap != null && transformedBitmap != originalBitmap && !transformedBitmap.isRecycled()) {
            transformedBitmap.recycle();
        }
        transformedBitmap = null;
        if (originalBitmap != null && !originalBitmap.isRecycled()) {
            originalBitmap.recycle();
        }
        originalBitmap = null;
        if (filterThumbBitmap != null && !filterThumbBitmap.isRecycled()) {
            filterThumbBitmap.recycle();
        }
        filterThumbBitmap = null;
    }
}
