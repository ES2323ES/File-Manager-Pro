package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * סרגל בחירת טווח אחיד ומודרני לחותך האודיו וחותך הווידאו:
 * - מציג רצועת תמונות ממוזערות (Filmstrip) בווידאו או גל שמע אמיתי (Waveform) באודיו
 * - החשכת אזורים שמחוץ לטווח הנבחר, מסגרת דגש לטווח הנבחר וראש השמעה (Playhead) חי
 * - ידיות בולטות ונוחות עם אזור מגע נדיב ומשוב מישוש (Haptic)
 */
public class RangeWaveformTrimView extends View {

    public interface OnRangeChangedListener {
        void onRangeChanged(long startMs, long endMs, boolean movingStart);
    }

    private long durationMs = 1000L;
    private long startMs = 0L;
    private long endMs = 1000L;
    private long playheadMs = -1L;
    private long minSpanMs = 500L;

    private int accentColor = Color.parseColor("#3B82F6");
    private int trackBgColor = Color.parseColor("#1E293B");
    private int waveInactiveColor = Color.parseColor("#64748B");

    private OnRangeChangedListener listener;

    private final List<Bitmap> filmstrip = new ArrayList<>();
    private boolean filmstripMode = false;
    private float[] waveformAmplitudes = null;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outsideDimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playheadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private final Path clipPath = new Path();
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();
    private final RectF tempRect = new RectF();

    private int activeThumb = 0; // 0 none, 1 start, 2 end

    public RangeWaveformTrimView(Context context) {
        super(context);
        // פס זמן ונגנים תמיד משמאל לימין לפי AGENTS.md
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        trackPaint.setColor(trackBgColor);

        wavePaint.setColor(waveInactiveColor);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);

        waveActivePaint.setColor(accentColor);
        waveActivePaint.setStrokeCap(Paint.Cap.ROUND);

        activePaint.setColor(ColorUtils.setAlphaComponent(accentColor, 65));

        activeBorderPaint.setStyle(Paint.Style.STROKE);
        activeBorderPaint.setColor(accentColor);

        outsideDimPaint.setColor(Color.argb(145, 7, 11, 22));

        handlePaint.setColor(accentColor);
        handleShadowPaint.setColor(Color.argb(90, 0, 0, 0));

        gripPaint.setColor(Color.WHITE);
        gripPaint.setStrokeCap(Paint.Cap.ROUND);

        playheadPaint.setColor(Color.WHITE);
        playheadPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setAccentColor(int color) {
        this.accentColor = color;
        activePaint.setColor(ColorUtils.setAlphaComponent(color, filmstripMode ? 35 : 65));
        activeBorderPaint.setColor(color);
        handlePaint.setColor(color);
        waveActivePaint.setColor(color);
        boolean lightAccent = ColorUtils.calculateLuminance(color) > 0.6;
        gripPaint.setColor(lightAccent ? Color.parseColor("#0F172A") : Color.WHITE);
        invalidate();
    }

    public void setTrackSurfaceColors(int bgColor, int waveMutedColor) {
        this.trackBgColor = bgColor;
        this.waveInactiveColor = waveMutedColor;
        trackPaint.setColor(bgColor);
        wavePaint.setColor(waveMutedColor);
        invalidate();
    }

    public void setFilmstripMode(boolean filmstripMode) {
        this.filmstripMode = filmstripMode;
        activePaint.setColor(ColorUtils.setAlphaComponent(accentColor, filmstripMode ? 30 : 65));
        requestLayout();
        invalidate();
    }

    public void setFilmstripThumbnails(List<Bitmap> thumbnails) {
        filmstrip.clear();
        if (thumbnails != null) {
            for (Bitmap bmp : thumbnails) {
                if (bmp != null && !bmp.isRecycled()) {
                    filmstrip.add(bmp);
                }
            }
        }
        if (!filmstrip.isEmpty()) {
            this.filmstripMode = true;
            activePaint.setColor(ColorUtils.setAlphaComponent(accentColor, 30));
        }
        invalidate();
    }

    public List<Bitmap> getFilmstripThumbnails() {
        return Collections.unmodifiableList(filmstrip);
    }

    public void setWaveformAmplitudes(float[] amplitudes) {
        this.waveformAmplitudes = amplitudes;
        invalidate();
    }

    public void setPlayheadMs(long posMs) {
        if (this.playheadMs == posMs) return;
        this.playheadMs = posMs;
        invalidate();
    }

    public void setOnRangeChangedListener(OnRangeChangedListener listener) {
        this.listener = listener;
    }

    public void setDurationAndRange(long durationMs, long startMs, long endMs) {
        this.durationMs = Math.max(100L, durationMs);
        MediaTrimPlanner.TrimRange clamped = MediaTrimPlanner.clampRange(
                this.durationMs, startMs, endMs, minSpanMs);
        this.startMs = clamped.startMs;
        this.endMs = clamped.endMs;
        if (this.playheadMs >= 0L && (this.playheadMs < this.startMs || this.playheadMs > this.endMs)) {
            this.playheadMs = this.startMs;
        }
        invalidate();
    }

    public long getStartMs() {
        return startMs;
    }

    public long getEndMs() {
        return endMs;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float d = Math.max(1f, getResources().getDisplayMetrics().density);
        int baseDp = filmstripMode ? 76 : 70;
        int desiredH = Math.round(baseDp * d);
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec),
                resolveSize(desiredH, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = Math.max(1f, getResources().getDisplayMetrics().density);
        float padH = 18f * d;
        float w = getWidth() - padH * 2f;
        float h = getHeight();
        if (w <= 20f) return;

        float top = h * 0.14f;
        float bottom = h * 0.86f;
        float trackH = Math.max(10f, bottom - top);
        float cornerR = 14f * d;

        tempRect.set(padH, top, padH + w, bottom);
        canvas.drawRoundRect(tempRect, cornerR, cornerR, trackPaint);

        float xStart = padH + (startMs * 1f / durationMs) * w;
        float xEnd = padH + (endMs * 1f / durationMs) * w;

        // תוכן ציר הזמן: Filmstrip לווידאו או Waveform לאודיו בתוך חיתוך פינות מעוגל
        canvas.save();
        clipPath.reset();
        clipPath.addRoundRect(tempRect, cornerR, cornerR, Path.Direction.CW);
        canvas.clipPath(clipPath);

        if (filmstripMode && !filmstrip.isEmpty()) {
            int count = filmstrip.size();
            float tileW = w / count;
            for (int i = 0; i < count; i++) {
                Bitmap bmp = filmstrip.get(i);
                if (bmp == null || bmp.isRecycled()) continue;
                float left = padH + i * tileW;
                dstRect.set(left, top, left + tileW + 1f, bottom);
                srcRect.set(0, 0, bmp.getWidth(), bmp.getHeight());
                canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint);
            }
        } else {
            float[] bars = waveformAmplitudes;
            int barCount = (bars != null && bars.length > 0) ? bars.length : 52;
            float barStep = w / barCount;
            float barStroke = Math.max(2f, Math.min(barStep * 0.55f, 3.6f * d));
            wavePaint.setStrokeWidth(barStroke);
            waveActivePaint.setStrokeWidth(barStroke);
            float centerY = (top + bottom) * 0.5f;
            float maxAmp = trackH * 0.40f;
            for (int i = 0; i < barCount; i++) {
                float norm = (bars != null && i < bars.length)
                        ? Math.max(0.14f, Math.min(1.0f, bars[i]))
                        : (0.22f + 0.78f * (float) Math.abs(Math.sin(i * 0.58f + 0.35f)));
                float x = padH + i * barStep + barStep * 0.5f;
                boolean inside = x >= xStart && x <= xEnd;
                Paint p = inside ? waveActivePaint : wavePaint;
                canvas.drawLine(x, centerY - norm * maxAmp, x, centerY + norm * maxAmp, p);
            }
        }

        // החשכת הקטעים שמחוץ לבחירה
        if (xStart > padH) {
            canvas.drawRect(padH, top, xStart, bottom, outsideDimPaint);
        }
        if (xEnd < padH + w) {
            canvas.drawRect(xEnd, top, padH + w, bottom, outsideDimPaint);
        }

        // מילוי עדין בטווח הנבחר
        canvas.drawRect(xStart, top, xEnd, bottom, activePaint);
        canvas.restore();

        // מסגרת בהירה מסביב לטווח הנבחר
        activeBorderPaint.setStrokeWidth(Math.max(2f, 2.4f * d));
        float halfStroke = activeBorderPaint.getStrokeWidth() * 0.5f;
        tempRect.set(xStart, top + halfStroke, xEnd, bottom - halfStroke);
        canvas.drawRect(tempRect, activeBorderPaint);

        // קו ראש השמעה (Playhead)
        if (playheadMs >= 0L && durationMs > 0L) {
            long clampedPlay = Math.max(0L, Math.min(durationMs, playheadMs));
            float xPlay = padH + (clampedPlay * 1f / durationMs) * w;
            playheadPaint.setStrokeWidth(Math.max(2f, 2.4f * d));
            canvas.drawLine(xPlay, top - 3f * d, xPlay, bottom + 3f * d, playheadPaint);
        }

        drawThumb(canvas, xStart, top, bottom, d);
        drawThumb(canvas, xEnd, top, bottom, d);
    }

    private void drawThumb(Canvas canvas, float cx, float top, float bottom, float d) {
        float hw = 8.5f * d;
        float ext = 4f * d;
        tempRect.set(cx - hw, top - ext + 1.5f * d, cx + hw, bottom + ext + 1.5f * d);
        canvas.drawRoundRect(tempRect, 10f * d, 10f * d, handleShadowPaint);

        tempRect.set(cx - hw, top - ext, cx + hw, bottom + ext);
        canvas.drawRoundRect(tempRect, 10f * d, 10f * d, handlePaint);

        gripPaint.setStrokeWidth(Math.max(2f, 2.5f * d));
        float midY = (top + bottom) * 0.5f;
        float gripHalf = Math.min(11f * d, (bottom - top) * 0.25f);
        canvas.drawLine(cx, midY - gripHalf, cx, midY + gripHalf, gripPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || durationMs <= 0) return false;
        float d = Math.max(1f, getResources().getDisplayMetrics().density);
        float padH = 18f * d;
        float w = getWidth() - padH * 2f;
        if (w <= 20f) return false;

        float x = event.getX();
        float xStart = padH + (startMs * 1f / durationMs) * w;
        float xEnd = padH + (endMs * 1f / durationMs) * w;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float distStart = Math.abs(x - xStart);
                float distEnd = Math.abs(x - xEnd);
                activeThumb = (distStart <= distEnd) ? 1 : 2;
                try {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } catch (Throwable ignored) {
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                float frac = Math.max(0f, Math.min(1f, (x - padH) / w));
                long targetMs = Math.round(frac * durationMs);
                if (activeThumb == 1) {
                    MediaTrimPlanner.TrimRange r = MediaTrimPlanner.clampRange(
                            durationMs, targetMs, endMs, minSpanMs);
                    startMs = r.startMs;
                } else if (activeThumb == 2) {
                    MediaTrimPlanner.TrimRange r = MediaTrimPlanner.clampRange(
                            durationMs, startMs, targetMs, minSpanMs);
                    endMs = r.endMs;
                }
                invalidate();
                if (listener != null) {
                    listener.onRangeChanged(startMs, endMs, activeThumb == 1);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activeThumb = 0;
                return true;
        }
        return super.onTouchEvent(event);
    }
}
