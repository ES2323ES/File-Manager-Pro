package com.aishhatorah.filemanagerpro;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.*;

public class KaraokeAudioProcessorTest {

    private static final int SAMPLE_RATE = 44100;

    @Test
    public void suppressesCenteredMidHighVocalsWhilePreservingBassAndStereoInstruments() {
        int frames = 4410; // 100ms
        KaraokeAudioProcessor.FilterState state = new KaraokeAudioProcessor.FilterState();

        // 1. Centered vocal at 1000 Hz (identical L and R) -> should drop dramatically (> 18 dB)
        ByteBuffer vocalIn = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer vocalOut = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        double vocalInEnergy = 0;
        for (int i = 0; i < frames; i++) {
            double sample = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.6;
            short s = (short) Math.round(sample * 32767.0);
            vocalIn.putShort(s);
            vocalIn.putShort(s);
            vocalInEnergy += sample * sample;
        }
        vocalIn.flip();
        KaraokeAudioProcessor.processPcm16(vocalIn, vocalOut, SAMPLE_RATE, state);
        vocalOut.flip();

        double vocalOutEnergy = 0;
        for (int i = 0; i < frames; i++) {
            double l = vocalOut.getShort() / 32768.0;
            vocalOut.getShort();
            vocalOutEnergy += l * l;
        }
        double vocalRmsRatio = Math.sqrt(vocalOutEnergy / Math.max(1e-9, vocalInEnergy));
        assertTrue("Centered 1kHz vocals should be strongly attenuated, ratio=" + vocalRmsRatio,
                vocalRmsRatio < 0.25);

        // 2. Centered bass at 80 Hz -> should stay rich (> 0.6x)
        state.reset();
        ByteBuffer bassIn = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer bassOut = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        double bassInEnergy = 0;
        for (int i = 0; i < frames; i++) {
            double sample = Math.sin(2.0 * Math.PI * 80.0 * i / SAMPLE_RATE) * 0.6;
            short s = (short) Math.round(sample * 32767.0);
            bassIn.putShort(s);
            bassIn.putShort(s);
            bassInEnergy += sample * sample;
        }
        bassIn.flip();
        KaraokeAudioProcessor.processPcm16(bassIn, bassOut, SAMPLE_RATE, state);
        bassOut.flip();

        double bassOutEnergy = 0;
        for (int i = 0; i < frames; i++) {
            double l = bassOut.getShort() / 32768.0;
            bassOut.getShort();
            bassOutEnergy += l * l;
        }
        double bassRmsRatio = Math.sqrt(bassOutEnergy / Math.max(1e-9, bassInEnergy));
        assertTrue("Low bass (<175 Hz) should be preserved, ratio=" + bassRmsRatio,
                bassRmsRatio > 0.60);

        // 3. Panned stereo instrument at 1000 Hz (Left only) -> music remains audible
        state.reset();
        ByteBuffer instIn = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer instOut = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
        double instInEnergy = 0;
        for (int i = 0; i < frames; i++) {
            double sample = Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE) * 0.6;
            short s = (short) Math.round(sample * 32767.0);
            instIn.putShort(s);
            instIn.putShort((short) 0);
            instInEnergy += sample * sample;
        }
        instIn.flip();
        KaraokeAudioProcessor.processPcm16(instIn, instOut, SAMPLE_RATE, state);
        instOut.flip();

        double instOutEnergy = 0;
        for (int i = 0; i < frames; i++) {
            double l = instOut.getShort() / 32768.0;
            instOut.getShort();
            instOutEnergy += l * l;
        }
        double instRmsRatio = Math.sqrt(instOutEnergy / Math.max(1e-9, instInEnergy));
        assertTrue("Stereo panned instruments should remain strong, ratio=" + instRmsRatio,
                instRmsRatio > 0.50);
    }

    @Test
    public void processPcmFloatAttenuatesCenterVocalsAndClamps() {
        int frames = 2048;
        KaraokeAudioProcessor.FilterState state = new KaraokeAudioProcessor.FilterState();
        ByteBuffer in = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        double inEnergy = 0;
        for (int i = 0; i < frames; i++) {
            float sample = (float) (Math.sin(2.0 * Math.PI * 1200.0 * i / SAMPLE_RATE) * 0.5);
            in.putFloat(sample);
            in.putFloat(sample);
            inEnergy += sample * sample;
        }
        in.flip();
        KaraokeAudioProcessor.processPcmFloat(in, out, SAMPLE_RATE, state);
        out.flip();

        double outEnergy = 0;
        for (int i = 0; i < frames; i++) {
            float l = out.getFloat();
            float r = out.getFloat();
            assertTrue(l >= -1.0f && l <= 1.0f);
            assertTrue(r >= -1.0f && r <= 1.0f);
            outEnergy += l * l;
        }
        double rmsRatio = Math.sqrt(outEnergy / Math.max(1e-9, inEnergy));
        assertTrue("Float PCM center vocals should drop significantly, ratio=" + rmsRatio, rmsRatio < 0.25);
    }
}
