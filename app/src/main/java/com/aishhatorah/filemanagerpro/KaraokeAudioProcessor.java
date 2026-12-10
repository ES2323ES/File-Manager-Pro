package com.aishhatorah.filemanagerpro;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;

/**
 * מעבד שמע בזמן אמת למצב קריוקי (הסרת קול הזמר):
 * משמר קצב ונמוכים (תופים ובאס מתחת לכ-175 הרץ) ומבטל את ערוץ השירה המרכזי (Mid-Side)
 * בעוד הכלים המפוזרים בסטריאו נשארים צלולים. תומך ב-PCM 16-bit וב-PCM Float.
 */
@OptIn(markerClass = UnstableApi.class)
public class KaraokeAudioProcessor extends BaseAudioProcessor {

    public static final float BASS_CUTOFF_HZ = 175.0f;
    public static final float SIDE_WIDTH_GAIN = 1.25f;

    public static final class FilterState {
        public float lowpassCenter = 0f;

        public void reset() {
            lowpassCenter = 0f;
        }
    }

    private final FilterState filterState = new FilterState();
    private volatile boolean karaokeEnabled = false;
    private volatile boolean lastConfiguredMono = false;
    private int configuredSampleRate = 44100;
    private int configuredChannelCount = 0;
    private int configuredEncoding = C.ENCODING_INVALID;

    public void setKaraokeEnabled(boolean enabled) {
        this.karaokeEnabled = enabled;
    }

    public boolean isKaraokeEnabled() {
        return karaokeEnabled;
    }

    public boolean isCurrentTrackMono() {
        return lastConfiguredMono;
    }

    @NonNull
    @Override
    protected AudioFormat onConfigure(@NonNull AudioFormat inputAudioFormat)
            throws UnhandledAudioFormatException {
        configuredSampleRate = inputAudioFormat.sampleRate > 0 ? inputAudioFormat.sampleRate : 44100;
        configuredChannelCount = inputAudioFormat.channelCount;
        configuredEncoding = inputAudioFormat.encoding;
        lastConfiguredMono = (configuredChannelCount == 1);
        filterState.reset();

        if (configuredChannelCount != 2) {
            return AudioFormat.NOT_SET;
        }
        if (configuredEncoding != C.ENCODING_PCM_16BIT
                && configuredEncoding != C.ENCODING_PCM_FLOAT) {
            return AudioFormat.NOT_SET;
        }
        return inputAudioFormat;
    }

    @Override
    public void queueInput(@NonNull ByteBuffer inputBuffer) {
        int remaining = inputBuffer.remaining();
        if (remaining <= 0) {
            return;
        }
        ByteBuffer out = replaceOutputBuffer(remaining);
        out.order(inputBuffer.order());

        if (!karaokeEnabled || configuredChannelCount != 2) {
            out.put(inputBuffer);
            out.flip();
            return;
        }

        if (configuredEncoding == C.ENCODING_PCM_16BIT) {
            processPcm16(inputBuffer, out, configuredSampleRate, filterState);
        } else if (configuredEncoding == C.ENCODING_PCM_FLOAT) {
            processPcmFloat(inputBuffer, out, configuredSampleRate, filterState);
        } else {
            out.put(inputBuffer);
        }
        out.flip();
    }

    @Override
    protected void onFlush(@NonNull StreamMetadata streamMetadata) {
        filterState.reset();
    }

    @Override
    protected void onReset() {
        filterState.reset();
        configuredChannelCount = 0;
        configuredEncoding = C.ENCODING_INVALID;
        lastConfiguredMono = false;
    }

    public static float computeLowpassAlpha(int sampleRate) {
        int sr = Math.max(8000, sampleRate);
        return (float) (1.0 - Math.exp((-2.0 * Math.PI * BASS_CUTOFF_HZ) / sr));
    }

    public static void processPcm16(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        float alpha = computeLowpassAlpha(sampleRate);
        float lp = state.lowpassCenter;
        int frames = in.remaining() / 4; // 2 channels * 2 bytes
        for (int i = 0; i < frames; i++) {
            float l = in.getShort() / 32768.0f;
            float r = in.getShort() / 32768.0f;
            float center = 0.5f * (l + r);
            float side = 0.5f * (l - r);
            lp += alpha * (center - lp);
            float stereoSide = side * SIDE_WIDTH_GAIN;
            float outL = clampUnit(lp + stereoSide);
            float outR = clampUnit(lp - stereoSide);
            out.putShort((short) Math.round(outL * 32767.0f));
            out.putShort((short) Math.round(outR * 32767.0f));
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
        state.lowpassCenter = lp;
    }

    public static void processPcmFloat(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        float alpha = computeLowpassAlpha(sampleRate);
        float lp = state.lowpassCenter;
        int frames = in.remaining() / 8; // 2 channels * 4 bytes
        for (int i = 0; i < frames; i++) {
            float l = in.getFloat();
            float r = in.getFloat();
            float center = 0.5f * (l + r);
            float side = 0.5f * (l - r);
            lp += alpha * (center - lp);
            float stereoSide = side * SIDE_WIDTH_GAIN;
            out.putFloat(clampUnit(lp + stereoSide));
            out.putFloat(clampUnit(lp - stereoSide));
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
        state.lowpassCenter = lp;
    }

    private static float clampUnit(float v) {
        if (v > 1.0f) return 1.0f;
        if (v < -1.0f) return -1.0f;
        return v;
    }
}
