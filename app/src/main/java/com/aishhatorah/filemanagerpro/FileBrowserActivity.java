package com.aishhatorah.filemanagerpro;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.aishhatorah.filemanagerpro.browser.AppBackupHelper;
import com.aishhatorah.filemanagerpro.browser.FolderSizeHelper;
import com.aishhatorah.filemanagerpro.browser.MultiSelectSheetHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * סייר קבצים מתקדם עם תפריט המבורגר מרכזי, Breadcrumbs אינטראקטיביים, בחירה מרובה,
 * דחיסה רב-פורמטית (+סיסמה), שינוי שם אצווה, שיתוף מרובה, גיבוי אפליקציות מפוצלות (.apks),
 * מצב קבצים חדשים עם ניקוי, פתיחה באמצעות, ושחזור גיבויי .bak.
 */
public class FileBrowserActivity extends AppCompatActivity {

    public static final String EXTRA_MODE = "extra_mode";
    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_INITIAL_DIR = "extra_initial_dir";

    public static final String MODE_INTERNAL = "INTERNAL";
    public static final String MODE_SD_CARD = "SD_CARD";
    public static final String MODE_USB_OTG = "USB_OTG";
    public static final String MODE_DOWNLOADS = "DOWNLOADS";
    public static final String MODE_IMAGES = "IMAGES";
    public static final String MODE_AUDIO = "AUDIO";
    public static final String MODE_VIDEOS = "VIDEOS";
    public static final String MODE_DOCUMENTS = "DOCUMENTS";
    public static final String MODE_APPS = "APPS";
    public static final String MODE_RECENT = "RECENT";
    public static final String MODE_RECYCLE_BIN = "RECYCLE_BIN";

    // לוח עריכה פנימי להעברה והעתקה בין תיקיות (תומך בקובץ בודד או מרובה)
    private static final List<File> clipboardFiles = new CopyOnWriteArrayList<>();
    private static boolean clipboardIsMove = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private final FolderSizeHelper folderSizeHelper = new FolderSizeHelper();
    private final AtomicInteger searchGeneration = new AtomicInteger(0);
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private final List<File> allLoadedFiles = new ArrayList<>();
    private final List<File> displayedFiles = new ArrayList<>();
    private final Set<String> selectedPaths = new HashSet<>();

    private final List<AppBackupHelper.InstalledAppEntry> allInstalledApps = new ArrayList<>();
    private final List<AppBackupHelper.InstalledAppEntry> displayedInstalledApps = new ArrayList<>();
    private boolean showingInstalledAppsTab = false;
    private boolean includeSystemApps = false;

    private String currentMode = MODE_INTERNAL;
    private String baseCategoryTitle;
    private File currentDir = null;
    private File rootBoundary = null;
    private File selectedCategoryFolder = null;
    private final Map<String, Integer> categoryFolderCounts = new ConcurrentHashMap<>();
    private final Map<String, File> categoryFolderFirstFile = new ConcurrentHashMap<>();
    private final Map<String, Long> cachedSizesByPath = new ConcurrentHashMap<>();
    private final Map<String, Long> cachedModifiedByPath = new ConcurrentHashMap<>();
    private String lastLoadedScopeKey = null;
    private Boolean appliedGridLayout = null;
    private int appliedSpanCount = -1;

    private int snapTheme = -1;
    private int snapCustomAccent = 0;
    private float snapUiScale = 1.0f;
    private String snapWallpaper = "";
    private int snapWallpaperBlur = 0;
    private boolean snapShowHidden = false;
    private boolean snapShowThumbnails = true;
    private boolean snapShowFolderThumbnails = false;
    private boolean snapShowFolderSizes = false;
    private int snapGlobalSortMode = PrefsManager.SORT_NAME;
    private boolean snapGlobalSortAsc = true;

    private boolean multiSelectMode = false;
    private boolean searchBarOpen = false;

    private TextView tvHeaderTitle;
    private ImageButton btnBackTop;
    private ImageButton btnQuickSearchTop;
    private ImageButton btnHamburger;
    private ImageButton btnMultiCancelTop;
    private ImageButton btnMultiSelectAllTop;
    private String normalTitleSnapshot = "";
    private HorizontalScrollView breadcrumbScroll;
    private LinearLayout breadcrumbContainer;
    private LinearLayout searchContainer;
    private LinearLayout searchStatusRow;
    private LinearLayout recentSearchContainer;
    private EditText etSearch;
    private LinearLayout appsTabBar;
    private Button btnTabApkFiles;
    private LinearLayout btnTabInstalledApps;
    private TextView tvTabInstalledApps;
    private ImageView ivTabInstalledChevron;
    private LinearLayout clipboardBar;
    private TextView tvClipboardStatus;
    private LinearLayout multiSelectBar;
    private MultiSelectSheetHelper multiSelectSheetHelper;
    private SwipeRefreshLayout swipeRefresh;
    private RecyclerView recyclerView;
    private ProgressBar loadingSpinner;
    private TextView tvEmptyState;
    private FileAdapter adapter;
    private InstalledAppsAdapter installedAdapter;
    private AudioPlayerManager.PlaybackListener miniAudioListener;

    private final Map<String, ScrollState> scrollStateByScope = new HashMap<>();
    private String lastInteractedPath = null;
    private Runnable pendingSearchRunnable = null;

    private static final class ScrollState {
        final int firstPos;
        final int topOffset;
        final String selectedPath;

        ScrollState(int firstPos, int topOffset, String selectedPath) {
            this.firstPos = firstPos;
            this.topOffset = topOffset;
            this.selectedPath = selectedPath;
        }
    }

    private FrameLayout rightFastScrollContainer;
    private View rightFastScrollThumb;
    private boolean isDraggingFastScroll = false;
    private StorageHotplugMonitor storageHotplugMonitor;
    private LinearLayout rootContainer;
    private final Handler fastScrollHideHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideFastScrollRunnable = () -> {
        if (rightFastScrollContainer != null && !isDraggingFastScroll) {
            rightFastScrollContainer.setVisibility(View.GONE);
        }
    };

    private int theme;
    private int bgColor;
    private int cardColor;
    private int textPrimary;
    private int textSecondary;
    private int accent;
    private int divider;

    private int dp(float val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private void runOnUiIfAlive(Runnable task) {
        if (task == null || isFinishing() || isDestroyed()) return;
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                task.run();
            }
        });
    }

    private void submitBgTask(Runnable task) {
        if (task == null || isFinishing() || isDestroyed() || executor.isShutdown()) return;
        try {
            executor.execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void submitSearchTask(Runnable task) {
        if (task == null || isFinishing() || isDestroyed() || searchExecutor.isShutdown()) return;
        try {
            searchExecutor.execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent launch = getIntent();
        boolean externalCaller = isExternalLaunchIntent(launch);
        currentMode = launch != null ? launch.getStringExtra(EXTRA_MODE) : null;
        if (currentMode == null || (externalCaller && MODE_RECYCLE_BIN.equals(currentMode))) {
            currentMode = MODE_INTERNAL;
        }
        if (BuildConfig.KOSHER) {
            if (MODE_VIDEOS.equals(currentMode)) {
                Toast.makeText(this, getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            if (MODE_DOWNLOADS.equals(currentMode)) {
                finish();
                return;
            }
        }
        String title = launch != null ? launch.getStringExtra(EXTRA_TITLE) : null;
        if (title == null) title = getString(R.string.cat_internal);
        baseCategoryTitle = title;

        theme = PrefsManager.getThemeMode(this);
        captureSettingsSnapshot();
        ThemeHelper.applyWindowStatusBar(this, theme);
        bgColor = ThemeHelper.getBgColor(this, theme);
        cardColor = ThemeHelper.getCardColor(this, theme);
        textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        accent = ThemeHelper.getAccentColor(this, theme);
        divider = ThemeHelper.getDividerColor(this, theme);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rootContainer = root;
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        final boolean compactScreen = ThemeHelper.isCompactLandscape(this) || ThemeHelper.isSmallScreen(this);

        // סרגל כותרת עליון מעוגל כלפי מעלה (ללא תמונת רקע בתוכו)
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(compactScreen ? 5 : 8), dp(8), dp(compactScreen ? 6 : 10));
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);

        btnMultiCancelTop = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_close, textSecondary, getString(R.string.browser_cd_cancel_multiselect), 40, 8, v -> exitMultiSelectMode());
        btnMultiCancelTop.setVisibility(View.GONE);
        topBar.addView(btnMultiCancelTop);

        btnBackTop = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, getString(R.string.btn_back), 40, 8, v -> navigateUpOrFinish());
        topBar.addView(btnBackTop);

        tvHeaderTitle = new TextView(this);
        tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvHeaderTitle.setTextSize(ThemeHelper.spScaled(this, compactScreen ? 15f : 16.5f));
        tvHeaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvHeaderTitle.setTextColor(textPrimary);
        tvHeaderTitle.setMaxLines(1);
        tvHeaderTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvHeaderTitle);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMarginStart(dp(4));
        titleLp.setMarginEnd(dp(4));
        topBar.addView(tvHeaderTitle, titleLp);

        btnQuickSearchTop = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_search, accent, getString(R.string.browser_cd_search), 40, 8, v -> toggleSearchBar(!searchBarOpen));
        topBar.addView(btnQuickSearchTop);

        btnHamburger = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_menu_hamburger, accent, getString(R.string.browser_cd_menu), 40, 8, v -> showHamburgerMenu());
        topBar.addView(btnHamburger);

        btnMultiSelectAllTop = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_multiselect, accent, getString(R.string.browser_cd_select_all), 40, 8, v -> {
                    if (selectedPaths.size() == displayedFiles.size()) {
                        exitMultiSelectMode();
                    } else {
                        for (File f : displayedFiles) selectedPaths.add(f.getAbsolutePath());
                        updateMultiSelectUi();
                    }
                });
        btnMultiSelectAllTop.setVisibility(View.GONE);
        topBar.addView(btnMultiSelectAllTop);

        root.addView(topBar);

        // סרגל Breadcrumbs אינטראקטיבי לחיץ
        breadcrumbScroll = new HorizontalScrollView(this);
        breadcrumbScroll.setHorizontalScrollBarEnabled(false);
        breadcrumbScroll.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        breadcrumbScroll.setPadding(dp(12), dp(6), dp(12), dp(5));
        breadcrumbContainer = new LinearLayout(this);
        breadcrumbContainer.setOrientation(LinearLayout.HORIZONTAL);
        breadcrumbContainer.setGravity(Gravity.CENTER_VERTICAL);
        breadcrumbScroll.addView(breadcrumbContainer);
        root.addView(breadcrumbScroll);

        // תיבת חיפוש נפתחת עם שמירת חיפושים אחרונים
        searchContainer = new LinearLayout(this);
        searchContainer.setOrientation(LinearLayout.VERTICAL);
        searchContainer.setPadding(dp(10), dp(4), dp(10), dp(6));
        searchContainer.setVisibility(View.GONE);

        LinearLayout searchInputRow = new LinearLayout(this);
        searchInputRow.setOrientation(LinearLayout.HORIZONTAL);
        searchInputRow.setGravity(Gravity.CENTER_VERTICAL);

        etSearch = new EditText(this);
        etSearch.setHint(R.string.search_hint);
        etSearch.setHintTextColor(textSecondary);
        etSearch.setSingleLine(true);
        etSearch.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etSearch.setTextColor(textPrimary);
        etSearch.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        etSearch.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 12f, true, false));
        etSearch.setPadding(dp(12), dp(8), dp(12), dp(8));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                final String q = s != null ? s.toString() : "";
                if (pendingSearchRunnable != null) {
                    fastScrollHideHandler.removeCallbacks(pendingSearchRunnable);
                }
                searchGeneration.incrementAndGet();
                long delayMs = q.trim().isEmpty() ? 0L : 120L;
                if (q.trim().isEmpty()) {
                    setSearchIndicatorActive(false);
                }
                pendingSearchRunnable = () -> {
                    pendingSearchRunnable = null;
                    if (!isFinishing() && !isDestroyed()) {
                        filterCurrentList(q);
                    }
                };
                fastScrollHideHandler.postDelayed(pendingSearchRunnable, delayMs);
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                if (pendingSearchRunnable != null) {
                    fastScrollHideHandler.removeCallbacks(pendingSearchRunnable);
                    pendingSearchRunnable = null;
                }
                String q = etSearch.getText().toString().trim();
                if (!q.isEmpty()) {
                    PrefsManager.addRecentSearch(this, q);
                    renderRecentSearches();
                }
                filterCurrentList(q);
                return true;
            }
            return false;
        });
        searchInputRow.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton btnRunSearch = new ImageButton(this);
        btnRunSearch.setImageResource(R.drawable.ic_search);
        btnRunSearch.setColorFilter(accent);
        btnRunSearch.setBackgroundColor(Color.TRANSPARENT);
        btnRunSearch.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnRunSearch.setContentDescription(getString(R.string.browser_cd_search));
        btnRunSearch.setOnClickListener(v -> {
            if (pendingSearchRunnable != null) {
                fastScrollHideHandler.removeCallbacks(pendingSearchRunnable);
                pendingSearchRunnable = null;
            }
            String q = etSearch.getText().toString().trim();
            if (!q.isEmpty()) {
                PrefsManager.addRecentSearch(this, q);
                renderRecentSearches();
            }
            filterCurrentList(q);
        });
        searchInputRow.addView(btnRunSearch, new LinearLayout.LayoutParams(dp(38), dp(38)));

        ImageButton btnCloseSearch = new ImageButton(this);
        btnCloseSearch.setImageResource(R.drawable.ic_close);
        btnCloseSearch.setColorFilter(textSecondary);
        btnCloseSearch.setBackgroundColor(Color.TRANSPARENT);
        btnCloseSearch.setPadding(dp(8), dp(8), dp(8), dp(8));
        btnCloseSearch.setContentDescription(getString(R.string.search_close_cd));
        btnCloseSearch.setOnClickListener(v -> {
            setSearchIndicatorActive(false);
            etSearch.setText("");
            toggleSearchBar(false);
        });
        searchInputRow.addView(btnCloseSearch, new LinearLayout.LayoutParams(dp(38), dp(38)));
        searchContainer.addView(searchInputRow);

        searchStatusRow = new LinearLayout(this);
        searchStatusRow.setOrientation(LinearLayout.HORIZONTAL);
        searchStatusRow.setGravity(Gravity.CENTER_VERTICAL);
        searchStatusRow.setPadding(dp(4), dp(4), dp(4), dp(2));
        searchStatusRow.setVisibility(View.GONE);

        ProgressBar searchStatusSpinner = new ProgressBar(this);
        searchStatusSpinner.setIndeterminate(true);
        searchStatusSpinner.setIndeterminateTintList(ColorStateList.valueOf(accent));
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        spLp.setMarginEnd(dp(6));
        searchStatusRow.addView(searchStatusSpinner, spLp);

        TextView tvSearchStatus = new TextView(this);
        tvSearchStatus.setText(R.string.search_in_progress);
        tvSearchStatus.setTextColor(textSecondary);
        tvSearchStatus.setTextSize(ThemeHelper.spScaled(this, 12f));
        searchStatusRow.addView(tvSearchStatus);
        searchContainer.addView(searchStatusRow);

        HorizontalScrollView recentScroll = new HorizontalScrollView(this);
        recentScroll.setHorizontalScrollBarEnabled(false);
        recentSearchContainer = new LinearLayout(this);
        recentSearchContainer.setOrientation(LinearLayout.HORIZONTAL);
        recentSearchContainer.setGravity(Gravity.CENTER_VERTICAL);
        recentSearchContainer.setPadding(dp(2), dp(6), dp(2), dp(2));
        recentScroll.addView(recentSearchContainer);
        searchContainer.addView(recentScroll);

        root.addView(searchContainer);

        // לשוניות אפליקציות — תמיד שתי תגיות בלבד ('קבצי APK במכשיר' ו-'אפליקציות מותקנות' עם חץ בועה ל'הצג גם מערכת')
        appsTabBar = new LinearLayout(this);
        appsTabBar.setOrientation(LinearLayout.HORIZONTAL);
        appsTabBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        appsTabBar.setGravity(Gravity.CENTER_VERTICAL);
        appsTabBar.setPadding(dp(10), dp(compactScreen ? 2 : 4), dp(10), dp(compactScreen ? 4 : 6));
        appsTabBar.setVisibility(MODE_APPS.equals(currentMode) ? View.VISIBLE : View.GONE);

        btnTabApkFiles = createTabChip(getString(R.string.browser_tab_apk_files), true);
        btnTabApkFiles.setOnClickListener(v -> {
            showingInstalledAppsTab = false;
            refreshAppsTabUi();
            loadFilesForCurrentMode(false);
        });
        appsTabBar.addView(btnTabApkFiles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnTabInstalledApps = new LinearLayout(this);
        btnTabInstalledApps.setOrientation(LinearLayout.HORIZONTAL);
        btnTabInstalledApps.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        btnTabInstalledApps.setGravity(Gravity.CENTER);
        btnTabInstalledApps.setPadding(dp(8), dp(7), dp(8), dp(7));

        tvTabInstalledApps = new TextView(this);
        tvTabInstalledApps.setText(R.string.browser_tab_installed_apps);
        tvTabInstalledApps.setTextSize(ThemeHelper.spScaled(this, 12f));
        tvTabInstalledApps.setTypeface(Typeface.DEFAULT_BOLD);
        tvTabInstalledApps.setSingleLine(true);
        tvTabInstalledApps.setEllipsize(TextUtils.TruncateAt.END);
        btnTabInstalledApps.addView(tvTabInstalledApps);

        ivTabInstalledChevron = new ImageView(this);
        ivTabInstalledChevron.setImageResource(R.drawable.ic_chevron_down);
        ivTabInstalledChevron.setContentDescription(getString(R.string.browser_cd_apps_filter));
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        chevLp.setMarginStart(dp(4));
        btnTabInstalledApps.addView(ivTabInstalledChevron, chevLp);

        View.OnClickListener showSystemAppsBubble = v -> {
            if (!showingInstalledAppsTab) {
                showingInstalledAppsTab = true;
                refreshAppsTabUi();
                loadInstalledAppsAsync();
                return;
            }
            GlassAnchoredPopoverHelper.showMenu(
                    this,
                    btnTabInstalledApps,
                    null,
                    null,
                    Collections.singletonList(GlassAnchoredPopoverHelper.OptionItem.selectable(
                            getString(R.string.browser_show_system_apps),
                            R.drawable.ic_apps,
                            includeSystemApps,
                            () -> {
                                includeSystemApps = !includeSystemApps;
                                refreshAppsTabUi();
                                filterCurrentList(etSearch.getText().toString());
                            }
                    )),
                    false
            );
        };
        btnTabInstalledApps.setOnClickListener(showSystemAppsBubble);
        ivTabInstalledChevron.setOnClickListener(v -> {
            if (!showingInstalledAppsTab) {
                showingInstalledAppsTab = true;
                refreshAppsTabUi();
                loadInstalledAppsAsync();
            }
            GlassAnchoredPopoverHelper.showMenu(
                    this,
                    btnTabInstalledApps,
                    null,
                    null,
                    Collections.singletonList(GlassAnchoredPopoverHelper.OptionItem.selectable(
                            getString(R.string.browser_show_system_apps),
                            R.drawable.ic_apps,
                            includeSystemApps,
                            () -> {
                                includeSystemApps = !includeSystemApps;
                                refreshAppsTabUi();
                                filterCurrentList(etSearch.getText().toString());
                            }
                    )),
                    false
            );
        });

        LinearLayout.LayoutParams itLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        itLp.setMarginStart(dp(6));
        appsTabBar.addView(btnTabInstalledApps, itLp);
        refreshAppsTabUi();
        root.addView(appsTabBar);

        // באנר הדבקה זכוכיתי צף ומעוגל (העתקה / גזירה)
        int onAccent = ThemeHelper.getOnAccentTextColor(accent);
        boolean isDarkClip = ThemeHelper.isDarkSurface(this, theme);
        clipboardBar = new LinearLayout(this);
        clipboardBar.setOrientation(LinearLayout.HORIZONTAL);
        clipboardBar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable clipBg = new GradientDrawable();
        clipBg.setCornerRadius(dp(16));
        int tintedClipSurface = ColorUtils.blendARGB(cardColor, accent, isDarkClip ? 0.22f : 0.14f);
        clipBg.setColor(ColorUtils.setAlphaComponent(tintedClipSurface, isDarkClip ? 235 : 242));
        clipBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, 145));
        clipboardBar.setBackground(clipBg);
        clipboardBar.setElevation(dp(4));
        clipboardBar.setPadding(dp(12), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams clipBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clipBarLp.setMargins(dp(12), dp(4), dp(12), dp(6));
        clipboardBar.setLayoutParams(clipBarLp);
        clipboardBar.setVisibility(View.GONE);

        ImageView ivClipIcon = new ImageView(this);
        ivClipIcon.setImageResource(R.drawable.ic_paste);
        ivClipIcon.setColorFilter(accent);
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        ciLp.setMarginEnd(dp(8));
        clipboardBar.addView(ivClipIcon, ciLp);

        tvClipboardStatus = new TextView(this);
        tvClipboardStatus.setTextColor(textPrimary);
        tvClipboardStatus.setTypeface(Typeface.DEFAULT_BOLD);
        tvClipboardStatus.setTextSize(12.5f);
        tvClipboardStatus.setMaxLines(1);
        tvClipboardStatus.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        clipboardBar.addView(tvClipboardStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnPasteHere = new Button(this);
        btnPasteHere.setText(R.string.browser_paste_here);
        btnPasteHere.setAllCaps(false);
        btnPasteHere.setTextSize(12f);
        btnPasteHere.setTextColor(onAccent);
        btnPasteHere.setTypeface(Typeface.DEFAULT_BOLD);
        btnPasteHere.setMinHeight(0);
        btnPasteHere.setMinimumHeight(0);
        btnPasteHere.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable pastePillBg = new GradientDrawable();
        pastePillBg.setCornerRadius(dp(12));
        pastePillBg.setColor(accent);
        btnPasteHere.setBackground(pastePillBg);
        btnPasteHere.setStateListAnimator(null);
        btnPasteHere.setElevation(0f);
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        phLp.setMarginStart(dp(6));
        phLp.setMarginEnd(dp(4));
        btnPasteHere.setLayoutParams(phLp);
        btnPasteHere.setOnClickListener(v -> executePasteHere());
        clipboardBar.addView(btnPasteHere);

        ImageButton btnCancelClip = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_close, textSecondary, getString(R.string.browser_paste_cancel), 34, 7, v -> {
                    clipboardFiles.clear();
                    updateClipboardBar();
                });
        clipboardBar.addView(btnCancelClip);
        root.addView(clipboardBar);

        // מסגרת רשימה שקופה-זכוכית קריאה + פס הרצה מהיר בצד ימין + חיווי טעינה
        FrameLayout listStageFrame = new FrameLayout(this);
        listStageFrame.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (ThemeHelper.hasWallpaper(this)) {
            boolean isDark = ThemeHelper.isDarkSurface(this, theme);
            listStageFrame.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(
                    bgColor, isDark ? 128 : 148));
        }

        swipeRefresh = new SwipeRefreshLayout(this);
        swipeRefresh.setColorSchemeColors(accent, Color.parseColor("#0284C7"));
        swipeRefresh.setOnRefreshListener(() -> {
            if (MODE_APPS.equals(currentMode) && showingInstalledAppsTab) {
                loadInstalledAppsAsync();
            } else {
                loadFilesForCurrentMode(true);
            }
        });

        FrameLayout innerSwipeContent = new FrameLayout(this);

        tvEmptyState = new TextView(this);
        tvEmptyState.setText(R.string.browser_empty_list);
        tvEmptyState.setTextColor(textSecondary);
        tvEmptyState.setTextSize(ThemeHelper.spScaled(this, 14f));
        tvEmptyState.setGravity(Gravity.CENTER);
        tvEmptyState.setPadding(dp(20), dp(44), dp(20), dp(20));
        tvEmptyState.setVisibility(View.GONE);
        innerSwipeContent.addView(tvEmptyState, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        loadingSpinner = new ProgressBar(this);
        loadingSpinner.setIndeterminateTintList(ColorStateList.valueOf(accent));
        loadingSpinner.setVisibility(View.GONE);
        innerSwipeContent.addView(loadingSpinner, new FrameLayout.LayoutParams(
                dp(36), dp(36), Gravity.CENTER));

        recyclerView = new RecyclerView(this);
        recyclerView.setHasFixedSize(false);
        recyclerView.setItemAnimator(null);
        recyclerView.setItemViewCacheSize(24);
        recyclerView.setClipToPadding(false);
        recyclerView.setPadding(dp(2), dp(2), dp(16), dp(12));
        recyclerView.addItemDecoration(new RecyclerView.ItemDecoration() {
            private final Paint divPaint = new Paint();

            @Override
            public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                divPaint.setColor(divider);
                divPaint.setStrokeWidth(Math.max(1f, dp(1)));
                int count = parent.getChildCount();
                boolean grid = Boolean.TRUE.equals(appliedGridLayout) && !showingInstalledAppsTab;
                int leftEdge = parent.getPaddingLeft();
                int rightEdge = parent.getWidth() - parent.getPaddingRight();
                for (int i = 0; i < count; i++) {
                    View child = parent.getChildAt(i);
                    float bottom = child.getBottom();
                    c.drawLine(grid ? child.getLeft() : leftEdge, bottom, grid ? child.getRight() : rightEdge, bottom, divPaint);
                    if (grid && child.getRight() < rightEdge - dp(2)) {
                        float rx = child.getRight();
                        c.drawLine(rx, child.getTop(), rx, child.getBottom(), divPaint);
                    }
                }
            }
        });
        applyFolderLayoutMode();
        adapter = new FileAdapter();
        installedAdapter = new InstalledAppsAdapter();
        recyclerView.setAdapter(adapter);

        ItemTouchHelper swipeToMultiHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT) {
            private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private boolean crossedThreshold = false;
            private int lastSwipingPos = RecyclerView.NO_POSITION;

            @Override
            public int getSwipeDirs(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
                if (showingInstalledAppsTab || multiSelectMode || MODE_RECYCLE_BIN.equals(currentMode)) {
                    return 0;
                }
                int pos = vh.getAdapterPosition();
                if (pos < 0 || pos >= displayedFiles.size()) return 0;
                return super.getSwipeDirs(rv, vh);
            }

            @Override
            public float getSwipeThreshold(@NonNull RecyclerView.ViewHolder viewHolder) {
                return 0.14f;
            }

            @Override
            public float getSwipeEscapeVelocity(float defaultValue) {
                return defaultValue * 0.55f;
            }

            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh,
                                    float dX, float dY, int actionState, boolean isCurrentlyActive) {
                if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
                    super.onChildDraw(c, rv, vh, dX, dY, actionState, isCurrentlyActive);
                    return;
                }
                View itemView = vh.itemView;
                int pos = vh.getAdapterPosition();
                if (pos != lastSwipingPos) {
                    lastSwipingPos = pos;
                    crossedThreshold = false;
                }
                float width = Math.max(1f, rv.getWidth());
                float triggerDist = width * 0.14f;
                float maxShift = width * 0.24f;
                float absDx = Math.abs(dX);
                float damped = Math.signum(dX) * Math.min(absDx * 0.68f, maxShift);

                if (isCurrentlyActive) {
                    boolean nowCrossed = absDx >= triggerDist;
                    if (nowCrossed && !crossedThreshold) {
                        crossedThreshold = true;
                        itemView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    } else if (!nowCrossed && crossedThreshold) {
                        crossedThreshold = false;
                    }
                } else if (absDx == 0f) {
                    crossedThreshold = false;
                }

                if (Math.abs(damped) > dp(4)) {
                    float progress = Math.min(1f, absDx / triggerDist);
                    float centerY = (itemView.getTop() + itemView.getBottom()) * 0.5f;
                    float pillRadius = dp(18);
                    float iconCenterX = dX > 0
                            ? Math.min(itemView.getLeft() + Math.abs(damped) * 0.5f, itemView.getLeft() + dp(34))
                            : Math.max(itemView.getRight() - Math.abs(damped) * 0.5f, itemView.getRight() - dp(34));

                    pillPaint.setColor(ColorUtils.setAlphaComponent(accent, Math.round(55 + 185 * progress)));
                    RectF pillRect = new RectF(
                            iconCenterX - dp(20), centerY - dp(16),
                            iconCenterX + dp(20), centerY + dp(16));
                    c.drawRoundRect(pillRect, pillRadius, pillRadius, pillPaint);

                    Drawable icon = ContextCompat.getDrawable(FileBrowserActivity.this,
                            progress >= 0.99f ? R.drawable.ic_check : R.drawable.ic_multiselect);
                    if (icon != null) {
                        icon = icon.mutate();
                        icon.setTint(ThemeHelper.getOnAccentTextColor(accent));
                        int half = Math.round(dp(9) * (0.75f + 0.25f * progress));
                        icon.setBounds(
                                Math.round(iconCenterX - half), Math.round(centerY - half),
                                Math.round(iconCenterX + half), Math.round(centerY + half));
                        icon.setAlpha(Math.round(140 + 115 * progress));
                        icon.draw(c);
                    }
                }

                super.onChildDraw(c, rv, vh, damped, dY, actionState, isCurrentlyActive);
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {
                crossedThreshold = false;
                lastSwipingPos = RecyclerView.NO_POSITION;
                vh.itemView.setTranslationX(0f);
                int pos = vh.getAdapterPosition();
                if (pos >= 0 && pos < displayedFiles.size()) {
                    File f = displayedFiles.get(pos);
                    enterMultiSelectMode(f);
                } else {
                    adapter.notifyDataSetChanged();
                }
            }
        });
        swipeToMultiHelper.attachToRecyclerView(recyclerView);

        innerSwipeContent.addView(recyclerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        swipeRefresh.setOnChildScrollUpCallback((parent, child) ->
                recyclerView != null && recyclerView.canScrollVertically(-1));
        swipeRefresh.addView(innerSwipeContent, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        listStageFrame.addView(swipeRefresh, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildRightFastScrollerOverlay(listStageFrame);

        root.addView(listStageFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // סרגל בחירה מרובה תחתון (סעיף 5, 43)
        multiSelectSheetHelper = new MultiSelectSheetHelper(
                this, theme, cardColor, textPrimary, textSecondary, accent,
                new MultiSelectSheetHelper.ActionsListener() {
                    @Override public void onCopy() { multiCopy(false); }
                    @Override public void onMove() { multiCopy(true); }
                    @Override public void onShare() { multiShare(); }
                    @Override public void onCompress() { promptMultiFormatCompress(getSelectedFilesList()); }
                    @Override public void onBatchRename() { promptBatchRename(getSelectedFilesList()); }
                    @Override public void onDelete() { multiDelete(); }
                });
        multiSelectBar = multiSelectSheetHelper.createSheet();
        multiSelectBar.setVisibility(View.GONE);
        root.addView(multiSelectBar);

        miniAudioListener = MiniAudioBarHelper.attachOverlay(this, listStageFrame, recyclerView);

        setContentView(root);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (multiSelectMode) {
                    exitMultiSelectMode();
                    return;
                }
                navigateUpOrFinish();
            }
        });

        initInitialDirectory();
        updateClipboardBar();
        loadFilesForCurrentMode(false);

        storageHotplugMonitor = new StorageHotplugMonitor(this, () -> {
            if (isFinishing() || isDestroyed()) return;
            handleStorageHotplugRefresh();
        });
        storageHotplugMonitor.register();
    }

    private void handleStorageHotplugRefresh() {
        if (MODE_USB_OTG.equals(currentMode)) {
            List<StorageUtils.StorageStat> otgs = StorageUtils.getConnectedUsbOtgVolumes(this);
            if ((currentDir == null || !currentDir.exists()) && !otgs.isEmpty() && otgs.get(0).root != null) {
                rootBoundary = otgs.get(0).root;
                currentDir = rootBoundary;
                loadFilesForCurrentMode(false);
            } else if (otgs.isEmpty() && currentDir != null) {
                rootBoundary = null;
                currentDir = null;
                loadFilesForCurrentMode(false);
            }
        } else if (MODE_SD_CARD.equals(currentMode)) {
            StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
            if ((currentDir == null || !currentDir.exists()) && sd.available && sd.root != null) {
                rootBoundary = sd.root;
                currentDir = rootBoundary;
                loadFilesForCurrentMode(false);
            } else if ((!sd.available || sd.root == null) && currentDir != null) {
                rootBoundary = null;
                currentDir = null;
                loadFilesForCurrentMode(false);
            }
        }
    }

    private Button createTabChip(String text, boolean active) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTextSize(ThemeHelper.spScaled(this, 12f));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(8), dp(7), dp(8), dp(7));
        styleTabChipBackground(b, active);
        b.setTextColor(active ? ThemeHelper.getOnAccentTextColor(accent) : textPrimary);
        return b;
    }

    private void styleTabChipBackground(View v, boolean active) {
        if (v == null) return;
        boolean isDark = ThemeHelper.isDarkSurface(this, theme);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(12));
        gd.setColor(active
                ? accent
                : androidx.core.graphics.ColorUtils.setAlphaComponent(cardColor, isDark ? 185 : 210));
        v.setBackground(gd);
        v.setStateListAnimator(null);
        v.setElevation(0f);
    }

    private void refreshAppsTabUi() {
        styleTabChipBackground(btnTabApkFiles, !showingInstalledAppsTab);
        if (btnTabApkFiles != null) {
            btnTabApkFiles.setTextColor(!showingInstalledAppsTab
                    ? ThemeHelper.getOnAccentTextColor(accent) : textPrimary);
        }
        styleTabChipBackground(btnTabInstalledApps, showingInstalledAppsTab);
        int installedFg = showingInstalledAppsTab
                ? ThemeHelper.getOnAccentTextColor(accent) : textPrimary;
        if (tvTabInstalledApps != null) {
            tvTabInstalledApps.setTextColor(installedFg);
        }
        if (ivTabInstalledChevron != null) {
            ivTabInstalledChevron.setColorFilter(installedFg);
        }
        if (recyclerView != null) {
            recyclerView.setAdapter(showingInstalledAppsTab ? installedAdapter : adapter);
            if (showingInstalledAppsTab) {
                recyclerView.setLayoutManager(new LinearLayoutManager(this));
            } else {
                applyFolderLayoutMode();
            }
        }
    }

    private void setSearchIndicatorActive(boolean active) {
        if (searchStatusRow != null && !isFinishing() && !isDestroyed()) {
            searchStatusRow.setVisibility(active ? View.VISIBLE : View.GONE);
        }
    }

    private void toggleSearchBar(boolean open) {
        searchBarOpen = open;
        searchContainer.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            renderRecentSearches();
            etSearch.requestFocus();
        } else {
            if (pendingSearchRunnable != null) {
                fastScrollHideHandler.removeCallbacks(pendingSearchRunnable);
                pendingSearchRunnable = null;
            }
            searchGeneration.incrementAndGet();
            setSearchIndicatorActive(false);
        }
    }

    private void renderRecentSearches() {
        if (recentSearchContainer == null) return;
        recentSearchContainer.removeAllViews();
        List<String> recent = PrefsManager.getRecentSearches(this);
        if (recent.isEmpty()) {
            recentSearchContainer.setVisibility(View.GONE);
            return;
        }
        recentSearchContainer.setVisibility(View.VISIBLE);
        for (String q : recent) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(4), dp(8), dp(4));

            ImageView ivIcon = new ImageView(this);
            ivIcon.setImageResource(R.drawable.ic_recent);
            ivIcon.setColorFilter(accent);
            row.addView(ivIcon, new LinearLayout.LayoutParams(dp(16), dp(16)));

            TextView tvQ = new TextView(this);
            tvQ.setText(q);
            tvQ.setTextColor(textPrimary);
            tvQ.setTextSize(ThemeHelper.spScaled(this, 12.5f));
            tvQ.setPadding(dp(5), 0, dp(4), 0);
            row.addView(tvQ);

            ImageButton btnRemove = new ImageButton(this);
            btnRemove.setBackgroundColor(Color.TRANSPARENT);
            btnRemove.setImageResource(R.drawable.ic_close);
            btnRemove.setColorFilter(textSecondary);
            btnRemove.setScaleType(ImageView.ScaleType.FIT_CENTER);
            btnRemove.setPadding(dp(4), dp(4), dp(4), dp(4));
            btnRemove.setContentDescription(getString(R.string.search_remove_recent_cd));
            btnRemove.setOnClickListener(v -> {
                PrefsManager.removeRecentSearch(this, q);
                renderRecentSearches();
            });
            row.addView(btnRemove, new LinearLayout.LayoutParams(dp(22), dp(22)));

            row.setOnClickListener(v -> {
                etSearch.setText(q);
                etSearch.setSelection(q.length());
                PrefsManager.addRecentSearch(this, q);
                renderRecentSearches();
            });
            row.setOnLongClickListener(v -> {
                PrefsManager.removeRecentSearch(this, q);
                renderRecentSearches();
                return true;
            });
            recentSearchContainer.addView(row);
        }
    }

    private List<File> getSelectedFilesList() {
        List<File> out = new ArrayList<>();
        for (File f : displayedFiles) {
            if (selectedPaths.contains(f.getAbsolutePath())) out.add(f);
        }
        return out;
    }

    private void enterMultiSelectMode(File initial) {
        boolean wasActive = multiSelectMode;
        if (!wasActive && tvHeaderTitle != null && tvHeaderTitle.getText() != null) {
            normalTitleSnapshot = tvHeaderTitle.getText().toString();
        }
        multiSelectMode = true;
        selectedPaths.clear();
        if (initial != null) selectedPaths.add(initial.getAbsolutePath());
        updateMultiSelectUi();
        if (!wasActive && multiSelectSheetHelper != null) {
            multiSelectSheetHelper.resetCollapsedAndAnimateEntrance(() -> multiSelectMode);
        }
    }

    private void exitMultiSelectMode() {
        if (!multiSelectMode) return;
        if (multiSelectSheetHelper != null) {
            multiSelectSheetHelper.cancelAnimators();
        }
        multiSelectMode = false;
        selectedPaths.clear();
        multiSelectBar.setVisibility(View.GONE);
        syncTopBarForMultiSelectMode();
        if (tvHeaderTitle != null) {
            tvHeaderTitle.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            if (!normalTitleSnapshot.isEmpty()) {
                tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(normalTitleSnapshot));
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void updateMultiSelectUi() {
        if (!multiSelectMode) {
            multiSelectBar.setVisibility(View.GONE);
            syncTopBarForMultiSelectMode();
            return;
        }
        multiSelectBar.setVisibility(View.VISIBLE);
        syncTopBarForMultiSelectMode();
        if (tvHeaderTitle != null) {
            tvHeaderTitle.setGravity(Gravity.CENTER);
            tvHeaderTitle.setText(getString(R.string.browser_selected_count_fmt, selectedPaths.size()));
        }
        if (btnMultiSelectAllTop != null) {
            boolean allSelected = !displayedFiles.isEmpty() && selectedPaths.size() >= displayedFiles.size();
            btnMultiSelectAllTop.setColorFilter(allSelected ? accent : textSecondary);
        }
        adapter.notifyDataSetChanged();
    }

    private void syncTopBarForMultiSelectMode() {
        if (btnBackTop != null) btnBackTop.setVisibility(multiSelectMode ? View.GONE : View.VISIBLE);
        if (btnQuickSearchTop != null) btnQuickSearchTop.setVisibility(multiSelectMode ? View.GONE : View.VISIBLE);
        if (btnHamburger != null) btnHamburger.setVisibility(multiSelectMode ? View.GONE : View.VISIBLE);
        if (btnMultiCancelTop != null) btnMultiCancelTop.setVisibility(multiSelectMode ? View.VISIBLE : View.GONE);
        if (btnMultiSelectAllTop != null) btnMultiSelectAllTop.setVisibility(multiSelectMode ? View.VISIBLE : View.GONE);
    }

    // ==================== תפריט המבורגר כווילון צד זכוכיתי ====================
    private void showHamburgerMenu() {
        List<GlassSideDrawerHelper.DrawerItem> items = new ArrayList<>();
        if (showingInstalledAppsTab) {
            int curAppSort = PrefsManager.getInstalledAppsSortMode(this);
            boolean curAppAsc = PrefsManager.isInstalledAppsSortAscending(this);
            String appSortLabel = curAppSort == AppBackupHelper.SORT_APP_INSTALL_UPDATE_TIME
                    ? "זמן התקנה/עדכון"
                    : (curAppSort == AppBackupHelper.SORT_APP_SIZE ? "נפח" : "שם");
            List<GlassSideDrawerHelper.SubOption> appSortSubs = Arrays.asList(
                    new GlassSideDrawerHelper.SubOption("לפי שם",
                            curAppSort == AppBackupHelper.SORT_APP_NAME, () -> {
                        PrefsManager.setInstalledAppsSortMode(this, AppBackupHelper.SORT_APP_NAME);
                        filterCurrentList(etSearch.getText().toString());
                    }),
                    new GlassSideDrawerHelper.SubOption("לפי זמן התקנה/עדכון",
                            curAppSort == AppBackupHelper.SORT_APP_INSTALL_UPDATE_TIME, () -> {
                        PrefsManager.setInstalledAppsSortMode(this, AppBackupHelper.SORT_APP_INSTALL_UPDATE_TIME);
                        filterCurrentList(etSearch.getText().toString());
                    }),
                    new GlassSideDrawerHelper.SubOption("לפי נפח",
                            curAppSort == AppBackupHelper.SORT_APP_SIZE, () -> {
                        PrefsManager.setInstalledAppsSortMode(this, AppBackupHelper.SORT_APP_SIZE);
                        filterCurrentList(etSearch.getText().toString());
                    })
            );
            items.add(GlassSideDrawerHelper.DrawerItem.expandable(
                    getString(R.string.browser_sort_by),
                    appSortLabel + getString(curAppAsc ? R.string.browser_sort_asc_suffix : R.string.browser_sort_desc_suffix),
                    R.drawable.ic_sort,
                    appSortSubs,
                    getString(curAppAsc ? R.string.browser_sort_switch_desc : R.string.browser_sort_switch_asc),
                    () -> {
                        PrefsManager.setInstalledAppsSortAscending(this, !curAppAsc);
                        filterCurrentList(etSearch.getText().toString());
                    }
            ));
            items.add(GlassSideDrawerHelper.DrawerItem.action(
                    getString(includeSystemApps ? R.string.browser_hide_system_apps : R.string.browser_show_all_system_apps),
                    R.drawable.ic_apps,
                    () -> {
                        includeSystemApps = !includeSystemApps;
                        refreshAppsTabUi();
                        filterCurrentList(etSearch.getText().toString());
                    }));
            items.add(GlassSideDrawerHelper.DrawerItem.action(
                    getString(R.string.browser_refresh_list),
                    R.drawable.ic_reset,
                    this::loadInstalledAppsAsync));
            GlassSideDrawerHelper.show(this, btnHamburger, getString(R.string.browser_tab_installed_apps), items, false);
            return;
        }

        final String sortScopeKey = getActiveSortScopeKey();
        int curSort = PrefsManager.getEffectiveSortMode(this, sortScopeKey);
        boolean curAsc = PrefsManager.isEffectiveSortAscending(this, sortScopeKey);
        List<GlassSideDrawerHelper.SubOption> sortSubs = Arrays.asList(
                new GlassSideDrawerHelper.SubOption("לפי שם (מספרים ועברית תחילה)", curSort == PrefsManager.SORT_NAME, () -> {
                    PrefsManager.setFolderSortMode(this, sortScopeKey, PrefsManager.SORT_NAME);
                    loadFilesForCurrentMode(false);
                }),
                new GlassSideDrawerHelper.SubOption("לפי תאריך יצירה", curSort == PrefsManager.SORT_CREATED, () -> {
                    PrefsManager.setFolderSortMode(this, sortScopeKey, PrefsManager.SORT_CREATED);
                    loadFilesForCurrentMode(false);
                }),
                new GlassSideDrawerHelper.SubOption("לפי תאריך שינוי", curSort == PrefsManager.SORT_DATE, () -> {
                    PrefsManager.setFolderSortMode(this, sortScopeKey, PrefsManager.SORT_DATE);
                    loadFilesForCurrentMode(false);
                }),
                new GlassSideDrawerHelper.SubOption("לפי גודל", curSort == PrefsManager.SORT_SIZE, () -> {
                    PrefsManager.setFolderSortMode(this, sortScopeKey, PrefsManager.SORT_SIZE);
                    loadFilesForCurrentMode(false);
                }),
                new GlassSideDrawerHelper.SubOption("לפי סוג קובץ", curSort == PrefsManager.SORT_TYPE, () -> {
                    PrefsManager.setFolderSortMode(this, sortScopeKey, PrefsManager.SORT_TYPE);
                    loadFilesForCurrentMode(false);
                })
        );
        items.add(GlassSideDrawerHelper.DrawerItem.expandable(
                getString(R.string.browser_sort_by),
                currentSortNameHe() + getString(curAsc ? R.string.browser_sort_asc_suffix : R.string.browser_sort_desc_suffix),
                R.drawable.ic_sort,
                sortSubs,
                getString(curAsc ? R.string.browser_sort_switch_desc : R.string.browser_sort_switch_asc),
                () -> {
                    PrefsManager.setFolderSortAscending(this, sortScopeKey, !curAsc);
                    loadFilesForCurrentMode(false);
                }
        ));

        boolean grid = PrefsManager.isGridLayoutForMode(this, currentMode);
        items.add(GlassSideDrawerHelper.DrawerItem.action(
                grid ? "תצוגת רשימה" : "תצוגת רשת",
                R.drawable.ic_folder,
                () -> {
                    PrefsManager.setGridLayoutForMode(this, currentMode, !grid);
                    applyFolderLayoutMode();
                    adapter.notifyDataSetChanged();
                    recyclerView.post(this::syncRightFastScrollerFromRecycler);
                }));

        if (isSupportsLinearOrFolderToggle()) {
            boolean linear = isEffectiveLinearCategoryView();
            items.add(GlassSideDrawerHelper.DrawerItem.action(
                    linear ? "תצוגה מקובצת לפי תיקיות" : "תצוגה ליניארית (כל הקבצים)",
                    R.drawable.ic_documents,
                    () -> {
                        boolean nextLinear = !isEffectiveLinearCategoryView();
                        PrefsManager.setCategoryLinearView(this, currentMode, nextLinear);
                        selectedCategoryFolder = null;
                        loadFilesForCurrentMode(false);
                    }));
        }

        items.add(GlassSideDrawerHelper.DrawerItem.action(
                multiSelectMode ? "סיום בחירה מרובה" : "בחירה מרובה",
                R.drawable.ic_multiselect,
                () -> {
                    if (multiSelectMode) exitMultiSelectMode();
                    else enterMultiSelectMode(null);
                }));

        if (isDirectoryMode() && currentDir != null) {
            items.add(GlassSideDrawerHelper.DrawerItem.action(
                    "חדש",
                    R.drawable.ic_add,
                    this::promptNewItemDialog));
            if (!clipboardFiles.isEmpty()) {
                items.add(GlassSideDrawerHelper.DrawerItem.action(
                        "הדבק לכאן (" + clipboardFiles.size() + " פריטים)",
                        R.drawable.ic_paste,
                        this::executePasteHere));
            }
        }
        if (MODE_RECENT.equals(currentMode)) {
            items.add(GlassSideDrawerHelper.DrawerItem.destructive(
                    "ניקוי רשימת קבצים חדשים",
                    R.drawable.ic_delete,
                    () -> {
                        PrefsManager.setRecentClearedTimestamp(this, System.currentTimeMillis());
                        FileScanCache.clearRecentCacheNow();
                        allLoadedFiles.clear();
                        filterCurrentList(etSearch.getText().toString());
                        Toast.makeText(this, "רשימת הקבצים החדשים נוקתה", Toast.LENGTH_SHORT).show();
                    }));
        }
        if (MODE_RECYCLE_BIN.equals(currentMode)) {
            items.add(GlassSideDrawerHelper.DrawerItem.destructive(
                    "רוקן את כל סל המיחזור",
                    R.drawable.ic_delete,
                    this::confirmEmptyRecycleBinTwoStep));
        }

        String subTitle = currentDir != null ? currentDir.getName() : baseCategoryTitle;
        GlassSideDrawerHelper.show(this, btnHamburger, subTitle, items, false);
    }

    private String getActiveSortScopeKey() {
        if ((isDirectoryMode() || MODE_RECYCLE_BIN.equals(currentMode)) && currentDir != null) {
            return currentMode + "|" + currentDir.getAbsolutePath();
        }
        if (isGroupedMediaCategoryMode() && selectedCategoryFolder != null) {
            return currentMode + "|" + selectedCategoryFolder.getAbsolutePath();
        }
        return currentMode + "|" + (isEffectiveLinearCategoryView() ? "linear" : "grouped");
    }

    private String currentSortNameHe() {
        int s = PrefsManager.getEffectiveSortMode(this, getActiveSortScopeKey());
        if (s == PrefsManager.SORT_SIZE) return "גודל";
        if (s == PrefsManager.SORT_DATE) return "שינוי";
        if (s == PrefsManager.SORT_CREATED) return "יצירה";
        if (s == PrefsManager.SORT_TYPE) return "סוג";
        return "שם";
    }

    // ==================== פס הרצה בצד ימין ====================
    private void buildRightFastScrollerOverlay(FrameLayout hostFrame) {
        rightFastScrollContainer = new FrameLayout(this);
        rightFastScrollContainer.setPadding(dp(4), dp(8), dp(4), dp(8));
        rightFastScrollContainer.setVisibility(View.GONE);

        rightFastScrollThumb = new View(this);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setCornerRadius(dp(6));
        thumbBg.setColor(accent);
        rightFastScrollThumb.setBackground(thumbBg);
        rightFastScrollContainer.addView(rightFastScrollThumb,
                new FrameLayout.LayoutParams(dp(8), dp(48), Gravity.TOP | Gravity.RIGHT));

        hostFrame.addView(rightFastScrollContainer,
                new FrameLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT));

        final float[] dragThumbOffsetY = {0f};
        rightFastScrollContainer.setOnTouchListener((v, event) -> {
            int count = showingInstalledAppsTab ? displayedInstalledApps.size() : displayedFiles.size();
            if (count == 0 || recyclerView == null) return false;
            int action = event.getActionMasked();
            int topPad = rightFastScrollContainer.getPaddingTop();
            int botPad = rightFastScrollContainer.getPaddingBottom();
            int thumbH = rightFastScrollThumb.getHeight() > 0 ? rightFastScrollThumb.getHeight() : dp(48);
            int trackH = Math.max(1, rightFastScrollContainer.getHeight() - topPad - botPad - thumbH);

            if (action == MotionEvent.ACTION_DOWN) {
                if (rightFastScrollContainer.getVisibility() != View.VISIBLE) {
                    return false;
                }
                float thumbTop = rightFastScrollThumb.getTop() + rightFastScrollThumb.getTranslationY();
                float thumbBottom = thumbTop + thumbH;
                float thumbLeft = rightFastScrollThumb.getLeft();
                float touchX = event.getX();
                float touchY = event.getY();
                boolean hitThumbY = touchY >= (thumbTop - dp(8)) && touchY <= (thumbBottom + dp(8));
                boolean hitThumbX = touchX >= (thumbLeft - dp(12)) && touchX <= rightFastScrollContainer.getWidth();
                if (!hitThumbX || !hitThumbY) {
                    return false;
                }
                isDraggingFastScroll = true;
                dragThumbOffsetY[0] = Math.max(0f, Math.min(thumbH, touchY - thumbTop));
                fastScrollHideHandler.removeCallbacks(hideFastScrollRunnable);
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                rightFastScrollThumb.setScaleX(1.25f);
                return true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (!isDraggingFastScroll) return false;
                fastScrollHideHandler.removeCallbacks(hideFastScrollRunnable);
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                float clampedY = Math.max(0f, Math.min(trackH, event.getY() - topPad - dragThumbOffsetY[0]));
                float fraction = clampedY / (float) trackH;
                rightFastScrollThumb.setTranslationY(clampedY);

                int targetPos = Math.max(0, Math.min(count - 1, Math.round(fraction * (count - 1))));
                RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
                if (lm instanceof LinearLayoutManager) {
                    ((LinearLayoutManager) lm).scrollToPositionWithOffset(targetPos, 0);
                } else {
                    recyclerView.scrollToPosition(targetPos);
                }
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (!isDraggingFastScroll) return false;
                isDraggingFastScroll = false;
                rightFastScrollThumb.setScaleX(1.0f);
                updateRightFastScrollerThumbOnly();
                scheduleHideRightFastScroller();
                return true;
            }
            return false;
        });

        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    if (!isDraggingFastScroll && rightFastScrollContainer.getVisibility() == View.VISIBLE) {
                        scheduleHideRightFastScroller();
                    }
                } else {
                    if (canShowRightFastScroller()) {
                        showRightFastScrollerDuringScroll();
                    }
                }
            }

            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!isDraggingFastScroll && (dy != 0 || dx != 0) && canShowRightFastScroller()) {
                    showRightFastScrollerDuringScroll();
                    if (rv.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
                        scheduleHideRightFastScroller();
                    }
                }
            }
        });
    }

    private boolean canShowRightFastScroller() {
        if (recyclerView == null) return false;
        int count = showingInstalledAppsTab ? displayedInstalledApps.size() : displayedFiles.size();
        if (count == 0) return false;
        int range = recyclerView.computeVerticalScrollRange();
        int extent = recyclerView.computeVerticalScrollExtent();
        return !(range <= extent + dp(10) && count <= 6);
    }

    private void showRightFastScrollerDuringScroll() {
        if (rightFastScrollContainer == null || rightFastScrollThumb == null || recyclerView == null) return;
        fastScrollHideHandler.removeCallbacks(hideFastScrollRunnable);
        if (rightFastScrollContainer.getVisibility() != View.VISIBLE) {
            rightFastScrollContainer.setVisibility(View.VISIBLE);
        }
        updateRightFastScrollerThumbOnly();
    }

    private void scheduleHideRightFastScroller() {
        fastScrollHideHandler.removeCallbacks(hideFastScrollRunnable);
        fastScrollHideHandler.postDelayed(hideFastScrollRunnable, 1500L);
    }

    private void updateRightFastScrollerThumbOnly() {
        if (rightFastScrollContainer == null || rightFastScrollThumb == null || recyclerView == null) return;
        if (!canShowRightFastScroller()) {
            fastScrollHideHandler.removeCallbacks(hideFastScrollRunnable);
            rightFastScrollContainer.setVisibility(View.GONE);
            return;
        }
        int range = recyclerView.computeVerticalScrollRange();
        int extent = recyclerView.computeVerticalScrollExtent();
        int offset = recyclerView.computeVerticalScrollOffset();
        int topPad = rightFastScrollContainer.getPaddingTop();
        int botPad = rightFastScrollContainer.getPaddingBottom();
        int thumbH = rightFastScrollThumb.getHeight() > 0 ? rightFastScrollThumb.getHeight() : dp(48);
        int trackH = Math.max(1, rightFastScrollContainer.getHeight() - topPad - botPad - thumbH);
        int maxScroll = Math.max(1, range - extent);
        float fraction = Math.max(0f, Math.min(1f, (float) offset / (float) maxScroll));
        rightFastScrollThumb.setTranslationY(fraction * trackH);
    }

    private void syncRightFastScrollerFromRecycler() {
        if (rightFastScrollContainer == null || rightFastScrollThumb == null || recyclerView == null) return;
        if (!canShowRightFastScroller()) {
            fastScrollHideHandler.removeCallbacks(hideFastScrollRunnable);
            rightFastScrollContainer.setVisibility(View.GONE);
            return;
        }
        if (rightFastScrollContainer.getVisibility() == View.VISIBLE) {
            updateRightFastScrollerThumbOnly();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (recyclerView != null && !showingInstalledAppsTab) {
            applyFolderLayoutMode();
            adapter.notifyDataSetChanged();
            recyclerView.post(this::syncRightFastScrollerFromRecycler);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null) {
            setIntent(intent);
            exitMultiSelectMode();
            String newMode = intent.getStringExtra(EXTRA_MODE);
            if (newMode != null) currentMode = newMode;
            if (BuildConfig.KOSHER && MODE_VIDEOS.equals(currentMode)) {
                Toast.makeText(this, getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            String newTitle = intent.getStringExtra(EXTRA_TITLE);
            if (newTitle != null) {
                baseCategoryTitle = newTitle;
                tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(newTitle));
            }
            selectedCategoryFolder = null;
            showingInstalledAppsTab = false;
            appsTabBar.setVisibility(MODE_APPS.equals(currentMode) ? View.VISIBLE : View.GONE);
            initInitialDirectory();
            updateClipboardBar();
            applyFolderLayoutMode();
            loadFilesForCurrentMode(false);
        }
    }

    private void captureSettingsSnapshot() {
        snapTheme = PrefsManager.getThemeMode(this);
        snapCustomAccent = PrefsManager.getCustomAccentColor(this);
        snapUiScale = PrefsManager.getUiScale(this);
        snapWallpaper = PrefsManager.getHomeWallpaperPath(this);
        snapWallpaperBlur = PrefsManager.getWallpaperBlurRadius(this);
        snapShowHidden = PrefsManager.isShowHidden(this);
        snapShowThumbnails = PrefsManager.isShowThumbnails(this);
        snapShowFolderThumbnails = PrefsManager.isShowFolderThumbnails(this);
        snapShowFolderSizes = PrefsManager.isShowFolderSizes(this);
        snapGlobalSortMode = PrefsManager.getSortMode(this);
        snapGlobalSortAsc = PrefsManager.isSortAscending(this);
    }

    @Override
    protected void onPause() {
        saveCurrentScrollState(lastInteractedPath);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        StoragePermissionHelper.onActivityResumed(this, rootContainer, 1, () -> loadFilesForCurrentMode(false));
        if (miniAudioListener != null) miniAudioListener.onPlaybackStateChanged();

        int newTheme = PrefsManager.getThemeMode(this);
        int newAccent = PrefsManager.getCustomAccentColor(this);
        float newScale = PrefsManager.getUiScale(this);
        String newWall = PrefsManager.getHomeWallpaperPath(this);
        int newBlur = PrefsManager.getWallpaperBlurRadius(this);
        if (newTheme != snapTheme
                || newAccent != snapCustomAccent
                || Math.abs(newScale - snapUiScale) > 0.005f
                || !TextUtils.equals(newWall, snapWallpaper)
                || newBlur != snapWallpaperBlur) {
            ThemeHelper.invalidateSystemPaletteCache();
            recreate();
            return;
        }

        boolean newShowHidden = PrefsManager.isShowHidden(this);
        boolean newShowThumbnails = PrefsManager.isShowThumbnails(this);
        boolean newShowFolderThumbs = PrefsManager.isShowFolderThumbnails(this);
        boolean newShowFolderSizes = PrefsManager.isShowFolderSizes(this);
        int newSortMode = PrefsManager.getSortMode(this);
        boolean newSortAsc = PrefsManager.isSortAscending(this);

        boolean hiddenChanged = newShowHidden != snapShowHidden;
        boolean folderSizeChanged = newShowFolderSizes != snapShowFolderSizes;
        boolean thumbChanged = newShowThumbnails != snapShowThumbnails
                || newShowFolderThumbs != snapShowFolderThumbnails;
        boolean sortChanged = newSortMode != snapGlobalSortMode || newSortAsc != snapGlobalSortAsc;

        captureSettingsSnapshot();

        if (recyclerView != null && !showingInstalledAppsTab) {
            boolean layoutChanged = applyFolderLayoutMode();
            if (hiddenChanged || allLoadedFiles.isEmpty() || FileScanCache.isDirty()) {
                folderSizeHelper.clear();
                loadFilesForCurrentMode(false);
            } else if (sortChanged) {
                submitBgTask(() -> {
                    List<File> resort = new ArrayList<>(allLoadedFiles);
                    sortFileList(resort);
                    runOnUiThread(() -> {
                        allLoadedFiles.clear();
                        allLoadedFiles.addAll(resort);
                        filterCurrentList(etSearch.getText().toString());
                    });
                });
            } else if (layoutChanged || thumbChanged || folderSizeChanged) {
                if (folderSizeChanged) {
                    folderSizeHelper.clear();
                }
                adapter.notifyDataSetChanged();
            }
            recyclerView.post(this::syncRightFastScrollerFromRecycler);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        StoragePermissionHelper.onRequestPermissionsResult(
                this, rootContainer, 1, requestCode, () -> loadFilesForCurrentMode(false));
    }

    private int computeResponsiveGridColumns() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float widthDp = dm.widthPixels / Math.max(1f, dm.density);
        if (widthDp < 280f) return 2;
        if (widthDp >= 960f) return 6;
        if (widthDp >= 720f) return 5;
        if (widthDp >= 520f) return 4;
        return 3;
    }

    private boolean applyFolderLayoutMode() {
        boolean wantGrid = PrefsManager.isGridLayoutForMode(this, currentMode);
        int wantSpan = wantGrid ? computeResponsiveGridColumns() : 1;
        if (appliedGridLayout != null && appliedGridLayout == wantGrid && appliedSpanCount == wantSpan
                && recyclerView.getLayoutManager() != null) {
            return false;
        }
        boolean viewTypeChanged = appliedGridLayout == null || appliedGridLayout != wantGrid;
        appliedGridLayout = wantGrid;
        appliedSpanCount = wantSpan;
        if (wantGrid) {
            recyclerView.setLayoutManager(new GridLayoutManager(this, wantSpan));
        } else {
            recyclerView.setLayoutManager(new LinearLayoutManager(this));
        }
        if (viewTypeChanged && adapter != null && !showingInstalledAppsTab) {
            recyclerView.setAdapter(adapter);
        }
        return true;
    }

    private boolean isDirectoryMode() {
        return MODE_INTERNAL.equals(currentMode)
                || MODE_SD_CARD.equals(currentMode)
                || MODE_USB_OTG.equals(currentMode)
                || MODE_DOWNLOADS.equals(currentMode);
    }

    private boolean isSupportsLinearOrFolderToggle() {
        return MODE_IMAGES.equals(currentMode)
                || MODE_VIDEOS.equals(currentMode)
                || MODE_AUDIO.equals(currentMode)
                || MODE_DOCUMENTS.equals(currentMode);
    }

    private boolean isEffectiveLinearCategoryView() {
        return PrefsManager.isCategoryLinearView(this, currentMode);
    }

    private boolean isGroupedMediaCategoryMode() {
        return (MODE_IMAGES.equals(currentMode)
                || MODE_VIDEOS.equals(currentMode)
                || MODE_AUDIO.equals(currentMode)
                || MODE_DOCUMENTS.equals(currentMode))
                && !isEffectiveLinearCategoryView();
    }

    private boolean isExternalLaunchIntent(Intent launchIntent) {
        if (launchIntent == null) return false;
        String action = launchIntent.getAction();
        if (Intent.ACTION_VIEW.equals(action)) return true;
        Uri ref = getReferrer();
        return ref != null && ref.getHost() != null && !getPackageName().equals(ref.getHost());
    }

    private File resolveCanonicalDirWithinKnownRoots(File candidate, boolean allowRecycleBin) {
        if (candidate == null) return null;
        try {
            File canonical = candidate.getCanonicalFile();
            if (!canonical.exists() || !canonical.isDirectory()) return null;

            List<File> allowedRoots = new ArrayList<>();
            File internal = Environment.getExternalStorageDirectory();
            if (internal != null) allowedRoots.add(internal);
            StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
            if (sd.available && sd.root != null) allowedRoots.add(sd.root);
            for (StorageUtils.StorageStat otg : StorageUtils.getConnectedUsbOtgVolumes(this)) {
                if (otg.root != null) allowedRoots.add(otg.root);
            }
            if (allowRecycleBin) {
                File trashDir = RecycleBinManager.getTrashDir(this);
                if (trashDir != null) allowedRoots.add(trashDir);
            }

            Path canonPath = canonical.toPath();
            for (File root : allowedRoots) {
                if (root == null) continue;
                try {
                    Path rootPath = root.getCanonicalFile().toPath();
                    if (canonPath.equals(rootPath) || canonPath.startsWith(rootPath)) {
                        return canonical;
                    }
                } catch (IOException ignored) {
                }
            }
        } catch (IOException e) {
            AppLogger.warn(this, "FileBrowser", "Rejected non-canonical launch directory: " + e.getMessage());
        }
        return null;
    }

    private void applyValidatedDirectory(File canonicalTarget) {
        StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
        List<StorageUtils.StorageStat> otgs = StorageUtils.getConnectedUsbOtgVolumes(this);
        boolean matchedOtg = false;
        for (StorageUtils.StorageStat otg : otgs) {
            if (otg.root != null) {
                try {
                    Path otgPath = otg.root.getCanonicalFile().toPath();
                    if (canonicalTarget.toPath().startsWith(otgPath)) {
                        currentMode = MODE_USB_OTG;
                        rootBoundary = otg.root.getCanonicalFile();
                        matchedOtg = true;
                        break;
                    }
                } catch (IOException ignored) {
                }
            }
        }
        if (!matchedOtg) {
            boolean matchedSd = false;
            if (sd.available && sd.root != null) {
                try {
                    Path sdPath = sd.root.getCanonicalFile().toPath();
                    if (canonicalTarget.toPath().startsWith(sdPath)) {
                        currentMode = MODE_SD_CARD;
                        rootBoundary = sd.root.getCanonicalFile();
                        matchedSd = true;
                    }
                } catch (IOException ignored) {
                }
            }
            if (!matchedSd) {
                currentMode = MODE_INTERNAL;
                rootBoundary = Environment.getExternalStorageDirectory();
            }
        }
        baseCategoryTitle = MODE_SD_CARD.equals(currentMode) ? getString(R.string.cat_sd_card)
                : (MODE_USB_OTG.equals(currentMode) ? getString(R.string.cat_usb_otg) : getString(R.string.cat_internal));
        currentDir = canonicalTarget;
        tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(
                canonicalTarget.equals(rootBoundary) ? baseCategoryTitle : canonicalTarget.getName()));
    }

    public static String extractDocumentRootIdFromPath(String uriPath) {
        if (uriPath == null || uriPath.trim().isEmpty()) return null;
        String clean = uriPath.trim();
        String[] markers = new String[]{"/root/", "/tree/", "/document/"};
        for (String marker : markers) {
            int idx = clean.indexOf(marker);
            if (idx >= 0) {
                String rest = clean.substring(idx + marker.length());
                int slash = rest.indexOf('/');
                if (slash >= 0) rest = rest.substring(0, slash);
                int colon = rest.indexOf(':');
                if (colon >= 0) rest = rest.substring(0, colon);
                rest = rest.trim();
                if (!rest.isEmpty()) return rest;
            }
        }
        return null;
    }

    public static File resolveStorageVolumeByDocumentRootId(
            String rootId,
            File internalRoot,
            File sdRoot,
            List<File> usbRoots
    ) {
        if (rootId == null || rootId.trim().isEmpty()) return null;
        String id = rootId.trim();
        if ("primary".equalsIgnoreCase(id)) {
            return internalRoot;
        }
        if (usbRoots != null) {
            for (File usb : usbRoots) {
                if (usb != null && usb.getName().equalsIgnoreCase(id)) {
                    return usb;
                }
            }
        }
        if (sdRoot != null && sdRoot.getName().equalsIgnoreCase(id)) {
            return sdRoot;
        }
        return null;
    }

    private void initInitialDirectory() {
        Intent launchIntent = getIntent();
        boolean externalCaller = isExternalLaunchIntent(launchIntent);
        if (launchIntent != null) {
            String action = launchIntent.getAction();
            if ("android.hardware.usb.action.USB_DEVICE_ATTACHED".equals(action)) {
                currentMode = MODE_USB_OTG;
                baseCategoryTitle = getString(R.string.cat_usb_otg);
                tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(baseCategoryTitle));
                List<StorageUtils.StorageStat> otgs = StorageUtils.getConnectedUsbOtgVolumes(this);
                rootBoundary = otgs.isEmpty() ? null : otgs.get(0).root;
                currentDir = rootBoundary;
                if (currentDir == null) {
                    fastScrollHideHandler.postDelayed(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        List<StorageUtils.StorageStat> delayed = StorageUtils.getConnectedUsbOtgVolumes(this);
                        if (!delayed.isEmpty() && delayed.get(0).root != null) {
                            rootBoundary = delayed.get(0).root;
                            currentDir = rootBoundary;
                            loadFilesForCurrentMode(false);
                        }
                    }, 900L);
                }
                return;
            }
            if (Intent.ACTION_VIEW.equals(action) && launchIntent.getData() != null) {
                Uri dataUri = launchIntent.getData();
                String mimeType = launchIntent.getType();
                File rawTarget = null;
                if ("file".equalsIgnoreCase(dataUri.getScheme()) && dataUri.getPath() != null) {
                    rawTarget = new File(dataUri.getPath());
                } else {
                    String rootId = extractDocumentRootIdFromPath(dataUri.getPath());
                    if (rootId != null) {
                        File internal = Environment.getExternalStorageDirectory();
                        StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
                        List<File> usbRoots = new ArrayList<>();
                        for (StorageUtils.StorageStat otg : StorageUtils.getConnectedUsbOtgVolumes(this)) {
                            if (otg.root != null) usbRoots.add(otg.root);
                        }
                        rawTarget = resolveStorageVolumeByDocumentRootId(
                                rootId, internal, sd.available ? sd.root : null, usbRoots);
                        if (rawTarget == null && "vnd.android.document/root".equals(mimeType) && !usbRoots.isEmpty()) {
                            rawTarget = usbRoots.get(0);
                        }
                    }
                    if (rawTarget == null && dataUri.getPath() != null) {
                        int idx = dataUri.getPath().indexOf("/storage/");
                        if (idx >= 0) rawTarget = new File(dataUri.getPath().substring(idx));
                    }
                }
                File safeTarget = resolveCanonicalDirWithinKnownRoots(rawTarget, false);
                if (safeTarget != null) {
                    applyValidatedDirectory(safeTarget);
                    return;
                } else if (rawTarget != null) {
                    Toast.makeText(this, R.string.browser_invalid_launch_dir, Toast.LENGTH_SHORT).show();
                }
            }
        }

        String initialDirExtra = (!externalCaller && launchIntent != null) ? launchIntent.getStringExtra(EXTRA_INITIAL_DIR) : null;
        if (initialDirExtra != null && !initialDirExtra.isEmpty()) {
            File safeTarget = resolveCanonicalDirWithinKnownRoots(new File(initialDirExtra), !externalCaller);
            if (safeTarget != null) {
                applyValidatedDirectory(safeTarget);
                return;
            }
        }

        if (MODE_INTERNAL.equals(currentMode)) {
            rootBoundary = Environment.getExternalStorageDirectory();
            currentDir = rootBoundary;
        } else if (MODE_SD_CARD.equals(currentMode)) {
            StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
            rootBoundary = sd.root;
            currentDir = sd.root;
        } else if (MODE_USB_OTG.equals(currentMode)) {
            List<StorageUtils.StorageStat> otgs = StorageUtils.getConnectedUsbOtgVolumes(this);
            rootBoundary = otgs.isEmpty() ? null : otgs.get(0).root;
            currentDir = rootBoundary;
        } else if (MODE_DOWNLOADS.equals(currentMode)) {
            rootBoundary = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            currentDir = rootBoundary;
        } else if (MODE_RECYCLE_BIN.equals(currentMode)) {
            rootBoundary = RecycleBinManager.getTrashDir(this);
            currentDir = rootBoundary;
        }
    }

    private void renderInteractiveBreadcrumbs() {
        breadcrumbContainer.removeAllViews();
        File active = null;
        if (isDirectoryMode() && currentDir != null) {
            active = currentDir;
        } else if (isGroupedMediaCategoryMode() && selectedCategoryFolder != null) {
            active = selectedCategoryFolder;
        }
        if (active == null) {
            breadcrumbScroll.setVisibility(View.GONE);
            return;
        }
        breadcrumbScroll.setVisibility(View.VISIBLE);

        // שמירה לגישה מהירה במסך הבית (סעיף 38)
        if (isDirectoryMode()) {
            PrefsManager.setLastVisitedPath(this, active.getAbsolutePath());
            PrefsManager.setLastVisitedMode(this, currentMode);
        }

        List<File> chain = new ArrayList<>();
        File cursor = active;
        String boundaryPath = rootBoundary != null ? rootBoundary.getAbsolutePath() : "/";
        while (cursor != null) {
            chain.add(0, cursor);
            if (cursor.getAbsolutePath().equals(boundaryPath)) break;
            cursor = cursor.getParentFile();
        }

        for (int i = 0; i < chain.size(); i++) {
            final File seg = chain.get(i);
            final boolean isLast = (i == chain.size() - 1);
            TextView tv = new TextView(this);
            String label = (i == 0 && rootBoundary != null && seg.equals(rootBoundary))
                    ? baseCategoryTitle : seg.getName();
            tv.setText(ThemeHelper.formatBidiRtlText(label));
            tv.setTextSize(12f);
            tv.setTypeface(isLast ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tv.setTextColor(isLast ? accent : textSecondary);
            tv.setPadding(dp(4), dp(2), dp(4), dp(2));
            if (!isLast && isDirectoryMode()) {
                tv.setOnClickListener(v -> {
                    saveCurrentScrollState(null);
                    currentDir = seg;
                    tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(
                            seg.equals(rootBoundary) ? baseCategoryTitle : seg.getName()));
                    loadFilesForCurrentMode(false);
                });
            }
            breadcrumbContainer.addView(tv);
            if (!isLast) {
                TextView sep = new TextView(this);
                sep.setText(" › ");
                sep.setTextColor(textSecondary);
                sep.setTextSize(12f);
                breadcrumbContainer.addView(sep);
            }
        }
        breadcrumbScroll.post(() -> breadcrumbScroll.fullScroll(View.FOCUS_RIGHT));
    }

    private void updateClipboardBar() {
        if (!clipboardFiles.isEmpty() && isDirectoryMode() && currentDir != null) {
            clipboardBar.setVisibility(View.VISIBLE);
            String op = clipboardIsMove ? "העברה: " : "העתקה: ";
            String name = clipboardFiles.size() == 1
                    ? clipboardFiles.get(0).getName()
                    : (clipboardFiles.size() + " פריטים");
            tvClipboardStatus.setText(ThemeHelper.formatBidiRtlText(op + name));
            ThemeHelper.applySmartRtlText(tvClipboardStatus);
        } else {
            clipboardBar.setVisibility(View.GONE);
        }
    }

    private void loadFilesForCurrentMode() {
        loadFilesForCurrentMode(false);
    }

    private void loadFilesForCurrentMode(final boolean fromUserPullToRefresh) {
        if (showingInstalledAppsTab) {
            loadInstalledAppsAsync();
            return;
        }
        if ((MODE_SD_CARD.equals(currentMode) || MODE_USB_OTG.equals(currentMode)) && currentDir == null) {
            breadcrumbScroll.setVisibility(View.GONE);
            allLoadedFiles.clear();
            filterCurrentList(etSearch.getText().toString());
            tvEmptyState.setText(MODE_USB_OTG.equals(currentMode) ? "לא זוהה כונן USB OTG מחובר" : "כרטיס SD חיצוני אינו מחובר");
            if (fromUserPullToRefresh) swipeRefresh.setRefreshing(false);
            return;
        }

        renderInteractiveBreadcrumbs();

        final boolean showHidden = PrefsManager.isShowHidden(this);
        final File activeMediaFolder = selectedCategoryFolder;
        final boolean isIndexedCat = isIndexedCategoryMode();
        StorageUtils.CategoryIndexSnapshot quickSnapCandidate = null;
        if (!fromUserPullToRefresh && isIndexedCat) {
            quickSnapCandidate = FileScanCache.peekFreshSnapshot(showHidden);
            if (quickSnapCandidate == null && !(isGroupedMediaCategoryMode() && activeMediaFolder != null)) {
                quickSnapCandidate = FileScanCache.peekInstantSnapshot(this, showHidden);
            }
        }
        final StorageUtils.CategoryIndexSnapshot quickSnap = quickSnapCandidate;
        final boolean needDeferredCategoryRefresh = quickSnap != null && FileScanCache.isDirty()
                && !(isGroupedMediaCategoryMode() && activeMediaFolder != null);

        final int myLoadGen = loadGeneration.incrementAndGet();
        loadingSpinner.setVisibility((allLoadedFiles.isEmpty() && quickSnap == null) ? View.VISIBLE : View.GONE);

        submitBgTask(() -> {
            if (loadGeneration.get() != myLoadGen) return;
            long stageStartNs = System.nanoTime();
            List<File> result = new ArrayList<>();
            if (isDirectoryMode() || MODE_RECYCLE_BIN.equals(currentMode)) {
                folderSizeHelper.clear();
                if (currentDir != null && currentDir.exists()) {
                    try (DirectoryStream<Path> ds = Files.newDirectoryStream(currentDir.toPath())) {
                        for (Path childPath : ds) {
                            if (loadGeneration.get() != myLoadGen) return;
                            Path fn = childPath.getFileName();
                            if (fn == null) continue;
                            String name = fn.toString();
                            if (MODE_RECYCLE_BIN.equals(currentMode)
                                    && ("trash_manifest.json".equals(name) || ".nomedia".equals(name))) {
                                continue;
                            }
                            if (!showHidden && name.startsWith(".") && !MODE_RECYCLE_BIN.equals(currentMode)) {
                                continue;
                            }
                            File f = childPath.toFile();
                            try {
                                BasicFileAttributes attrs = Files.readAttributes(
                                        childPath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                                String abs = f.getAbsolutePath();
                                if (!attrs.isDirectory()) {
                                    cachedSizesByPath.put(abs, Math.max(0L, attrs.size()));
                                }
                                cachedModifiedByPath.put(abs, Math.max(0L, attrs.lastModifiedTime().toMillis()));
                            } catch (Throwable ignored) {
                            }
                            result.add(f);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            } else if (isGroupedMediaCategoryMode()) {
                if (activeMediaFolder != null && activeMediaFolder.exists() && activeMediaFolder.isDirectory()) {
                    try (DirectoryStream<Path> ds = Files.newDirectoryStream(activeMediaFolder.toPath())) {
                        for (Path childPath : ds) {
                            if (loadGeneration.get() != myLoadGen) return;
                            Path fn = childPath.getFileName();
                            if (fn == null) continue;
                            String name = fn.toString();
                            if (!showHidden && name.startsWith(".")) continue;
                            BasicFileAttributes attrs;
                            try {
                                attrs = Files.readAttributes(
                                        childPath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                            } catch (Throwable ignored) {
                                continue;
                            }
                            if (attrs.isDirectory()) continue;
                            String lower = name.toLowerCase(Locale.ROOT);
                            boolean matches = (MODE_IMAGES.equals(currentMode) && MediaFormatHelper.isImageFile(lower))
                                    || (MODE_AUDIO.equals(currentMode) && MediaFormatHelper.isAudioFile(lower))
                                    || (MODE_VIDEOS.equals(currentMode) && !BuildConfig.KOSHER
                                    && MediaFormatHelper.isVideoFile(childPath.toFile()))
                                    || (MODE_DOCUMENTS.equals(currentMode) && MediaFormatHelper.isDocumentFile(lower));
                            if (!matches) continue;
                            File f = childPath.toFile();
                            String abs = f.getAbsolutePath();
                            cachedSizesByPath.put(abs, Math.max(0L, attrs.size()));
                            cachedModifiedByPath.put(abs, Math.max(0L, attrs.lastModifiedTime().toMillis()));
                            result.add(f);
                        }
                    } catch (Throwable ignored) {
                    }
                } else {
                    StorageUtils.CategoryIndexSnapshot snap;
                    if (fromUserPullToRefresh) {
                        snap = FileScanCache.refreshSingleCategory(this, currentMode, showHidden);
                    } else if (quickSnap != null) {
                        snap = quickSnap;
                    } else {
                        snap = FileScanCache.getSnapshot(this, showHidden, false);
                    }
                    cachedSizesByPath.putAll(snap.sizeByPath);
                    cachedModifiedByPath.putAll(snap.modifiedByPath);
                    List<File> allMediaFiles = FileScanCache.extractCategoryFiles(snap, currentMode);
                    Map<String, File> foldersByPath = new LinkedHashMap<>();
                    Map<String, File> firstFileByPath = new LinkedHashMap<>();
                    Map<String, Integer> countsByPath = new LinkedHashMap<>();
                    for (File mf : allMediaFiles) {
                        File parent = mf.getParentFile();
                        if (parent == null) continue;
                        String key = parent.getAbsolutePath();
                        if (!foldersByPath.containsKey(key)) foldersByPath.put(key, parent);
                        if (!firstFileByPath.containsKey(key)) firstFileByPath.put(key, mf);
                        Integer prev = countsByPath.get(key);
                        countsByPath.put(key, (prev == null ? 0 : prev) + 1);
                    }
                    categoryFolderCounts.clear();
                    categoryFolderCounts.putAll(countsByPath);
                    categoryFolderFirstFile.clear();
                    categoryFolderFirstFile.putAll(firstFileByPath);
                    result.addAll(foldersByPath.values());
                }
            } else if (isIndexedCat) {
                StorageUtils.CategoryIndexSnapshot snap;
                if (fromUserPullToRefresh) {
                    snap = FileScanCache.refreshSingleCategory(this, currentMode, showHidden);
                } else if (quickSnap != null) {
                    snap = quickSnap;
                } else {
                    snap = FileScanCache.getSnapshot(this, showHidden, false);
                }
                cachedSizesByPath.putAll(snap.sizeByPath);
                cachedModifiedByPath.putAll(snap.modifiedByPath);
                result.addAll(FileScanCache.extractCategoryFiles(snap, currentMode));
            } else {
                long sevenDaysAgo = System.currentTimeMillis() - (7L * 24L * 3600L * 1000L);
                long recentCutoff = Math.max(sevenDaysAgo, PrefsManager.getRecentClearedTimestamp(this));
                collectMatchingCategoryFiles(Environment.getExternalStorageDirectory(), result, showHidden, recentCutoff, 0);
                StorageUtils.StorageStat sd = StorageUtils.getExternalSdCardStat(this);
                if (sd.available && sd.root != null) {
                    collectMatchingCategoryFiles(sd.root, result, showHidden, recentCutoff, 0);
                }
            }

            if (loadGeneration.get() != myLoadGen) return;
            sortFileList(result);
            if (loadGeneration.get() != myLoadGen) return;
            long stageMs = (System.nanoTime() - stageStartNs) / 1_000_000L;
            AppLogger.info(this, "ScanTiming",
                    "browser_load mode=" + currentMode + " count=" + result.size() + " ms=" + stageMs);

            final String scopeKey = currentMode
                    + "|" + (currentDir != null ? currentDir.getAbsolutePath() : "")
                    + "|" + (activeMediaFolder != null ? activeMediaFolder.getAbsolutePath() : "");
            final String refreshedMsg = getString(R.string.scan_completed);
            runOnUiIfAlive(() -> {
                if (loadGeneration.get() != myLoadGen) return;
                boolean scopeChanged = !scopeKey.equals(lastLoadedScopeKey);
                lastLoadedScopeKey = scopeKey;
                loadingSpinner.setVisibility(View.GONE);
                allLoadedFiles.clear();
                allLoadedFiles.addAll(result);
                filterCurrentList(etSearch.getText().toString());
                if (scopeChanged && recyclerView != null) {
                    ScrollState restored = scrollStateByScope.get(scopeKey);
                    if (restored != null) {
                        lastInteractedPath = restored.selectedPath;
                        int targetPos = Math.max(0, Math.min(Math.max(0, displayedFiles.size() - 1), restored.firstPos));
                        RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
                        if (lm instanceof LinearLayoutManager && !displayedFiles.isEmpty()) {
                            ((LinearLayoutManager) lm).scrollToPositionWithOffset(targetPos, restored.topOffset);
                        } else if (!displayedFiles.isEmpty()) {
                            recyclerView.scrollToPosition(targetPos);
                        }
                        if (adapter != null) {
                            adapter.notifyDataSetChanged();
                        }
                    } else {
                        lastInteractedPath = null;
                        recyclerView.scrollToPosition(0);
                    }
                }
                updateClipboardBar();
                if (fromUserPullToRefresh) {
                    swipeRefresh.setRefreshing(false);
                    Toast.makeText(this, refreshedMsg, Toast.LENGTH_SHORT).show();
                }
            });

            if (needDeferredCategoryRefresh && loadGeneration.get() == myLoadGen) {
                StorageUtils.CategoryIndexSnapshot freshSnap = FileScanCache.refreshSingleCategory(this, currentMode, showHidden);
                if (loadGeneration.get() != myLoadGen) return;
                cachedSizesByPath.putAll(freshSnap.sizeByPath);
                cachedModifiedByPath.putAll(freshSnap.modifiedByPath);
                List<File> freshResult = new ArrayList<>();
                if (isGroupedMediaCategoryMode()) {
                    List<File> allMediaFiles = FileScanCache.extractCategoryFiles(freshSnap, currentMode);
                    Map<String, File> foldersByPath = new LinkedHashMap<>();
                    Map<String, File> firstFileByPath = new LinkedHashMap<>();
                    Map<String, Integer> countsByPath = new LinkedHashMap<>();
                    for (File mf : allMediaFiles) {
                        File parent = mf.getParentFile();
                        if (parent == null) continue;
                        String key = parent.getAbsolutePath();
                        if (!foldersByPath.containsKey(key)) foldersByPath.put(key, parent);
                        if (!firstFileByPath.containsKey(key)) firstFileByPath.put(key, mf);
                        Integer prev = countsByPath.get(key);
                        countsByPath.put(key, (prev == null ? 0 : prev) + 1);
                    }
                    categoryFolderCounts.clear();
                    categoryFolderCounts.putAll(countsByPath);
                    categoryFolderFirstFile.clear();
                    categoryFolderFirstFile.putAll(firstFileByPath);
                    freshResult.addAll(foldersByPath.values());
                } else {
                    freshResult.addAll(FileScanCache.extractCategoryFiles(freshSnap, currentMode));
                }
                sortFileList(freshResult);
                if (loadGeneration.get() != myLoadGen) return;
                runOnUiThread(() -> {
                    if (loadGeneration.get() != myLoadGen || isFinishing() || isDestroyed()) return;
                    allLoadedFiles.clear();
                    allLoadedFiles.addAll(freshResult);
                    filterCurrentList(etSearch.getText().toString());
                });
            }
        });
    }

    private boolean isIndexedCategoryMode() {
        return MODE_IMAGES.equals(currentMode)
                || MODE_AUDIO.equals(currentMode)
                || MODE_VIDEOS.equals(currentMode)
                || MODE_DOCUMENTS.equals(currentMode)
                || MODE_APPS.equals(currentMode)
                || MODE_RECENT.equals(currentMode);
    }

    private void loadInstalledAppsAsync() {
        loadingSpinner.setVisibility(View.VISIBLE);
        submitBgTask(() -> {
            List<AppBackupHelper.InstalledAppEntry> entries = AppBackupHelper.loadInstalledApps(getPackageManager());
            AppBackupHelper.scanInstalledAppsBackupStates(this, entries);
            runOnUiIfAlive(() -> {
                loadingSpinner.setVisibility(View.GONE);
                allInstalledApps.clear();
                allInstalledApps.addAll(entries);
                filterCurrentList(etSearch.getText().toString());
                swipeRefresh.setRefreshing(false);
            });
        });
    }

    private void collectMatchingCategoryFiles(File dir, List<File> out, boolean showHidden, long recentCutoff, int depth) {
        if (dir == null || !dir.exists() || depth > 7 || out.size() > 5000) return;
        if (".FileManagerPro_Trash".equals(dir.getName()) || "Android".equals(dir.getName())) return;
        if (!showHidden && dir.getName().startsWith(".")) return;

        File[] children = dir.listFiles();
        if (children == null) return;

        for (File f : children) {
            if (!showHidden && f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                collectMatchingCategoryFiles(f, out, showHidden, recentCutoff, depth + 1);
            } else {
                String name = f.getName().toLowerCase(Locale.ROOT);
                if (MODE_IMAGES.equals(currentMode) && MediaFormatHelper.isImageFile(name)) {
                    out.add(f);
                } else if (MODE_AUDIO.equals(currentMode) && MediaFormatHelper.isAudioFile(name)) {
                    out.add(f);
                } else if (MODE_VIDEOS.equals(currentMode) && !BuildConfig.KOSHER && MediaFormatHelper.isVideoFile(f)) {
                    out.add(f);
                } else if (MODE_DOCUMENTS.equals(currentMode) && MediaFormatHelper.isDocumentFile(name)) {
                    out.add(f);
                } else if (MODE_APPS.equals(currentMode) && MediaFormatHelper.isInstallableAppPackage(name)) {
                    out.add(f);
                } else if (MODE_RECENT.equals(currentMode) && f.lastModified() >= recentCutoff && !name.startsWith(".")) {
                    out.add(f);
                }
            }
        }
    }

    private void sortFileList(List<File> list) {
        if (list.size() <= 1) return;
        final String scopeKey = getActiveSortScopeKey();
        final int sortMode = PrefsManager.getEffectiveSortMode(this, scopeKey);
        final boolean asc = PrefsManager.isEffectiveSortAscending(this, scopeKey);

        // חישוב מטא-דאטה פעם אחת (O(N)) לפני המיון במקום אלפי קריאות מערכת בתוך ה-Comparator
        final Map<File, Boolean> isDirMap = new HashMap<>(list.size());
        final Map<File, Long> metricMap = (sortMode == PrefsManager.SORT_SIZE
                || sortMode == PrefsManager.SORT_DATE
                || sortMode == PrefsManager.SORT_CREATED)
                ? new HashMap<>(list.size()) : null;

        final boolean onlyFileCategories = isIndexedCategoryMode() && !(isGroupedMediaCategoryMode() && selectedCategoryFolder == null);
        for (File f : list) {
            boolean dir = !onlyFileCategories && f.isDirectory();
            isDirMap.put(f, dir);
            if (metricMap != null) {
                String p = f.getAbsolutePath();
                if (sortMode == PrefsManager.SORT_SIZE) {
                    if (dir) {
                        FolderSizeHelper.FolderStats fStats = folderSizeHelper.getCached(p, true);
                        metricMap.put(f, fStats != null && fStats.totalBytes >= 0L ? fStats.totalBytes : 0L);
                    } else {
                        Long cached = cachedSizesByPath.get(p);
                        metricMap.put(f, cached != null ? cached : f.length());
                    }
                } else if (sortMode == PrefsManager.SORT_DATE) {
                    Long cached = cachedModifiedByPath.get(p);
                    metricMap.put(f, cached != null ? cached : f.lastModified());
                } else if (sortMode == PrefsManager.SORT_CREATED) {
                    metricMap.put(f, StorageUtils.getFileCreatedTimeMillis(f));
                }
            }
        }

        Collections.sort(list, (a, b) -> {
            boolean aDir = Boolean.TRUE.equals(isDirMap.get(a));
            boolean bDir = Boolean.TRUE.equals(isDirMap.get(b));
            if (aDir != bDir) {
                return aDir ? -1 : 1;
            }
            int cmp;
            if (metricMap != null) {
                Long va = metricMap.get(a);
                Long vb = metricMap.get(b);
                cmp = Long.compare(va != null ? va : 0L, vb != null ? vb : 0L);
            } else if (sortMode == PrefsManager.SORT_TYPE) {
                cmp = getExtension(a.getName()).compareToIgnoreCase(getExtension(b.getName()));
            } else {
                cmp = StorageUtils.compareHebrewFirst(a.getName(), b.getName());
            }
            if (cmp == 0 && sortMode != PrefsManager.SORT_NAME) {
                cmp = StorageUtils.compareHebrewFirst(a.getName(), b.getName());
            }
            return asc ? cmp : -cmp;
        });
    }

    private String getExtension(String name) {
        int i = name.lastIndexOf('.');
        return i > 0 ? name.substring(i + 1) : "";
    }

    private String normalizeSearchText(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    private void filterCurrentList(String query) {
        final String nq = normalizeSearchText(query);
        final int gen = searchGeneration.incrementAndGet();

        if (showingInstalledAppsTab) {
            setSearchIndicatorActive(false);
            displayedInstalledApps.clear();
            for (AppBackupHelper.InstalledAppEntry e : allInstalledApps) {
                if (!includeSystemApps && e.isSystem) continue;
                if (nq.isEmpty()
                        || normalizeSearchText(e.appName).contains(nq)
                        || normalizeSearchText(e.packageName).contains(nq)) {
                    displayedInstalledApps.add(e);
                }
            }
            AppBackupHelper.sortInstalledApps(
                    displayedInstalledApps,
                    PrefsManager.getInstalledAppsSortMode(this),
                    PrefsManager.isInstalledAppsSortAscending(this));
            tvEmptyState.setVisibility(displayedInstalledApps.isEmpty() ? View.VISIBLE : View.GONE);
            installedAdapter.notifyDataSetChanged();
        } else {
            displayedFiles.clear();
            final Set<String> seen = new HashSet<>();
            final String[] qTokens = nq.isEmpty() ? new String[0] : FileIndexDatabase.tokenize(nq);
            for (File f : allLoadedFiles) {
                String nameNorm = normalizeSearchText(f.getName());
                if (nq.isEmpty() || FileIndexDatabase.matchesAllTokens(nameNorm, qTokens)) {
                    displayedFiles.add(f);
                    seen.add(f.getAbsolutePath());
                }
            }
            if (!nq.isEmpty() && displayedFiles.size() > 1) {
                rankSearchResultsByName(displayedFiles, nq, qTokens);
            }
            tvEmptyState.setVisibility(displayedFiles.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.notifyDataSetChanged();

            boolean launchedDeepSearch = false;
            if (!nq.isEmpty()) {
                final boolean showHidden = PrefsManager.isShowHidden(this);
                if (isDirectoryMode()) {
                    // חיפוש בתיקייה מוגבל אך ורק לתת-העץ של התיקייה הפעילה
                    final File scanRoot = currentDir != null ? currentDir : rootBoundary;
                    if (scanRoot != null) {
                        launchedDeepSearch = true;
                        setSearchIndicatorActive(true);
                        submitSearchTask(() -> {
                            try {
                                FileIndexDatabase idxDb = FileIndexDatabase.getInstance(this);
                                List<File> deepMatches = new ArrayList<>();
                                if (idxDb.hasIndexedEntries() && !MODE_SD_CARD.equals(currentMode) && !MODE_USB_OTG.equals(currentMode)) {
                                    List<File> indexHits = idxDb.search(nq, scanRoot, showHidden, 2000);
                                    for (File hit : indexHits) {
                                        if (gen != searchGeneration.get()) return;
                                        if (isFileWithinScope(hit, scanRoot) && seen.add(hit.getAbsolutePath())) {
                                            deepMatches.add(hit);
                                        }
                                    }
                                } else {
                                    searchRecursiveFiles(scanRoot, nq, showHidden, deepMatches, seen, 0);
                                }
                                if (gen != searchGeneration.get() || deepMatches.isEmpty()) return;
                                FileIndexDatabase.sortSearchResultsFoldersFirst(deepMatches, nq, qTokens);
                                runOnUiIfAlive(() -> {
                                    if (gen != searchGeneration.get()) return;
                                    FileIndexDatabase.mergeAndSortSearchResults(displayedFiles, deepMatches, null, nq, qTokens);
                                    tvEmptyState.setVisibility(displayedFiles.isEmpty() ? View.VISIBLE : View.GONE);
                                    adapter.notifyDataSetChanged();
                                    if (recyclerView != null) recyclerView.post(this::syncRightFastScrollerFromRecycler);
                                });
                            } finally {
                                runOnUiIfAlive(() -> {
                                    if (gen == searchGeneration.get()) {
                                        setSearchIndicatorActive(false);
                                    }
                                });
                            }
                        });
                    }
                } else if (isGroupedMediaCategoryMode() && selectedCategoryFolder == null) {
                    // במצב תיקיות של קטגוריית מדיה: החיפוש משלב תיקיות תואמות + קבצים מתוך אותה קטגוריה בלבד
                    final String activeCategory = currentMode;
                    launchedDeepSearch = true;
                    setSearchIndicatorActive(true);
                    submitSearchTask(() -> {
                        try {
                            StorageUtils.CategoryIndexSnapshot snap = FileScanCache.peekFreshSnapshot(showHidden);
                            if (snap == null) {
                                snap = FileScanCache.getSnapshot(this, showHidden, false);
                            }
                            List<File> catFiles = FileScanCache.extractCategoryFiles(snap, activeCategory);
                            List<File> deepMatches = new ArrayList<>();
                            for (File cf : catFiles) {
                                if (gen != searchGeneration.get()) return;
                                String nm = normalizeSearchText(cf.getName());
                                if (FileIndexDatabase.matchesAllTokens(nm, qTokens) && seen.add(cf.getAbsolutePath())) {
                                    deepMatches.add(cf);
                                }
                            }
                            if (gen != searchGeneration.get() || deepMatches.isEmpty()) return;
                            FileIndexDatabase.sortSearchResultsFoldersFirst(deepMatches, nq, qTokens);
                            runOnUiIfAlive(() -> {
                                if (gen != searchGeneration.get()) return;
                                FileIndexDatabase.mergeAndSortSearchResults(displayedFiles, deepMatches, null, nq, qTokens);
                                tvEmptyState.setVisibility(displayedFiles.isEmpty() ? View.VISIBLE : View.GONE);
                                adapter.notifyDataSetChanged();
                                if (recyclerView != null) recyclerView.post(this::syncRightFastScrollerFromRecycler);
                            });
                        } finally {
                            runOnUiIfAlive(() -> {
                                if (gen == searchGeneration.get()) {
                                    setSearchIndicatorActive(false);
                                }
                            });
                        }
                    });
                }
            }
            if (!launchedDeepSearch) {
                setSearchIndicatorActive(false);
            }
        }
        if (recyclerView != null) recyclerView.post(this::syncRightFastScrollerFromRecycler);
    }

    public static boolean isFileWithinScope(File candidate, File scopeRoot) {
        if (candidate == null || scopeRoot == null) return false;
        String candPath = candidate.getAbsolutePath();
        String rootPath = scopeRoot.getAbsolutePath();
        if ("/".equals(rootPath)) return candPath.length() > 1 && candPath.startsWith("/");
        String prefix = rootPath.endsWith("/") ? rootPath : (rootPath + "/");
        return candPath.startsWith(prefix);
    }

    private void rankSearchResultsByName(List<File> list, String nq, String[] tokens) {
        FileIndexDatabase.sortSearchResultsFoldersFirst(list, nq, tokens);
    }

    private void saveCurrentScrollState(String clickedPath) {
        if (recyclerView == null || lastLoadedScopeKey == null) return;
        int firstPos = 0;
        int topOffset = 0;
        RecyclerView.LayoutManager lm = recyclerView.getLayoutManager();
        if (lm instanceof LinearLayoutManager) {
            firstPos = Math.max(0, ((LinearLayoutManager) lm).findFirstVisibleItemPosition());
            View firstChild = lm.findViewByPosition(firstPos);
            if (firstChild != null) {
                topOffset = firstChild.getTop() - recyclerView.getPaddingTop();
            }
        }
        String keepPath = clickedPath != null ? clickedPath : lastInteractedPath;
        scrollStateByScope.put(lastLoadedScopeKey, new ScrollState(firstPos, topOffset, keepPath));
        if (clickedPath != null) {
            lastInteractedPath = clickedPath;
        }
    }

    private void searchRecursiveFiles(File dir, String nq, boolean showHidden, List<File> out, Set<String> seen, int depth) {
        if (dir == null || !dir.exists() || depth > 20 || out.size() >= 2000) return;
        String abs = dir.getAbsolutePath();
        if (abs.endsWith("/Android/data") || abs.endsWith("/Android/obb")) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        String[] tokens = FileIndexDatabase.tokenize(nq);
        for (File f : children) {
            if (out.size() >= 2000) return;
            String name = f.getName();
            if (!showHidden && name.startsWith(".")) continue;
            if (".FileManagerPro_Trash".equals(name)) continue;
            String nameNorm = normalizeSearchText(name);
            if (FileIndexDatabase.matchesAllTokens(nameNorm, tokens) && seen.add(f.getAbsolutePath())) {
                out.add(f);
            }
            if (f.isDirectory()) {
                searchRecursiveFiles(f, nq, showHidden, out, seen, depth + 1);
            }
        }
    }

    private EditText createStyledInput(String hint, String initialValue) {
        EditText input = new EditText(this);
        input.setHint(hint);
        if (initialValue != null) input.setText(initialValue);
        input.setTextColor(textPrimary);
        input.setHintTextColor(textSecondary);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(bgColor);
        bg.setStroke(Math.max(1, dp(1)), accent);
        input.setBackground(bg);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        return input;
    }

    private static boolean isValidEntryName(String name) {
        if (name == null) return false;
        String t = name.trim();
        if (t.isEmpty() || ".".equals(t) || "..".equals(t)) return false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 32 || c == '/' || c == '\\' || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>' || c == '|') {
                return false;
            }
        }
        return true;
    }

    private void promptNewItemDialog() {
        if (currentDir == null) return;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(18), dp(18), dp(18), dp(14));
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, true, true));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("חדש");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 17.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(ThemeHelper.formatBidiRtlText("ב-" + currentDir.getName()));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvSub.setPadding(0, dp(2), 0, dp(10));
        card.addView(tvSub);

        EditText etName = createStyledInput("הזן שם...", "");
        etName.setSingleLine(true);
        card.addView(etName);

        TextView tvError = new TextView(this);
        tvError.setText("שם לא חוקי");
        tvError.setTextColor(Color.parseColor("#EF4444"));
        tvError.setTextSize(ThemeHelper.spScaled(this, 11.5f));
        tvError.setPadding(dp(4), dp(4), dp(4), 0);
        tvError.setVisibility(View.GONE);
        card.addView(tvError);

        etName.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (tvError.getVisibility() == View.VISIBLE) {
                    tvError.setVisibility(View.GONE);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(14);

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setView(card)
                .create();
        dlg.setCanceledOnTouchOutside(true);

        Button btnCancel = ThemedDialogHelper.createThemedButton(this, "ביטול", theme, false, false);
        btnCancel.setOnClickListener(v -> dlg.dismiss());

        Button btnFolder = ThemedDialogHelper.createThemedButton(this, "תיקייה", theme, true, false);
        btnFolder.setOnClickListener(v -> {
            String name = etName.getText() != null ? etName.getText().toString().trim() : "";
            if (!isValidEntryName(name)) {
                tvError.setText("שם לא חוקי");
                tvError.setVisibility(View.VISIBLE);
                return;
            }
            File nf = new File(currentDir, name);
            if (nf.exists()) {
                tvError.setText("שם לא חוקי");
                tvError.setVisibility(View.VISIBLE);
                return;
            }
            if (nf.mkdirs()) {
                FileIndexDatabase.getInstance(this).upsertFile(nf);
                FileScanCache.onFileAdded(this, nf);
                loadFilesForCurrentMode();
                Toast.makeText(this, R.string.folder_created_toast, Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            } else {
                tvError.setText("שם לא חוקי");
                tvError.setVisibility(View.VISIBLE);
            }
        });

        Button btnFile = ThemedDialogHelper.createThemedButton(this, "קובץ", theme, false, false);
        btnFile.setOnClickListener(v -> {
            String name = etName.getText() != null ? etName.getText().toString().trim() : "";
            if (!isValidEntryName(name)) {
                tvError.setText("שם לא חוקי");
                tvError.setVisibility(View.VISIBLE);
                return;
            }
            if (!name.contains(".")) name = name + ".txt";
            File target = new File(currentDir, name);
            if (target.exists()) {
                tvError.setText("שם לא חוקי");
                tvError.setVisibility(View.VISIBLE);
                return;
            }
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write("".getBytes(StandardCharsets.UTF_8));
                FileIndexDatabase.getInstance(this).upsertFile(target);
                FileScanCache.onFileAdded(this, target);
                loadFilesForCurrentMode();
                dlg.dismiss();
                Intent ed = new Intent(this, CodeEditorActivity.class);
                ed.putExtra(CodeEditorActivity.EXTRA_FILE_PATH, target.getAbsolutePath());
                startActivity(ed);
                ThemeHelper.overrideOpenTransition(this);
            } catch (Exception e) {
                tvError.setText("שם לא חוקי");
                tvError.setVisibility(View.VISIBLE);
            }
        });

        LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1Lp.setMarginEnd(dp(8));
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2Lp.setMarginEnd(dp(8));

        btnRow.addView(btnCancel, b1Lp);
        btnRow.addView(btnFile, b2Lp);
        btnRow.addView(btnFolder);
        card.addView(btnRow, brLp);

        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dlg.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(this, dlg);
    }

    // ==================== פעולות לוח ופעולות מרובות + התראות התקדמות (סעיף 28) ====================
    private void multiCopy(boolean isMove) {
        List<File> sel = getSelectedFilesList();
        if (sel.isEmpty()) {
            Toast.makeText(this, R.string.select_at_least_one, Toast.LENGTH_SHORT).show();
            return;
        }
        clipboardFiles.clear();
        clipboardFiles.addAll(sel);
        clipboardIsMove = isMove;
        exitMultiSelectMode();
        updateClipboardBar();
        Toast.makeText(this, "נשמר ללוח (" + sel.size() + " פריטים) — נווט ליעד והדבק", Toast.LENGTH_LONG).show();
    }

    private void multiShare() {
        List<File> sel = getSelectedFilesList();
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : sel) {
            if (f.isFile()) {
                try {
                    uris.add(ShareUriHelper.getUriForAllowedFile(this, f));
                } catch (Exception ex) {
                    AppLogger.warn(this, "Share", "Skipping unshareable file " + f.getName() + ": " + ex.getMessage());
                }
            }
        }
        if (uris.isEmpty()) {
            ShareUriHelper.notifyShareUnavailable(this);
            return;
        }
        Intent share = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        share.setType("*/*");
        if (uris.size() == 1) {
            share.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.share_multi_chooser, uris.size())));
        exitMultiSelectMode();
    }

    private void multiDelete() {
        final List<File> sel = getSelectedFilesList();
        if (sel.isEmpty()) return;
        final boolean toTrash = PrefsManager.isUseRecycleBin(this);
        Runnable run = () -> {
            exitMultiSelectMode();
            final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                    this, "מחיקת קבצים", sel.get(0).getName(), true);
            submitBgTask(() -> {
                int done = 0;
                int total = sel.size();
                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                    for (File f : sel) {
                        OperationProgressHelper.throwIfCancelled();
                        progress.updateCounts(f.getName(), done, total, "");
                        if (toTrash) RecycleBinManager.moveToTrash(this, f);
                        else StorageUtils.deleteRecursively(f);
                        FileIndexDatabase.getInstance(this).removePath(f.getAbsolutePath());
                        FileScanCache.onPathRemoved(this, f.getAbsolutePath());
                        done++;
                        progress.updateCounts(f.getName(), done, total, "");
                    }
                    if (toTrash) FileScanCache.onTrashChanged(this);
                    final int finalDone = done;
                    runOnUiThread(() -> {
                        loadFilesForCurrentMode(false);
                        Toast.makeText(this, getString(R.string.items_processed_count, finalDone), Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable t) {
                    if (toTrash) FileScanCache.onTrashChanged(this);
                    final boolean cancelled = OperationProgressHelper.isCancellationException(t);
                    runOnUiThread(() -> {
                        loadFilesForCurrentMode(false);
                        Toast.makeText(this, cancelled ? "המחיקה בוטלה" : ("שגיאה במחיקה: " + t.getMessage()),
                                Toast.LENGTH_SHORT).show();
                    });
                } finally {
                    progress.finish();
                }
            });
        };
        if (PrefsManager.isConfirmDelete(this)) {
            ThemedDialogHelper.showCustomDialog(
                    this,
                    toTrash ? "העברה לסל המיחזור" : "מחיקה לצמיתות",
                    "למחוק " + sel.size() + " פריטים נבחרים?",
                    null, "מחק הכל", run, "ביטול", null, true
            );
        } else {
            run.run();
        }
    }

    private void executePasteHere() {
        if (clipboardFiles.isEmpty() || currentDir == null) return;
        final List<File> items = new ArrayList<>(clipboardFiles);
        final boolean isMove = clipboardIsMove;
        final File dst = currentDir;
        final String actionVerb = isMove ? "הועברו" : "הועתקו";
        final String dialogTitle = isMove ? "העברת קבצים" : "העתקת קבצים";

        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this, dialogTitle, items.get(0).getName(), true);

        submitBgTask(() -> {
            int totalEntries = 0;
            for (File f : items) {
                totalEntries += StorageUtils.countTotalFileEntries(f);
            }
            final int totalFiles = Math.max(1, totalEntries);
            final int[] completedCounter = new int[]{0};

            StorageUtils.CopyProgressCallback cb = (curName, bytesDone, bytesTotal, doneFiles, totalF) -> {
                int remaining = Math.max(0, totalF - doneFiles);
                String countsLine = actionVerb + ": " + doneFiles + "  •  נותרו: " + remaining;
                String weightLine = bytesTotal > 0
                        ? (StorageUtils.formatSize(bytesDone) + " / " + StorageUtils.formatSize(bytesTotal))
                        : "";
                double fileFrac = bytesTotal > 0 ? Math.min(1.0, (double) bytesDone / (double) bytesTotal) : 0.0;
                int permille = (int) Math.max(0, Math.min(1000, Math.round(((doneFiles + fileFrac) / totalF) * 1000.0)));
                String notifDetail = curName + " • " + countsLine + (weightLine.isEmpty() ? "" : (" • " + weightLine));
                progress.updateCustom(curName, countsLine, weightLine, permille, notifDetail);
            };

            final FileConflictDialogHelper.ConflictState conflictState = new FileConflictDialogHelper.ConflictState();
            final StorageUtils.ConflictResolver conflictResolver = (existing, isDir) ->
                    FileConflictDialogHelper.promptSync(this, existing, isDir, true, conflictState);

            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                for (File src : items) {
                    OperationProgressHelper.throwIfCancelled();
                    if (isMove) {
                        StorageUtils.moveFileOrDir(src, dst, cb, completedCounter, totalFiles, conflictResolver);
                    } else {
                        StorageUtils.copyFileOrDir(src, dst, cb, completedCounter, totalFiles, conflictResolver);
                    }
                }
                final int finalDone = completedCounter[0];
                FileIndexDatabase idxDb = FileIndexDatabase.getInstance(this);
                for (File src : items) {
                    if (isMove) {
                        idxDb.removePath(src.getAbsolutePath());
                        FileScanCache.onPathRemoved(this, src.getAbsolutePath());
                    }
                    File pasted = new File(dst, src.getName());
                    if (pasted.exists()) {
                        idxDb.upsertTree(pasted);
                        FileScanCache.onTreeAdded(this, pasted);
                    }
                }
                runOnUiThread(() -> {
                    clipboardFiles.clear();
                    updateClipboardBar();
                    loadFilesForCurrentMode();
                    Toast.makeText(this, actionVerb + " " + finalDone + " קבצים", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable e) {
                FileScanCache.invalidate();
                if (OperationProgressHelper.isCancellationException(e)) {
                    runOnUiThread(() -> {
                        loadFilesForCurrentMode(false);
                        Toast.makeText(this, "הפעולה בוטלה", Toast.LENGTH_SHORT).show();
                    });
                } else {
                    AppLogger.error(this, "FileOps", "Paste failed", e);
                    String errMsg = (e instanceof StorageUtils.CopyVerificationException)
                            ? getString(R.string.copy_verify_failed, String.valueOf(e.getMessage()))
                            : ("שגיאה: " + e.getMessage());
                    runOnUiThread(() ->
                            Toast.makeText(this, errMsg, Toast.LENGTH_LONG).show());
                }
            } finally {
                progress.finish();
            }
        });
    }

    // ==================== שינוי שם אצווה מעוצב ====================
    private void promptBatchRename(List<File> items) {
        if (items.isEmpty()) {
            Toast.makeText(this, "בחר פריטים לשינוי שם אצווה", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView lblPrefix = new TextView(this);
        lblPrefix.setText("תבנית שם קבועה:");
        lblPrefix.setTextColor(textSecondary);
        lblPrefix.setTextSize(ThemeHelper.spScaled(this, 12f));
        lblPrefix.setTypeface(Typeface.DEFAULT_BOLD);
        form.addView(lblPrefix);

        EditText etPrefix = createStyledInput("לדוגמה: תמונה_טיול_", "קובץ_");
        etPrefix.setSingleLine(true);
        LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fieldLp.topMargin = dp(4);
        fieldLp.bottomMargin = dp(10);
        form.addView(etPrefix, fieldLp);

        LinearLayout rowTwo = new LinearLayout(this);
        rowTwo.setOrientation(LinearLayout.HORIZONTAL);
        rowTwo.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout colNum = new LinearLayout(this);
        colNum.setOrientation(LinearLayout.VERTICAL);
        TextView lblNum = new TextView(this);
        lblNum.setText("מספר התחלה:");
        lblNum.setTextColor(textSecondary);
        lblNum.setTextSize(ThemeHelper.spScaled(this, 12f));
        lblNum.setTypeface(Typeface.DEFAULT_BOLD);
        colNum.addView(lblNum);
        EditText etStartNum = createStyledInput("1", "1");
        etStartNum.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etStartNum.setSingleLine(true);
        LinearLayout.LayoutParams cFldLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cFldLp.topMargin = dp(4);
        colNum.addView(etStartNum, cFldLp);

        LinearLayout colExt = new LinearLayout(this);
        colExt.setOrientation(LinearLayout.VERTICAL);
        TextView lblExt = new TextView(this);
        lblExt.setText("סיומת (ריק = מקורית):");
        lblExt.setTextColor(textSecondary);
        lblExt.setTextSize(ThemeHelper.spScaled(this, 12f));
        lblExt.setTypeface(Typeface.DEFAULT_BOLD);
        colExt.addView(lblExt);
        EditText etExt = createStyledInput("אופציונלי", "");
        etExt.setSingleLine(true);
        colExt.addView(etExt, cFldLp);

        LinearLayout.LayoutParams colLeftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLeftLp.setMarginEnd(dp(8));
        rowTwo.addView(colNum, colLeftLp);
        rowTwo.addView(colExt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));
        form.addView(rowTwo);

        TextView tvPreview = new TextView(this);
        tvPreview.setTextColor(accent);
        tvPreview.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvPreview.setTypeface(Typeface.DEFAULT_BOLD);
        tvPreview.setPadding(dp(12), dp(9), dp(12), dp(9));
        tvPreview.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 12f, false, false));
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prevLp.topMargin = dp(12);
        form.addView(tvPreview, prevLp);

        Runnable updatePreview = () -> {
            String pfx = etPrefix.getText() != null ? etPrefix.getText().toString().trim() : "";
            if (pfx.isEmpty()) pfx = "file_";
            int s = 1;
            try {
                s = Integer.parseInt(etStartNum.getText().toString().trim());
            } catch (Throwable ignored) {
            }
            String fx = etExt.getText() != null ? etExt.getText().toString().trim() : "";
            if (!fx.isEmpty() && !fx.startsWith(".")) fx = "." + fx;
            File first = items.get(0);
            String sampleExt = "";
            if (!first.isDirectory()) {
                if (!fx.isEmpty()) sampleExt = fx;
                else {
                    int dot = first.getName().lastIndexOf('.');
                    if (dot > 0) sampleExt = first.getName().substring(dot);
                }
            }
            String sample1 = pfx + String.format(Locale.US, "%02d", s) + sampleExt;
            String sample2 = items.size() > 1 ? ("  •  " + pfx + String.format(Locale.US, "%02d", s + 1) + sampleExt) : "";
            tvPreview.setText(ThemeHelper.formatBidiRtlText("תצוגה מקדימה: " + sample1 + sample2));
        };
        updatePreview.run();
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updatePreview.run(); }
            @Override public void afterTextChanged(Editable s) {}
        };
        etPrefix.addTextChangedListener(watcher);
        etStartNum.addTextChangedListener(watcher);
        etExt.addTextChangedListener(watcher);

        ThemedDialogHelper.showCustomDialog(
                this,
                "שינוי שם אצווה (" + items.size() + " פריטים)",
                "בחר תבנית אחידה לכל הקבצים המסומנים:",
                form,
                "בצע שינוי שם",
                () -> {
                    String prefix = etPrefix.getText().toString().trim();
                    if (prefix.isEmpty()) prefix = "file_";
                    int start = 1;
                    try {
                        start = Integer.parseInt(etStartNum.getText().toString().trim());
                    } catch (Throwable ignored) {
                    }
                    String forcedExt = etExt.getText().toString().trim();
                    if (!forcedExt.isEmpty() && !forcedExt.startsWith(".")) forcedExt = "." + forcedExt;

                    int renamed = 0;
                    FileIndexDatabase idxDb = FileIndexDatabase.getInstance(this);
                    for (int i = 0; i < items.size(); i++) {
                        File f = items.get(i);
                        File parent = f.getParentFile();
                        if (parent == null) continue;
                        String ext = "";
                        if (!f.isDirectory()) {
                            if (!forcedExt.isEmpty()) ext = forcedExt;
                            else {
                                int dot = f.getName().lastIndexOf('.');
                                if (dot > 0) ext = f.getName().substring(dot);
                            }
                        }
                        String num = String.format(Locale.US, "%02d", start + i);
                        File target = StorageUtils.uniqueDestinationFile(parent, prefix + num + ext);
                        String oldPath = f.getAbsolutePath();
                        if (f.renameTo(target)) {
                            renamed++;
                            idxDb.removePath(oldPath);
                            idxDb.upsertTree(target);
                            FileScanCache.onPathRenamed(this, f, target);
                        }
                    }
                    exitMultiSelectMode();
                    loadFilesForCurrentMode(false);
                    Toast.makeText(this, "שונו שמות ל-" + renamed + " פריטים", Toast.LENGTH_SHORT).show();
                },
                "ביטול",
                null,
                false
        );
    }

    // ==================== דחיסה רב-פורמטית + סיסמה (סעיף 2) ====================
    private void promptMultiFormatCompress(List<File> sources) {
        if (sources == null || sources.isEmpty()) return;
        File first = sources.get(0);
        String baseName = sources.size() == 1
                ? (first.isDirectory() ? first.getName() : first.getName().replaceAll("\\.[^.]+$", ""))
                : ("Archive_" + sources.size() + "_items");

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);

        EditText etName = createStyledInput("שם הארכיון (ללא סיומת)", baseName);
        form.addView(etName);

        TextView tvFmtLabel = new TextView(this);
        tvFmtLabel.setText("פורמט דחיסה");
        tvFmtLabel.setTextColor(textSecondary);
        tvFmtLabel.setTextSize(12f);
        tvFmtLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvFmtLabel.setPadding(0, dp(12), 0, dp(6));
        form.addView(tvFmtLabel);

        final String[] fmts = {"zip", "tar.gz", "tar", "gz"};
        final String[] fmtTitles = {"ZIP", "TAR.GZ", "TAR", "GZ"};
        final String[] fmtDescs = {"סטנדרטי + סיסמה", "דחיסה גבוהה", "אריזה מהירה", "קובץ בודד"};
        final int[] selectedFmt = new int[]{0};
        final LinearLayout[] fmtCards = new LinearLayout[4];
        final EditText etPwd = createStyledInput("סיסמה לארכיון ZIP (אופציונלי)...", "");
        etPwd.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);

        final Runnable refreshFmtCards = () -> {
            boolean isDark = ThemeHelper.isDarkSurface(this, theme);
            for (int i = 0; i < fmtCards.length; i++) {
                if (fmtCards[i] == null) continue;
                boolean active = i == selectedFmt[0];
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(12));
                bg.setColor(active
                        ? ColorUtils.setAlphaComponent(accent, isDark ? 45 : 28)
                        : ColorUtils.setAlphaComponent(cardColor, isDark ? 190 : 220));
                bg.setStroke(dp(active ? 2 : 1), active ? accent : divider);
                fmtCards[i].setBackground(bg);
            }
            etPwd.setVisibility(selectedFmt[0] == 0 ? View.VISIBLE : View.GONE);
        };

        LinearLayout fmtGridRow1 = new LinearLayout(this);
        fmtGridRow1.setOrientation(LinearLayout.HORIZONTAL);
        fmtGridRow1.setWeightSum(2f);
        LinearLayout fmtGridRow2 = new LinearLayout(this);
        fmtGridRow2.setOrientation(LinearLayout.HORIZONTAL);
        fmtGridRow2.setWeightSum(2f);

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(8), dp(10), dp(8));

            TextView tvT = new TextView(this);
            tvT.setText(fmtTitles[i]);
            tvT.setTextColor(textPrimary);
            tvT.setTextSize(13.5f);
            tvT.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(tvT);

            TextView tvD = new TextView(this);
            tvD.setText(fmtDescs[i]);
            tvD.setTextColor(textSecondary);
            tvD.setTextSize(11f);
            card.addView(tvD);

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cLp.setMarginStart(dp(3));
            cLp.setMarginEnd(dp(3));
            card.setLayoutParams(cLp);
            card.setOnClickListener(v -> {
                selectedFmt[0] = idx;
                refreshFmtCards.run();
            });
            fmtCards[i] = card;
            if (i < 2) fmtGridRow1.addView(card);
            else fmtGridRow2.addView(card);
        }
        form.addView(fmtGridRow1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(6);
        form.addView(fmtGridRow2, r2Lp);

        LinearLayout.LayoutParams pwdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pwdLp.topMargin = dp(10);
        form.addView(etPwd, pwdLp);
        refreshFmtCards.run();

        ThemedDialogHelper.showCustomDialog(
                this,
                "דחיסת קבצים לארכיון",
                "דוחס " + sources.size() + " פריטים נבחרים:",
                form,
                "צור ארכיון",
                () -> {
                    int idx = selectedFmt[0];
                    if (idx < 0 || idx >= fmts.length) idx = 0;
                    String fmt = fmts[idx];
                    String rawName = etName.getText().toString().trim();
                    if (rawName.isEmpty()) rawName = baseName;
                    String fullFileName = rawName.toLowerCase(Locale.ROOT).endsWith("." + fmt)
                            ? rawName : (rawName + "." + fmt);
                    String pwd = idx == 0 && etPwd.getText() != null ? etPwd.getText().toString() : "";
                    File parent = first.getParentFile() != null
                            ? first.getParentFile()
                            : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    final File targetArchive = StorageUtils.uniqueDestinationFile(parent, fullFileName);

                    exitMultiSelectMode();
                    final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                            this, "דחיסת קבצים לארכיון", targetArchive.getName(), true);
                    submitBgTask(() -> {
                        try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                            ArchiveUtils.compressFiles(sources, targetArchive, fmt, pwd,
                                    (itemName, done, total) -> progress.updateCounts(itemName, done, total, targetArchive.getName()));
                            FileIndexDatabase.getInstance(this).upsertFile(targetArchive);
                            FileScanCache.onFileAdded(this, targetArchive);
                            runOnUiThread(() -> {
                                loadFilesForCurrentMode();
                                Toast.makeText(this, "נוצר בהצלחה: " + targetArchive.getName(), Toast.LENGTH_LONG).show();
                            });
                        } catch (Throwable e) {
                            if (OperationProgressHelper.isCancellationException(e)) {
                                if (targetArchive.exists()) StorageUtils.deleteRecursively(targetArchive);
                                FileScanCache.invalidate();
                                runOnUiThread(() -> {
                                    loadFilesForCurrentMode(false);
                                    Toast.makeText(this, "הדחיסה בוטלה", Toast.LENGTH_SHORT).show();
                                });
                            } else {
                                AppLogger.error(this, "Archive", "Compress failed", e);
                                runOnUiThread(() -> Toast.makeText(this, "שגיאה: " + e.getMessage(), Toast.LENGTH_LONG).show());
                            }
                        } finally {
                            progress.finish();
                        }
                    });
                },
                "ביטול",
                null,
                false
        );
    }

    private void confirmEmptyRecycleBinTwoStep() {
        ThemedDialogHelper.showCustomDialog(
                this,
                "ריקון סל המיחזור",
                "האם ברצונך לרוקן את כל הפריטים בסל המיחזור?",
                null,
                "המשך",
                () -> ThemedDialogHelper.showCustomDialog(
                        this,
                        "אישור נוסף למחיקה סופית",
                        "פעולה זו תמחק לצמיתות את כל התכולה של סל המיחזור ללא אפשרות שחזור. האם לאשר?",
                        null,
                        "כן, רוקן לצמיתות",
                        () -> {
                            final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                                    this, "ריקון סל המיחזור", "מוחק קבצים לצמיתות...", false);
                            submitBgTask(() -> {
                                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                                    int count = RecycleBinManager.emptyTrash(this);
                                    FileScanCache.onTrashChanged(this);
                                    runOnUiThread(() -> {
                                        loadFilesForCurrentMode();
                                        Toast.makeText(this, "נמחקו לצמיתות " + count + " פריטים", Toast.LENGTH_SHORT).show();
                                    });
                                } finally {
                                    progress.finish();
                                }
                            });
                        },
                        "סגור",
                        null,
                        true
                ),
                "סגור",
                null,
                false
        );
    }

    // ==================== פתיחת קבצים והצעות .bak (סעיפים 6, 14, 32, 40) ====================
    private void onFileClicked(File file) {
        if (multiSelectMode) {
            String p = file.getAbsolutePath();
            if (selectedPaths.contains(p)) {
                selectedPaths.remove(p);
                if (selectedPaths.isEmpty()) {
                    exitMultiSelectMode();
                    return;
                }
            } else {
                selectedPaths.add(p);
            }
            updateMultiSelectUi();
            return;
        }
        if (searchBarOpen && etSearch != null) {
            String activeQuery = etSearch.getText().toString().trim();
            if (!activeQuery.isEmpty()) {
                PrefsManager.addRecentSearch(this, activeQuery);
                renderRecentSearches();
            }
        }
        if (MODE_RECYCLE_BIN.equals(currentMode)) {
            showFileOperationsMenu(file, null);
            return;
        }
        if (file.isDirectory()) {
            saveCurrentScrollState(file.getAbsolutePath());
            if (isGroupedMediaCategoryMode()) {
                selectedCategoryFolder = file;
                tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(file.getName()));
                if (etSearch.getText().length() > 0) etSearch.setText("");
                loadFilesForCurrentMode(false);
                return;
            }
            currentDir = file;
            tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(file.getName()));
            if (etSearch.getText().length() > 0) etSearch.setText("");
            loadFilesForCurrentMode();
            return;
        }

        // סעיף 40: שחזור קובץ גיבוי .bak
        if (MediaFormatHelper.isBackupFile(file.getName())) {
            promptBackupFileAction(file);
            return;
        }

        saveCurrentScrollState(file.getAbsolutePath());
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        String clickedLower = file.getName().toLowerCase(Locale.ROOT);
        if (MediaFormatHelper.isMpegTsAmbiguousExtension(clickedLower)) {
            MpegTsNormalizer.TsFormatInfo cachedTs = MpegTsNormalizer.getCachedTsLayoutIfPresent(file);
            if (cachedTs == null) {
                submitBgTask(() -> {
                    boolean isTsVideo = MediaFormatHelper.isVideoFile(file);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            dispatchClickedFileAfterClassification(file, clickedLower, isTsVideo);
                        }
                    });
                });
                return;
            }
            dispatchClickedFileAfterClassification(file, clickedLower, cachedTs.packetStride > 0);
            return;
        }
        boolean isVideo = MediaFormatHelper.isVideoFile(clickedLower);
        dispatchClickedFileAfterClassification(file, clickedLower, isVideo);
    }

    private void dispatchClickedFileAfterClassification(File file, String clickedLower, boolean isVideo) {
        if (isVideo && BuildConfig.KOSHER) {
            Toast.makeText(this, getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
            return;
        }
        if (MediaFormatHelper.isImageFile(clickedLower) || isVideo) {
            ArrayList<String> mediaPaths = new ArrayList<>();
            for (File item : displayedFiles) {
                if (item != null && item.isFile()) {
                    String nLow = item.getName().toLowerCase(Locale.ROOT);
                    boolean includeVid = !BuildConfig.KOSHER
                            && MediaFormatHelper.isVideoFile(nLow)
                            && !MediaFormatHelper.isMpegTsAmbiguousExtension(nLow);
                    if (MediaFormatHelper.isImageFile(nLow) || includeVid) {
                        mediaPaths.add(item.getAbsolutePath());
                    }
                }
            }
            if (isVideo && !mediaPaths.contains(file.getAbsolutePath())) {
                mediaPaths.add(file.getAbsolutePath());
            }
            boolean scopedOnly = MODE_RECENT.equals(currentMode)
                    || (searchBarOpen && etSearch != null && !etSearch.getText().toString().trim().isEmpty());
            FileOpenWithHelper.tryOpenByDefaultOrBuiltin(this, file, mediaPaths, scopedOnly);
            return;
        }

        FileOpenWithHelper.tryOpenByDefaultOrBuiltin(this, file);
    }

    private void promptBackupFileAction(File bakFile) {
        String origName = bakFile.getName().substring(0, bakFile.getName().length() - 4);
        ThemedDialogHelper.showCustomDialog(
                this,
                "קובץ גיבוי (.bak)",
                "האם לשחזר את הגיבוי לקובץ המקורי \"" + origName + "\" או לצפות בתוכן כטקסט?",
                null,
                "שחזר קובץ מקור",
                () -> {
                    File dest = new File(bakFile.getParentFile(), origName);
                    try (FileInputStream fis = new FileInputStream(bakFile);
                         FileOutputStream fos = new FileOutputStream(dest)) {
                        byte[] buf = new byte[16 * 1024];
                        int r;
                        while ((r = fis.read(buf)) != -1) fos.write(buf, 0, r);
                        FileIndexDatabase.getInstance(this).upsertFile(dest);
                        FileScanCache.onFileAdded(this, dest);
                        loadFilesForCurrentMode(false);
                        Toast.makeText(this, "הקובץ שוחזר: " + dest.getName(), Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "שגיאה בשחזור: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                },
                "פתח בעורך",
                () -> {
                    Intent i = new Intent(this, CodeEditorActivity.class);
                    i.putExtra(CodeEditorActivity.EXTRA_FILE_PATH, bakFile.getAbsolutePath());
                    startActivity(i);
                    ThemeHelper.overrideOpenTransition(this);
                },
                false
        );
    }

    // ==================== תפריט אפשרויות קובץ (לחיצה ארוכה / אייקון ברשימה) ====================
    private void showFileOperationsMenu(File file, View anchor) {
        String subInfo = file.isDirectory() ? "תיקייה" : StorageUtils.formatSize(file.length());

        if (MODE_RECYCLE_BIN.equals(currentMode)) {
            ThemedDialogHelper.showThemedMenu(
                    this, anchor, file.getName(), "פריט בסל המיחזור",
                    Arrays.asList("שחזר למיקום המקורי", "מחיקה לצמיתות", "פרטי פריט"),
                    which -> {
                        if (which == 0) {
                            if (RecycleBinManager.restoreFromTrash(this, file)) {
                                FileScanCache.onTrashChanged(this);
                                FileScanCache.invalidate();
                                loadFilesForCurrentMode();
                                Toast.makeText(this, "הקובץ שוחזר בהצלחה", Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 1) {
                            StorageUtils.deleteRecursively(file);
                            FileIndexDatabase.getInstance(this).removePath(file.getAbsolutePath());
                            FileScanCache.onTrashChanged(this);
                            loadFilesForCurrentMode();
                            Toast.makeText(this, "נמחק לצמיתות", Toast.LENGTH_SHORT).show();
                        } else {
                            showPropertiesDialog(file);
                        }
                    }
            );
            return;
        }

        final String lowerName = file.getName().toLowerCase(Locale.ROOT);
        final boolean isZip = MediaFormatHelper.isZipOrArchiveFile(lowerName);
        final boolean isAppPkg = !file.isDirectory() && MediaFormatHelper.isInstallableAppPackage(lowerName);
        final boolean isVideo = !file.isDirectory()
                && ((MediaFormatHelper.isMpegTsAmbiguousExtension(lowerName)
                && MpegTsNormalizer.getCachedTsLayoutIfPresent(file) != null
                && MpegTsNormalizer.getCachedTsLayoutIfPresent(file).packetStride > 0)
                || (!MediaFormatHelper.isMpegTsAmbiguousExtension(lowerName) && MediaFormatHelper.isVideoFile(lowerName)));

        List<String> actions = new ArrayList<>();
        if (isAppPkg) {
            actions.add("התקן / בדוק חבילת אפליקציה");
            actions.add("הצג מקור");
        } else if (!file.isDirectory()) {
            actions.add(isZip ? "פתיחה וניהול תוכן ארכיון" : "פתיחה");
            actions.add("פתיחה באמצעות...");
            if (isVideo && !BuildConfig.KOSHER) {
                actions.add("עורך וידאו והפחתת משקל");
            }
        }
        if (!isDirectoryMode() && file.getParentFile() != null) {
            actions.add("פתח בתיקייה המקורית");
        }
        actions.add("בחירה מרובה");
        actions.add(isZip ? "חילוץ ארכיון" : "דחיסה (ZIP / TAR / GZ)");
        actions.add("העתקה");
        actions.add("העברה");
        actions.add("שינוי שם");
        if (!file.isDirectory()) actions.add("שיתוף קובץ");
        actions.add("מאפיינים ופרטים");
        actions.add("מחיקה");

        ThemedDialogHelper.showThemedMenu(
                this,
                anchor,
                file.getName(),
                subInfo,
                actions,
                which -> {
                    String chosen = actions.get(which);
                    switch (chosen) {
                        case "התקן / בדוק חבילת אפליקציה":
                            AppPackageInstaller.inspectAndInstall(this, file);
                            break;
                        case "הצג מקור": {
                            Intent i = new Intent(this, ApkSourceInspectorActivity.class);
                            i.putExtra(ApkSourceInspectorActivity.EXTRA_APK_PATH, file.getAbsolutePath());
                            startActivity(i);
                            ThemeHelper.overrideOpenTransition(this);
                            break;
                        }
                        case "פתיחה וניהול תוכן ארכיון":
                        case "פתיחה":
                            onFileClicked(file);
                            break;
                        case "פתיחה באמצעות...":
                            FileOpenWithHelper.showOpenAsDialog(this, file);
                            break;
                        case "עורך וידאו והפחתת משקל": {
                            if (BuildConfig.KOSHER) {
                                Toast.makeText(this, getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                                break;
                            }
                            Intent vei = new Intent(this, ProVideoEditorActivity.class);
                            vei.putExtra(ProVideoEditorActivity.EXTRA_VIDEO_PATH, file.getAbsolutePath());
                            startActivity(vei);
                            ThemeHelper.overrideOpenTransition(this);
                            break;
                        }
                        case "פתח בתיקייה המקורית": {
                            Intent jump = new Intent(this, FileBrowserActivity.class);
                            jump.putExtra(EXTRA_MODE, MODE_INTERNAL);
                            jump.putExtra(EXTRA_INITIAL_DIR, file.getParentFile().getAbsolutePath());
                            jump.putExtra(EXTRA_TITLE, file.getParentFile().getName());
                            startActivity(jump);
                            ThemeHelper.overrideOpenTransition(this);
                            break;
                        }
                        case "בחירה מרובה":
                            enterMultiSelectMode(file);
                            break;
                        case "חילוץ ארכיון":
                            extractArchiveFromBrowser(file, "");
                            break;
                        case "דחיסה (ZIP / TAR / GZ)":
                            promptMultiFormatCompress(Collections.singletonList(file));
                            break;
                        case "העתקה":
                            clipboardFiles.clear();
                            clipboardFiles.add(file);
                            clipboardIsMove = false;
                            updateClipboardBar();
                            Toast.makeText(this, "מוכן להעתקה", Toast.LENGTH_SHORT).show();
                            break;
                        case "העברה":
                            clipboardFiles.clear();
                            clipboardFiles.add(file);
                            clipboardIsMove = true;
                            updateClipboardBar();
                            Toast.makeText(this, "מוכן להעברה", Toast.LENGTH_SHORT).show();
                            break;
                        case "שינוי שם":
                            promptRenameFile(file);
                            break;
                        case "שיתוף קובץ":
                            shareFile(file);
                            break;
                        case "מאפיינים ופרטים":
                            showPropertiesDialog(file);
                            break;
                        case "מחיקה":
                            handleDeleteFile(file);
                            break;
                    }
                }
        );
    }

    private void extractArchiveFromBrowser(File archiveFile, String password) {
        if (ArchiveUtils.archiveRequiresPassword(archiveFile) && (password == null || password.isEmpty())) {
            EditText et = createStyledInput("הזן סיסמת ארכיון...", "");
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            ThemedDialogHelper.showCustomDialog(this, "ארכיון מוגן בסיסמה",
                    "הזן סיסמה לחילוץ הארכיון:", et, "המשך", () -> {
                        String pwd = et.getText() != null ? et.getText().toString() : "";
                        extractArchiveFromBrowser(archiveFile, pwd);
                    }, "ביטול", null, false);
            return;
        }
        showArchiveExtractConfirmation(archiveFile, password == null ? "" : password);
    }

    private void showArchiveExtractConfirmation(File archiveFile, String effectivePwd) {
        final String baseName = archiveFile.getName().replaceAll(
                "(?i)\\.(tar\\.gz|tgz|zip|tar|gz|rar|7z|jar|cbz|apk|apkx|apk\\+|apks|apkm|xapk|apkp)$", "");
        final File defaultParent = archiveFile.getParentFile() != null
                ? archiveFile.getParentFile()
                : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(18), dp(16), dp(18), dp(14));
        box.setBackground(ThemedDialogHelper.createDialogBackground(this, theme));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("אישור חילוץ ארכיון");
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 16f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(tvTitle);

        TextView tvCount = new TextView(this);
        tvCount.setText("מחשב כמות קבצים לחילוץ...");
        tvCount.setTextColor(accent);
        tvCount.setTextSize(ThemeHelper.spScaled(this, 14.5f));
        tvCount.setTypeface(Typeface.DEFAULT_BOLD);
        tvCount.setPadding(0, dp(8), 0, dp(4));
        box.addView(tvCount);

        final String extractFolderName = baseName.isEmpty() ? "Archive" : baseName;

        TextView tvInfo = new TextView(this);
        tvInfo.setText(ThemeHelper.formatBidiRtlText(
                archiveFile.getName() + "  •  " + StorageUtils.formatSize(archiveFile.length())
                        + "\nיעד ברירת מחדל: " + extractFolderName));
        tvInfo.setTextColor(textSecondary);
        tvInfo.setTextSize(ThemeHelper.spScaled(this, 13f));
        tvInfo.setLineSpacing(dp(2), 1.15f);
        tvInfo.setPadding(0, 0, 0, dp(14));
        ThemeHelper.applySmartRtlText(tvInfo);
        box.addView(tvInfo);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        Button btnCancel = ThemedDialogHelper.createThemedButton(this, "ביטול", theme, false, false);
        Button btnPickFolder = ThemedDialogHelper.createThemedButton(this, "בחירת מיקום", theme, false, false);
        Button btnExtractHere = ThemedDialogHelper.createThemedButton(this, "חלץ כאן", theme, true, false);

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f);
        lp1.setMarginEnd(dp(6));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        lp2.setMarginEnd(dp(6));
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);

        btnRow.addView(btnCancel, lp1);
        btnRow.addView(btnPickFolder, lp2);
        btnRow.addView(btnExtractHere, lp3);
        box.addView(btnRow);

        AlertDialog confirmDialog = new AlertDialog.Builder(this)
                .setView(box)
                .setCancelable(true)
                .create();

        btnCancel.setOnClickListener(v -> confirmDialog.dismiss());
        btnExtractHere.setOnClickListener(v -> {
            confirmDialog.dismiss();
            File candidate = new File(defaultParent, extractFolderName);
            runArchiveExtractionToDir(archiveFile, effectivePwd, candidate, false);
        });
        btnPickFolder.setOnClickListener(v -> {
            confirmDialog.dismiss();
            FolderPickerDialogHelper.show(this, "בחר תיקיית יעד לחילוץ", defaultParent, chosenDir -> {
                String[] existing = chosenDir != null ? chosenDir.list() : null;
                boolean pickedEmptyDir = chosenDir != null && (existing == null || existing.length == 0);
                File outDir = pickedEmptyDir
                        ? chosenDir
                        : new File(chosenDir != null ? chosenDir : defaultParent, extractFolderName);
                runArchiveExtractionToDir(archiveFile, effectivePwd, outDir, pickedEmptyDir);
            });
        });

        confirmDialog.show();
        ThemedDialogHelper.applyResponsiveDialogWindow(this, confirmDialog);

        submitBgTask(() -> {
            int fileCount = ArchiveUtils.countExtractableFiles(archiveFile, effectivePwd);
            runOnUiThread(() -> {
                if (confirmDialog.isShowing()) {
                    if (fileCount > 0) {
                        tvCount.setText(fileCount == 1 ? "קובץ 1 יחולץ" : (fileCount + " קבצים יחולצו"));
                    } else {
                        tvCount.setText("הארכיון מוכן לחילוץ");
                    }
                }
            });
        });
    }

    private void runArchiveExtractionToDir(File archiveFile, String password, File outDir, boolean skipOuterConflict) {
        if (!skipOuterConflict && outDir.exists()) {
            FileConflictDialogHelper.showAsync(this, outDir, outDir.isDirectory(), false, decision -> {
                FileConflictDialogHelper.Resolution res = decision.resolution;
                if (res == FileConflictDialogHelper.Resolution.CANCEL
                        || res == FileConflictDialogHelper.Resolution.SKIP) {
                    Toast.makeText(this, "החילוץ בוטל", Toast.LENGTH_SHORT).show();
                } else if (res == FileConflictDialogHelper.Resolution.RENAME) {
                    File parent = outDir.getParentFile() != null
                            ? outDir.getParentFile()
                            : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    runArchiveExtractionToDir(archiveFile, password,
                            StorageUtils.uniqueDestinationFile(parent, outDir.getName()), true);
                } else {
                    runArchiveExtractionToDir(archiveFile, password, outDir, true);
                }
            });
            return;
        }
        final boolean preExisted = outDir.exists();
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                this, "חילוץ ארכיון", archiveFile.getName(), true);
        final FileConflictDialogHelper.ConflictState innerState = new FileConflictDialogHelper.ConflictState();
        final ArchiveUtils.ConflictResolver innerResolver = (existing, isDir) ->
                FileConflictDialogHelper.promptSync(this, existing, isDir, true, innerState);
        submitBgTask(() -> {
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                int count = ArchiveUtils.extractArchive(archiveFile, outDir, password == null ? "" : password,
                        (itemName, done, total) -> progress.updateCounts(itemName, done, total, outDir.getName()),
                        innerResolver);
                FileIndexDatabase.getInstance(this).upsertTree(outDir);
                FileScanCache.onTreeAdded(this, outDir);
                runOnUiThread(() -> {
                    loadFilesForCurrentMode(false);
                    Toast.makeText(this, "חולצו " + count + " קבצים אל " + outDir.getName(), Toast.LENGTH_LONG).show();
                });
            } catch (Throwable e) {
                if (OperationProgressHelper.isCancellationException(e)) {
                    if (!preExisted && outDir.exists()) {
                        StorageUtils.deleteRecursively(outDir);
                    }
                    FileScanCache.invalidate();
                    runOnUiThread(() -> {
                        loadFilesForCurrentMode(false);
                        Toast.makeText(this, "החילוץ בוטל", Toast.LENGTH_SHORT).show();
                    });
                } else {
                    String msg = e.getMessage() != null ? e.getMessage() : "";
                    runOnUiThread(() -> {
                        if (msg.contains("סיסמ")) {
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                            extractArchiveFromBrowser(archiveFile, "");
                        } else {
                            Toast.makeText(this, "שגיאה בחילוץ: " + msg, Toast.LENGTH_LONG).show();
                        }
                    });
                }
            } finally {
                progress.finish();
            }
        });
    }

    private void showInstalledAppMenu(AppBackupHelper.InstalledAppEntry app, View anchor) {
        final boolean isSplit = app.isSplitBundle();
        final boolean hasPkg = app.sourceApk != null && app.sourceApk.exists();
        List<String> opts = new ArrayList<>();
        if (hasPkg) {
            opts.add(isSplit ? "גיבוי חבילה מפוצלת (.apks)" : "גיבוי APK ל-backups/apps");
            opts.add(isSplit ? "שיתוף חבילה (.apks)" : "שיתוף חבילת APK");
            opts.add("הצג מקור");
        }
        opts.add("פרטי אפליקציה בהגדרות");
        opts.add("הסרת התקנה");

        String backupNote = "";
        if (app.backupStatus == AppBackupHelper.BackupStatus.OUTDATED) {
            backupNote = "  •  קיים גיבוי ישן (" + (app.backedUpVersionName != null ? app.backedUpVersionName : "") + ")";
        } else if (app.backupStatus == AppBackupHelper.BackupStatus.CURRENT) {
            backupNote = "  •  מגובה בעדכנית";
        }
        String sub = ThemeHelper.formatBidiRtlText(app.packageName + "  •  " + app.versionName
                + (isSplit ? "  •  " + (app.splitApks.size() + 1) + " חלקים" : "")
                + backupNote);

        ThemedDialogHelper.showThemedMenu(
                this,
                anchor,
                ThemeHelper.formatBidiRtlText(app.appName),
                sub,
                opts,
                idx -> {
                    String c = opts.get(idx);
                    if (c.startsWith("גיבוי") && hasPkg) {
                        final File backupDir = AppBackupHelper.resolveDefaultAppsBackupDir(this);
                        final OperationProgressHelper.Handle prog = OperationProgressHelper.show(
                                this, isSplit ? "גיבוי חבילה (.apks)" : "גיבוי APK", app.appName, false);
                        submitBgTask(() -> {
                            try (OperationProgressHelper.ThreadScope ignored = prog.bindWorkerThread()) {
                                File out = AppBackupHelper.backupAppToDownloads(app, backupDir);
                                app.matchedBackupFile = out;
                                app.backedUpVersionCode = app.versionCode;
                                app.backedUpVersionName = app.versionName;
                                app.backupStatus = AppBackupHelper.BackupStatus.CURRENT;
                                FileIndexDatabase.getInstance(this).upsertFile(out);
                                FileScanCache.onFileAdded(this, out);
                                runOnUiThread(() -> {
                                    installedAdapter.notifyDataSetChanged();
                                    Toast.makeText(this, "גובה אל backups/apps: " + out.getName(), Toast.LENGTH_LONG).show();
                                });
                            } catch (Throwable e) {
                                boolean cancelled = OperationProgressHelper.isCancellationException(e);
                                runOnUiThread(() -> Toast.makeText(this,
                                        cancelled ? "הגיבוי בוטל" : ("הגיבוי נכשל: " + e.getMessage()),
                                        Toast.LENGTH_LONG).show());
                            } finally {
                                prog.finish();
                            }
                        });
                    } else if (c.startsWith("שיתוף") && hasPkg) {
                        if (!isSplit) {
                            shareFile(app.sourceApk);
                        } else {
                            final OperationProgressHelper.Handle prog = OperationProgressHelper.show(
                                    this, "אורז חבילה לשיתוף", app.appName, false);
                            submitBgTask(() -> {
                                try (OperationProgressHelper.ThreadScope ignored = prog.bindWorkerThread()) {
                                    File pkg = AppBackupHelper.prepareShareablePackage(this, app);
                                    runOnUiThread(() -> shareFile(pkg));
                                } catch (Throwable e) {
                                    boolean cancelled = OperationProgressHelper.isCancellationException(e);
                                    runOnUiThread(() -> Toast.makeText(this,
                                            cancelled ? "האריזה בוטלה" : ("שגיאה בשיתוף: " + e.getMessage()),
                                            Toast.LENGTH_LONG).show());
                                } finally {
                                    prog.finish();
                                }
                            });
                        }
                    } else if (c.startsWith("הצג מקור") && hasPkg) {
                        Intent i = new Intent(this, ApkSourceInspectorActivity.class);
                        i.putExtra(ApkSourceInspectorActivity.EXTRA_APK_PATH, app.sourceApk.getAbsolutePath());
                        startActivity(i);
                        ThemeHelper.overrideOpenTransition(this);
                    } else if (c.startsWith("פרטי")) {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + app.packageName));
                        startActivity(i);
                    } else if (c.startsWith("הסרת")) {
                        Intent del = new Intent(Intent.ACTION_DELETE,
                                Uri.parse("package:" + app.packageName));
                        startActivity(del);
                    }
                }
        );
    }

    private void promptRenameFile(File file) {
        EditText input = createStyledInput("שם חדש...", file.getName());
        ThemedDialogHelper.showCustomDialog(
                this,
                "שינוי שם",
                "הזן שם מעודכן לפריט:",
                input,
                "שמור",
                () -> {
                    String newName = input.getText().toString().trim();
                    if (!newName.isEmpty() && file.getParentFile() != null) {
                        File dest = new File(file.getParentFile(), newName);
                        String oldPath = file.getAbsolutePath();
                        if (file.renameTo(dest)) {
                            FileIndexDatabase idxDb = FileIndexDatabase.getInstance(this);
                            idxDb.removePath(oldPath);
                            idxDb.upsertTree(dest);
                            FileScanCache.onPathRenamed(this, file, dest);
                            loadFilesForCurrentMode();
                            Toast.makeText(this, "השם שונה בהצלחה", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, "שינוי השם נכשל", Toast.LENGTH_SHORT).show();
                        }
                    }
                },
                "ביטול",
                null,
                false
        );
    }

    private void handleDeleteFile(File file) {
        final boolean toTrash = PrefsManager.isUseRecycleBin(this);
        Runnable performDelete = () -> {
            final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                    this,
                    toTrash ? "העברה לסל המיחזור" : "מחיקת קבצים",
                    file.getName(),
                    false);
            submitBgTask(() -> {
                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                    OperationProgressHelper.throwIfCancelled();
                    String oldPath = file.getAbsolutePath();
                    boolean ok = toTrash ? RecycleBinManager.moveToTrash(this, file) : StorageUtils.deleteRecursively(file);
                    if (ok) {
                        FileIndexDatabase.getInstance(this).removePath(oldPath);
                        FileScanCache.onPathRemoved(this, oldPath);
                        if (toTrash) FileScanCache.onTrashChanged(this);
                    }
                    runOnUiThread(() -> {
                        if (ok) {
                            loadFilesForCurrentMode();
                            Toast.makeText(this, toTrash ? "הועבר לסל המיחזור" : "נמחק לצמיתות", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, "המחיקה נכשלה", Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (Throwable t) {
                    if (toTrash) FileScanCache.onTrashChanged(this);
                    if (OperationProgressHelper.isCancellationException(t)) {
                        runOnUiThread(() -> {
                            loadFilesForCurrentMode();
                            Toast.makeText(this, "המחיקה בוטלה", Toast.LENGTH_SHORT).show();
                        });
                    }
                } finally {
                    progress.finish();
                }
            });
        };

        if (PrefsManager.isConfirmDelete(this)) {
            ThemedDialogHelper.showCustomDialog(
                    this,
                    toTrash ? "העברה לסל המיחזור" : "מחיקה לצמיתות",
                    "האם למחוק את \"" + file.getName() + "\"?",
                    null, "מחק", performDelete, "סגור", null, true
            );
        } else {
            performDelete.run();
        }
    }

    private void shareFile(File file) {
        if (file.isDirectory()) {
            Toast.makeText(this, "שיתוף זמין לקבצים (ניתן לדחוס תיקייה ולשתף)", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Uri uri = ShareUriHelper.getUriForAllowedFile(this, file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("*/*");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.share_single_chooser)));
        } catch (IllegalArgumentException scopeEx) {
            ShareUriHelper.notifyShareUnavailable(this);
        } catch (Exception e) {
            AppLogger.warn(this, "Share", "Single share failed: " + e.getMessage());
            Toast.makeText(this, getString(R.string.share_error_prefix, String.valueOf(e.getMessage())), Toast.LENGTH_SHORT).show();
        }
    }

    private void showPropertiesDialog(File file) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.US);
        ZoneId zone = ZoneId.systemDefault();
        String modified = fmt.format(Instant.ofEpochMilli(file.lastModified()).atZone(zone));
        String created = fmt.format(Instant.ofEpochMilli(StorageUtils.getFileCreatedTimeMillis(file)).atZone(zone));
        String sizeStr = file.isDirectory()
                ? StorageUtils.formatSize(StorageUtils.computeDirectoryBytes(file, true, 0))
                : StorageUtils.formatSize(file.length());
        String msg = "שם הפריט: " + file.getName()
                + "\nסוג: " + (file.isDirectory() ? "תיקייה" : "קובץ")
                + "\nנפח: " + sizeStr
                + "\nנוצר: " + created
                + "\nעודכן לאחרונה: " + modified
                + "\nנתיב מלא:\n" + file.getAbsolutePath();

        ThemedDialogHelper.showCustomDialog(
                this, "מאפייני פריט", msg, null, "סגור", null, null, null, false
        );
    }

    private void navigateUpOrFinish() {
        saveCurrentScrollState(null);
        if (isGroupedMediaCategoryMode() && selectedCategoryFolder != null) {
            selectedCategoryFolder = null;
            tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(baseCategoryTitle));
            if (etSearch.getText().length() > 0) etSearch.setText("");
            loadFilesForCurrentMode(false);
            return;
        }
        if (isDirectoryMode() && currentDir != null && rootBoundary != null
                && !currentDir.getAbsolutePath().equals(rootBoundary.getAbsolutePath())
                && currentDir.getParentFile() != null) {
            currentDir = currentDir.getParentFile();
            tvHeaderTitle.setText(ThemeHelper.formatBidiRtlText(
                    currentDir.equals(rootBoundary) ? baseCategoryTitle : currentDir.getName()));
            loadFilesForCurrentMode();
            return;
        }
        finish();
        ThemeHelper.overrideCloseTransition(this);
    }

    private class FileAdapter extends RecyclerView.Adapter<FileAdapter.VH> {
        private final DateTimeFormatter df = DateTimeFormatter.ofPattern("dd/MM/yy HH:mm", Locale.US);
        private final ZoneId zone = ZoneId.systemDefault();

        @Override
        public int getItemViewType(int position) {
            return PrefsManager.isGridLayoutForMode(FileBrowserActivity.this, currentMode) ? 1 : 0;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int layoutId = viewType == 1 ? R.layout.item_file_grid : R.layout.item_file_row;
            View v = LayoutInflater.from(parent.getContext()).inflate(layoutId, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            File f = displayedFiles.get(position);
            boolean isGrid = getItemViewType(position) == 1;
            boolean isSelected = multiSelectMode && selectedPaths.contains(f.getAbsolutePath());
            boolean isLastInteracted = !multiSelectMode
                    && lastInteractedPath != null
                    && lastInteractedPath.equals(f.getAbsolutePath());
            h.rowCard.setCardBackgroundColor(isSelected
                    ? Color.argb(42, Color.red(accent), Color.green(accent), Color.blue(accent))
                    : (isLastInteracted
                    ? Color.argb(18, Color.red(accent), Color.green(accent), Color.blue(accent))
                    : Color.TRANSPARENT));

            h.tvName.setText(ThemeHelper.formatBidiRtlText(f.getName()));
            h.tvName.setTextSize(ThemeHelper.spScaled(FileBrowserActivity.this, isGrid ? 12f : 13.5f));
            h.tvName.setTextColor(textPrimary);
            h.tvHint.setTextColor(accent);
            if (!isGrid) {
                ThemeHelper.applySmartRtlText(h.tvName);
                ThemeHelper.applySmartRtlText(h.tvMeta);
            } else {
                h.tvName.setTextDirection(View.TEXT_DIRECTION_RTL);
                h.tvMeta.setTextDirection(View.TEXT_DIRECTION_RTL);
            }
            if (h.ivAppBackupBadge != null) {
                h.ivAppBackupBadge.setVisibility(View.GONE);
            }
            if (h.ivFolderPlayBadge != null) {
                h.ivFolderPlayBadge.setVisibility(View.GONE);
            }

            if (f.isDirectory() && isGroupedMediaCategoryMode() && selectedCategoryFolder == null) {
                if (isGrid && (MODE_IMAGES.equals(currentMode) || MODE_VIDEOS.equals(currentMode))
                        && PrefsManager.isShowFolderThumbnails(FileBrowserActivity.this)) {
                    File firstThumbFile = categoryFolderFirstFile.get(f.getAbsolutePath());
                    if (firstThumbFile != null) {
                        FileThumbnailLoader.bindFileIcon(FileBrowserActivity.this, firstThumbFile, h.ivIcon);
                        if (MODE_VIDEOS.equals(currentMode) && h.ivFolderPlayBadge != null) {
                            GradientDrawable skyBadge = new GradientDrawable();
                            skyBadge.setShape(GradientDrawable.OVAL);
                            skyBadge.setColor(Color.parseColor("#38BDF8"));
                            h.ivFolderPlayBadge.setBackground(skyBadge);
                            h.ivFolderPlayBadge.setImageResource(R.drawable.ic_play);
                            h.ivFolderPlayBadge.setColorFilter(Color.WHITE);
                            h.ivFolderPlayBadge.setVisibility(View.VISIBLE);
                        }
                    } else {
                        h.ivIcon.setTag(null);
                        h.ivIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        h.ivIcon.clearColorFilter();
                        h.ivIcon.setImageResource(MODE_VIDEOS.equals(currentMode) ? R.drawable.ic_video : R.drawable.ic_images);
                    }
                } else {
                    h.ivIcon.setTag(null);
                    h.ivIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    h.ivIcon.setImageResource(R.drawable.ic_folder);
                    h.ivIcon.setColorFilter(accent);
                }
            } else {
                FileThumbnailLoader.bindFileIcon(FileBrowserActivity.this, f, h.ivIcon);
            }

            if (f.isDirectory()) {
                String path = f.getAbsolutePath();
                if (isGroupedMediaCategoryMode() && selectedCategoryFolder == null) {
                    Integer matched = categoryFolderCounts.get(path);
                    int count = matched != null ? matched : 0;
                    String unit;
                    if (MODE_IMAGES.equals(currentMode)) unit = "תמונות";
                    else if (MODE_AUDIO.equals(currentMode)) unit = "קובצי שמע";
                    else if (MODE_DOCUMENTS.equals(currentMode)) unit = "מסמכים";
                    else unit = "סירטונים";
                    h.tvMeta.setText(ThemeHelper.formatBidiRtlText(isGrid
                            ? (count + " " + unit)
                            : (count + " " + unit + " • " + df.format(Instant.ofEpochMilli(f.lastModified()).atZone(zone)))));
                } else {
                    boolean showSizes = PrefsManager.isShowFolderSizes(FileBrowserActivity.this);
                    FolderSizeHelper.FolderStats stats = folderSizeHelper.getCached(path, showSizes);
                    if (stats != null) {
                        String sizeSuffix = (showSizes && stats.totalBytes >= 0L)
                                ? (" • " + StorageUtils.formatSize(stats.totalBytes)) : "";
                        h.tvMeta.setText(ThemeHelper.formatBidiRtlText(isGrid
                                ? (stats.itemCount + " פריטים" + sizeSuffix)
                                : (stats.itemCount + " פריטים" + sizeSuffix + " • " + df.format(Instant.ofEpochMilli(f.lastModified()).atZone(zone)))));
                    } else {
                        h.tvMeta.setText("תיקייה");
                        boolean showHidden = PrefsManager.isShowHidden(FileBrowserActivity.this);
                        folderSizeHelper.scheduleLoad(f, showHidden, showSizes, () -> {
                            int curPos = h.getAdapterPosition();
                            if (curPos >= 0 && curPos < displayedFiles.size()
                                    && displayedFiles.get(curPos).getAbsolutePath().equals(path)) {
                                notifyItemChanged(curPos);
                            }
                        });
                    }
                }
            } else {
                String p = f.getAbsolutePath();
                Long sz = cachedSizesByPath.get(p);
                long fileLen = sz != null ? sz : f.length();
                Long md = cachedModifiedByPath.get(p);
                long modMs = md != null ? md : f.lastModified();
                h.tvMeta.setText(ThemeHelper.formatBidiRtlText(isGrid
                        ? StorageUtils.formatSize(fileLen)
                        : (StorageUtils.formatSize(fileLen) + " • " + df.format(Instant.ofEpochMilli(modMs).atZone(zone)))));
            }
            h.tvMeta.setTextColor(textSecondary);

            // בתצוגת רשימה לחיצה על האייקון פותחת אפשרויות קובץ; בתצוגת רשת האייקון אינו לחיץ בנפרד.
            // לחיצה ארוכה פותחת את אפשרויות הקובץ, והחלקה לצד מפעילה בחירה מרובה.
            if (isGrid) {
                h.ivIcon.setOnClickListener(null);
                h.ivIcon.setClickable(false);
            } else {
                h.ivIcon.setClickable(true);
                h.ivIcon.setOnClickListener(v -> {
                    if (multiSelectMode) onFileClicked(f);
                    else showFileOperationsMenu(f, v);
                });
            }
            h.rowCard.setOnClickListener(v -> {
                if (MODE_RECYCLE_BIN.equals(currentMode) && !multiSelectMode) {
                    showFileOperationsMenu(f, v);
                } else {
                    onFileClicked(f);
                }
            });
            h.rowCard.setOnLongClickListener(v -> {
                if (multiSelectMode) {
                    onFileClicked(f);
                } else {
                    showFileOperationsMenu(f, v);
                }
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return displayedFiles.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final CardView rowCard;
            final ImageView ivIcon;
            final ImageView ivAppBackupBadge;
            final ImageView ivFolderPlayBadge;
            final TextView tvName;
            final TextView tvMeta;
            final TextView tvHint;

            VH(@NonNull View itemView) {
                super(itemView);
                rowCard = itemView.findViewById(R.id.rowCard);
                ivIcon = itemView.findViewById(R.id.ivFileIcon);
                ivAppBackupBadge = itemView.findViewById(R.id.ivAppBackupBadge);
                ivFolderPlayBadge = itemView.findViewById(R.id.ivFolderPlayBadge);
                tvName = itemView.findViewById(R.id.tvFileName);
                tvMeta = itemView.findViewById(R.id.tvFileMeta);
                tvHint = itemView.findViewById(R.id.tvFileActionHint);
            }
        }
    }

    private class InstalledAppsAdapter extends RecyclerView.Adapter<InstalledAppsAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_file_row, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            AppBackupHelper.InstalledAppEntry app = displayedInstalledApps.get(position);
            h.rowCard.setCardBackgroundColor(Color.TRANSPARENT);
            h.tvName.setText(ThemeHelper.formatBidiRtlText(app.appName));
            h.tvName.setTextColor(textPrimary);
            ThemeHelper.applySmartRtlText(h.tvName);
            h.tvMeta.setText(ThemeHelper.formatBidiRtlText(app.packageName
                    + " • " + app.versionName
                    + (app.isSplitBundle() ? " • APKS מפוצל" : "")
                    + " • " + StorageUtils.formatSize(app.sizeBytes)));
            h.tvMeta.setTextColor(textSecondary);
            ThemeHelper.applySmartRtlText(h.tvMeta);
            h.ivIcon.clearColorFilter();
            try {
                h.ivIcon.setImageDrawable(getPackageManager().getApplicationIcon(app.packageName));
            } catch (Throwable t) {
                h.ivIcon.setImageResource(R.drawable.ic_apps);
            }
            if (h.ivAppBackupBadge != null) {
                if (app.backupStatus == AppBackupHelper.BackupStatus.NONE) {
                    h.ivAppBackupBadge.setVisibility(View.GONE);
                } else {
                    GradientDrawable badgeBg = new GradientDrawable();
                    badgeBg.setShape(GradientDrawable.OVAL);
                    boolean outdated = app.backupStatus == AppBackupHelper.BackupStatus.OUTDATED;
                    int badgeColor = outdated
                            ? Color.parseColor("#EF4444")
                            : Color.parseColor("#10B981");
                    badgeBg.setColor(badgeColor);
                    badgeBg.setStroke(Math.max(2, dp(1.5f)),
                            ThemeHelper.isDarkSurface(FileBrowserActivity.this, theme)
                                    ? Color.parseColor("#0F172A")
                                    : Color.WHITE);
                    h.ivAppBackupBadge.setBackground(badgeBg);
                    h.ivAppBackupBadge.setImageResource(R.drawable.ic_backup_badge);
                    h.ivAppBackupBadge.setColorFilter(Color.WHITE);
                    h.ivAppBackupBadge.setVisibility(View.VISIBLE);
                }
            }
            h.ivIcon.setOnClickListener(v -> showInstalledAppMenu(app, v));
            h.rowCard.setOnClickListener(v -> showInstalledAppMenu(app, v));
        }

        @Override
        public int getItemCount() {
            return displayedInstalledApps.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final CardView rowCard;
            final ImageView ivIcon;
            final ImageView ivAppBackupBadge;
            final TextView tvName;
            final TextView tvMeta;

            VH(@NonNull View itemView) {
                super(itemView);
                rowCard = itemView.findViewById(R.id.rowCard);
                ivIcon = itemView.findViewById(R.id.ivFileIcon);
                ivAppBackupBadge = itemView.findViewById(R.id.ivAppBackupBadge);
                tvName = itemView.findViewById(R.id.tvFileName);
                tvMeta = itemView.findViewById(R.id.tvFileMeta);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (storageHotplugMonitor != null) {
            storageHotplugMonitor.unregister();
            storageHotplugMonitor = null;
        }
        fastScrollHideHandler.removeCallbacksAndMessages(null);
        pendingSearchRunnable = null;
        searchGeneration.incrementAndGet();
        setSearchIndicatorActive(false);
        loadGeneration.incrementAndGet();
        if (multiSelectSheetHelper != null) {
            multiSelectSheetHelper.cancelAnimators();
        }
        if (miniAudioListener != null) {
            AudioPlayerManager.getInstance().removeListener(miniAudioListener);
        }
        folderSizeHelper.shutdown();
        executor.shutdownNow();
        searchExecutor.shutdownNow();
    }
}
