package com.aishhatorah.filemanagerpro;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * מעבד שמע מתקדם בזמן אמת למצב קריוקי (בידוד אינסטרומנטלי מלא והעלמת קול הזמר):
 * - מסנן מעביר-נמוכים Butterworth מסדר רביעי (24dB/oct) ב-95Hz לשימור באס ותופים וביטול עמוק (-75dB) של ערוץ השירה המרכזי
 * - התאמת איזון L/R דינמית להשתקת שירה שמוטה מעט לימין או לשמאל
 * - שער דינמי לערוץ הצדדי בתדרי השירה (210Hz-4kHz) להעלמת הד/ריוורב הסטריאופוני של הזמר מבלי לפגוע בכלים
 * - פלט תואם-מונו (ללא היפוך פאזה מבטל) לשמירה על עוצמת המוזיקה גם ברמקול יחיד של טלפון
 * - תמיכה בערוצי סטריאו ומונו ובפורמטי PCM 16/24/32-bit ו-Float
 */
@OptIn(markerClass = UnstableApi.class)
public class KaraokeAudioProcessor extends BaseAudioProcessor {

    public static final float BASS_CUTOFF_HZ = 95.0f;
    public static final float OUTPUT_MAKEUP_GAIN = 1.65f;

    private static final float BUTTER_Q1 = 0.5411961f;
    private static final float BUTTER_Q2 = 1.3065630f;
    private static final float VOCAL_HP_HZ = 210.0f;
    private static final float VOCAL_LP_HZ = 4000.0f;
    private static final float BAL_HP_HZ = 250.0f;
    private static final float BAL_LP_HZ = 3500.0f;
    private static final float ALLPASS_HZ = 1800.0f;

    public static final class Biquad {
        float b0, b1, b2, a1, a2;
        float x1, x2, y1, y2;

        void reset() {
            x1 = 0f;
            x2 = 0f;
            y1 = 0f;
            y2 = 0f;
        }

        void setLowpass(int sampleRate, float fc, float q) {
            double safeFc = Math.min(fc, sampleRate * 0.45);
            double w0 = 2.0 * Math.PI * safeFc / sampleRate;
            double cw = Math.cos(w0);
            double alpha = Math.sin(w0) / (2.0 * q);
            double a0 = 1.0 + alpha;
            b0 = (float) ((1.0 - cw) / (2.0 * a0));
            b1 = (float) ((1.0 - cw) / a0);
            b2 = b0;
            a1 = (float) ((-2.0 * cw) / a0);
            a2 = (float) ((1.0 - alpha) / a0);
        }

        void setHighpass(int sampleRate, float fc, float q) {
            double safeFc = Math.min(fc, sampleRate * 0.45);
            double w0 = 2.0 * Math.PI * safeFc / sampleRate;
            double cw = Math.cos(w0);
            double alpha = Math.sin(w0) / (2.0 * q);
            double a0 = 1.0 + alpha;
            b0 = (float) ((1.0 + cw) / (2.0 * a0));
            b1 = (float) (-(1.0 + cw) / a0);
            b2 = b0;
            a1 = (float) ((-2.0 * cw) / a0);
            a2 = (float) ((1.0 - alpha) / a0);
        }

        void setPeakingEq(int sampleRate, float fc, float q, float gainDb) {
            double safeFc = Math.min(fc, sampleRate * 0.45);
            double bigA = Math.pow(10.0, gainDb / 40.0);
            double w0 = 2.0 * Math.PI * safeFc / sampleRate;
            double cw = Math.cos(w0);
            double alpha = Math.sin(w0) / (2.0 * q);
            double a0 = 1.0 + alpha / bigA;
            b0 = (float) ((1.0 + alpha * bigA) / a0);
            b1 = (float) ((-2.0 * cw) / a0);
            b2 = (float) ((1.0 - alpha * bigA) / a0);
            a1 = (float) ((-2.0 * cw) / a0);
            a2 = (float) ((1.0 - alpha / bigA) / a0);
        }

        float step(float x) {
            float y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }
    }

    public static final class FilterState {
        final Biquad centerLp1 = new Biquad();
        final Biquad centerLp2 = new Biquad();
        final Biquad midHp = new Biquad();
        final Biquad midLp = new Biquad();
        final Biquad sideHp = new Biquad();
        final Biquad sideLp = new Biquad();
        final Biquad lBalHp = new Biquad();
        final Biquad lBalLp = new Biquad();
        final Biquad rBalHp = new Biquad();
        final Biquad rBalLp = new Biquad();
        final Biquad monoNotch1 = new Biquad();
        final Biquad monoNotch2 = new Biquad();

        int preparedSampleRate = 0;
        float apA = 0f;
        float apX1 = 0f;
        float apY1 = 0f;
        float envMid = 0f;
        float envSide = 0f;
        float covLR = 0f;
        float varLL = 0f;
        float varRR = 0f;
        float balG = 1.0f;
        float attCoef = 0.003f;
        float relCoef = 0.0003f;
        float balAlpha = 0.0004f;

        void ensurePrepared(int sampleRate) {
            int sr = Math.max(8000, sampleRate);
            if (preparedSampleRate == sr) {
                return;
            }
            preparedSampleRate = sr;
            centerLp1.setLowpass(sr, BASS_CUTOFF_HZ, BUTTER_Q1);
            centerLp2.setLowpass(sr, BASS_CUTOFF_HZ, BUTTER_Q2);

            float qFlat = 0.70710678f;
            midHp.setHighpass(sr, VOCAL_HP_HZ, qFlat);
            midLp.setLowpass(sr, VOCAL_LP_HZ, qFlat);
            sideHp.setHighpass(sr, VOCAL_HP_HZ, qFlat);
            sideLp.setLowpass(sr, VOCAL_LP_HZ, qFlat);
            lBalHp.setHighpass(sr, BAL_HP_HZ, qFlat);
            lBalLp.setLowpass(sr, BAL_LP_HZ, qFlat);
            rBalHp.setHighpass(sr, BAL_HP_HZ, qFlat);
            rBalLp.setLowpass(sr, BAL_LP_HZ, qFlat);

            monoNotch1.setPeakingEq(sr, 580.0f, 0.65f, -24.0f);
            monoNotch2.setPeakingEq(sr, 2100.0f, 0.70f, -24.0f);

            double t = Math.tan(Math.PI * Math.min(ALLPASS_HZ, sr * 0.4) / sr);
            apA = (float) ((t - 1.0) / (t + 1.0));
            attCoef = (float) (1.0 - Math.exp(-1.0 / (sr * 0.008)));
            relCoef = (float) (1.0 - Math.exp(-1.0 / (sr * 0.075)));
            balAlpha = (float) (1.0 - Math.exp(-1.0 / (sr * 0.060)));
        }

        public void reset() {
            centerLp1.reset();
            centerLp2.reset();
            midHp.reset();
            midLp.reset();
            sideHp.reset();
            sideLp.reset();
            lBalHp.reset();
            lBalLp.reset();
            rBalHp.reset();
            rBalLp.reset();
            monoNotch1.reset();
            monoNotch2.reset();
            apX1 = 0f;
            apY1 = 0f;
            envMid = 0f;
            envSide = 0f;
            covLR = 0f;
            varLL = 0f;
            varRR = 0f;
            balG = 1.0f;
        }
    }

    private final FilterState filterState = new FilterState();
    private volatile boolean karaokeEnabled = false;
    private volatile boolean pendingFilterReset = false;
    private volatile boolean lastConfiguredMono = false;
    private int configuredSampleRate = 44100;
    private int configuredChannelCount = 0;
    private int configuredEncoding = C.ENCODING_INVALID;

    public void setKaraokeEnabled(boolean enabled) {
        if (this.karaokeEnabled != enabled) {
            this.karaokeEnabled = enabled;
            this.pendingFilterReset = true;
        }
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
        filterState.ensurePrepared(configuredSampleRate);

        if (configuredChannelCount != 1 && configuredChannelCount != 2) {
            return AudioFormat.NOT_SET;
        }
        if (configuredEncoding != C.ENCODING_PCM_16BIT
                && configuredEncoding != C.ENCODING_PCM_FLOAT
                && configuredEncoding != C.ENCODING_PCM_24BIT
                && configuredEncoding != C.ENCODING_PCM_32BIT) {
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

        if (pendingFilterReset) {
            pendingFilterReset = false;
            filterState.reset();
        }

        if (!karaokeEnabled) {
            out.put(inputBuffer);
            out.flip();
            return;
        }

        if (configuredChannelCount == 2) {
            if (configuredEncoding == C.ENCODING_PCM_16BIT) {
                processPcm16(inputBuffer, out, configuredSampleRate, filterState);
            } else if (configuredEncoding == C.ENCODING_PCM_FLOAT) {
                processPcmFloat(inputBuffer, out, configuredSampleRate, filterState);
            } else if (configuredEncoding == C.ENCODING_PCM_24BIT) {
                processPcm24(inputBuffer, out, configuredSampleRate, filterState);
            } else if (configuredEncoding == C.ENCODING_PCM_32BIT) {
                processPcm32(inputBuffer, out, configuredSampleRate, filterState);
            } else {
                out.put(inputBuffer);
            }
        } else if (configuredChannelCount == 1) {
            if (configuredEncoding == C.ENCODING_PCM_16BIT) {
                processMonoPcm16(inputBuffer, out, configuredSampleRate, filterState);
            } else if (configuredEncoding == C.ENCODING_PCM_FLOAT) {
                processMonoPcmFloat(inputBuffer, out, configuredSampleRate, filterState);
            } else {
                out.put(inputBuffer);
            }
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

    private static void processStereoSample(float l, float r, FilterState st, float[] lrOut) {
        float center = 0.5f * (l + r);
        float bass = st.centerLp2.step(st.centerLp1.step(center));
        float midVocal = st.midLp.step(st.midHp.step(center));

        float lm = st.lBalLp.step(st.lBalHp.step(l));
        float rm = st.rBalLp.step(st.rBalHp.step(r));
        float bAlpha = st.balAlpha;
        st.covLR += bAlpha * (lm * rm - st.covLR);
        st.varLL += bAlpha * (lm * lm - st.varLL);
        st.varRR += bAlpha * (rm * rm - st.varRR);

        double corrDenom = Math.sqrt((double) st.varLL * (double) st.varRR) + 1e-9;
        float corr = (float) (st.covLR / corrDenom);
        if (corr > 0.86f && st.varRR > 1e-6f) {
            float targetG = st.covLR / (st.varRR + 1e-9f);
            if (targetG < 0.85f) targetG = 0.85f;
            else if (targetG > 1.15f) targetG = 1.15f;
            st.balG += 0.004f * (targetG - st.balG);
        } else {
            st.balG += 0.0005f * (1.0f - st.balG);
        }

        float sideRaw = 0.5f * (l - st.balG * r);
        float sv = st.sideLp.step(st.sideHp.step(sideRaw));
        float snv = sideRaw - sv;

        float absM = Math.abs(midVocal);
        float absS = Math.abs(sv);
        st.envMid += (absM > st.envMid ? st.attCoef : st.relCoef) * (absM - st.envMid);
        st.envSide += (absS > st.envSide ? st.attCoef : st.relCoef) * (absS - st.envSide);

        float dominance = st.envMid / (st.envMid + st.envSide * 1.15f + 1e-5f);
        float suppress = (dominance - 0.62f) / 0.25f;
        if (suppress < 0f) suppress = 0f;
        else if (suppress > 1f) suppress = 1f;
        float svGain = 1.0f - 0.88f * suppress;

        float inst = (snv + sv * svGain) * OUTPUT_MAKEUP_GAIN;
        float apY = st.apA * inst + st.apX1 - st.apA * st.apY1;
        st.apX1 = inst;
        st.apY1 = apY;
        float instR = 0.65f * inst + 0.35f * apY;

        lrOut[0] = clampUnit(bass + inst);
        lrOut[1] = clampUnit(bass + instR);
    }

    public static void processPcm16(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        state.ensurePrepared(sampleRate);
        float[] lrOut = new float[2];
        int frames = in.remaining() / 4;
        for (int i = 0; i < frames; i++) {
            float l = in.getShort() / 32768.0f;
            float r = in.getShort() / 32768.0f;
            processStereoSample(l, r, state, lrOut);
            out.putShort((short) Math.round(lrOut[0] * 32767.0f));
            out.putShort((short) Math.round(lrOut[1] * 32767.0f));
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
    }

    public static void processPcmFloat(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        state.ensurePrepared(sampleRate);
        float[] lrOut = new float[2];
        int frames = in.remaining() / 8;
        for (int i = 0; i < frames; i++) {
            float l = in.getFloat();
            float r = in.getFloat();
            processStereoSample(l, r, state, lrOut);
            out.putFloat(lrOut[0]);
            out.putFloat(lrOut[1]);
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
    }

    public static void processPcm24(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        state.ensurePrepared(sampleRate);
        boolean le = (in.order() == ByteOrder.LITTLE_ENDIAN);
        float[] lrOut = new float[2];
        int frames = in.remaining() / 6;
        for (int i = 0; i < frames; i++) {
            float l = read24Sample(in, le) / 8388608.0f;
            float r = read24Sample(in, le) / 8388608.0f;
            processStereoSample(l, r, state, lrOut);
            write24Sample(out, (int) Math.round(lrOut[0] * 8388607.0), le);
            write24Sample(out, (int) Math.round(lrOut[1] * 8388607.0), le);
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
    }

    public static void processPcm32(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        state.ensurePrepared(sampleRate);
        float[] lrOut = new float[2];
        int frames = in.remaining() / 8;
        for (int i = 0; i < frames; i++) {
            float l = (float) (in.getInt() / 2147483648.0);
            float r = (float) (in.getInt() / 2147483648.0);
            processStereoSample(l, r, state, lrOut);
            out.putInt((int) Math.round(lrOut[0] * 2147483647.0));
            out.putInt((int) Math.round(lrOut[1] * 2147483647.0));
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
    }

    public static void processMonoPcm16(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        state.ensurePrepared(sampleRate);
        int samples = in.remaining() / 2;
        for (int i = 0; i < samples; i++) {
            float s = in.getShort() / 32768.0f;
            float v = state.monoNotch2.step(state.monoNotch1.step(s));
            out.putShort((short) Math.round(clampUnit(v) * 32767.0f));
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
    }

    public static void processMonoPcmFloat(
            @NonNull ByteBuffer in,
            @NonNull ByteBuffer out,
            int sampleRate,
            @NonNull FilterState state
    ) {
        state.ensurePrepared(sampleRate);
        int samples = in.remaining() / 4;
        for (int i = 0; i < samples; i++) {
            float s = in.getFloat();
            float v = state.monoNotch2.step(state.monoNotch1.step(s));
            out.putFloat(clampUnit(v));
        }
        if (in.hasRemaining()) {
            out.put(in);
        }
    }

    private static int read24Sample(ByteBuffer in, boolean littleEndian) {
        if (littleEndian) {
            int b0 = in.get() & 0xFF;
            int b1 = in.get() & 0xFF;
            int b2 = in.get(); // signed
            return (b2 << 16) | (b1 << 8) | b0;
        } else {
            int b0 = in.get(); // signed
            int b1 = in.get() & 0xFF;
            int b2 = in.get() & 0xFF;
            return (b0 << 16) | (b1 << 8) | b2;
        }
    }

    private static void write24Sample(ByteBuffer out, int sample, boolean littleEndian) {
        if (sample > 8388607) sample = 8388607;
        else if (sample < -8388608) sample = -8388608;
        if (littleEndian) {
            out.put((byte) (sample & 0xFF));
            out.put((byte) ((sample >> 8) & 0xFF));
            out.put((byte) ((sample >> 16) & 0xFF));
        } else {
            out.put((byte) ((sample >> 16) & 0xFF));
            out.put((byte) ((sample >> 8) & 0xFF));
            out.put((byte) (sample & 0xFF));
        }
    }

    private static float clampUnit(float v) {
        if (v > 1.0f) return 1.0f;
        if (v < -1.0f) return -1.0f;
        return v;
    }
}
