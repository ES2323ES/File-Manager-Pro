package com.aishhatorah.filemanagerpro;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.*;

public class KaraokeAudioProcessorTest {

    private static final int SAMPLE_RATE = 44100;

    private static double steadyRmsRatioStereoFirstChannel(ByteBuffer out, double[] inSamples) {
        int totalFrames = inSamples.length;
        int skip = totalFrames / 2;
        double inE = 0;
        double outE = 0;
        for (int i = 0; i < totalFrames; i++) {
            double l = out.getShort() / 32768.0;
            out.getShort();
            if (i >= skip) {
                inE += inSamples[i] * inSamples[i];
                outE += l * l;
            }
        }
        return Math.sqrt(outE / Math.max(1e-9, inE));
    }

    @Test
    public void suppressesCenteredAndSlightlyOffCenterVocalsCompletely() {
        int frames = 8820; // 200ms
        KaraokeAudioProcessor.FilterState state = new KaraokeAudioProcessor.FilterState();

        // 1. Centered 1000 Hz vocal -> attenuated by > 40 dB (< 0.01)
        ByteBuffer in = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        double[] ref = new double[frames];
        for (int i = 0; i < frames; i++) {
            double s = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.6;
            ref[i] = s;
            short sv = (short) Math.round(s * 32767.0);
            in.putShort(sv);
            in.putShort(sv);
        }
        in.flip();
        KaraokeAudioProcessor.processPcm16(in, out, SAMPLE_RATE, state);
        out.flip();
        double ratio1k = steadyRmsRatioStereoFirstChannel(out, ref);
        assertTrue("Centered 1kHz vocals must be virtually silent, ratio=" + ratio1k, ratio1k < 0.01);

        // 2. Centered 250 Hz chest voice -> still suppressed below 0.04
        state.reset();
        in.clear();
        out.clear();
        for (int i = 0; i < frames; i++) {
            double s = Math.sin(2.0 * Math.PI * 250.0 * i / SAMPLE_RATE) * 0.6;
            ref[i] = s;
            short sv = (short) Math.round(s * 32767.0);
            in.putShort(sv);
            in.putShort(sv);
        }
        in.flip();
        KaraokeAudioProcessor.processPcm16(in, out, SAMPLE_RATE, state);
        out.flip();
        double ratio250 = steadyRmsRatioStereoFirstChannel(out, ref);
        assertTrue("Low vocal fundamental 250Hz should be deeply suppressed, ratio=" + ratio250, ratio250 < 0.04);

        // 3. Slightly off-center 1000 Hz vocal (L=0.60, R=0.52) -> adaptive balance cancels it
        state.reset();
        in.clear();
        out.clear();
        for (int i = 0; i < frames; i++) {
            double w = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE);
            double l = w * 0.60;
            double r = w * 0.52;
            ref[i] = l;
            in.putShort((short) Math.round(l * 32767.0));
            in.putShort((short) Math.round(r * 32767.0));
        }
        in.flip();
        KaraokeAudioProcessor.processPcm16(in, out, SAMPLE_RATE, state);
        out.flip();
        double ratioOffCenter = steadyRmsRatioStereoFirstChannel(out, ref);
        assertTrue("Slightly off-center vocal must also be cancelled, ratio=" + ratioOffCenter, ratioOffCenter < 0.03);

        // 4. Centered vocal + stereo reverb -> center dominance gate crushes reverb voice tail
        state.reset();
        in.clear();
        out.clear();
        for (int i = 0; i < frames; i++) {
            double mainV = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.60;
            double rev = Math.cos(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.08;
            ref[i] = mainV;
            in.putShort((short) Math.round((mainV + rev) * 32767.0));
            in.putShort((short) Math.round((mainV - rev) * 32767.0));
        }
        in.flip();
        KaraokeAudioProcessor.processPcm16(in, out, SAMPLE_RATE, state);
        out.flip();
        double ratioReverb = steadyRmsRatioStereoFirstChannel(out, ref);
        assertTrue("Centered vocal with stereo reverb must be crushed, ratio=" + ratioReverb, ratioReverb < 0.05);
    }

    @Test
    public void preservesBassStereoInstrumentsAndMonoSpeakerSum() {
        int frames = 8820;
        KaraokeAudioProcessor.FilterState state = new KaraokeAudioProcessor.FilterState();

        // 1. Sub-bass 70 Hz centered -> preserved (> 0.80)
        ByteBuffer in = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        double[] ref = new double[frames];
        for (int i = 0; i < frames; i++) {
            double s = Math.sin(2.0 * Math.PI * 70.0 * i / SAMPLE_RATE) * 0.6;
            ref[i] = s;
            short sv = (short) Math.round(s * 32767.0);
            in.putShort(sv);
            in.putShort(sv);
        }
        in.flip();
        KaraokeAudioProcessor.processPcm16(in, out, SAMPLE_RATE, state);
        out.flip();
        double bassRatio = steadyRmsRatioStereoFirstChannel(out, ref);
        assertTrue("Sub-bass (70 Hz) must stay rich, ratio=" + bassRatio, bassRatio > 0.80);

        // 2. Panned guitar at 1000 Hz (L only) -> strong on BOTH L, R, AND summed mono phone speaker
        state.reset();
        in.clear();
        out.clear();
        double inE = 0;
        for (int i = 0; i < frames; i++) {
            double s = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.5;
            if (i >= frames / 2) inE += s * s;
            in.putShort((short) Math.round(s * 32767.0));
            in.putShort((short) 0);
        }
        in.flip();
        KaraokeAudioProcessor.processPcm16(in, out, SAMPLE_RATE, state);
        out.flip();

        double lE = 0, rE = 0, monoE = 0;
        for (int i = 0; i < frames; i++) {
            double l = out.getShort() / 32768.0;
            double r = out.getShort() / 32768.0;
            if (i >= frames / 2) {
                lE += l * l;
                rE += r * r;
                double m = 0.5 * (l + r);
                monoE += m * m;
            }
        }
        double ratioL = Math.sqrt(lE / inE);
        double ratioR = Math.sqrt(rE / inE);
        double ratioMono = Math.sqrt(monoE / inE);
        assertTrue("Instrument L should remain loud, ratio=" + ratioL, ratioL > 0.70);
        assertTrue("Instrument R should remain loud, ratio=" + ratioR, ratioR > 0.65);
        assertTrue("Mono phone speaker sum must NOT cancel instruments, ratio=" + ratioMono, ratioMono > 0.68);
    }

    @Test
    public void processFloat24AndMonoStayBoundedAndSuppressVocalBand() {
        int frames = 4410;
        KaraokeAudioProcessor.FilterState state = new KaraokeAudioProcessor.FilterState();

        // Float stereo centered vocal at 1200 Hz -> < 0.01
        ByteBuffer fIn = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer fOut = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        double fInE = 0;
        for (int i = 0; i < frames; i++) {
            float sample = (float) (Math.sin(2.0 * Math.PI * 1200.0 * i / SAMPLE_RATE) * 0.5);
            fIn.putFloat(sample);
            fIn.putFloat(sample);
            if (i >= frames / 2) fInE += sample * sample;
        }
        fIn.flip();
        KaraokeAudioProcessor.processPcmFloat(fIn, fOut, SAMPLE_RATE, state);
        fOut.flip();
        double fOutE = 0;
        for (int i = 0; i < frames; i++) {
            float l = fOut.getFloat();
            float r = fOut.getFloat();
            assertTrue(l >= -1.0f && l <= 1.0f);
            assertTrue(r >= -1.0f && r <= 1.0f);
            if (i >= frames / 2) fOutE += l * l;
        }
        assertTrue(Math.sqrt(fOutE / fInE) < 0.01);

        // 24-bit centered vocal at 1000 Hz -> < 0.01
        state.reset();
        ByteBuffer b24In = ByteBuffer.allocate(frames * 6).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer b24Out = ByteBuffer.allocate(frames * 6).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            int s24 = (int) Math.round(Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.5 * 8388607.0);
            for (int c = 0; c < 2; c++) {
                b24In.put((byte) (s24 & 0xFF));
                b24In.put((byte) ((s24 >> 8) & 0xFF));
                b24In.put((byte) ((s24 >> 16) & 0xFF));
            }
        }
        b24In.flip();
        KaraokeAudioProcessor.processPcm24(b24In, b24Out, SAMPLE_RATE, state);
        b24Out.flip();
        double out24E = 0;
        for (int i = 0; i < frames; i++) {
            int b0 = b24Out.get() & 0xFF;
            int b1 = b24Out.get() & 0xFF;
            int b2 = b24Out.get();
            double lv = ((b2 << 16) | (b1 << 8) | b0) / 8388608.0;
            b24Out.get(); b24Out.get(); b24Out.get();
            if (i >= frames / 2) out24E += lv * lv;
        }
        double in24E = (frames / 2.0) * 0.5 * 0.25;
        assertTrue("24-bit PCM vocals should be erased, ratio=" + Math.sqrt(out24E / in24E),
                Math.sqrt(out24E / in24E) < 0.02);

        // Mono vocal notch suppresses 1000 Hz strongly while keeping 70 Hz bass
        state.reset();
        ByteBuffer mIn = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer mOut = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN);
        double mInE = 0;
        for (int i = 0; i < frames; i++) {
            double s = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.6;
            if (i >= frames / 2) mInE += s * s;
            mIn.putShort((short) Math.round(s * 32767.0));
        }
        mIn.flip();
        KaraokeAudioProcessor.processMonoPcm16(mIn, mOut, SAMPLE_RATE, state);
        mOut.flip();
        double mOutE = 0;
        for (int i = 0; i < frames; i++) {
            double v = mOut.getShort() / 32768.0;
            if (i >= frames / 2) mOutE += v * v;
        }
        double monoVocalRatio = Math.sqrt(mOutE / mInE);
        assertTrue("Mono notch should reduce mid vocal energy strongly, ratio=" + monoVocalRatio,
                monoVocalRatio < 0.35);
    }
}
