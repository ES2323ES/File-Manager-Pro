package com.aishhatorah.filemanagerpro;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * מסך פתיחה והדרכה מודרני בשלבים בהפעלה הראשונה לאחר ההתקנה:
 * - שלב 0: אנימציית פתיחה מדורגת (סמל -> שם -> תיאור) הגולשת לכרטיסיית ראש מעוגלת + קרדיטים ובועת רישיון נפתחת
 * - שלב 1: בקשת הרשאות גישה מלאה לקבצים (עם מעבר אוטומטי מיד לאחר אישור ההרשאה)
 * - שלב 2: הגדרת מראה, ערכת נושא וגופנים בכרטיס מקופל ונפרד הזהה להגדרות
 * - שלב 3: מסך "ברוך הבא" גדול עם קונפטי מתפרץ ומעבר חלק לאפליקציה
 */
public class FirstLaunchOnboardingActivity extends AppCompatActivity {

    public static final String EXTRA_REPLAY_MODE = "extra_replay_onboarding";
    private static final String KEY_STAGE = "onboarding_stage";
    private static final String KEY_INTRO_SETTLED = "onboarding_intro_settled";
    private static final String KEY_LICENSE_EXPANDED = "onboarding_license_expanded";
    private static final String KEY_APPEARANCE_EXPANDED = "onboarding_appearance_expanded";
    private static final String KEY_RUNTIME_PERMS_DONE = "onboarding_runtime_perms_done";
    private static final String KEY_WAITING_RUNTIME_PERMS = "onboarding_waiting_runtime_perms";
    private static final String KEY_WAITING_ALL_FILES = "onboarding_waiting_all_files";

    private static final int STAGE_INTRO = 0;
    private static final int STAGE_PERMISSIONS = 1;
    private static final int STAGE_APPEARANCE = 2;
    private static final int STAGE_WELCOME = 3;

    private static final int REQ_PICK_WALLPAPER = 5102;
    private static final int REQ_PICK_FONT = 5103;
    private static final int REQ_ONBOARDING_RUNTIME_PERMS = 5104;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();

    private int currentStage = STAGE_INTRO;
    private boolean introChoreographyDone = false;
    private boolean licenseExpanded = false;
    private boolean appearanceExpanded = false; // מקופל בהתחלה כפי שהתבקש
    private boolean replayMode = false;
    private boolean runtimePermsPromptCompleted = false;
    private boolean waitingForRuntimePermsResult = false;
    private boolean waitingForAllFilesSettings = false;
    private boolean permissionAdvanceScheduled = false;
    private boolean welcomeFinishScheduled = false;

    private FrameLayout outerContainer;
    private FrameLayout rootHost;
    private ConfettiView activeConfettiView;

    public static boolean shouldShowOnFirstLaunch(
            boolean onboardingDone,
            boolean storageOnboardingHandled,
            String lastKnownVersion
    ) {
        if (onboardingDone || storageOnboardingHandled) {
            return false;
        }
        return lastKnownVersion == null || lastKnownVersion.trim().isEmpty();
    }

    public static boolean shouldShowFirstLaunchOnboarding(Context context) {
        if (context == null) return false;
        return shouldShowOnFirstLaunch(
                PrefsManager.isFirstLaunchOnboardingDone(context),
                PrefsManager.isStorageOnboardingHandled(context),
                PrefsManager.getLastKnownAppVersion(context)
        );
    }

    public static void launchReplay(Context context) {
        if (context == null) return;
        Intent intent = new Intent(context, FirstLaunchOnboardingActivity.class);
        intent.putExtra(EXTRA_REPLAY_MODE, true);
        context.startActivity(intent);
        if (context instanceof android.app.Activity) {
            ThemeHelper.overrideOpenTransition((android.app.Activity) context);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        replayMode = getIntent() != null && getIntent().getBooleanExtra(EXTRA_REPLAY_MODE, false);

        if (savedInstanceState != null) {
            currentStage = savedInstanceState.getInt(KEY_STAGE, STAGE_INTRO);
            introChoreographyDone = savedInstanceState.getBoolean(KEY_INTRO_SETTLED, false);
            licenseExpanded = savedInstanceState.getBoolean(KEY_LICENSE_EXPANDED, false);
            appearanceExpanded = savedInstanceState.getBoolean(KEY_APPEARANCE_EXPANDED, false);
            runtimePermsPromptCompleted = savedInstanceState.getBoolean(KEY_RUNTIME_PERMS_DONE, false);
            waitingForRuntimePermsResult = savedInstanceState.getBoolean(KEY_WAITING_RUNTIME_PERMS, false);
            waitingForAllFilesSettings = savedInstanceState.getBoolean(KEY_WAITING_ALL_FILES, false);
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (currentStage == STAGE_APPEARANCE) {
                    transitionToStage(STAGE_PERMISSIONS, true);
                } else if (currentStage == STAGE_PERMISSIONS) {
                    transitionToStage(STAGE_INTRO, true);
                } else if (replayMode && currentStage == STAGE_INTRO) {
                    finish();
                    ThemeHelper.overrideCloseTransition(FirstLaunchOnboardingActivity.this);
                }
            }
        });

        outerContainer = new FrameLayout(this);
        setContentView(outerContainer);
        renderCurrentStage(true);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_STAGE, currentStage);
        outState.putBoolean(KEY_INTRO_SETTLED, introChoreographyDone);
        outState.putBoolean(KEY_LICENSE_EXPANDED, licenseExpanded);
        outState.putBoolean(KEY_APPEARANCE_EXPANDED, appearanceExpanded);
        outState.putBoolean(KEY_RUNTIME_PERMS_DONE, runtimePermsPromptCompleted);
        outState.putBoolean(KEY_WAITING_RUNTIME_PERMS, waitingForRuntimePermsResult);
        outState.putBoolean(KEY_WAITING_ALL_FILES, waitingForAllFilesSettings);
    }

    @Override
    protected void onResume() {
        super.onResume();
        FontManager.applyToActivity(this);
        if (currentStage == STAGE_PERMISSIONS) {
            if (waitingForAllFilesSettings) {
                waitingForAllFilesSettings = false;
                if (StoragePermissionHelper.hasFullStorageAccess(this)) {
                    onPermissionsSatisfied();
                } else {
                    renderCurrentStage(false);
                }
            } else if (!waitingForRuntimePermsResult
                    && StoragePermissionHelper.hasFullStorageAccess(this)
                    && (runtimePermsPromptCompleted
                    || StoragePermissionHelper.getMissingOnboardingRuntimePermissions(this).isEmpty())) {
                onPermissionsSatisfied();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_ONBOARDING_RUNTIME_PERMS) {
            waitingForRuntimePermsResult = false;
            runtimePermsPromptCompleted = true;
            if (currentStage == STAGE_PERMISSIONS) {
                if (StoragePermissionHelper.hasFullStorageAccess(this)) {
                    onPermissionsSatisfied();
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    waitingForAllFilesSettings = true;
                    StoragePermissionHelper.requestStoragePermissionFromUserAction(this);
                } else {
                    renderCurrentStage(false);
                }
            }
            return;
        }
        if (currentStage == STAGE_PERMISSIONS && StoragePermissionHelper.hasFullStorageAccess(this)) {
            onPermissionsSatisfied();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        renderCurrentStage(false);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_PICK_FONT) {
            savePickedCustomFont(data.getData());
        } else if (requestCode == REQ_PICK_WALLPAPER) {
            savePickedWallpaper(data.getData());
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        if (activeConfettiView != null) {
            activeConfettiView.stopTicker();
        }
        bgExecutor.shutdownNow();
    }

    private void onPermissionsSatisfied() {
        PrefsManager.setStorageOnboardingHandled(this, true);
        PrefsManager.setStorageRestrictedMode(this, false);
        if (permissionAdvanceScheduled) return;
        permissionAdvanceScheduled = true;
        Toast.makeText(this, getString(R.string.onboarding_perm_auto_advance), Toast.LENGTH_SHORT).show();
        uiHandler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed() && currentStage == STAGE_PERMISSIONS) {
                transitionToStage(STAGE_APPEARANCE, false);
            }
        }, 320L);
    }

    private void transitionToStage(int targetStage, boolean backwards) {
        uiHandler.removeCallbacksAndMessages(null);
        permissionAdvanceScheduled = false;
        currentStage = targetStage;
        if (targetStage == STAGE_INTRO) {
            introChoreographyDone = true;
        }
        boolean reduce = PrefsManager.isReduceAnimations(this);
        if (reduce || rootHost == null) {
            renderCurrentStage(false);
            return;
        }
        final float shift = dp(backwards ? 24 : -24);
        rootHost.animate()
                .alpha(0f)
                .translationX(shift)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    renderCurrentStage(false);
                    if (rootHost != null) {
                        rootHost.setAlpha(0f);
                        rootHost.setTranslationX(-shift);
                        rootHost.animate()
                                .alpha(1f)
                                .translationX(0f)
                                .setDuration(240L)
                                .setInterpolator(new FastOutSlowInInterpolator())
                                .start();
                    }
                })
                .start();
    }

    private void renderCurrentStage(boolean initialLaunch) {
        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);

        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);
        int success = ThemeHelper.getSuccessColor(this, theme);
        int divider = ThemeHelper.getDividerColor(this, theme);
        boolean dark = ThemeHelper.isDarkSurface(this, theme);
        int danger = ThemeHelper.getDangerColor(this, theme);

        rootHost = new FrameLayout(this);
        rootHost.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ThemeHelper.applyWallpaperBackdrop(this, rootHost, theme);
        activeConfettiView = null;

        if (currentStage == STAGE_INTRO) {
            buildIntroStage(rootHost, theme, textPrimary, textSecondary, accent, divider, dark, initialLaunch);
        } else if (currentStage == STAGE_PERMISSIONS) {
            buildPermissionsStage(rootHost, theme, textPrimary, textSecondary, accent, success, divider, dark);
        } else if (currentStage == STAGE_APPEARANCE) {
            buildAppearanceStage(rootHost, theme, textPrimary, textSecondary, accent, divider, dark, danger);
        } else {
            buildWelcomeStage(rootHost, theme, textPrimary, textSecondary, accent, dark);
        }

        if (outerContainer != null) {
            outerContainer.removeAllViews();
            outerContainer.addView(rootHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            setContentView(rootHost);
        }
        FontManager.applyToActivity(this);
    }

    private void renderCurrentStageWithReveal(@Nullable View anchorView) {
        if (PrefsManager.isReduceAnimations(this)
                || outerContainer == null
                || rootHost == null
                || rootHost.getWidth() <= 0
                || rootHost.getHeight() <= 0
                || anchorView == null
                || !anchorView.isAttachedToWindow()) {
            renderCurrentStage(false);
            return;
        }
        try {
            int w = rootHost.getWidth();
            int h = rootHost.getHeight();
            Bitmap oldBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(oldBmp);
            rootHost.draw(c);

            int[] anchorLoc = new int[2];
            anchorView.getLocationInWindow(anchorLoc);
            int[] containerLoc = new int[2];
            outerContainer.getLocationInWindow(containerLoc);
            final int cx = Math.max(0, Math.min(w, anchorLoc[0] - containerLoc[0] + (anchorView.getWidth() / 2)));
            final int cy = Math.max(0, Math.min(h, anchorLoc[1] - containerLoc[1] + (anchorView.getHeight() / 2)));

            renderCurrentStage(false);

            final FrameLayout newRoot = rootHost;
            if (newRoot == null) {
                oldBmp.recycle();
                return;
            }
            final ImageView overlay = new ImageView(this);
            overlay.setScaleType(ImageView.ScaleType.FIT_XY);
            overlay.setImageBitmap(oldBmp);
            outerContainer.addView(overlay, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            newRoot.setVisibility(View.INVISIBLE);
            newRoot.post(() -> {
                if (isFinishing() || isDestroyed() || !newRoot.isAttachedToWindow()) {
                    outerContainer.removeView(overlay);
                    if (!oldBmp.isRecycled()) oldBmp.recycle();
                    return;
                }
                try {
                    double maxR = Math.hypot(
                            Math.max(cx, Math.max(0, newRoot.getWidth() - cx)),
                            Math.max(cy, Math.max(0, newRoot.getHeight() - cy)));
                    newRoot.setVisibility(View.VISIBLE);
                    Animator reveal = ViewAnimationUtils.createCircularReveal(newRoot, cx, cy, 0f, (float) maxR);
                    reveal.setDuration(340L);
                    reveal.addListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            outerContainer.removeView(overlay);
                            if (!oldBmp.isRecycled()) oldBmp.recycle();
                        }

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            outerContainer.removeView(overlay);
                            if (!oldBmp.isRecycled()) oldBmp.recycle();
                        }
                    });
                    reveal.start();
                } catch (Throwable ignored) {
                    newRoot.setVisibility(View.VISIBLE);
                    outerContainer.removeView(overlay);
                    if (!oldBmp.isRecycled()) oldBmp.recycle();
                }
            });
        } catch (Throwable ignored) {
            renderCurrentStage(false);
        }
    }

    // ==================== שלב 0: סמל -> שם -> תיאור -> כרטיסיית ראש + בועת רישיון ====================

    private void buildIntroStage(
            FrameLayout host,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark,
            boolean initialLaunch
    ) {
        boolean reduce = PrefsManager.isReduceAnimations(this);
        boolean runChoreography = initialLaunch && !introChoreographyDone && !reduce;

        LinearLayout mainStage = new LinearLayout(this);
        mainStage.setOrientation(LinearLayout.VERTICAL);
        mainStage.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // כרטיסיית ראש מעוגלת המתקבלת מהקצה העליון עם החלקת הלוגו, השם והתיאור לתוכה
        LinearLayout topTabCard = new LinearLayout(this);
        topTabCard.setOrientation(LinearLayout.HORIZONTAL);
        topTabCard.setGravity(Gravity.CENTER_VERTICAL);
        topTabCard.setPadding(dp(18), dp(22), dp(18), dp(18));

        GradientDrawable topTabBg = new GradientDrawable();
        float bottomCorner = dp(28);
        topTabBg.setCornerRadii(new float[]{0f, 0f, 0f, 0f, bottomCorner, bottomCorner, bottomCorner, bottomCorner});
        topTabBg.setColor(ThemeHelper.getGlassCardFillColor(this, theme, true));
        topTabBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, dark ? 90 : 75));
        topTabCard.setBackground(topTabBg);
        topTabCard.setElevation(dp(8));

        final FrameLayout dockLogoTile = buildLogoTile(theme, accent, dark, 54);
        LinearLayout.LayoutParams dLogoLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        dLogoLp.setMarginEnd(dp(14));
        topTabCard.addView(dockLogoTile, dLogoLp);

        LinearLayout dockTextCol = new LinearLayout(this);
        dockTextCol.setOrientation(LinearLayout.VERTICAL);

        final TextView tvDockName = new TextView(this);
        tvDockName.setText(getString(R.string.app_name));
        tvDockName.setTextColor(textPrimary);
        tvDockName.setTextSize(ThemeHelper.spScaled(this, 19f));
        tvDockName.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvDockName);
        dockTextCol.addView(tvDockName);

        final TextView tvDockSub = new TextView(this);
        tvDockSub.setText(getString(R.string.onboarding_app_tagline));
        tvDockSub.setTextColor(textSecondary);
        tvDockSub.setTextSize(ThemeHelper.spScaled(this, 12f));
        tvDockSub.setMaxLines(2);
        tvDockSub.setEllipsize(TextUtils.TruncateAt.END);
        tvDockSub.setLineSpacing(0f, 1.15f);
        ThemeHelper.applySmartRtlText(tvDockSub);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsLp.topMargin = dp(2);
        dockTextCol.addView(tvDockSub, dsLp);

        topTabCard.addView(dockTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mainStage.addView(topTabCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // גוף גולל: סקירה, מפתחים, ובועה נפתחת לרשיון שימוש
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        LinearLayout cardsCol = new LinearLayout(this);
        cardsCol.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(ThemeHelper.isSmallScreen(this) ? 12 : 16);
        cardsCol.setPadding(hPad, dp(16), hPad, dp(16));

        LinearLayout overviewCard = buildStageCard(theme, textPrimary, textSecondary, accent,
                R.drawable.ic_folder,
                getString(R.string.onboarding_overview_title),
                getString(R.string.onboarding_overview_body));
        cardsCol.addView(overviewCard);

        LinearLayout creditsCard = buildCreditsCard(theme, textPrimary, textSecondary, accent, dark);
        LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ccLp.topMargin = dp(12);
        cardsCol.addView(creditsCard, ccLp);

        LinearLayout licenseBubble = buildExpandableLicenseBubble(cardsCol, theme, textPrimary, textSecondary, accent, divider, dark);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbLp.topMargin = dp(12);
        cardsCol.addView(licenseBubble, lbLp);

        scroll.addView(cardsCol);
        mainStage.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // כפתור תחתון קבוע "הבא"
        LinearLayout bottomBar = buildStickyBottomBar(theme, divider,
                getString(R.string.onboarding_btn_next), () -> transitionToStage(STAGE_PERMISSIONS, false));
        mainStage.addView(bottomBar);

        host.addView(mainStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (!runChoreography) {
            introChoreographyDone = true;
            return;
        }

        // מצב פתיחה ראשוני: הסתר את הדוק והכרטיסים עד להחלקה העליונה
        topTabCard.setTranslationY(-dp(180));
        topTabCard.setAlpha(0f);
        dockLogoTile.setAlpha(0f);
        tvDockName.setAlpha(0f);
        tvDockSub.setAlpha(0f);
        overviewCard.setAlpha(0f);
        overviewCard.setTranslationY(dp(26));
        creditsCard.setAlpha(0f);
        creditsCard.setTranslationY(dp(26));
        licenseBubble.setAlpha(0f);
        licenseBubble.setTranslationY(dp(26));
        bottomBar.setAlpha(0f);
        bottomBar.setTranslationY(dp(40));

        // שכבת פתיחה במרכז המסך: סמל גדול -> שם -> תיאור -> החלקה והקטנה אל הדוק העליון
        final FrameLayout splashLayer = new FrameLayout(this);
        splashLayer.setBackgroundColor(Color.TRANSPARENT);

        LinearLayout centerHero = new LinearLayout(this);
        centerHero.setOrientation(LinearLayout.VERTICAL);
        centerHero.setGravity(Gravity.CENTER);
        centerHero.setPadding(dp(28), dp(24), dp(28), dp(24));

        final FrameLayout bigLogo = buildLogoTile(theme, accent, dark, 118);
        bigLogo.setScaleX(0.45f);
        bigLogo.setScaleY(0.45f);
        bigLogo.setAlpha(0f);
        centerHero.addView(bigLogo, new LinearLayout.LayoutParams(dp(118), dp(118)));

        final TextView tvBigName = new TextView(this);
        tvBigName.setText(getString(R.string.app_name));
        tvBigName.setTextColor(textPrimary);
        tvBigName.setTextSize(ThemeHelper.spScaled(this, 27f));
        tvBigName.setTypeface(Typeface.DEFAULT_BOLD);
        tvBigName.setGravity(Gravity.CENTER);
        tvBigName.setAlpha(0f);
        tvBigName.setTranslationY(dp(26));
        ThemeHelper.applySmartRtlText(tvBigName);
        tvBigName.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bnLp.topMargin = dp(20);
        centerHero.addView(tvBigName, bnLp);

        final TextView tvBigSub = new TextView(this);
        tvBigSub.setText(getString(R.string.onboarding_app_tagline));
        tvBigSub.setTextColor(textSecondary);
        tvBigSub.setTextSize(ThemeHelper.spScaled(this, 14.5f));
        tvBigSub.setGravity(Gravity.CENTER);
        tvBigSub.setLineSpacing(dp(2), 1.2f);
        tvBigSub.setAlpha(0f);
        tvBigSub.setTranslationY(dp(22));
        ThemeHelper.applySmartRtlText(tvBigSub);
        tvBigSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsLp.topMargin = dp(10);
        centerHero.addView(tvBigSub, bsLp);

        splashLayer.addView(centerHero, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        host.addView(splashLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. הופעת הסמל בגדול
        bigLogo.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(560L)
                .setInterpolator(new OvershootInterpolator(1.18f))
                .start();

        // 2. הופעת השם באיטיות ועדינות
        uiHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            tvBigName.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(520L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }, 380L);

        // 3. הופעת התיאור בנפרד
        uiHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            tvBigSub.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(520L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }, 760L);

        // 4. החלקה והקטנה כלפי מעלה אל תוך כרטיסיית הראש + חשיפת הכרטיסים והכפתור
        uiHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || currentStage != STAGE_INTRO) return;
            introChoreographyDone = true;

            // ירידת הכרטיסייה העליונה מלמעלה
            topTabCard.setAlpha(1f);
            topTabCard.animate()
                    .translationY(0f)
                    .setDuration(560L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();

            // חישוב תנועה והקטנה של הלוגו אל תוך כרטיסיית הראש
            int[] srcLoc = new int[2];
            int[] dstLoc = new int[2];
            bigLogo.getLocationInWindow(srcLoc);
            dockLogoTile.getLocationInWindow(dstLoc);
            float dxLogo = (dstLoc[0] - srcLoc[0]) + (dockLogoTile.getWidth() - bigLogo.getWidth()) * 0.5f;
            float dyLogo = (dstLoc[1] - srcLoc[1]) + (dockLogoTile.getHeight() - bigLogo.getHeight()) * 0.5f;
            float targetScale = bigLogo.getWidth() > 0 ? ((float) dockLogoTile.getWidth() / bigLogo.getWidth()) : 0.46f;

            bigLogo.animate()
                    .translationX(dxLogo)
                    .translationY(dyLogo)
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .setDuration(540L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .withEndAction(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        dockLogoTile.setAlpha(1f);
                        tvDockName.setAlpha(1f);
                        tvDockSub.setAlpha(1f);
                        splashLayer.animate()
                                .alpha(0f)
                                .setDuration(140L)
                                .withEndAction(() -> {
                                    if (splashLayer.getParent() == host) {
                                        host.removeView(splashLayer);
                                    }
                                })
                                .start();
                    })
                    .start();

            float dyText = -Math.max(dp(120), centerHero.getTop() + dp(60));
            tvBigName.animate()
                    .translationY(dyText)
                    .scaleX(0.74f)
                    .scaleY(0.74f)
                    .alpha(0f)
                    .setDuration(420L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
            tvBigSub.animate()
                    .translationY(dyText)
                    .alpha(0f)
                    .setDuration(360L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();

            // הצגת רכיבי המידע והרישיון בהדרגה
            animateCardReveal(overviewCard, 260L);
            animateCardReveal(creditsCard, 380L);
            animateCardReveal(licenseBubble, 500L);
            bottomBar.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(540L)
                    .setDuration(360L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }, 1520L);
    }

    private void animateCardReveal(View card, long delayMs) {
        card.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delayMs)
                .setDuration(400L)
                .setInterpolator(new FastOutSlowInInterpolator())
                .start();
    }

    private FrameLayout buildLogoTile(int theme, int accent, boolean dark, int sizeDp) {
        int boxPx = dp(sizeDp);
        int padPx = Math.round(boxPx * 0.14f);
        FrameLayout tile = new FrameLayout(this);
        tile.setPadding(padPx, padPx, padPx, padPx);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(Math.max(14, Math.round(sizeDp * 0.27f))));
        bg.setColor(dark
                ? ColorUtils.blendARGB(ThemeHelper.getCardColor(this, theme), Color.WHITE, 0.08f)
                : Color.WHITE);
        bg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(dark ? Color.WHITE : accent, dark ? 44 : 42));
        tile.setBackground(bg);
        tile.setElevation(dp(6));

        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_app_logo);
        iv.setContentDescription(getString(R.string.app_name));
        tile.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return tile;
    }

    private LinearLayout buildStageCard(
            int theme, int textPrimary, int textSecondary, int accent,
            int iconRes, String title, String body
    ) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, true, false));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setElevation(dp(2));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(accent);
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        ivLp.setMarginEnd(dp(10));
        hdr.addView(iv, ivLp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 14.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        hdr.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(hdr);

        TextView tvBody = new TextView(this);
        tvBody.setText(ThemeHelper.formatBidiRtlText(body));
        tvBody.setTextColor(textSecondary);
        tvBody.setTextSize(ThemeHelper.spScaled(this, 12.8f));
        tvBody.setLineSpacing(dp(2), 1.24f);
        ThemeHelper.applySmartRtlText(tvBody);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(8);
        card.addView(tvBody, bLp);

        return card;
    }

    private LinearLayout buildCreditsCard(int theme, int textPrimary, int textSecondary, int accent, boolean dark) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 20f, true, false));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setElevation(dp(2));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_info);
        iv.setColorFilter(accent);
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        ivLp.setMarginEnd(dp(10));
        hdr.addView(iv, ivLp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(ThemeHelper.formatBidiRtlText(getString(R.string.onboarding_credits_title)));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 14.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        hdr.addView(tvTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(hdr);

        int linkColor = dark
                ? ColorUtils.blendARGB(accent, Color.parseColor("#60A5FA"), 0.35f)
                : ColorUtils.blendARGB(accent, Color.parseColor("#1D4ED8"), 0.35f);

        // שורה 1: פיתוח ראשי: @אש התורה + קישור למתמחים טופ בלבד
        LinearLayout mainDevRow = new LinearLayout(this);
        mainDevRow.setOrientation(LinearLayout.HORIZONTAL);
        mainDevRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mainDevRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1Lp.topMargin = dp(8);
        mainDevRow.setLayoutParams(r1Lp);

        TextView tvMainDev = new TextView(this);
        tvMainDev.setText(ThemeHelper.formatBidiRtlText(getString(R.string.onboarding_main_dev_label)));
        tvMainDev.setTextColor(textSecondary);
        tvMainDev.setTextSize(ThemeHelper.spScaled(this, 12.8f));
        ThemeHelper.applySmartRtlText(tvMainDev);
        LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mdLp.setMarginEnd(dp(8));
        mainDevRow.addView(tvMainDev, mdLp);
        if (!BuildConfig.KOSHER) {
            mainDevRow.addView(buildLinkText(getString(R.string.about_link_mitmachim), linkColor,
                    () -> openUrlSafe(getString(R.string.mitmachim_url))));
        }
        card.addView(mainDevRow);

        // שורה 2: תורמים: YSmauas + קישור לפרופיל GitHub (בגרסה רגילה בלבד)
        LinearLayout contribRow = new LinearLayout(this);
        contribRow.setOrientation(LinearLayout.HORIZONTAL);
        contribRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        contribRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(2);
        contribRow.setLayoutParams(r2Lp);

        TextView tvContrib = new TextView(this);
        tvContrib.setText(ThemeHelper.formatBidiRtlText(getString(R.string.onboarding_contributors_label)));
        tvContrib.setTextColor(textSecondary);
        tvContrib.setTextSize(ThemeHelper.spScaled(this, 12.8f));
        ThemeHelper.applySmartRtlText(tvContrib);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.setMarginEnd(dp(8));
        contribRow.addView(tvContrib, cLp);
        if (!BuildConfig.KOSHER) {
            contribRow.addView(buildLinkText(getString(R.string.onboarding_contributor_github_link), linkColor,
                    () -> openUrlSafe(getString(R.string.contributor_github_url))));
        }
        card.addView(contribRow);

        return card;
    }

    private LinearLayout buildExpandableLicenseBubble(
            ViewGroup animParent,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark
    ) {
        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 22f, true, licenseExpanded));
        bubble.setElevation(dp(licenseExpanded ? 4 : 2));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(16), dp(13), dp(16), dp(13));
        hdr.setForeground(createSelectableRipple());

        FrameLayout badge = new FrameLayout(this);
        GradientDrawable bBg = new GradientDrawable();
        bBg.setCornerRadius(dp(12));
        bBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 44 : 24));
        badge.setBackground(bBg);
        ImageView ivShield = new ImageView(this);
        ivShield.setImageResource(R.drawable.ic_shield_lock);
        ivShield.setColorFilter(accent);
        badge.addView(ivShield, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        badgeLp.setMarginEnd(dp(12));
        hdr.addView(badge, badgeLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(getString(R.string.onboarding_license_bubble_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 14.5f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        titleCol.addView(tvTitle);

        TextView tvHint = new TextView(this);
        tvHint.setText(getString(R.string.onboarding_license_bubble_hint));
        tvHint.setTextColor(textSecondary);
        tvHint.setTextSize(ThemeHelper.spScaled(this, 11.5f));
        ThemeHelper.applySmartRtlText(tvHint);
        titleCol.addView(tvHint);

        hdr.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ivChev = new ImageView(this);
        ivChev.setImageResource(R.drawable.ic_chevron_left);
        ivChev.setColorFilter(licenseExpanded ? accent : textSecondary);
        ivChev.setRotation(licenseExpanded ? -90f : 0f);
        hdr.addView(ivChev, new LinearLayout.LayoutParams(dp(22), dp(22)));

        bubble.addView(hdr);

        LinearLayout contentBox = new LinearLayout(this);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        contentBox.setVisibility(licenseExpanded ? View.VISIBLE : View.GONE);
        contentBox.setPadding(dp(16), 0, dp(16), dp(14));

        View sep = new View(this);
        sep.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 95));
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        sepLp.bottomMargin = dp(10);
        contentBox.addView(sep, sepLp);

        TextView tvNotice = new TextView(this);
        tvNotice.setText(ThemeHelper.formatBidiRtlText(getString(R.string.about_license_english_hint)));
        tvNotice.setTextColor(accent);
        tvNotice.setTextSize(ThemeHelper.spScaled(this, 12f));
        tvNotice.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvNotice);
        contentBox.addView(tvNotice);

        TextView tvBody = new TextView(this);
        tvBody.setText(ThemeHelper.formatBidiRtlText(getString(R.string.about_license_text)));
        tvBody.setTextColor(textPrimary);
        tvBody.setTextSize(ThemeHelper.spScaled(this, 12.6f));
        tvBody.setLineSpacing(dp(2), 1.22f);
        ThemeHelper.applySmartRtlText(tvBody);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(6);
        contentBox.addView(tvBody, bodyLp);

        bubble.addView(contentBox);

        hdr.setOnClickListener(v -> {
            if (!PrefsManager.isReduceAnimations(this)) {
                AutoTransition at = new AutoTransition();
                at.setDuration(220L);
                TransitionManager.beginDelayedTransition(animParent, at);
            }
            licenseExpanded = !licenseExpanded;
            contentBox.setVisibility(licenseExpanded ? View.VISIBLE : View.GONE);
            bubble.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 22f, true, licenseExpanded));
            bubble.setElevation(dp(licenseExpanded ? 4 : 2));
            ivChev.setColorFilter(licenseExpanded ? accent : textSecondary);
            if (!PrefsManager.isReduceAnimations(this)) {
                ivChev.animate().rotation(licenseExpanded ? -90f : 0f).setDuration(200L).start();
            } else {
                ivChev.setRotation(licenseExpanded ? -90f : 0f);
            }
        });

        return bubble;
    }

    // ==================== שלב 1: מסך מתן הרשאות ====================

    private void buildPermissionsStage(
            FrameLayout host,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int success,
            int divider,
            boolean dark
    ) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        int hPad = dp(ThemeHelper.isSmallScreen(this) ? 14 : 18);
        body.setPadding(hPad, dp(24), hPad, dp(16));

        body.addView(buildStepChip(getString(R.string.onboarding_perm_step_badge), accent, dark));

        ImageView ivShield = new ImageView(this);
        ivShield.setImageResource(R.drawable.ic_shield_lock);
        ivShield.setColorFilter(Color.WHITE);
        int pad = dp(16);
        ivShield.setPadding(pad, pad, pad, pad);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(22));
        badgeBg.setColor(accent);
        ivShield.setBackground(badgeBg);
        ivShield.setElevation(dp(6));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        sLp.topMargin = dp(18);
        body.addView(ivShield, sLp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(getString(R.string.perm_onboarding_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 21f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        ThemeHelper.applySmartRtlText(tvTitle);
        tvTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(16);
        body.addView(tvTitle, tLp);

        TextView tvSub = new TextView(this);
        tvSub.setText(getString(R.string.perm_onboarding_subtitle));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvSub.setGravity(Gravity.CENTER);
        ThemeHelper.applySmartRtlText(tvSub);
        tvSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(5);
        subLp.bottomMargin = dp(18);
        body.addView(tvSub, subLp);

        LinearLayout whyCard = buildStageCard(
                theme, textPrimary, textSecondary, accent,
                R.drawable.ic_folder,
                getString(R.string.perm_onboarding_why_title),
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        ? getString(R.string.perm_onboarding_why_all_files)
                        : getString(R.string.perm_onboarding_why_legacy)
        );
        body.addView(whyCard);

        LinearLayout privacyCard = buildStageCard(
                theme, textPrimary, textSecondary, success,
                R.drawable.ic_shield_lock,
                getString(R.string.perm_onboarding_privacy_title),
                getString(R.string.perm_onboarding_privacy_body)
        );
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.topMargin = dp(12);
        body.addView(privacyCard, pLp);

        scroll.addView(body);
        col.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // פס פעולות תחתון: כפתור ראשי לאישור ההרשאה + כפתור משני למצב מוגבל (או מעבר אוטומטי אם כבר מאושר)
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(dp(16), dp(10), dp(16), dp(16));
        footer.setBackgroundColor(ColorUtils.setAlphaComponent(ThemeHelper.getCardColor(this, theme), 220));

        View topSep = new View(this);
        topSep.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 85));
        LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        tsLp.bottomMargin = dp(10);
        footer.addView(topSep, tsLp);

        boolean alreadyGranted = StoragePermissionHelper.hasFullStorageAccess(this);
        boolean hasPendingRuntime = !runtimePermsPromptCompleted
                && !StoragePermissionHelper.getMissingOnboardingRuntimePermissions(this).isEmpty();
        String grantLabel = (alreadyGranted && !hasPendingRuntime)
                ? getString(R.string.onboarding_btn_next)
                : (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? getString(R.string.perm_btn_grant_all_files)
                : getString(R.string.perm_btn_grant_legacy));
        Button btnGrant = ThemedDialogHelper.createThemedButton(this, grantLabel, theme, true, false);
        btnGrant.setMinimumHeight(dp(50));
        btnGrant.setOnClickListener(v -> startOnboardingPermissionSequence());
        footer.addView(btnGrant, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!alreadyGranted) {
            Button btnLimited = ThemedDialogHelper.createThemedButton(
                    this, getString(R.string.perm_btn_limited_mode), theme, false, false);
            btnLimited.setMinimumHeight(dp(48));
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(8);
            btnLimited.setOnClickListener(v -> {
                PrefsManager.setStorageOnboardingHandled(this, true);
                PrefsManager.setStorageRestrictedMode(this, true);
                transitionToStage(STAGE_APPEARANCE, false);
            });
            footer.addView(btnLimited, lLp);
        }

        col.addView(footer);
        host.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void startOnboardingPermissionSequence() {
        if (!runtimePermsPromptCompleted
                && StoragePermissionHelper.requestOnboardingRuntimePermissions(this, REQ_ONBOARDING_RUNTIME_PERMS)) {
            waitingForRuntimePermsResult = true;
            return;
        }
        runtimePermsPromptCompleted = true;
        if (StoragePermissionHelper.hasFullStorageAccess(this)) {
            onPermissionsSatisfied();
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                waitingForAllFilesSettings = true;
            }
            StoragePermissionHelper.requestStoragePermissionFromUserAction(this);
        }
    }

    // ==================== שלב 2: בחירת מראה וערכת נושא בכרטיס נפרד ומקופל ====================

    private void buildAppearanceStage(
            FrameLayout host,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            int divider,
            boolean dark,
            int danger
    ) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);

        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        int hPad = dp(ThemeHelper.isSmallScreen(this) ? 12 : 16);
        body.setPadding(hPad, dp(24), hPad, dp(18));

        body.addView(buildStepChip(getString(R.string.onboarding_theme_step_badge), accent, dark));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(getString(R.string.onboarding_theme_title));
        tvTitle.setTextColor(textPrimary);
        tvTitle.setTextSize(ThemeHelper.spScaled(this, 21f));
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        ThemeHelper.applySmartRtlText(tvTitle);
        tvTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(16);
        body.addView(tvTitle, tLp);

        TextView tvSub = new TextView(this);
        tvSub.setText(getString(R.string.onboarding_theme_subtitle));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(ThemeHelper.spScaled(this, 13f));
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setLineSpacing(dp(2), 1.2f);
        ThemeHelper.applySmartRtlText(tvSub);
        tvSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(5);
        sLp.bottomMargin = dp(20);
        body.addView(tvSub, sLp);

        // כרטיס בודד ומקופל הזהה להגדרות "מראה וערכת נושא"
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 18f, true, appearanceExpanded));
        card.setElevation(dp(dark ? (appearanceExpanded ? 3 : 1) : (appearanceExpanded ? 4 : 2)));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        boolean smallScr = ThemeHelper.isSmallScreen(this);
        header.setPadding(dp(smallScr ? 12 : 16), dp(smallScr ? 12 : 14), dp(smallScr ? 12 : 16), dp(smallScr ? 12 : 14));
        header.setForeground(createSelectableRipple());

        LinearLayout iconBadge = new LinearLayout(this);
        iconBadge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(11));
        badgeBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 42 : 24));
        badgeBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, dark ? 64 : 38));
        iconBadge.setBackground(badgeBg);
        ImageView ivIcon = new ImageView(this);
        ivIcon.setImageResource(R.drawable.ic_wallpaper);
        ivIcon.setColorFilter(accent);
        iconBadge.addView(ivIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        badgeLp.setMarginEnd(dp(12));
        header.addView(iconBadge, badgeLp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView tvCardTitle = new TextView(this);
        tvCardTitle.setText("מראה וערכת נושא");
        tvCardTitle.setTextColor(textPrimary);
        tvCardTitle.setTextSize(ThemeHelper.spScaled(this, 15.5f));
        tvCardTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvCardTitle);
        textCol.addView(tvCardTitle);

        TextView tvCardSub = new TextView(this);
        String summaryStr = "ערכה (" + ThemeHelper.getThemeNameHe(theme) + "), גופן ("
                + FontManager.getActiveFontDisplayName(this) + ")  •  "
                + getString(R.string.onboarding_theme_card_hint);
        tvCardSub.setText(ThemeHelper.formatBidiRtlText(summaryStr));
        tvCardSub.setTextColor(textSecondary);
        tvCardSub.setTextSize(ThemeHelper.spScaled(this, 12f));
        tvCardSub.setMaxLines(2);
        tvCardSub.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(tvCardSub);
        LinearLayout.LayoutParams cSubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cSubLp.topMargin = dp(3);
        textCol.addView(tvCardSub, cSubLp);

        LinearLayout.LayoutParams tColLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tColLp.setMarginEnd(dp(10));
        header.addView(textCol, tColLp);

        ImageView ivChevron = new ImageView(this);
        ivChevron.setImageResource(R.drawable.ic_chevron_left);
        ivChevron.setColorFilter(appearanceExpanded ? accent : textSecondary);
        ivChevron.setRotation(appearanceExpanded ? -90f : 0f);
        header.addView(ivChevron, new LinearLayout.LayoutParams(dp(22), dp(22)));

        card.addView(header);

        final LinearLayout contentWrapper = new LinearLayout(this);
        contentWrapper.setOrientation(LinearLayout.VERTICAL);
        contentWrapper.setVisibility(appearanceExpanded ? View.VISIBLE : View.GONE);

        View topDiv = new View(this);
        topDiv.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 95));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        divLp.setMargins(dp(16), 0, dp(16), dp(4));
        contentWrapper.addView(topDiv, divLp);

        LinearLayout innerBox = new LinearLayout(this);
        innerBox.setOrientation(LinearLayout.VERTICAL);
        innerBox.setPadding(dp(smallScr ? 12 : 16), dp(6), dp(smallScr ? 12 : 16), dp(14));
        contentWrapper.addView(innerBox);

        AppearanceSettingsSectionHelper.populate(
                this,
                innerBox,
                host,
                theme,
                textPrimary,
                textSecondary,
                accent,
                divider,
                dark,
                danger,
                new AppearanceSettingsSectionHelper.AppearanceCallbacks() {
                    @Override
                    public void onFullRefreshNeeded() {
                        appearanceExpanded = true;
                        renderCurrentStage(false);
                    }

                    @Override
                    public void onThemeChanged(View anchorView) {
                        appearanceExpanded = true;
                        renderCurrentStageWithReveal(anchorView);
                    }

                    @Override
                    public void onAccentChanged() {
                        int curTheme = PrefsManager.getThemeMode(FirstLaunchOnboardingActivity.this);
                        int curAccent = ThemeHelper.getAccentColor(FirstLaunchOnboardingActivity.this, curTheme);
                        int curTextSec = ThemeHelper.getSecondaryTextColor(FirstLaunchOnboardingActivity.this, curTheme);
                        card.setBackground(ThemeHelper.createGlassCardBackground(
                                FirstLaunchOnboardingActivity.this, curTheme, 18f, true, appearanceExpanded));
                        ivIcon.setColorFilter(curAccent);
                        badgeBg.setColor(ColorUtils.setAlphaComponent(curAccent, dark ? 42 : 24));
                        badgeBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(curAccent, dark ? 64 : 38));
                        ivChevron.setColorFilter(appearanceExpanded ? curAccent : curTextSec);
                    }

                    @Override
                    public void onGlassOpacityChanged() {
                        int curTheme = PrefsManager.getThemeMode(FirstLaunchOnboardingActivity.this);
                        card.setBackground(ThemeHelper.createGlassCardBackground(
                                FirstLaunchOnboardingActivity.this, curTheme, 18f, true, appearanceExpanded));
                    }

                    @Override
                    public void onFontChanged() {
                        FontManager.applyToActivity(FirstLaunchOnboardingActivity.this);
                        int curTheme = PrefsManager.getThemeMode(FirstLaunchOnboardingActivity.this);
                        String updatedSummary = "ערכה (" + ThemeHelper.getThemeNameHe(curTheme) + "), גופן ("
                                + FontManager.getActiveFontDisplayName(FirstLaunchOnboardingActivity.this) + ")  •  "
                                + getString(R.string.onboarding_theme_card_hint);
                        tvCardSub.setText(ThemeHelper.formatBidiRtlText(updatedSummary));
                    }

                    @Override
                    public void onBackdropUpdatedOnly() {
                    }

                    @Override
                    public void onLaunchWallpaperPicker() {
                        launchWallpaperPicker();
                    }

                    @Override
                    public void onLaunchCustomFontPicker() {
                        launchCustomFontPicker();
                    }
                }
        );

        card.addView(contentWrapper);

        header.setOnClickListener(v -> {
            if (!PrefsManager.isReduceAnimations(this)) {
                AutoTransition t = new AutoTransition();
                t.setDuration(220L);
                TransitionManager.beginDelayedTransition(body, t);
            }
            appearanceExpanded = !appearanceExpanded;
            contentWrapper.setVisibility(appearanceExpanded ? View.VISIBLE : View.GONE);
            card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 18f, true, appearanceExpanded));
            card.setElevation(dp(dark ? (appearanceExpanded ? 3 : 1) : (appearanceExpanded ? 4 : 2)));
            ivChevron.setColorFilter(appearanceExpanded ? accent : textSecondary);
            if (!PrefsManager.isReduceAnimations(this)) {
                ivChevron.animate().rotation(appearanceExpanded ? -90f : 0f).setDuration(200L).start();
            } else {
                ivChevron.setRotation(appearanceExpanded ? -90f : 0f);
            }
        });

        body.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(body);
        col.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        col.addView(buildStickyBottomBar(theme, divider,
                getString(R.string.onboarding_btn_continue),
                () -> transitionToStage(STAGE_WELCOME, false)));

        host.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ==================== שלב 3: "ברוך הבא" גדול עם קונפטי מתפרץ ====================

    private void buildWelcomeStage(
            FrameLayout host,
            int theme,
            int textPrimary,
            int textSecondary,
            int accent,
            boolean dark
    ) {
        ConfettiView confettiView = new ConfettiView(this);
        confettiView.setAccentPalette(accent);
        activeConfettiView = confettiView;
        host.addView(confettiView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(dp(24), dp(24), dp(24), dp(24));

        FrameLayout logoBadge = buildLogoTile(theme, accent, dark, 78);
        logoBadge.setAlpha(0f);
        logoBadge.setScaleX(0.6f);
        logoBadge.setScaleY(0.6f);
        center.addView(logoBadge, new LinearLayout.LayoutParams(dp(78), dp(78)));

        TextView tvWelcome = new TextView(this);
        tvWelcome.setText(getString(R.string.onboarding_welcome_big));
        tvWelcome.setTextColor(textPrimary);
        tvWelcome.setTextSize(ThemeHelper.spScaled(this, 44f));
        tvWelcome.setTypeface(Typeface.DEFAULT_BOLD);
        tvWelcome.setGravity(Gravity.CENTER);
        tvWelcome.setAlpha(0f);
        tvWelcome.setScaleX(0.72f);
        tvWelcome.setScaleY(0.72f);
        ThemeHelper.applySmartRtlText(tvWelcome);
        tvWelcome.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wLp.topMargin = dp(20);
        center.addView(tvWelcome, wLp);

        TextView tvSub = new TextView(this);
        tvSub.setText(getString(R.string.onboarding_welcome_sub));
        tvSub.setTextColor(textSecondary);
        tvSub.setTextSize(ThemeHelper.spScaled(this, 16f));
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setAlpha(0f);
        tvSub.setTranslationY(dp(14));
        ThemeHelper.applySmartRtlText(tvSub);
        tvSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(10);
        center.addView(tvSub, sLp);

        Button btnEnter = ThemedDialogHelper.createThemedButton(
                this, getString(R.string.onboarding_btn_enter_app), theme, true, false);
        btnEnter.setMinimumHeight(dp(50));
        btnEnter.setPadding(dp(28), dp(12), dp(28), dp(12));
        btnEnter.setAlpha(0f);
        btnEnter.setTranslationY(dp(16));
        btnEnter.setOnClickListener(v -> completeOnboardingAndEnterApp());
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(28);
        center.addView(btnEnter, bLp);

        host.addView(center, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        PrefsManager.setFirstLaunchOnboardingDone(this, true);
        if (PrefsManager.getLastKnownAppVersion(this).isEmpty()) {
            PrefsManager.setLastKnownAppVersion(this, BuildConfig.VERSION_NAME);
        }

        boolean reduce = PrefsManager.isReduceAnimations(this);
        if (reduce) {
            logoBadge.setAlpha(1f);
            logoBadge.setScaleX(1f);
            logoBadge.setScaleY(1f);
            tvWelcome.setAlpha(1f);
            tvWelcome.setScaleX(1f);
            tvWelcome.setScaleY(1f);
            tvSub.setAlpha(1f);
            tvSub.setTranslationY(0f);
            btnEnter.setAlpha(1f);
            btnEnter.setTranslationY(0f);
        } else {
            logoBadge.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(400L)
                    .setInterpolator(new OvershootInterpolator(1.2f))
                    .start();
            tvWelcome.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(120L)
                    .setDuration(500L)
                    .setInterpolator(new OvershootInterpolator(1.28f))
                    .withStartAction(confettiView::startBurst)
                    .start();
            tvSub.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(320L)
                    .setDuration(400L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
            btnEnter.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(560L)
                    .setDuration(380L)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        }

        if (!welcomeFinishScheduled) {
            welcomeFinishScheduled = true;
            uiHandler.postDelayed(this::completeOnboardingAndEnterApp, 2400L);
        }
    }

    private void completeOnboardingAndEnterApp() {
        if (isFinishing() || isDestroyed()) return;
        uiHandler.removeCallbacksAndMessages(null);
        PrefsManager.setFirstLaunchOnboardingDone(this, true);
        if (PrefsManager.getLastKnownAppVersion(this).isEmpty()) {
            PrefsManager.setLastKnownAppVersion(this, BuildConfig.VERSION_NAME);
        }
        if (replayMode) {
            finish();
            ThemeHelper.overrideCloseTransition(this);
            return;
        }
        Intent mainIntent = new Intent(this, MainActivity.class);
        mainIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(mainIntent);
        finish();
        if (PrefsManager.isReduceAnimations(this)) {
            overridePendingTransition(0, 0);
        } else {
            overridePendingTransition(R.anim.fade_in_smooth, R.anim.hold_stay);
        }
    }

    // ==================== עזר ו-Pickers ====================

    private TextView buildStepChip(String label, int accent, boolean dark) {
        TextView chip = new TextView(this);
        chip.setText(ThemeHelper.formatBidiRtlText(label));
        chip.setTextColor(accent);
        chip.setTextSize(ThemeHelper.spScaled(this, 12f));
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 40 : 22));
        bg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, dark ? 90 : 60));
        chip.setBackground(bg);
        ThemeHelper.applySmartRtlText(chip);
        chip.setGravity(Gravity.CENTER);
        chip.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return chip;
    }

    private LinearLayout buildStickyBottomBar(int theme, int divider, String btnText, Runnable onClick) {
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(16), dp(10), dp(16), dp(16));
        bottom.setBackgroundColor(ColorUtils.setAlphaComponent(ThemeHelper.getCardColor(this, theme), 220));

        View sep = new View(this);
        sep.setBackgroundColor(ColorUtils.setAlphaComponent(divider, 85));
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        sepLp.bottomMargin = dp(10);
        bottom.addView(sep, sepLp);

        Button btn = ThemedDialogHelper.createThemedButton(this, btnText, theme, true, false);
        btn.setMinimumHeight(dp(50));
        btn.setOnClickListener(v -> onClick.run());
        bottom.addView(btn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return bottom;
    }

    private TextView buildLinkText(String label, int color, @Nullable Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(ThemeHelper.formatBidiRtlText(label));
        tv.setTextColor(color);
        tv.setTextSize(ThemeHelper.spScaled(this, 13f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(8), dp(6), dp(8), dp(6));
        if (onClick != null) {
            tv.setClickable(true);
            tv.setFocusable(true);
            try {
                TypedArray ta = obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless});
                Drawable ripple = ta.getDrawable(0);
                ta.recycle();
                if (ripple != null) tv.setBackground(ripple);
            } catch (Throwable ignored) {
            }
            tv.setOnClickListener(v -> onClick.run());
            ThemeHelper.ensureMinTouchTarget(tv, 48);
        } else {
            tv.setClickable(false);
            tv.setFocusable(false);
        }
        return tv;
    }

    private void openUrlSafe(String url) {
        if (BuildConfig.KOSHER) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, getString(R.string.diagnostics_no_browser_copied), Toast.LENGTH_SHORT).show();
        }
    }

    private void launchCustomFontPicker() {
        try {
            startActivityForResult(AppearanceSettingsSectionHelper.buildFontPickerIntent(this), REQ_PICK_FONT);
        } catch (Throwable t) {
            Toast.makeText(this, getString(R.string.cutter_err_no_picker), Toast.LENGTH_SHORT).show();
        }
    }

    private void launchWallpaperPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, "בחר תמונת רקע"), REQ_PICK_WALLPAPER);
        } catch (Throwable t) {
            Toast.makeText(this, "לא נמצא בורר תמונות במכשיר", Toast.LENGTH_SHORT).show();
        }
    }

    private void savePickedCustomFont(Uri uri) {
        bgExecutor.execute(() -> {
            String imported = FontManager.copyAndValidateCustomFont(this, uri);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (imported != null) {
                    appearanceExpanded = true;
                    Toast.makeText(this, getString(R.string.settings_font_applied, imported), Toast.LENGTH_SHORT).show();
                    renderCurrentStage(false);
                } else {
                    Toast.makeText(this, getString(R.string.settings_font_invalid), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void savePickedWallpaper(Uri uri) {
        bgExecutor.execute(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is == null) return;
                    BitmapFactory.decodeStream(is, null, bounds);
                }
                int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
                int sample = 1;
                while (maxDim / sample > 1600) sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp;
                try (InputStream is2 = getContentResolver().openInputStream(uri)) {
                    if (is2 == null) return;
                    bmp = BitmapFactory.decodeStream(is2, null, opts);
                }
                if (bmp == null) return;
                File dest = new File(getFilesDir(), "home_wallpaper.jpg");
                try (FileOutputStream fos = new FileOutputStream(dest, false)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                }
                bmp.recycle();
                ThemeHelper.invalidateWallpaperCache();
                PrefsManager.setHomeWallpaperPath(this, dest.getAbsolutePath());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    appearanceExpanded = true;
                    renderCurrentStage(false);
                });
            } catch (Throwable t) {
                AppLogger.warn(this, "OnboardingWallpaper", "Failed saving wallpaper: " + t.getMessage());
            }
        });
    }

    private Drawable createSelectableRipple() {
        try {
            TypedArray ta = obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
            Drawable d = ta.getDrawable(0);
            ta.recycle();
            return d;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
