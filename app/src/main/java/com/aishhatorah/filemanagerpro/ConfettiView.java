package com.aishhatorah.filemanagerpro;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * תצוגת קונפטי צבעונית וחלקה בהאצת חומרה המציירת התפרצות קונפטי מאחורי מסך "ברוך הבא".
 */
public class ConfettiView extends View {

    private static final class Particle {
        float x;
        float y;
        float vx;
        float vy;
        float sizeW;
        float sizeH;
        float angle;
        float angularSpeed;
        float flutterPhase;
        float flutterSpeed;
        int color;
        int shape; // 0 = rounded rect ribbon, 1 = circle, 2 = diamond
        float baseAlpha;
    }

    private final List<Particle> particles = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tempRect = new RectF();
    private final Path diamondPath = new Path();
    private final Random random = new Random();
    private ValueAnimator ticker;
    private long lastTickMs = 0L;
    private long burstStartMs = 0L;
    private boolean pendingStart = false;
    private int[] palette = new int[]{
            Color.parseColor("#2563EB"),
            Color.parseColor("#10B981"),
            Color.parseColor("#F59E0B"),
            Color.parseColor("#EC4899"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#06B6D4")
    };

    public ConfettiView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.FILL);
    }

    public void setAccentPalette(int accent) {
        palette = new int[]{
                accent,
                ColorUtils.blendARGB(accent, Color.WHITE, 0.28f),
                Color.parseColor("#10B981"),
                Color.parseColor("#F59E0B"),
                Color.parseColor("#EC4899"),
                Color.parseColor("#38BDF8"),
                Color.parseColor("#A855F7")
        };
    }

    public void startBurst() {
        if (PrefsManager.isReduceAnimations(getContext())) {
            particles.clear();
            invalidate();
            return;
        }
        if (getWidth() <= 0 || getHeight() <= 0) {
            pendingStart = true;
            return;
        }
        pendingStart = false;
        spawnParticles(getWidth(), getHeight());
        startTicker();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (pendingStart && w > 0 && h > 0) {
            pendingStart = false;
            spawnParticles(w, h);
            startTicker();
        }
    }

    private void spawnParticles(int w, int h) {
        particles.clear();
        float d = getResources().getDisplayMetrics().density;
        float cx = w * 0.5f;
        float cy = h * 0.44f;
        int count = 120;
        for (int i = 0; i < count; i++) {
            Particle p = new Particle();
            p.x = cx + (random.nextFloat() - 0.5f) * w * 0.16f;
            p.y = cy + (random.nextFloat() - 0.5f) * h * 0.08f;
            double theta = -Math.PI + random.nextDouble() * Math.PI * 1.45 - Math.PI * 0.22;
            float speed = (280f + random.nextFloat() * 680f) * d;
            p.vx = (float) (Math.cos(theta) * speed);
            p.vy = (float) (Math.sin(theta) * speed) - (180f * d);
            p.sizeW = (5.5f + random.nextFloat() * 7.5f) * d;
            p.sizeH = (3.5f + random.nextFloat() * 4.5f) * d;
            p.angle = random.nextFloat() * 360f;
            p.angularSpeed = (random.nextFloat() - 0.5f) * 340f;
            p.flutterPhase = random.nextFloat() * 6.28f;
            p.flutterSpeed = 4f + random.nextFloat() * 5f;
            p.color = palette[i % palette.length];
            p.shape = i % 3;
            p.baseAlpha = 0.85f + random.nextFloat() * 0.15f;
            particles.add(p);
        }
    }

    private void startTicker() {
        stopTicker();
        burstStartMs = android.os.SystemClock.uptimeMillis();
        lastTickMs = burstStartMs;
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(3600L);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(anim -> {
            long now = android.os.SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, Math.max(0.001f, (now - lastTickMs) / 1000f));
            lastTickMs = now;
            stepPhysics(dt, (now - burstStartMs) / 3600f);
            invalidate();
        });
        ticker.start();
    }

    private void stepPhysics(float dt, float lifeProgress) {
        float d = getResources().getDisplayMetrics().density;
        float gravity = 820f * d;
        float drag = (float) Math.pow(0.45, dt);
        for (Particle p : particles) {
            p.vx *= drag;
            p.vy = p.vy * 0.992f + gravity * dt;
            p.flutterPhase += p.flutterSpeed * dt;
            p.x += (p.vx + (float) Math.sin(p.flutterPhase) * 32f * d) * dt;
            p.y += p.vy * dt;
            p.angle += p.angularSpeed * dt;
            if (lifeProgress > 0.72f) {
                float fade = 1f - ((lifeProgress - 0.72f) / 0.28f);
                p.baseAlpha = Math.max(0f, fade);
            }
        }
    }

    public void stopTicker() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopTicker();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (particles.isEmpty()) return;
        for (Particle p : particles) {
            if (p.baseAlpha <= 0.01f) continue;
            paint.setColor(p.color);
            paint.setAlpha(Math.min(255, Math.round(p.baseAlpha * 255f)));

            canvas.save();
            canvas.translate(p.x, p.y);
            canvas.rotate(p.angle);
            float scaleY = 0.45f + 0.55f * Math.abs((float) Math.cos(p.flutterPhase));
            canvas.scale(1f, scaleY);

            if (p.shape == 1) {
                canvas.drawCircle(0f, 0f, p.sizeH * 0.7f, paint);
            } else if (p.shape == 2) {
                float hw = p.sizeW * 0.55f;
                float hh = p.sizeW * 0.55f;
                diamondPath.reset();
                diamondPath.moveTo(0f, -hh);
                diamondPath.lineTo(hw, 0f);
                diamondPath.lineTo(0f, hh);
                diamondPath.lineTo(-hw, 0f);
                diamondPath.close();
                canvas.drawPath(diamondPath, paint);
            } else {
                tempRect.set(-p.sizeW * 0.5f, -p.sizeH * 0.5f, p.sizeW * 0.5f, p.sizeH * 0.5f);
                canvas.drawRoundRect(tempRect, p.sizeH * 0.3f, p.sizeH * 0.3f, paint);
            }
            canvas.restore();
        }
    }
}
