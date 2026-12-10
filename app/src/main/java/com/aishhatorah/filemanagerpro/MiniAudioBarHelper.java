package com.aishhatorah.filemanagerpro;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.graphics.ColorUtils;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import java.io.File;
import java.util.Locale;

/**
 * השורה החכמה הצפה של האודיו:
 * - צפה בשקיפות מלאה על הרקע הכללי ועל רשימות המסך ללא חיתוך שוליים
 * - מתאימה את צבעי הבועה דינאמית לעטיפת האודיו (כאשר קיימת)
 * - פס התקדמות בצורת גלים עדינים בזמן ניגון, ופס רציף בעצירה
 * - בהחלקה כלפי מעלה (או הקשה): הבועה מתרחבת באופן רציף ומלא על גבי כל החלון עד למסך המלא של נגן האודיו
 * - בהחלקה אופקית: עצירת הניגון והסתרת השורה
 */
public class MiniAudioBarHelper {

    private static final class BarVisualSnapshot {
        int barBgColor;
        int fullBgColor;
        int activeAccent;
        int activeTextPrimary;
        int activeTextSecondary;
        int playIconTint;
        String title = "";
        String timeText = "00:00 / 00:00";
        int progressPermille = 0;
        boolean playing = false;
        Bitmap art = null;
    }

    private static final class MorphSession {
        final FrameLayout contentRoot;
        final FrameLayout morphOverlayHost;
        final FrameLayout morphCard;
        final GradientDrawable morphCardBg;
        final LinearLayout miniCloneRow;
        final LinearLayout centerPreview;
        final float startL;
        final float startT;
        final float startW;
        final float startH;
        final float fullW;
        final float fullH;
        final int barBgColor;
        final int fullBgColor;
        final int accentColor;
        float progress = 0f;
        ValueAnimator animator = null;

        MorphSession(
                FrameLayout contentRoot,
                FrameLayout morphOverlayHost,
                FrameLayout morphCard,
                GradientDrawable morphCardBg,
                LinearLayout miniCloneRow,
                LinearLayout centerPreview,
                float startL,
                float startT,
                float startW,
                float startH,
                float fullW,
                float fullH,
                int barBgColor,
                int fullBgColor,
                int accentColor
        ) {
            this.contentRoot = contentRoot;
            this.morphOverlayHost = morphOverlayHost;
            this.morphCard = morphCard;
            this.morphCardBg = morphCardBg;
            this.miniCloneRow = miniCloneRow;
            this.centerPreview = centerPreview;
            this.startL = startL;
            this.startT = startT;
            this.startW = startW;
            this.startH = startH;
            this.fullW = fullW;
            this.fullH = fullH;
            this.barBgColor = barBgColor;
            this.fullBgColor = fullBgColor;
            this.accentColor = accentColor;
        }

        void applyProgress(float rawP) {
            float p = Math.max(0f, Math.min(1f, rawP));
            this.progress = p;

            float curL = lerp(startL, 0f, p);
            float curT = lerp(startT, 0f, p);
            float curW = lerp(startW, fullW, p);
            float curH = lerp(startH, fullH, p);

            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) morphCard.getLayoutParams();
            if (lp != null) {
                lp.leftMargin = Math.round(curL);
                lp.topMargin = Math.round(curT);
                lp.width = Math.max(1, Math.round(curW));
                lp.height = Math.max(1, Math.round(curH));
                morphCard.setLayoutParams(lp);
            }

            morphCardBg.setCornerRadius(28f * (1f - p));
            int strokeAlpha = Math.round(255f * Math.max(0f, 1f - p * 1.65f));
            morphCardBg.setStroke(2, ColorUtils.setAlphaComponent(accentColor, strokeAlpha));
            morphCardBg.setColor(ColorUtils.blendARGB(barBgColor, fullBgColor, Math.min(1f, p * 1.15f)));

            miniCloneRow.setAlpha(Math.max(0f, 1f - p * 2.25f));
            float centerAlpha = Math.max(0f, Math.min(1f, (p - 0.14f) / 0.56f));
            centerPreview.setAlpha(centerAlpha);
            float centerScale = 0.82f + 0.18f * centerAlpha;
            centerPreview.setScaleX(centerScale);
            centerPreview.setScaleY(centerScale);
        }
    }

    public static AudioPlayerManager.PlaybackListener attach(Activity activity, LinearLayout parentContainer) {
        return attachInternal(activity, parentContainer, null, false);
    }

    public static AudioPlayerManager.PlaybackListener attachOverlay(
            Activity activity, FrameLayout overlayHost, View scrollableContent) {
        return attachInternal(activity, overlayHost, scrollableContent, true);
    }

    private static AudioPlayerManager.PlaybackListener attachInternal(
            Activity activity, ViewGroup hostContainer, View scrollableContent, boolean asOverlay) {
        final Handler progressHandler = new Handler(Looper.getMainLooper());
        final BarVisualSnapshot snapshot = new BarVisualSnapshot();

        if (hostContainer != null) {
            hostContainer.setClipChildren(false);
            hostContainer.setClipToPadding(false);
        }

        final int basePadLeft = scrollableContent != null ? scrollableContent.getPaddingLeft() : 0;
        final int basePadTop = scrollableContent != null ? scrollableContent.getPaddingTop() : 0;
        final int basePadRight = scrollableContent != null ? scrollableContent.getPaddingRight() : 0;
        final int basePadBottom = scrollableContent != null ? scrollableContent.getPaddingBottom() : 0;
        if (scrollableContent instanceof ViewGroup) {
            ((ViewGroup) scrollableContent).setClipToPadding(false);
        }

        final LinearLayout barWrapper = new LinearLayout(activity);
        barWrapper.setOrientation(LinearLayout.VERTICAL);
        barWrapper.setBackgroundColor(Color.TRANSPARENT);
        barWrapper.setClipChildren(false);
        barWrapper.setClipToPadding(false);
        barWrapper.setPadding(dpToPx(activity, 10), dpToPx(activity, 4), dpToPx(activity, 10), dpToPx(activity, 10));
        barWrapper.setVisibility(View.GONE);

        final LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        bar.setPadding(24, 14, 24, 12);
        bar.setElevation(dpToPx(activity, 8));

        final ImageView ivArt = new ImageView(activity);
        ivArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(96, 96);
        artLp.rightMargin = 20;
        bar.addView(ivArt, artLp);

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setGravity(Gravity.RIGHT);

        final TextView tvTitle = new AppCompatTextView(activity) {
            @Override
            public boolean isFocused() {
                return true;
            }
        };
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        tvTitle.setMarqueeRepeatLimit(-1);
        tvTitle.setSelected(true);
        tvTitle.setTextSize(13.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvTitle);
        textCol.addView(tvTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final WavySeekBar songWavyBar = new WavySeekBar(activity);
        songWavyBar.setCompactStyle(true);
        songWavyBar.setThumbOnlyTouch(true);
        songWavyBar.setShowTickDots(false);
        songWavyBar.setMax(1000);
        songWavyBar.setProgress(0);
        songWavyBar.setPlaying(false);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(activity, 22));
        pbLp.topMargin = dpToPx(activity, 4);
        textCol.addView(songWavyBar, pbLp);

        final TextView tvTime = new TextView(activity);
        tvTime.setText("00:00 / 00:00");
        tvTime.setTextSize(10.5f);
        tvTime.setTypeface(Typeface.MONOSPACE);
        tvTime.setSingleLine(true);
        tvTime.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tvTime.setTextDirection(View.TEXT_DIRECTION_LTR);
        tvTime.setGravity(Gravity.LEFT);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeLp.topMargin = dpToPx(activity, 1);
        textCol.addView(tvTime, timeLp);

        final boolean[] userScrubbing = {false};
        songWavyBar.setOnSeekBarChangeListener(new WavySeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(WavySeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    AudioPlayerManager mgr = AudioPlayerManager.getInstance();
                    int dur = mgr.getDurationMs();
                    if (dur > 0) {
                        int newPos = (int) ((progress * (long) dur) / 1000L);
                        mgr.seekTo(newPos);
                        String formatted = formatClock(newPos) + " / " + formatClock(dur);
                        tvTime.setText(formatted);
                        snapshot.progressPermille = progress;
                        snapshot.timeText = formatted;
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(WavySeekBar seekBar) {
                userScrubbing[0] = true;
            }

            @Override
            public void onStopTrackingTouch(WavySeekBar seekBar) {
                userScrubbing[0] = false;
            }
        });

        bar.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final ImageButton btnPlayPause = new ImageButton(activity);
        btnPlayPause.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btnPlayPause.setPadding(22, 22, 22, 22);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(100, 100);
        playLp.leftMargin = 20;
        bar.addView(btnPlayPause, playLp);

        btnPlayPause.setOnClickListener(v -> AudioPlayerManager.getInstance().togglePlayPause(activity));

        final int touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        final int pullOpenThresholdPx = dpToPx(activity, 32);
        final float baseElevation = dpToPx(activity, 8);
        final MorphSession[] activeMorph = {null};
        final boolean[] morphCommitting = {false};
        final boolean[] dismissing = {false};
        final Runnable[] updateScrollPaddingRef = {null};
        final Bitmap[] cachedArtSrc = {null};
        final Bitmap[] cachedArtMini = {null};

        bar.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX = 0f;
            private float downRawY = 0f;
            private int swipeAxis = 0; // 0=none, 1=horizontal stop, 2=vertical pull-up morph
            private boolean hapticTriggered = false;
            private VelocityTracker velocityTracker = null;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (morphCommitting[0] || dismissing[0]) return true;
                boolean reduce = PrefsManager.isReduceAnimations(activity);

                if (velocityTracker == null) {
                    velocityTracker = VelocityTracker.obtain();
                }
                velocityTracker.addMovement(event);

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        swipeAxis = 0;
                        hapticTriggered = false;
                        v.animate().cancel();
                        cleanupMorphSession(activeMorph[0], bar, baseElevation);
                        activeMorph[0] = null;
                        if (!reduce) {
                            v.animate().scaleX(0.985f).scaleY(0.985f).setDuration(90L).start();
                        }
                        return true;

                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (swipeAxis == 0) {
                            if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.15f) {
                                swipeAxis = 1;
                                if (v.getParent() != null) {
                                    v.getParent().requestDisallowInterceptTouchEvent(true);
                                }
                            } else if (dy < -touchSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                                swipeAxis = 2;
                                if (v.getParent() != null) {
                                    v.getParent().requestDisallowInterceptTouchEvent(true);
                                }
                                if (!reduce) {
                                    v.animate().cancel();
                                    v.setScaleX(1f);
                                    v.setScaleY(1f);
                                    activeMorph[0] = startWindowMorphSession(activity, bar, snapshot);
                                }
                            }
                        }
                        if (swipeAxis == 1) {
                            v.setScaleX(1f);
                            v.setScaleY(1f);
                            v.setTranslationX(dx);
                            float alpha = Math.max(0.2f, 1f - (Math.abs(dx) / Math.max(1f, v.getWidth())));
                            v.setAlpha(alpha);
                        } else if (swipeAxis == 2) {
                            float rawUp = Math.max(0f, -dy);
                            if (activeMorph[0] != null) {
                                float fullSpanPx = Math.max(dpToPx(activity, 240), activeMorph[0].fullH * 0.44f);
                                float rawT = Math.min(1f, rawUp / Math.max(1f, fullSpanPx));
                                float expand = (float) Math.pow(rawT, 0.84f);
                                activeMorph[0].applyProgress(expand);
                            } else {
                                float travel = Math.min(dpToPx(activity, 64), rawUp * 0.6f);
                                v.setTranslationY(-travel);
                            }
                            if (!hapticTriggered && rawUp >= pullOpenThresholdPx) {
                                hapticTriggered = true;
                                try {
                                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                } catch (Throwable ignored) {
                                }
                            } else if (hapticTriggered && rawUp < pullOpenThresholdPx * 0.72f) {
                                hapticTriggered = false;
                            }
                        }
                        return true;
                    }

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        float yVel = 0f;
                        if (velocityTracker != null) {
                            velocityTracker.computeCurrentVelocity(1000);
                            yVel = velocityTracker.getYVelocity();
                            velocityTracker.recycle();
                            velocityTracker = null;
                        }

                        if (swipeAxis == 1) {
                            if (Math.abs(dx) > v.getWidth() * 0.24f) {
                                dismissing[0] = true;
                                v.animate().cancel();
                                barWrapper.animate().cancel();
                                progressHandler.removeCallbacksAndMessages(null);
                                final Runnable finishDismiss = () -> {
                                    if (activity.isFinishing() || activity.isDestroyed()) return;
                                    barWrapper.setVisibility(View.GONE);
                                    v.setVisibility(View.GONE);
                                    if (updateScrollPaddingRef[0] != null) {
                                        updateScrollPaddingRef[0].run();
                                    }
                                    resetBarTransform(v, baseElevation);
                                    AudioPlayerManager.getInstance().stopAndDismiss(activity);
                                    Toast.makeText(activity, activity.getString(R.string.mini_bar_stopped), Toast.LENGTH_SHORT).show();
                                };
                                if (reduce) {
                                    finishDismiss.run();
                                } else {
                                    float exitX = dx > 0 ? v.getWidth() * 1.15f : -v.getWidth() * 1.15f;
                                    v.animate()
                                            .translationX(exitX)
                                            .alpha(0f)
                                            .setInterpolator(new DecelerateInterpolator(1.2f))
                                            .setDuration(175)
                                            .withEndAction(finishDismiss)
                                            .start();
                                }
                            } else {
                                if (reduce) {
                                    resetBarTransform(v, baseElevation);
                                } else {
                                    v.animate()
                                            .translationX(0f)
                                            .scaleX(1f)
                                            .scaleY(1f)
                                            .alpha(1f)
                                            .setInterpolator(new OvershootInterpolator(1.1f))
                                            .setDuration(190)
                                            .start();
                                }
                            }
                        } else if (swipeAxis == 2) {
                            boolean fastUpFlick = yVel < -dpToPx(activity, 520);
                            boolean shouldOpen = event.getActionMasked() == MotionEvent.ACTION_UP
                                    && (dy < -pullOpenThresholdPx || fastUpFlick);
                            MorphSession session = activeMorph[0];
                            if (session != null) {
                                if (shouldOpen) {
                                    morphCommitting[0] = true;
                                    animateMorphCommit(activity, session, bar, baseElevation, () -> {
                                        activeMorph[0] = null;
                                        morphCommitting[0] = false;
                                    });
                                } else {
                                    animateMorphCancel(session, bar, baseElevation, () -> activeMorph[0] = null);
                                }
                            } else {
                                resetBarTransform(v, baseElevation);
                                if (shouldOpen) {
                                    openFullAudioViewer(activity, true, false);
                                }
                            }
                        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            v.animate().cancel();
                            if (reduce) {
                                resetBarTransform(v, baseElevation);
                                openFullAudioViewer(activity, true, false);
                            } else {
                                resetBarTransform(v, baseElevation);
                                MorphSession tapMorph = startWindowMorphSession(activity, bar, snapshot);
                                if (tapMorph != null) {
                                    morphCommitting[0] = true;
                                    activeMorph[0] = tapMorph;
                                    animateMorphCommit(activity, tapMorph, bar, baseElevation, () -> {
                                        activeMorph[0] = null;
                                        morphCommitting[0] = false;
                                    });
                                } else {
                                    openFullAudioViewer(activity, false, false);
                                }
                            }
                        } else {
                            if (activeMorph[0] != null) {
                                cleanupMorphSession(activeMorph[0], bar, baseElevation);
                                activeMorph[0] = null;
                            }
                            resetBarTransform(v, baseElevation);
                        }
                        swipeAxis = 0;
                        hapticTriggered = false;
                        return true;
                    }
                }
                return false;
            }
        });

        barWrapper.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (asOverlay) {
            FrameLayout.LayoutParams overlayLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            hostContainer.addView(barWrapper, overlayLp);
        } else {
            hostContainer.addView(barWrapper, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        final Runnable updateProgressOnly = new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed() || dismissing[0]) return;
                AudioPlayerManager mgr = AudioPlayerManager.getInstance();
                if (barWrapper.getVisibility() == View.VISIBLE && mgr.hasActiveSession()) {
                    songWavyBar.setAnimationsEnabled(!PrefsManager.isReduceAnimations(activity));
                    songWavyBar.setPlaying(mgr.isPlaying());
                    snapshot.playing = mgr.isPlaying();
                    if (!userScrubbing[0]) {
                        int dur = mgr.getDurationMs();
                        int pos = mgr.getCurrentPositionMs();
                        int permille = dur > 0 ? Math.min(1000, (int) ((pos * 1000L) / dur)) : 0;
                        songWavyBar.setProgress(permille);
                        String clock = formatClock(pos) + " / " + formatClock(dur);
                        tvTime.setText(clock);
                        snapshot.progressPermille = permille;
                        snapshot.timeText = clock;
                    }
                    progressHandler.postDelayed(this, 220);
                }
            }
        };

        final Runnable updateScrollPadding = () -> {
            if (scrollableContent == null) return;
            if (barWrapper.getVisibility() == View.VISIBLE) {
                int h = barWrapper.getHeight();
                if (h <= 0) {
                    h = dpToPx(activity, 94);
                }
                scrollableContent.setPadding(basePadLeft, basePadTop, basePadRight, basePadBottom + h);
            } else {
                scrollableContent.setPadding(basePadLeft, basePadTop, basePadRight, basePadBottom);
            }
        };
        updateScrollPaddingRef[0] = updateScrollPadding;

        final Runnable refreshUi = () -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                progressHandler.removeCallbacksAndMessages(null);
                return;
            }
            AudioPlayerManager mgr = AudioPlayerManager.getInstance();
            if (!mgr.hasActiveSession() || mgr.getCurrentFile() == null) {
                dismissing[0] = false;
                barWrapper.setVisibility(View.GONE);
                progressHandler.removeCallbacks(updateProgressOnly);
                updateScrollPadding.run();
                return;
            }
            if (dismissing[0]) {
                return;
            }
            boolean wasHidden = barWrapper.getVisibility() != View.VISIBLE;
            boolean reduce = PrefsManager.isReduceAnimations(activity);

            int theme = PrefsManager.getThemeMode(activity);
            int bgColor = ThemeHelper.getBgColor(activity, theme);
            int cardColor = ThemeHelper.getCardColor(activity, theme);
            int defaultAccent = ThemeHelper.getAccentColor(activity, theme);
            int defaultTextPrimary = ThemeHelper.getPrimaryTextColor(activity, theme);
            int defaultTextSecondary = ThemeHelper.getSecondaryTextColor(activity, theme);

            Bitmap art = mgr.getCurrentArtwork();
            AudioPaletteHelper.AudioAdaptivePalette pal = AudioPaletteHelper.computePalette(
                    activity, art, theme, cardColor, defaultTextPrimary, defaultTextSecondary, defaultAccent);

            boolean hasArt = art != null && !art.isRecycled();
            int barBgColor = hasArt ? pal.bg : cardColor;
            int fullBgColor = hasArt ? pal.bg : bgColor;
            int activeAccent = hasArt ? pal.accent : defaultAccent;
            int activeTextPrimary = hasArt ? pal.textPrimary : defaultTextPrimary;
            int activeTextSecondary = hasArt ? pal.textSecondary : defaultTextSecondary;
            int playIconTint = hasArt ? pal.playIconTint : ThemeHelper.getOnAccentTextColor(defaultAccent);

            snapshot.barBgColor = barBgColor;
            snapshot.fullBgColor = fullBgColor;
            snapshot.activeAccent = activeAccent;
            snapshot.activeTextPrimary = activeTextPrimary;
            snapshot.activeTextSecondary = activeTextSecondary;
            snapshot.playIconTint = playIconTint;
            snapshot.title = ThemeHelper.formatBidiRtlText(mgr.getCurrentDisplayTitle());
            snapshot.playing = mgr.isPlaying();
            snapshot.art = art;

            barWrapper.setBackgroundColor(Color.TRANSPARENT);

            GradientDrawable barBg = new GradientDrawable();
            barBg.setCornerRadius(28f);
            barBg.setColor(barBgColor);
            barBg.setStroke(2, activeAccent);
            bar.setBackground(barBg);
            if (activeMorph[0] == null && !morphCommitting[0]) {
                bar.setVisibility(View.VISIBLE);
                resetBarTransform(bar, baseElevation);
            }

            tvTitle.setText(snapshot.title);
            tvTitle.setTextColor(activeTextPrimary);

            int trackTint = ColorUtils.setAlphaComponent(activeTextSecondary, 75);
            songWavyBar.setAnimationsEnabled(!reduce);
            songWavyBar.setColors(activeAccent, trackTint, activeAccent);
            songWavyBar.setPlaying(mgr.isPlaying());
            int dur = mgr.getDurationMs();
            int pos = mgr.getCurrentPositionMs();
            int permille = dur > 0 ? Math.min(1000, (int) ((pos * 1000L) / dur)) : 0;
            String clock = formatClock(pos) + " / " + formatClock(dur);
            songWavyBar.setProgress(permille);
            tvTime.setText(clock);
            tvTime.setTextColor(activeAccent);
            snapshot.progressPermille = permille;
            snapshot.timeText = clock;

            ivArt.clearColorFilter();
            if (hasArt) {
                if (cachedArtSrc[0] != art || cachedArtMini[0] == null || cachedArtMini[0].isRecycled()) {
                    cachedArtSrc[0] = art;
                    cachedArtMini[0] = FileThumbnailLoader.createRoundedSquareBitmap(art, 128, 22f);
                }
                ivArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ivArt.setImageBitmap(cachedArtMini[0] != null ? cachedArtMini[0] : art);
            } else {
                cachedArtSrc[0] = null;
                cachedArtMini[0] = null;
                ivArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ivArt.setImageResource(R.drawable.ic_audio);
                ivArt.setColorFilter(activeAccent);
            }

            GradientDrawable playCircle = new GradientDrawable();
            playCircle.setShape(GradientDrawable.OVAL);
            playCircle.setColor(activeAccent);
            btnPlayPause.setBackground(playCircle);
            btnPlayPause.setImageResource(mgr.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
            btnPlayPause.setColorFilter(playIconTint);

            barWrapper.setVisibility(View.VISIBLE);
            if (wasHidden) {
                if (reduce) {
                    barWrapper.setTranslationY(0f);
                    barWrapper.setAlpha(1f);
                } else {
                    barWrapper.setTranslationY(dpToPx(activity, 28));
                    barWrapper.setAlpha(0f);
                    barWrapper.animate().translationY(0f).alpha(1f).setDuration(220).start();
                }
            }
            barWrapper.post(updateScrollPadding);
            progressHandler.removeCallbacks(updateProgressOnly);
            progressHandler.post(updateProgressOnly);
        };

        AudioPlayerManager.PlaybackListener listener = refreshUi::run;
        AudioPlayerManager.getInstance().addListener(listener);
        barWrapper.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                progressHandler.removeCallbacksAndMessages(null);
                AudioPlayerManager.getInstance().removeListener(listener);
                cleanupMorphSession(activeMorph[0], bar, baseElevation);
                activeMorph[0] = null;
            }
        });
        refreshUi.run();
        return listener;
    }

    private static MorphSession startWindowMorphSession(Activity activity, View bar, BarVisualSnapshot snap) {
        if (activity == null || bar == null || bar.getWidth() <= 0 || bar.getHeight() <= 0) return null;
        View rootView = activity.findViewById(android.R.id.content);
        if (!(rootView instanceof FrameLayout)) return null;
        FrameLayout contentRoot = (FrameLayout) rootView;
        int fullW = contentRoot.getWidth();
        int fullH = contentRoot.getHeight();
        if (fullW <= 0 || fullH <= 0) return null;

        int[] barLoc = new int[2];
        int[] rootLoc = new int[2];
        bar.getLocationInWindow(barLoc);
        contentRoot.getLocationInWindow(rootLoc);

        float startL = barLoc[0] - rootLoc[0];
        float startT = barLoc[1] - rootLoc[1];
        float startW = bar.getWidth();
        float startH = bar.getHeight();

        FrameLayout morphOverlayHost = new FrameLayout(activity);
        morphOverlayHost.setBackgroundColor(Color.TRANSPARENT);
        morphOverlayHost.setClipChildren(false);
        morphOverlayHost.setClipToPadding(false);
        morphOverlayHost.setElevation(dpToPx(activity, 24));
        morphOverlayHost.setClickable(true);

        FrameLayout morphCard = new FrameLayout(activity);
        GradientDrawable morphBg = new GradientDrawable();
        morphBg.setCornerRadius(28f);
        morphBg.setColor(snap.barBgColor);
        morphBg.setStroke(2, snap.activeAccent);
        morphCard.setBackground(morphBg);
        morphCard.setElevation(dpToPx(activity, 12));
        morphCard.setClipToOutline(true);

        // שכבת תצוגה מלאה במרכז שמופיעה בהדרגה תוך כדי ההתרחבות
        LinearLayout centerPreview = new LinearLayout(activity);
        centerPreview.setOrientation(LinearLayout.VERTICAL);
        centerPreview.setGravity(Gravity.CENTER);
        centerPreview.setAlpha(0f);
        centerPreview.setPadding(dpToPx(activity, 28), dpToPx(activity, 20), dpToPx(activity, 28), dpToPx(activity, 20));

        ImageView heroArt = new ImageView(activity);
        int heroPx = dpToPx(activity, 168);
        if (snap.art != null && !snap.art.isRecycled()) {
            heroArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
            heroArt.setImageBitmap(FileThumbnailLoader.createRoundedSquareBitmap(snap.art, 320, 28f));
        } else {
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dpToPx(activity, 28));
            badgeBg.setColor(ColorUtils.setAlphaComponent(snap.activeAccent, 38));
            badgeBg.setStroke(dpToPx(activity, 1.5f), ColorUtils.setAlphaComponent(snap.activeAccent, 110));
            heroArt.setBackground(badgeBg);
            heroArt.setPadding(dpToPx(activity, 44), dpToPx(activity, 44), dpToPx(activity, 44), dpToPx(activity, 44));
            heroArt.setImageResource(R.drawable.ic_audio);
            heroArt.setColorFilter(snap.activeAccent);
        }
        centerPreview.addView(heroArt, new LinearLayout.LayoutParams(heroPx, heroPx));

        TextView heroTitle = new TextView(activity);
        heroTitle.setText(snap.title);
        heroTitle.setTextColor(snap.activeTextPrimary);
        heroTitle.setTextSize(17f);
        heroTitle.setTypeface(Typeface.DEFAULT_BOLD);
        heroTitle.setGravity(Gravity.CENTER);
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(heroTitle);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        htLp.topMargin = dpToPx(activity, 18);
        centerPreview.addView(heroTitle, htLp);

        morphCard.addView(centerPreview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // שכבת השורה הקומפקטית המקבילה לבועה הדקה שדועכת תוך כדי ההתרחבות
        LinearLayout miniCloneRow = new LinearLayout(activity);
        miniCloneRow.setOrientation(LinearLayout.HORIZONTAL);
        miniCloneRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        miniCloneRow.setGravity(Gravity.CENTER_VERTICAL);
        miniCloneRow.setPadding(24, 14, 24, 12);

        ImageView cloneArt = new ImageView(activity);
        cloneArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (snap.art != null && !snap.art.isRecycled()) {
            cloneArt.setImageBitmap(FileThumbnailLoader.createRoundedSquareBitmap(snap.art, 128, 22f));
        } else {
            cloneArt.setImageResource(R.drawable.ic_audio);
            cloneArt.setColorFilter(snap.activeAccent);
        }
        LinearLayout.LayoutParams cArtLp = new LinearLayout.LayoutParams(96, 96);
        cArtLp.rightMargin = 20;
        miniCloneRow.addView(cloneArt, cArtLp);

        LinearLayout cloneTextCol = new LinearLayout(activity);
        cloneTextCol.setOrientation(LinearLayout.VERTICAL);
        cloneTextCol.setGravity(Gravity.RIGHT);

        TextView cloneTitle = new TextView(activity);
        cloneTitle.setText(snap.title);
        cloneTitle.setTextColor(snap.activeTextPrimary);
        cloneTitle.setTextSize(13.5f);
        cloneTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cloneTitle.setSingleLine(true);
        cloneTitle.setEllipsize(TextUtils.TruncateAt.END);
        ThemeHelper.applySmartRtlText(cloneTitle);
        cloneTextCol.addView(cloneTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        WavySeekBar cloneWave = new WavySeekBar(activity);
        cloneWave.setCompactStyle(true);
        cloneWave.setShowTickDots(false);
        cloneWave.setAnimationsEnabled(false);
        cloneWave.setColors(snap.activeAccent, ColorUtils.setAlphaComponent(snap.activeTextSecondary, 75), snap.activeAccent);
        cloneWave.setMax(1000);
        cloneWave.setProgress(snap.progressPermille);
        cloneWave.setPlaying(snap.playing);
        LinearLayout.LayoutParams cWaveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(activity, 22));
        cWaveLp.topMargin = dpToPx(activity, 4);
        cloneTextCol.addView(cloneWave, cWaveLp);

        TextView cloneTime = new TextView(activity);
        cloneTime.setText(snap.timeText);
        cloneTime.setTextColor(snap.activeAccent);
        cloneTime.setTextSize(10.5f);
        cloneTime.setTypeface(Typeface.MONOSPACE);
        cloneTime.setSingleLine(true);
        cloneTime.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        cloneTime.setTextDirection(View.TEXT_DIRECTION_LTR);
        cloneTime.setGravity(Gravity.LEFT);
        LinearLayout.LayoutParams cTimeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cTimeLp.topMargin = dpToPx(activity, 1);
        cloneTextCol.addView(cloneTime, cTimeLp);

        miniCloneRow.addView(cloneTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView clonePlay = new ImageView(activity);
        clonePlay.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        clonePlay.setPadding(22, 22, 22, 22);
        GradientDrawable playCircle = new GradientDrawable();
        playCircle.setShape(GradientDrawable.OVAL);
        playCircle.setColor(snap.activeAccent);
        clonePlay.setBackground(playCircle);
        clonePlay.setImageResource(snap.playing ? R.drawable.ic_pause : R.drawable.ic_play);
        clonePlay.setColorFilter(snap.playIconTint);
        LinearLayout.LayoutParams cPlayLp = new LinearLayout.LayoutParams(100, 100);
        cPlayLp.leftMargin = 20;
        miniCloneRow.addView(clonePlay, cPlayLp);

        morphCard.addView(miniCloneRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(startH), Gravity.TOP));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                Math.round(startW), Math.round(startH), Gravity.TOP | Gravity.LEFT);
        cardLp.leftMargin = Math.round(startL);
        cardLp.topMargin = Math.round(startT);
        morphOverlayHost.addView(morphCard, cardLp);

        contentRoot.addView(morphOverlayHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bar.setVisibility(View.INVISIBLE);

        return new MorphSession(
                contentRoot, morphOverlayHost, morphCard, morphBg,
                miniCloneRow, centerPreview,
                startL, startT, startW, startH, fullW, fullH,
                snap.barBgColor, snap.fullBgColor, snap.activeAccent
        );
    }

    private static void animateMorphCommit(
            Activity activity,
            MorphSession session,
            View bar,
            float baseElevation,
            Runnable onCleared
    ) {
        if (session.animator != null) session.animator.cancel();
        float from = session.progress;
        long duration = Math.max(110L, Math.round(220f * (1f - from * 0.55f)));
        ValueAnimator anim = ValueAnimator.ofFloat(from, 1f);
        session.animator = anim;
        anim.setDuration(duration);
        anim.setInterpolator(new FastOutSlowInInterpolator());
        anim.addUpdateListener(a -> session.applyProgress((Float) a.getAnimatedValue()));
        anim.addListener(new AnimatorListenerAdapter() {
            boolean done = false;

            @Override
            public void onAnimationEnd(Animator animation) {
                if (done) return;
                done = true;
                openFullAudioViewer(activity, false, true);
                bar.postDelayed(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        cleanupMorphSession(session, bar, baseElevation);
                        if (onCleared != null) onCleared.run();
                        return;
                    }
                    session.morphOverlayHost.animate()
                            .alpha(0f)
                            .setDuration(110L)
                            .withEndAction(() -> {
                                cleanupMorphSession(session, bar, baseElevation);
                                if (onCleared != null) onCleared.run();
                            })
                            .start();
                }, 460L);
            }
        });
        anim.start();
    }

    private static void animateMorphCancel(
            MorphSession session,
            View bar,
            float baseElevation,
            Runnable onCleared
    ) {
        if (session.animator != null) session.animator.cancel();
        ValueAnimator anim = ValueAnimator.ofFloat(session.progress, 0f);
        session.animator = anim;
        anim.setDuration(200L);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> session.applyProgress((Float) a.getAnimatedValue()));
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                cleanupMorphSession(session, bar, baseElevation);
                if (onCleared != null) onCleared.run();
            }
        });
        anim.start();
    }

    private static void cleanupMorphSession(MorphSession session, View bar, float baseElevation) {
        if (session != null) {
            if (session.animator != null) {
                session.animator.cancel();
                session.animator = null;
            }
            try {
                if (session.morphOverlayHost.getParent() == session.contentRoot) {
                    session.contentRoot.removeView(session.morphOverlayHost);
                }
            } catch (Throwable ignored) {
            }
        }
        if (bar != null) {
            bar.setVisibility(View.VISIBLE);
            resetBarTransform(bar, baseElevation);
        }
    }

    private static void openFullAudioViewer(Activity activity, boolean reduceAnimations, boolean morphedFullscreen) {
        File activeSong = AudioPlayerManager.getInstance().getCurrentFile();
        if (activeSong != null && activeSong.exists()) {
            Intent i = new Intent(activity, BuiltInViewerActivity.class);
            i.putExtra(BuiltInViewerActivity.EXTRA_FILE_PATH, activeSong.getAbsolutePath());
            i.putExtra(BuiltInViewerActivity.EXTRA_FROM_MINI_AUDIO_BAR, true);
            activity.startActivity(i);
            if (reduceAnimations) {
                activity.overridePendingTransition(0, 0);
            } else if (morphedFullscreen) {
                activity.overridePendingTransition(R.anim.fade_in_smooth, R.anim.hold_stay);
            } else {
                activity.overridePendingTransition(R.anim.slide_in_bottom, R.anim.hold_stay);
            }
        }
    }

    private static void resetBarTransform(View v, float baseElevation) {
        if (v == null) return;
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setAlpha(1f);
        v.setElevation(baseElevation);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static String formatClock(int ms) {
        return MediaTrimPlanner.formatPlaybackTime(ms);
    }

    private static int dpToPx(Activity activity, float dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }
}
