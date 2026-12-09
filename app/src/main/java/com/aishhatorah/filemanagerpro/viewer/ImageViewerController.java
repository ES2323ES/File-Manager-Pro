package com.aishhatorah.filemanagerpro.viewer;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.util.Base64;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.aishhatorah.filemanagerpro.BuildConfig;
import com.aishhatorah.filemanagerpro.CodeEditorActivity;
import com.aishhatorah.filemanagerpro.FileConflictDialogHelper;
import com.aishhatorah.filemanagerpro.FileOpenWithHelper;
import com.aishhatorah.filemanagerpro.GifToolsHelper;
import com.aishhatorah.filemanagerpro.GlassSideDrawerHelper;
import com.aishhatorah.filemanagerpro.MediaFormatHelper;
import com.aishhatorah.filemanagerpro.MpegTsNormalizer;
import com.aishhatorah.filemanagerpro.OperationProgressHelper;
import com.aishhatorah.filemanagerpro.PrefsManager;
import com.aishhatorah.filemanagerpro.ProImageEditorActivity;
import com.aishhatorah.filemanagerpro.R;
import com.aishhatorah.filemanagerpro.StorageUtils;
import com.aishhatorah.filemanagerpro.ThemeHelper;
import com.aishhatorah.filemanagerpro.ThemedDialogHelper;
import com.aishhatorah.filemanagerpro.WallpaperCropActivity;
import com.aishhatorah.filemanagerpro.ZoomableImageView;

import java.io.Closeable;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * בקר צפייה מתקדם לתמונות, GIF מונפש ו-SVG:
 * - במה שחורה Edge-to-Edge מלאה ללא פס תחתון לבן
 * - סרגל עליון ותחתון צפים בזכוכית מעוגלת בכל 4 הפינות בדומה לנגן הווידאו
 * - זום בצביטה, דפדוף בלחיצה/החלקה, כפתורים צפים וכלי GIF/SVG/טפט
 */
public class ImageViewerController {

    private final AppCompatActivity activity;
    private final ViewerHost host;

    private final List<File> imagePlaylist = new ArrayList<>();
    private int currentImageIdx = 0;
    private int imageLoadGeneration = 0;
    private android.webkit.WebView activeSvgWebView = null;
    private float svgBaselineScale = -1f;
    private final LruCache<String, ViewerUiHelper.DecodedPhoto> photoCache =
            new LruCache<String, ViewerUiHelper.DecodedPhoto>(
                    (int) Math.max(4096, Math.min(32768, Runtime.getRuntime().maxMemory() / 1024L / 10L))) {
                @Override
                protected int sizeOf(String key, ViewerUiHelper.DecodedPhoto value) {
                    if (value == null || value.bitmap == null || value.bitmap.isRecycled()) return 1;
                    return Math.max(1, value.bitmap.getByteCount() / 1024);
                }
            };

    public ImageViewerController(ViewerHost host) {
        this.host = host;
        this.activity = host.getActivity();
    }

    public int getPlaylistSize() {
        return imagePlaylist.size();
    }

    public void syncGestureSettings() {
        if (activeSvgWebView != null) {
            boolean pinch = PrefsManager.isGesturePinchZoom(activity);
            WebSettings ws = activeSvgWebView.getSettings();
            ws.setSupportZoom(pinch);
            ws.setBuiltInZoomControls(pinch);
            ws.setDisplayZoomControls(false);
        }
    }

    public void render(int theme) {
        ViewerUiHelper.applyMediaTransparentSystemBars(activity);
        File initialFile = host.getTargetFile();
        buildImageFolderPlaylist(initialFile);

        FrameLayout stageRoot = new FrameLayout(activity);
        stageRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        stageRoot.setBackgroundColor(Color.BLACK);

        FrameLayout imageViewport = new FrameLayout(activity);
        imageViewport.setBackgroundColor(Color.BLACK);
        stageRoot.addView(imageViewport, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final ZoomableImageView zoomView = new ZoomableImageView(activity);
        imageViewport.addView(zoomView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final WebView fallbackSvgWebView = new WebView(activity);
        activeSvgWebView = fallbackSvgWebView;
        fallbackSvgWebView.setBackgroundColor(Color.parseColor("#E2E8F0"));
        fallbackSvgWebView.setVisibility(View.GONE);
        fallbackSvgWebView.setHorizontalScrollBarEnabled(false);
        fallbackSvgWebView.setVerticalScrollBarEnabled(false);
        WebSettings ws = fallbackSvgWebView.getSettings();
        boolean pinchInitial = PrefsManager.isGesturePinchZoom(activity);
        ws.setSupportZoom(pinchInitial);
        ws.setBuiltInZoomControls(pinchInitial);
        ws.setDisplayZoomControls(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setJavaScriptEnabled(false);
        imageViewport.addView(fallbackSvgWebView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout videoPreviewOverlay = new LinearLayout(activity);
        videoPreviewOverlay.setOrientation(LinearLayout.VERTICAL);
        videoPreviewOverlay.setGravity(Gravity.CENTER);
        videoPreviewOverlay.setVisibility(View.GONE);
        int accentColor = ThemeHelper.getAccentColor(activity, theme);
        ImageButton btnPlayVideoItem = ViewerUiHelper.createResponsiveRoundIconButton(
                activity, R.drawable.ic_play, dp(64), 0, true, accentColor);
        btnPlayVideoItem.setColorFilter(ThemeHelper.getOnAccentTextColor(accentColor));
        btnPlayVideoItem.setContentDescription("נגן וידאו");
        videoPreviewOverlay.addView(btnPlayVideoItem, new LinearLayout.LayoutParams(dp(64), dp(64)));

        final TextView tvVideoPreviewDur = new TextView(activity);
        tvVideoPreviewDur.setTextColor(Color.WHITE);
        tvVideoPreviewDur.setTextSize(12f);
        tvVideoPreviewDur.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvVideoPreviewDur.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable durPillBg = new GradientDrawable();
        durPillBg.setCornerRadius(dp(999));
        durPillBg.setColor(Color.argb(170, 8, 12, 22));
        durPillBg.setStroke(Math.max(1, dp(1)), Color.argb(80, 255, 255, 255));
        tvVideoPreviewDur.setBackground(durPillBg);
        tvVideoPreviewDur.setVisibility(View.GONE);
        LinearLayout.LayoutParams durLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        durLp.topMargin = dp(10);
        videoPreviewOverlay.addView(tvVideoPreviewDur, durLp);

        btnPlayVideoItem.setOnClickListener(v -> {
            File tf = host.getTargetFile();
            if (tf != null && tf.exists() && MediaFormatHelper.isVideoFile(tf)) {
                if (BuildConfig.KOSHER) {
                    Toast.makeText(activity, activity.getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
                    return;
                }
                host.switchMediaFromPlaylist(tf, FileOpenWithHelper.ACTION_INTERNAL_VIDEO);
            }
        });
        imageViewport.addView(videoPreviewOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        ImageButton btnFloatPrev = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_skip_prev, dp(42), Color.WHITE);
        GradientDrawable prevScrim = new GradientDrawable();
        prevScrim.setShape(GradientDrawable.OVAL);
        prevScrim.setColor(Color.argb(125, 8, 12, 22));
        prevScrim.setStroke(Math.max(1, dp(1)), Color.argb(75, 255, 255, 255));
        btnFloatPrev.setBackground(prevScrim);
        btnFloatPrev.setPadding(dp(9), dp(9), dp(9), dp(9));
        FrameLayout.LayoutParams prevFlp = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.LEFT | Gravity.CENTER_VERTICAL);
        prevFlp.leftMargin = dp(10);
        stageRoot.addView(btnFloatPrev, prevFlp);

        ImageButton btnFloatNext = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_skip_next, dp(42), Color.WHITE);
        GradientDrawable nextScrim = new GradientDrawable();
        nextScrim.setShape(GradientDrawable.OVAL);
        nextScrim.setColor(Color.argb(125, 8, 12, 22));
        nextScrim.setStroke(Math.max(1, dp(1)), Color.argb(75, 255, 255, 255));
        btnFloatNext.setBackground(nextScrim);
        btnFloatNext.setPadding(dp(9), dp(9), dp(9), dp(9));
        FrameLayout.LayoutParams nextFlp = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        nextFlp.rightMargin = dp(10);
        stageRoot.addView(btnFloatNext, nextFlp);

        int glassBgColor = ColorUtils.setAlphaComponent(
                ColorUtils.blendARGB(ThemeHelper.getTopBarColor(activity, theme), Color.parseColor("#0A0F1C"), 0.58f),
                194);
        int glassStroke = Color.argb(65, 255, 255, 255);

        // סרגל עליון צף ומעוגל ב-4 פינות (זהה לווידאו) עם שם קובץ ומונה תמונות
        LinearLayout topOverlay = new LinearLayout(activity);
        topOverlay.setOrientation(LinearLayout.HORIZONTAL);
        topOverlay.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        topOverlay.setGravity(Gravity.CENTER_VERTICAL);
        topOverlay.setClickable(true);
        topOverlay.setBackground(ViewerUiHelper.createFloatingGlassBarBackground(activity, 22, glassBgColor, glassStroke));
        topOverlay.setElevation(dp(8));
        topOverlay.setPadding(dp(10), dp(6), dp(10), dp(6));

        ImageButton btnImgBack = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_arrow_back, dp(42), Color.WHITE);
        btnImgBack.setContentDescription("חזרה");
        btnImgBack.setOnClickListener(v -> host.proceedCloseOrNavigateBack());
        topOverlay.addView(btnImgBack);

        LinearLayout centerTitleCol = new LinearLayout(activity);
        centerTitleCol.setOrientation(LinearLayout.VERTICAL);
        centerTitleCol.setGravity(Gravity.CENTER);

        String initialName = initialFile != null ? initialFile.getName() : "";
        TextView tvTitle = ViewerUiHelper.createMarqueeTitleView(activity, initialName, Color.WHITE,
                ThemeHelper.spScaled(activity, 14f));
        centerTitleCol.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvCounter = new TextView(activity);
        tvCounter.setTextSize(11.5f);
        tvCounter.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvCounter.setTextColor(Color.parseColor("#CBD5E1"));
        tvCounter.setTextDirection(View.TEXT_DIRECTION_LTR);
        tvCounter.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cntLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cntLp.topMargin = dp(2);
        centerTitleCol.addView(tvCounter, cntLp);

        LinearLayout.LayoutParams titleColLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleColLp.setMarginStart(dp(8));
        titleColLp.setMarginEnd(dp(8));
        topOverlay.addView(centerTitleCol, titleColLp);

        ImageButton btnImgHamburger = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_menu_hamburger, dp(42), Color.WHITE);
        btnImgHamburger.setContentDescription("אפשרויות");
        btnImgHamburger.setOnClickListener(this::showImageOptionsDialog);
        topOverlay.addView(btnImgHamburger);

        host.setHeaderViews(tvTitle, tvCounter, initialName);

        final int statusFloor = ViewerUiHelper.resolveStatusBarHeightFallback(activity);
        FrameLayout.LayoutParams topOverlayLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        topOverlayLp.setMargins(dp(10), statusFloor + dp(8), dp(10), 0);
        stageRoot.addView(topOverlay, topOverlayLp);

        // סרגל פעולות תחתון צף לחלוטין בזכוכית מעוגלת בכל 4 הפינות
        LinearLayout bottomActionsRow = new LinearLayout(activity);
        bottomActionsRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomActionsRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bottomActionsRow.setGravity(Gravity.CENTER);
        bottomActionsRow.setClickable(true);
        bottomActionsRow.setBackground(ViewerUiHelper.createFloatingGlassBarBackground(activity, 22, glassBgColor, glassStroke));
        bottomActionsRow.setElevation(dp(8));
        bottomActionsRow.setPadding(dp(14), dp(8), dp(14), dp(8));

        final ImageButton btnProImageEditor = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_edit_pencil, dp(44), Color.WHITE);
        btnProImageEditor.setContentDescription("עורך תמונות");
        btnProImageEditor.setOnClickListener(v -> {
            File tf = host.getTargetFile();
            if (tf == null) return;
            Intent i = new Intent(activity, ProImageEditorActivity.class);
            i.putExtra(ProImageEditorActivity.EXTRA_IMAGE_PATH, tf.getAbsolutePath());
            activity.startActivity(i);
        });
        LinearLayout.LayoutParams editIconLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        editIconLp.setMarginStart(dp(14));
        editIconLp.setMarginEnd(dp(14));
        btnProImageEditor.setLayoutParams(editIconLp);

        final ImageButton btnShareBottom = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_share, dp(44), Color.WHITE);
        btnShareBottom.setContentDescription("שיתוף");
        btnShareBottom.setOnClickListener(v -> host.shareCurrentFile());
        LinearLayout.LayoutParams shareIconLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        shareIconLp.setMarginStart(dp(14));
        shareIconLp.setMarginEnd(dp(14));
        btnShareBottom.setLayoutParams(shareIconLp);

        final ImageButton btnWallpaper = ViewerUiHelper.createCleanBorderlessIconButton(activity, R.drawable.ic_wallpaper, dp(44), Color.WHITE);
        btnWallpaper.setContentDescription("קבע כרקע");
        btnWallpaper.setOnClickListener(v -> {
            File tf = host.getTargetFile();
            if (tf == null) return;
            Intent wi = new Intent(activity, WallpaperCropActivity.class);
            wi.putExtra(WallpaperCropActivity.EXTRA_IMAGE_PATH, tf.getAbsolutePath());
            activity.startActivity(wi);
        });
        LinearLayout.LayoutParams wallIconLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        wallIconLp.setMarginStart(dp(14));
        wallIconLp.setMarginEnd(dp(14));
        btnWallpaper.setLayoutParams(wallIconLp);

        bottomActionsRow.addView(btnProImageEditor);
        bottomActionsRow.addView(btnShareBottom);
        bottomActionsRow.addView(btnWallpaper);

        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottomLp.setMargins(dp(10), 0, dp(10), dp(10));
        stageRoot.addView(bottomActionsRow, bottomLp);

        ViewCompat.setOnApplyWindowInsetsListener(stageRoot, (v, insets) -> {
            Insets sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int effectiveTop = Math.max(sys.top, statusFloor);
            ViewGroup.MarginLayoutParams tLp = (ViewGroup.MarginLayoutParams) topOverlay.getLayoutParams();
            if (tLp != null) {
                tLp.leftMargin = sys.left + dp(10);
                tLp.rightMargin = sys.right + dp(10);
                tLp.topMargin = effectiveTop + dp(8);
                topOverlay.setLayoutParams(tLp);
            }
            ViewGroup.MarginLayoutParams bLp = (ViewGroup.MarginLayoutParams) bottomActionsRow.getLayoutParams();
            if (bLp != null) {
                bLp.leftMargin = sys.left + dp(10);
                bLp.rightMargin = sys.right + dp(10);
                bLp.bottomMargin = sys.bottom + dp(10);
                bottomActionsRow.setLayoutParams(bLp);
            }
            return insets;
        });

        host.setMediaControlsHidden(false);
        host.registerMediaChrome(true, false, false, stageRoot, imageViewport, topOverlay, bottomActionsRow,
                btnFloatPrev, btnFloatNext, null, null, zoomView);

        activity.setContentView(stageRoot);
        ViewCompat.requestApplyInsets(stageRoot);
        host.applyMediaImmersiveAndLayoutState();

        final Handler uiHandler = host.getUiHandler();

        final Runnable preloadNeighbors = () -> {
            if (imagePlaylist.size() <= 1) return;
            int[] offsets = new int[]{1, -1};
            for (int off : offsets) {
                int nIdx = (currentImageIdx + off + imagePlaylist.size()) % imagePlaylist.size();
                File neighbor = imagePlaylist.get(nIdx);
                if (neighbor.length() > 16L * 1024L * 1024L) continue;
                String nLow = neighbor.getName().toLowerCase(Locale.ROOT);
                if (MediaFormatHelper.isSvgFile(nLow) || MediaFormatHelper.isGifFile(nLow)
                        || MediaFormatHelper.isVideoFile(nLow)) continue;
                String cacheKey = neighbor.getAbsolutePath() + ":" + neighbor.lastModified();
                if (photoCache.get(cacheKey) != null) continue;
                host.getExecutor().execute(() -> {
                    if (photoCache.get(cacheKey) != null) return;
                    ViewerUiHelper.DecodedPhoto decoded = ViewerUiHelper.decodeUltraClearPhoto(neighbor);
                    if (decoded != null && decoded.bitmap != null) {
                        photoCache.put(cacheKey, decoded);
                    }
                });
            }
        };

        final Runnable loadCurrentImageIntoStage = () -> {
            if (imagePlaylist.isEmpty()) return;
            final int gen = ++imageLoadGeneration;
            final File imgFile = imagePlaylist.get(currentImageIdx);
            host.setTargetFile(imgFile);
            host.updateMarqueeHeaderName(imgFile.getName());
            TextView counterView = host.getFolderTrackCounterView();
            if (counterView != null) {
                counterView.setVisibility(View.VISIBLE);
                counterView.setText((currentImageIdx + 1) + "/" + imagePlaylist.size());
            }

            String nameLow = imgFile.getName().toLowerCase(Locale.ROOT);
            if (MediaFormatHelper.isVideoFile(imgFile)) {
                fallbackSvgWebView.setVisibility(View.GONE);
                zoomView.setVisibility(View.VISIBLE);
                zoomView.setImageBitmap(null);
                btnProImageEditor.setVisibility(View.GONE);
                btnWallpaper.setVisibility(View.GONE);
                if (BuildConfig.KOSHER) {
                    videoPreviewOverlay.setVisibility(View.GONE);
                    tvVideoPreviewDur.setVisibility(View.GONE);
                    zoomView.setImageResource(R.drawable.ic_video_blocked);
                    Toast.makeText(activity, R.string.kosher_video_blocked_msg, Toast.LENGTH_SHORT).show();
                    return;
                }
                videoPreviewOverlay.setVisibility(View.VISIBLE);
                tvVideoPreviewDur.setVisibility(View.GONE);

                final String vidKey = "vthumb:" + imgFile.getAbsolutePath() + ":" + imgFile.lastModified();
                ViewerUiHelper.DecodedPhoto cachedThumb = photoCache.get(vidKey);
                if (cachedThumb != null && cachedThumb.bitmap != null && !cachedThumb.bitmap.isRecycled()) {
                    zoomView.setImageBitmap(cachedThumb.bitmap);
                }
                host.getExecutor().execute(() -> {
                    Bitmap thumb = (cachedThumb != null && cachedThumb.bitmap != null && !cachedThumb.bitmap.isRecycled())
                            ? cachedThumb.bitmap : null;
                    int resolvedDurMs = 0;
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    Closeable tsDs = null;
                    try {
                        tsDs = MpegTsNormalizer.setMediaMetadataRetrieverSource(mmr, imgFile);
                        String dStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                        if (dStr != null) {
                            resolvedDurMs = Integer.parseInt(dStr.trim());
                        }
                        if (thumb == null) {
                            thumb = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                            if (thumb == null) thumb = mmr.getFrameAtTime(-1);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        try { mmr.release(); } catch (Throwable ignored) {}
                        if (tsDs != null) try { tsDs.close(); } catch (Throwable ignored) {}
                    }
                    if (thumb != null && (cachedThumb == null || cachedThumb.bitmap != thumb)) {
                        ViewerUiHelper.DecodedPhoto vidPhoto = new ViewerUiHelper.DecodedPhoto();
                        vidPhoto.bitmap = thumb;
                        vidPhoto.origWidth = thumb.getWidth();
                        vidPhoto.origHeight = thumb.getHeight();
                        photoCache.put(vidKey, vidPhoto);
                    }
                    final Bitmap finalThumb = thumb;
                    final int finalDur = resolvedDurMs;
                    uiHandler.post(() -> {
                        if (gen != imageLoadGeneration || activity.isFinishing()) return;
                        if (finalThumb != null && !finalThumb.isRecycled()) {
                            zoomView.setImageBitmap(finalThumb);
                        }
                        if (finalDur > 0) {
                            tvVideoPreviewDur.setText(ViewerUiHelper.formatClock(finalDur));
                            tvVideoPreviewDur.setVisibility(View.VISIBLE);
                        }
                        preloadNeighbors.run();
                    });
                });
                return;
            }

            videoPreviewOverlay.setVisibility(View.GONE);
            boolean isSvg = MediaFormatHelper.isSvgFile(nameLow);
            if (isSvg) {
                zoomView.setVisibility(View.GONE);
                svgBaselineScale = -1f;
                fallbackSvgWebView.setBackgroundColor(Color.parseColor("#E2E8F0"));
                fallbackSvgWebView.setVisibility(View.VISIBLE);
                syncGestureSettings();
                fallbackSvgWebView.onResume();
                btnProImageEditor.setVisibility(View.GONE);
                btnWallpaper.setVisibility(View.GONE);
                final boolean compressedSvg = nameLow.endsWith(".svgz");
                host.getExecutor().execute(() -> {
                    try {
                        byte[] rawBytes = ViewerUiHelper.readFileBytesForViewer(imgFile, compressedSvg);
                        final String html = buildSvgViewerHtml(rawBytes);
                        uiHandler.post(() -> {
                            if (gen != imageLoadGeneration || activity.isFinishing()) return;
                            svgBaselineScale = -1f;
                            fallbackSvgWebView.loadDataWithBaseURL("https://svg.local/", html, "text/html", "UTF-8", null);
                            fallbackSvgWebView.postDelayed(() -> {
                                if (gen == imageLoadGeneration && !activity.isFinishing()) {
                                    float s = fallbackSvgWebView.getScale();
                                    if (s > 0f) svgBaselineScale = s;
                                }
                            }, 160L);
                            preloadNeighbors.run();
                        });
                    } catch (Exception e) {
                        uiHandler.post(() -> {
                            if (gen != imageLoadGeneration || activity.isFinishing()) return;
                            Toast.makeText(activity, "שגיאה בטעינת SVG: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        });
                    }
                });
                return;
            }

            if (fallbackSvgWebView.getVisibility() != View.GONE) {
                fallbackSvgWebView.setVisibility(View.GONE);
            }
            if (zoomView.getVisibility() != View.VISIBLE) {
                zoomView.setVisibility(View.VISIBLE);
            }
            btnProImageEditor.setVisibility(View.VISIBLE);
            btnWallpaper.setVisibility(View.VISIBLE);

            if (MediaFormatHelper.isGifFile(nameLow) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                host.getExecutor().execute(() -> {
                    try {
                        ImageDecoder.Source src = ImageDecoder.createSource(imgFile);
                        Drawable animatedDrawable = ImageDecoder.decodeDrawable(src);
                        uiHandler.post(() -> {
                            if (gen != imageLoadGeneration || activity.isFinishing()) return;
                            zoomView.setImageDrawable(animatedDrawable);
                            if (animatedDrawable instanceof AnimatedImageDrawable) {
                                ((AnimatedImageDrawable) animatedDrawable).start();
                            }
                            preloadNeighbors.run();
                        });
                    } catch (Throwable ignored) {
                    }
                });
                return;
            }

            final String cacheKey = imgFile.getAbsolutePath() + ":" + imgFile.lastModified();
            ViewerUiHelper.DecodedPhoto cached = photoCache.get(cacheKey);
            if (cached != null && cached.bitmap != null && !cached.bitmap.isRecycled()) {
                zoomView.setImageBitmap(cached.bitmap);
                preloadNeighbors.run();
                return;
            }

            host.getExecutor().execute(() -> {
                ViewerUiHelper.DecodedPhoto photo = ViewerUiHelper.decodeUltraClearPhoto(imgFile);
                if (photo.bitmap != null) {
                    photoCache.put(cacheKey, photo);
                }
                uiHandler.post(() -> {
                    if (gen != imageLoadGeneration || activity.isFinishing()) return;
                    if (photo.bitmap != null) {
                        zoomView.setImageBitmap(photo.bitmap);
                        preloadNeighbors.run();
                    } else {
                        zoomView.setVisibility(View.GONE);
                        fallbackSvgWebView.setBackgroundColor(Color.BLACK);
                        fallbackSvgWebView.setVisibility(View.VISIBLE);
                        fallbackSvgWebView.onResume();
                        try {
                            byte[] rawBytes = ViewerUiHelper.readFileBytesForViewer(imgFile, false);
                            String b64 = Base64.encodeToString(rawBytes, Base64.NO_WRAP);
                            String html = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=20'/>"
                                    + "<style>html,body{margin:0;padding:0;width:100%;height:100%;display:flex;align-items:center;justify-content:center;background:#000;}"
                                    + "img{max-width:96vw;max-height:84vh;object-fit:contain;}</style></head>"
                                    + "<body><img src='data:image/*;base64," + b64 + "'/></body></html>";
                            fallbackSvgWebView.loadDataWithBaseURL("https://img.local/", html, "text/html", "UTF-8", null);
                        } catch (Exception ignored) {
                        }
                    }
                });
            });
        };

        Runnable goPrev = () -> {
            if (imagePlaylist.size() <= 1) return;
            currentImageIdx = (currentImageIdx - 1 + imagePlaylist.size()) % imagePlaylist.size();
            loadCurrentImageIntoStage.run();
        };
        Runnable goNext = () -> {
            if (imagePlaylist.size() <= 1) return;
            currentImageIdx = (currentImageIdx + 1) % imagePlaylist.size();
            loadCurrentImageIntoStage.run();
        };

        btnFloatPrev.setOnClickListener(v -> goPrev.run());
        btnFloatNext.setOnClickListener(v -> goNext.run());

        zoomView.setPinchZoomEnabled(PrefsManager.isGesturePinchZoom(activity));
        zoomView.setHorizontalSwipeEnabled(PrefsManager.isGestureImageSwipeNav(activity));

        zoomView.setOnTapPositionListener((normX, isZoomed) -> {
            if (!isZoomed && PrefsManager.isGestureImageTapNav(activity) && imagePlaylist.size() > 1) {
                if (normX >= 0.72f) {
                    goNext.run();
                    return;
                } else if (normX <= 0.28f) {
                    goPrev.run();
                    return;
                }
            }
            host.toggleMediaControlsVisibility();
        });

        zoomView.setOnHorizontalSwipeListener(new ZoomableImageView.HorizontalSwipeListener() {
            @Override
            public void onSwipeToNext() {
                if (PrefsManager.isGestureImageSwipeNav(activity)) {
                    goNext.run();
                }
            }

            @Override
            public void onSwipeToPrevious() {
                if (PrefsManager.isGestureImageSwipeNav(activity)) {
                    goPrev.run();
                }
            }
        });

        final float[] svgDownX = new float[]{0f};
        final float[] svgDownY = new float[]{0f};
        final boolean[] svgMultiTouch = new boolean[]{false};
        final boolean[] svgSwipeHandled = new boolean[]{false};
        final GestureDetector svgGestureDetector = new GestureDetector(activity, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                float curScale = fallbackSvgWebView.getScale();
                float base = svgBaselineScale > 0f ? svgBaselineScale : curScale;
                boolean zoomed = svgBaselineScale > 0f && curScale > base * 1.08f;
                int w = Math.max(1, fallbackSvgWebView.getWidth());
                float normX = e.getX() / (float) w;
                if (!zoomed && PrefsManager.isGestureImageTapNav(activity) && imagePlaylist.size() > 1) {
                    if (normX >= 0.72f) {
                        goNext.run();
                        return true;
                    } else if (normX <= 0.28f) {
                        goPrev.run();
                        return true;
                    }
                }
                host.toggleMediaControlsVisibility();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (svgMultiTouch[0] || e1 == null || e2 == null || imagePlaylist.size() <= 1) return false;
                if (!PrefsManager.isGestureImageSwipeNav(activity)) return false;
                float curScale = fallbackSvgWebView.getScale();
                float base = svgBaselineScale > 0f ? svgBaselineScale : curScale;
                boolean zoomed = svgBaselineScale > 0f && curScale > base * 1.08f;
                if (zoomed) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(42) && Math.abs(dx) > Math.abs(dy) * 1.35f) {
                    svgSwipeHandled[0] = true;
                    if (dx < 0) goNext.run();
                    else goPrev.run();
                    return true;
                }
                return false;
            }
        });
        fallbackSvgWebView.setOnTouchListener((v, ev) -> {
            if (svgBaselineScale <= 0f) {
                float s = fallbackSvgWebView.getScale();
                if (s > 0f) svgBaselineScale = s;
            }
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                svgDownX[0] = ev.getX();
                svgDownY[0] = ev.getY();
                svgMultiTouch[0] = false;
                svgSwipeHandled[0] = false;
            } else if (act == MotionEvent.ACTION_POINTER_DOWN) {
                svgMultiTouch[0] = true;
            }
            svgGestureDetector.onTouchEvent(ev);
            if (!svgSwipeHandled[0] && act == MotionEvent.ACTION_UP && !svgMultiTouch[0]
                    && PrefsManager.isGestureImageSwipeNav(activity) && imagePlaylist.size() > 1) {
                float curScale = fallbackSvgWebView.getScale();
                float base = svgBaselineScale > 0f ? svgBaselineScale : curScale;
                boolean zoomed = svgBaselineScale > 0f && curScale > base * 1.08f;
                if (!zoomed) {
                    float dx = ev.getX() - svgDownX[0];
                    float dy = ev.getY() - svgDownY[0];
                    if (Math.abs(dx) > dp(64) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        if (dx < 0) goNext.run();
                        else goPrev.run();
                        return true;
                    }
                }
            }
            return !PrefsManager.isGesturePinchZoom(activity) && act == MotionEvent.ACTION_MOVE && ev.getPointerCount() > 1;
        });

        loadCurrentImageIntoStage.run();
    }

    private void showImageOptionsDialog(View anchor) {
        File targetFile = host.getTargetFile();
        if (targetFile == null) return;
        String lower = targetFile.getName().toLowerCase(Locale.ROOT);
        boolean isVideo = MediaFormatHelper.isVideoFile(targetFile);
        boolean isSvg = MediaFormatHelper.isSvgFile(lower);
        boolean isGif = MediaFormatHelper.isGifFile(lower);
        boolean autoMode = PrefsManager.isAutoGestureMode(activity);

        List<GlassSideDrawerHelper.DrawerItem> drawerItems = new ArrayList<>();
        if (isVideo) {
            if (BuildConfig.KOSHER) {
                drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                        activity.getString(R.string.kosher_video_blocked_msg), R.drawable.ic_video_blocked,
                        () -> Toast.makeText(activity, activity.getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show()));
            } else {
                drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                        "נגן בנגן הווידאו המובנה", R.drawable.ic_play,
                        () -> host.switchMediaFromPlaylist(targetFile, FileOpenWithHelper.ACTION_INTERNAL_VIDEO)));
            }
            drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                    "שיתוף", R.drawable.ic_share, host::shareCurrentFile));
        } else {
            drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                    "קבע כטפט (מסך בית / נעילה)", R.drawable.ic_wallpaper, () -> {
                        Intent wi = new Intent(activity, WallpaperCropActivity.class);
                        wi.putExtra(WallpaperCropActivity.EXTRA_IMAGE_PATH, targetFile.getAbsolutePath());
                        activity.startActivity(wi);
                    }));
        }
        if (isSvg) {
            drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                    "הצג קוד מקור SVG", R.drawable.ic_code, () -> {
                        Intent ci = new Intent(activity, CodeEditorActivity.class);
                        ci.putExtra(CodeEditorActivity.EXTRA_FILE_PATH, targetFile.getAbsolutePath());
                        activity.startActivity(ci);
                    }));
        }
        if (isGif) {
            final String gifStem = targetFile.getName().replaceAll("(?i)\\.gif$", "");
            drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                    "פירוק GIF לתמונות PNG נפרדות", R.drawable.ic_images, () -> {
                        File parent = targetFile.getParentFile() != null ? targetFile.getParentFile() : activity.getFilesDir();
                        File candidate = new File(parent, (gifStem.isEmpty() ? targetFile.getName() : gifStem) + "_frames");
                        resolveGifExportTarget(candidate, true, outDir -> {
                            final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                                    activity, "פירוק GIF לתמונות PNG", targetFile.getName(), true);
                            host.getExecutor().execute(() -> {
                                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                                    int count = GifToolsHelper.splitGifToPngs(targetFile, outDir,
                                            (done, total) -> progress.updateCounts("פריים " + done, done, total, outDir.getName()));
                                    host.getUiHandler().post(() -> Toast.makeText(activity,
                                            "פורקו " + count + " תמונות אל " + outDir.getName(), Toast.LENGTH_LONG).show());
                                } catch (Throwable e) {
                                    if (OperationProgressHelper.isCancellationException(e)) {
                                        if (outDir.exists()) StorageUtils.deleteRecursively(outDir);
                                        host.getUiHandler().post(() -> Toast.makeText(activity, "הפירוק בוטל", Toast.LENGTH_SHORT).show());
                                    } else {
                                        host.getUiHandler().post(() -> Toast.makeText(activity,
                                                "שגיאה בפירוק GIF: " + e.getMessage(), Toast.LENGTH_LONG).show());
                                    }
                                } finally {
                                    progress.finish();
                                }
                            });
                        });
                    }));
            if (!BuildConfig.KOSHER) {
                drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                        "המרת GIF לסרטון MP4", R.drawable.ic_video_cutter, () -> {
                            File parent = targetFile.getParentFile() != null ? targetFile.getParentFile() : activity.getFilesDir();
                            File candidate = new File(parent, (gifStem.isEmpty() ? targetFile.getName() : gifStem) + ".mp4");
                            resolveGifExportTarget(candidate, false, outMp4 -> {
                                final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                                        activity, "המרת GIF לסרטון MP4", outMp4.getName(), true);
                                host.getExecutor().execute(() -> {
                                    try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                                        GifToolsHelper.convertGifToMp4(targetFile, outMp4,
                                                (done, total) -> progress.updateCounts("פריים " + done, done, total, outMp4.getName()));
                                        host.getUiHandler().post(() -> Toast.makeText(activity,
                                                "נשמר סרטון: " + outMp4.getName(), Toast.LENGTH_LONG).show());
                                    } catch (Throwable e) {
                                        if (OperationProgressHelper.isCancellationException(e)) {
                                            if (outMp4.exists()) StorageUtils.deleteRecursively(outMp4);
                                            host.getUiHandler().post(() -> Toast.makeText(activity, "ההמרה בוטלה", Toast.LENGTH_SHORT).show());
                                        } else {
                                            host.getUiHandler().post(() -> Toast.makeText(activity,
                                                    "שגיאה בהמרה: " + e.getMessage(), Toast.LENGTH_LONG).show());
                                        }
                                    } finally {
                                        progress.finish();
                                    }
                                });
                            });
                        }));
            }
        } else if (!isSvg && !isVideo) {
            drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                    "צור GIF מתמונות התיקייה", R.drawable.ic_images, () -> {
                        List<File> rasterImages = collectRasterImagesForGif();
                        if (rasterImages.size() < 2) {
                            Toast.makeText(activity, "נדרשות לפחות 2 תמונות בתיקייה ליצירת GIF", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        promptCreateGifFromFolder(targetFile, rasterImages);
                    }));
        }

        drawerItems.add(GlassSideDrawerHelper.DrawerItem.action(
                autoMode ? "כבה מצב מחוות" : "הפעל מצב מחוות",
                R.drawable.ic_settings, () -> {
                    boolean next = !autoMode;
                    PrefsManager.setAutoGestureMode(activity, next);
                    host.applyMediaImmersiveAndLayoutState();
                    Toast.makeText(activity, next ? "מצב מחוות הופעל" : "מצב מחוות כובה", Toast.LENGTH_SHORT).show();
                }));

        drawerItems.add(GlassSideDrawerHelper.DrawerItem.destructive(
                "מחיקה", R.drawable.ic_delete, host::confirmDeleteViewedFile));

        GlassSideDrawerHelper.show(activity, anchor, targetFile.getName(), drawerItems, true);
    }

    private List<File> collectRasterImagesForGif() {
        List<File> out = new ArrayList<>();
        for (File f : imagePlaylist) {
            if (f != null && f.isFile()) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (MediaFormatHelper.isImageFile(n) && !MediaFormatHelper.isSvgFile(n) && !MediaFormatHelper.isVideoFile(n)) {
                    out.add(f);
                }
            }
        }
        return out;
    }

    private interface FileTargetCallback {
        void onReady(File destFile);
    }

    private void resolveGifExportTarget(File candidate, boolean isDir, FileTargetCallback onReady) {
        if (!candidate.exists()) {
            onReady.onReady(candidate);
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
                onReady.onReady(StorageUtils.uniqueDestinationFile(parent, candidate.getName()));
            } else {
                StorageUtils.deleteRecursively(candidate);
                onReady.onReady(candidate);
            }
        });
    }

    private void promptCreateGifFromFolder(File targetFile, List<File> rasterImages) {
        int theme = PrefsManager.getThemeMode(activity);
        int textPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
        int accent = ThemeHelper.getAccentColor(activity, theme);
        int cardColor = ThemeHelper.getCardColor(activity, theme);

        final int[] delayChoices = new int[]{220, 450, 750};
        final String[] delayLabels = new String[]{"מהיר", "רגיל", "איטי"};
        final int[] widthChoices = new int[]{480, 720, 960};
        final String[] widthLabels = new String[]{"480p", "720p", "HD"};
        final int[] maxCountChoices = new int[]{12, 24, Math.min(40, rasterImages.size())};
        final String[] countLabels = new String[]{"12 תמונות", "24 תמונות", "עד 40"};

        final int[] selDelay = new int[]{1};
        final int[] selWidth = new int[]{1};
        final int[] selCount = new int[]{0};

        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        form.addView(buildOptionChipRow(theme, accent, cardColor, textPrimary, "מהירות החלפה:", delayLabels, selDelay));
        form.addView(buildOptionChipRow(theme, accent, cardColor, textPrimary, "רזולוציית פלט:", widthLabels, selWidth));
        form.addView(buildOptionChipRow(theme, accent, cardColor, textPrimary, "מספר תמונות:", countLabels, selCount));

        ThemedDialogHelper.showCustomDialog(
                activity,
                "יצירת GIF מתמונות התיקייה",
                "ברשימה זו יש " + rasterImages.size() + " תמונות:",
                form,
                "צור GIF",
                () -> startFolderImagesToGif(
                        targetFile,
                        rasterImages,
                        delayChoices[selDelay[0]],
                        widthChoices[selWidth[0]],
                        Math.min(maxCountChoices[selCount[0]], rasterImages.size())),
                "ביטול",
                null,
                false
        );
    }

    private View buildOptionChipRow(int theme, int accent, int cardColor, int textPrimary,
                                    String label, String[] items, int[] selectionHolder) {
        LinearLayout section = new LinearLayout(activity);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(4), 0, dp(6));

        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextColor(textPrimary);
        tv.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(4));
        section.addView(tv);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        final TextView[] chips = new TextView[items.length];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView chip = new TextView(activity);
            chip.setText(items[i]);
            chip.setGravity(Gravity.CENTER);
            chip.setTextSize(ThemeHelper.spScaled(activity, 12f));
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setPadding(dp(8), dp(7), dp(8), dp(7));
            chips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < items.length - 1) lp.setMarginEnd(dp(6));
            row.addView(chip, lp);
        }

        Runnable styleChips = () -> {
            boolean dark = ThemeHelper.isDarkSurface(activity, theme);
            int onAccent = ThemeHelper.getOnAccentTextColor(accent);
            for (int i = 0; i < chips.length; i++) {
                boolean active = selectionHolder[0] == i;
                GradientDrawable gd = new GradientDrawable();
                gd.setCornerRadius(dp(10));
                gd.setColor(active ? accent : ColorUtils.setAlphaComponent(cardColor, dark ? 210 : 235));
                gd.setStroke(dp(1), active ? accent : ColorUtils.setAlphaComponent(accent, 65));
                chips[i].setBackground(gd);
                chips[i].setTextColor(active ? onAccent : textPrimary);
            }
        };
        for (int i = 0; i < chips.length; i++) {
            final int idx = i;
            chips[i].setOnClickListener(v -> {
                selectionHolder[0] = idx;
                styleChips.run();
            });
        }
        styleChips.run();

        section.addView(row);
        return section;
    }

    private void startFolderImagesToGif(File targetFile, List<File> rasterImages, int delayMs, int maxWidth, int limitCount) {
        File parent = targetFile.getParentFile() != null ? targetFile.getParentFile() : activity.getFilesDir();
        resolveGifExportTarget(new File(parent, "animation.gif"), false, outGif -> {
            final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                    activity, "יצירת אנימציית GIF", outGif.getName(), true);
            int startPos = 0;
            for (int i = 0; i < rasterImages.size(); i++) {
                if (rasterImages.get(i).getAbsolutePath().equals(targetFile.getAbsolutePath())) {
                    startPos = i;
                    break;
                }
            }
            final int startIdx = startPos;
            host.getExecutor().execute(() -> {
                List<Bitmap> frames = new ArrayList<>();
                try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                    int limit = Math.max(2, Math.min(limitCount, rasterImages.size()));
                    int totalSteps = limit * 2;
                    for (int i = 0; i < limit; i++) {
                        OperationProgressHelper.throwIfCancelled();
                        int idx = (startIdx + i) % rasterImages.size();
                        File imgFile = rasterImages.get(idx);
                        BitmapFactory.Options bounds = new BitmapFactory.Options();
                        bounds.inJustDecodeBounds = true;
                        BitmapFactory.decodeFile(imgFile.getAbsolutePath(), bounds);
                        int sample = 1;
                        while (bounds.outWidth > 0 && (bounds.outWidth / sample) > (maxWidth * 2)) {
                            sample *= 2;
                        }
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inSampleSize = sample;
                        Bitmap b = BitmapFactory.decodeFile(imgFile.getAbsolutePath(), opts);
                        if (b != null) frames.add(b);
                        progress.updateCounts(imgFile.getName(), i + 1, totalSteps, "טוען תמונות...");
                    }
                    GifToolsHelper.imagesToGif(frames, delayMs, maxWidth, outGif,
                            (done, total) -> progress.updateCounts(outGif.getName(), limit + done, limit + total, "מקודד GIF איכותי..."));
                    host.getUiHandler().post(() -> Toast.makeText(activity, "נוצר GIF: " + outGif.getName(), Toast.LENGTH_LONG).show());
                } catch (Throwable e) {
                    if (OperationProgressHelper.isCancellationException(e)) {
                        if (outGif.exists()) StorageUtils.deleteRecursively(outGif);
                        host.getUiHandler().post(() -> Toast.makeText(activity, "יצירת ה-GIF בוטלה", Toast.LENGTH_SHORT).show());
                    } else {
                        host.getUiHandler().post(() -> Toast.makeText(activity, "שגיאה ביצירת GIF: " + e.getMessage(), Toast.LENGTH_LONG).show());
                    }
                } finally {
                    for (Bitmap b : frames) {
                        if (b != null && !b.isRecycled()) b.recycle();
                    }
                    progress.finish();
                }
            });
        });
    }

    private void buildImageFolderPlaylist(File initialImage) {
        imagePlaylist.clear();
        currentImageIdx = 0;
        if (initialImage == null) return;
        List<String> extra = host.getExtraMediaList();
        if (host.isScopedListOnly() && extra != null && !extra.isEmpty()) {
            for (String p : extra) {
                File f = new File(p);
                boolean includeVideo = !BuildConfig.KOSHER
                        && MediaFormatHelper.isVideoFile(f.getName())
                        && !MediaFormatHelper.isMpegTsAmbiguousExtension(f.getName());
                if (f.isFile() && (MediaFormatHelper.isImageFile(f.getName()) || includeVideo)) {
                    imagePlaylist.add(f);
                }
            }
            if (imagePlaylist.isEmpty()) {
                imagePlaylist.add(initialImage);
            } else {
                boolean found = false;
                for (int i = 0; i < imagePlaylist.size(); i++) {
                    if (imagePlaylist.get(i).getAbsolutePath().equals(initialImage.getAbsolutePath())) {
                        currentImageIdx = i;
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    imagePlaylist.add(0, initialImage);
                    currentImageIdx = 0;
                }
            }
            return;
        }
        File parent = initialImage.getParentFile();
        if (parent != null && parent.exists() && parent.isDirectory()) {
            File[] siblings = parent.listFiles();
            if (siblings != null) {
                for (File f : siblings) {
                    boolean includeVideo = !BuildConfig.KOSHER
                            && MediaFormatHelper.isVideoFile(f.getName())
                            && !MediaFormatHelper.isMpegTsAmbiguousExtension(f.getName());
                    if (f.isFile() && (MediaFormatHelper.isImageFile(f.getName()) || includeVideo)) {
                        imagePlaylist.add(f);
                    }
                }
            }
        }
        if (imagePlaylist.isEmpty()) {
            imagePlaylist.add(initialImage);
        } else {
            Collections.sort(imagePlaylist, (a, b) -> StorageUtils.compareHebrewFirst(a.getName(), b.getName()));
            for (int i = 0; i < imagePlaylist.size(); i++) {
                if (imagePlaylist.get(i).getAbsolutePath().equals(initialImage.getAbsolutePath())) {
                    currentImageIdx = i;
                    break;
                }
            }
        }
    }

    private String buildSvgViewerHtml(byte[] rawBytes) {
        String svgText = new String(rawBytes, StandardCharsets.UTF_8);
        if (!svgText.isEmpty() && svgText.charAt(0) == '\uFEFF') {
            svgText = svgText.substring(1);
        }
        String cleaned = svgText.trim()
                .replaceAll("(?is)<\\?xml[^>]*\\?>", "")
                .replaceAll("(?is)<!DOCTYPE[^>]*>", "")
                .replaceAll("(?is)<script\\b[^>]*>.*?</script>", "")
                .trim();

        int svgStart = cleaned.toLowerCase(Locale.ROOT).indexOf("<svg");
        if (svgStart >= 0) {
            cleaned = cleaned.substring(svgStart);
            int openEnd = cleaned.indexOf('>');
            if (openEnd > 4) {
                String openTag = cleaned.substring(0, openEnd + 1);
                String rest = cleaned.substring(openEnd + 1);
                String lowerTag = openTag.toLowerCase(Locale.ROOT);
                StringBuilder patchedTag = new StringBuilder(openTag.substring(0, openEnd));
                if (!lowerTag.contains("xmlns=")) {
                    patchedTag.append(" xmlns=\"http://www.w3.org/2000/svg\"");
                }
                if (!lowerTag.contains("viewbox=")) {
                    Double w = extractSvgNumericAttr(openTag, "width");
                    Double h = extractSvgNumericAttr(openTag, "height");
                    if (w != null && h != null && w > 0 && h > 0) {
                        patchedTag.append(" viewBox=\"0 0 ")
                                .append(w.doubleValue() == Math.rint(w) ? String.valueOf(w.longValue()) : String.valueOf(w))
                                .append(' ')
                                .append(h.doubleValue() == Math.rint(h) ? String.valueOf(h.longValue()) : String.valueOf(h))
                                .append('"');
                    }
                }
                if (!lowerTag.contains("preserveaspectratio=")) {
                    patchedTag.append(" preserveAspectRatio=\"xMidYMid meet\"");
                }
                patchedTag.append('>');
                cleaned = patchedTag.toString() + rest;
            }
            return "<!DOCTYPE html><html><head>"
                    + "<meta charset='utf-8'/>"
                    + "<meta name='viewport' content='width=device-width,initial-scale=1.0,maximum-scale=20.0,user-scalable=yes'/>"
                    + "<style>"
                    + "html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;"
                    + "background-color:#E2E8F0;"
                    + "background-image:linear-gradient(45deg,#CBD5E1 25%,transparent 25%),"
                    + "linear-gradient(-45deg,#CBD5E1 25%,transparent 25%),"
                    + "linear-gradient(45deg,transparent 75%,#CBD5E1 75%),"
                    + "linear-gradient(-45deg,transparent 75%,#CBD5E1 75%);"
                    + "background-size:24px 24px;"
                    + "background-position:0 0,0 12px,12px -12px,-12px 0;}"
                    + ".stage{box-sizing:border-box;width:100vw;height:100vh;padding:72px 16px 84px 16px;"
                    + "display:flex;align-items:center;justify-content:center;}"
                    + ".stage>svg{display:block;width:100% !important;height:100% !important;max-width:92vw;max-height:78vh;}"
                    + "</style></head><body><div class='stage'>" + cleaned + "</div></body></html>";
        }

        String b64 = Base64.encodeToString(rawBytes, Base64.NO_WRAP);
        return "<!DOCTYPE html><html><head>"
                + "<meta charset='utf-8'/>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1.0,maximum-scale=20.0,user-scalable=yes'/>"
                + "<style>html,body{margin:0;padding:0;width:100%;height:100%;display:flex;align-items:center;justify-content:center;background:#E2E8F0;}"
                + "img{width:90vw;height:78vh;object-fit:contain;}</style></head>"
                + "<body><img src='data:image/svg+xml;base64," + b64 + "'/></body></html>";
    }

    private Double extractSvgNumericAttr(String openTag, String attrName) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\\b" + attrName + "\\s*=\\s*[\"']\\s*([0-9]+(?:\\.[0-9]+)?)(?:px|pt)?\\s*[\"']",
                            java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(openTag);
            if (m.find()) {
                return Double.parseDouble(m.group(1));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public void destroy() {
        photoCache.evictAll();
    }

    private int dp(float v) {
        return ViewerUiHelper.dp(activity, v);
    }
}
