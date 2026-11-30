package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IVLCVout;

import java.io.File;
import java.util.ArrayList;

/**
 * מעטפת מנוע LibVLC ייעודית להשמעת קובצי MTS / M2TS / TS בצורה חלקה,
 * עם מנגנון זיהוי פריימים אמיתי, גיבוי אוטומטי מפענוח חומרה לתוכנה ודילוג מהיר.
 */
public final class VlcMtsPlayerHelper {

    public interface Callback {
        void onPrepared(int durationMs);
        void onVideoSizeChanged(int width, int height, float pixelRatio);
        void onFirstFrameRendered();
        void onPlayingChanged(boolean isPlaying);
        void onEndReached();
        void onError();
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Callback callback;
    private LibVLC libVLC;
    private MediaPlayer mediaPlayer;
    private File currentFile;

    private Surface attachedSurface;
    private int attachedWidth = 0;
    private int attachedHeight = 0;
    private boolean voutAttached = false;

    private boolean released = false;
    private boolean prepared = false;
    private boolean hasVout = false;
    private boolean realFrameRendered = false;
    private boolean firstFrameNotified = false;
    private boolean pendingPausedFirstFrame = false;
    private boolean pausedAtInitialFrame = false;
    private boolean endReached = false;
    private boolean muted = false;
    private boolean looping = false;
    private boolean usingHwDecoder = true;
    private boolean swFallbackAttempted = false;
    private boolean pendingLoadAfterAttach = false;
    private boolean pendingAutoPlayAfterAttach = false;
    private long pendingSeekAfterReloadMs = -1L;
    private float playbackSpeed = 1.0f;
    private int cachedDurationMs = 0;
    private int lastTimeMs = 0;

    private final IVLCVout.OnNewVideoLayoutListener layoutListener;

    private final Runnable pausedFirstFrameTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!released && pendingPausedFirstFrame) {
                finishPausedFirstFrame();
            }
        }
    };

    private final Runnable noFrameWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (released || mediaPlayer == null || currentFile == null) return;
            if (realFrameRendered || pendingPausedFirstFrame || pausedAtInitialFrame) return;
            if (usingHwDecoder && !swFallbackAttempted) {
                swFallbackAttempted = true;
                long resumePos = Math.max(0L, lastTimeMs);
                loadInternal(currentFile, true, muted, false, resumePos);
            } else {
                if (callback != null) {
                    callback.onError();
                }
            }
        }
    };

    public VlcMtsPlayerHelper(Context context, Callback callback) {
        this.callback = callback;
        this.layoutListener = (vlcVout, width, height, visibleWidth, visibleHeight, sarNum, sarDen) -> {
            if (released || width <= 0 || height <= 0) return;
            final int effW = visibleWidth > 0 ? visibleWidth : width;
            final int effH = visibleHeight > 0 ? visibleHeight : height;
            final float sar = (sarNum > 0 && sarDen > 0) ? ((float) sarNum / (float) sarDen) : 1.0f;
            mainHandler.post(() -> {
                if (released) return;
                if (this.callback != null) {
                    this.callback.onVideoSizeChanged(effW, effH, sar);
                }
            });
        };
        ArrayList<String> options = new ArrayList<>();
        options.add("--file-caching=500");
        options.add("--deinterlace=0");
        options.add("--no-video-title-show");
        this.libVLC = new LibVLC(context.getApplicationContext(), options);
        this.mediaPlayer = new MediaPlayer(this.libVLC);
        this.mediaPlayer.setEventListener(this::handleVlcEvent);
    }

    public void attachSurface(Surface surface, int width, int height) {
        if (released || mediaPlayer == null) return;
        this.attachedSurface = surface;
        if (width > 0) this.attachedWidth = width;
        if (height > 0) this.attachedHeight = height;

        IVLCVout vout = mediaPlayer.getVLCVout();
        if (voutAttached) {
            try {
                vout.detachViews();
            } catch (Throwable ignored) {
            }
            voutAttached = false;
        }
        if (surface != null && surface.isValid()) {
            vout.setVideoSurface(surface, null);
            if (this.attachedWidth > 0 && this.attachedHeight > 0) {
                vout.setWindowSize(this.attachedWidth, this.attachedHeight);
            }
            vout.attachViews(layoutListener);
            voutAttached = true;
            if (pendingLoadAfterAttach && currentFile != null) {
                File fileToLoad = currentFile;
                boolean autoStart = pendingAutoPlayAfterAttach;
                boolean useHw = usingHwDecoder;
                long resumeMs = Math.max(0L, pendingSeekAfterReloadMs);
                pendingLoadAfterAttach = false;
                loadInternal(fileToLoad, autoStart, muted, useHw, resumeMs);
            }
        }
    }

    public void updateWindowSize(int width, int height) {
        if (width > 0) this.attachedWidth = width;
        if (height > 0) this.attachedHeight = height;
        if (!released && mediaPlayer != null && voutAttached && width > 0 && height > 0) {
            try {
                mediaPlayer.getVLCVout().setWindowSize(width, height);
            } catch (Throwable ignored) {
            }
        }
    }

    public void detachSurface() {
        this.attachedSurface = null;
        if (mediaPlayer != null && voutAttached) {
            try {
                mediaPlayer.getVLCVout().detachViews();
            } catch (Throwable ignored) {
            }
            voutAttached = false;
        }
    }

    public void setLooping(boolean looping) {
        this.looping = looping;
    }

    public void notifyExternalFrameRendered() {
        if (released) return;
        realFrameRendered = true;
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);
        markFirstFrameRendered();
        if (pendingPausedFirstFrame) {
            mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
            finishPausedFirstFrame();
        }
    }

    public void load(File file, boolean autoPlay, boolean startMuted) {
        this.swFallbackAttempted = false;
        loadInternal(file, autoPlay, startMuted, true, 0L);
    }

    private void loadInternal(File file, boolean autoPlay, boolean startMuted, boolean hwDecoder, long resumeAtMs) {
        if (released || mediaPlayer == null || libVLC == null || file == null) return;
        mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);

        this.currentFile = file;
        this.usingHwDecoder = hwDecoder;
        this.prepared = false;
        this.hasVout = false;
        this.realFrameRendered = false;
        this.firstFrameNotified = false;
        this.pendingPausedFirstFrame = !autoPlay;
        this.pausedAtInitialFrame = false;
        this.endReached = false;
        this.muted = startMuted;
        this.pendingSeekAfterReloadMs = resumeAtMs > 0L ? resumeAtMs : -1L;
        if (resumeAtMs <= 0L) {
            this.lastTimeMs = 0;
        }

        try {
            mediaPlayer.stop();
        } catch (Throwable ignored) {
        }

        if (attachedSurface == null || !attachedSurface.isValid()) {
            this.pendingLoadAfterAttach = true;
            this.pendingAutoPlayAfterAttach = autoPlay;
            return;
        }

        this.pendingLoadAfterAttach = false;
        if (!voutAttached) {
            attachSurface(attachedSurface, attachedWidth, attachedHeight);
        }

        Media media = new Media(libVLC, file.getAbsolutePath());
        media.setHWDecoderEnabled(hwDecoder, false);
        if (!hwDecoder) {
            media.addOption(":no-hw-dec");
        }
        media.addOption(":file-caching=500");
        media.addOption(":deinterlace=0");
        mediaPlayer.setMedia(media);
        media.release();

        try {
            mediaPlayer.setVolume((pendingPausedFirstFrame || muted) ? 0 : 100);
        } catch (Throwable ignored) {
        }
        mediaPlayer.play();
        if (!pendingPausedFirstFrame) {
            scheduleNoFrameWatchdog();
        }
    }

    private void scheduleNoFrameWatchdog() {
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);
        if (!released && !realFrameRendered && !pendingPausedFirstFrame && !pausedAtInitialFrame) {
            mainHandler.postDelayed(noFrameWatchdogRunnable, 1850L);
        }
    }

    public void play() {
        if (released || mediaPlayer == null) return;
        if (pendingLoadAfterAttach) {
            pendingAutoPlayAfterAttach = true;
            pendingPausedFirstFrame = false;
            return;
        }
        if (endReached) {
            restartFromBeginning();
            return;
        }
        boolean wasPreRolling = pendingPausedFirstFrame;
        pendingPausedFirstFrame = false;
        pausedAtInitialFrame = false;
        mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
        applyVolumeInternal();
        try {
            boolean alreadyPlaying = mediaPlayer.isPlaying();
            if (!alreadyPlaying) {
                mediaPlayer.play();
            } else if (wasPreRolling && callback != null) {
                callback.onPlayingChanged(true);
            }
            if (Math.abs(playbackSpeed - 1.0f) >= 0.02f) {
                mediaPlayer.setRate(playbackSpeed);
            }
        } catch (Throwable ignored) {
        }
        scheduleNoFrameWatchdog();
    }

    public void pause() {
        if (released || mediaPlayer == null) return;
        pendingPausedFirstFrame = false;
        pausedAtInitialFrame = false;
        mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
            }
        } catch (Throwable ignored) {
        }
    }

    public void restartFromBeginning() {
        if (released || mediaPlayer == null || libVLC == null || currentFile == null) return;
        loadInternal(currentFile, true, muted, usingHwDecoder, 0L);
    }

    public void seekTo(long positionMs) {
        if (released || mediaPlayer == null) return;
        endReached = false;
        pausedAtInitialFrame = false;
        long target = Math.max(0L, positionMs);
        lastTimeMs = (int) Math.min(Integer.MAX_VALUE, target);
        try {
            mediaPlayer.setTime(target);
        } catch (Throwable ignored) {
        }
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        applyVolumeInternal();
    }

    public void setPlaybackSpeed(float speed) {
        this.playbackSpeed = Math.max(0.25f, Math.min(4.0f, speed));
        if (!released && mediaPlayer != null) {
            try {
                mediaPlayer.setRate(this.playbackSpeed);
            } catch (Throwable ignored) {
            }
        }
    }

    public boolean isPlaying() {
        if (released || mediaPlayer == null || pendingPausedFirstFrame || pausedAtInitialFrame) return false;
        try {
            return mediaPlayer.isPlaying();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean isPrepared() {
        return prepared;
    }

    public int getDurationMs() {
        if (!released && mediaPlayer != null) {
            try {
                long len = mediaPlayer.getLength();
                if (len > 0L) {
                    cachedDurationMs = (int) Math.min(Integer.MAX_VALUE, len);
                }
            } catch (Throwable ignored) {
            }
        }
        return cachedDurationMs;
    }

    public int getCurrentPositionMs() {
        if (released || mediaPlayer == null) return 0;
        if (pendingPausedFirstFrame || pausedAtInitialFrame) return 0;
        try {
            long t = mediaPlayer.getTime();
            if (t >= 0L) {
                lastTimeMs = (int) Math.min(Integer.MAX_VALUE, t);
            }
        } catch (Throwable ignored) {
        }
        return lastTimeMs;
    }

    public void release() {
        if (released) return;
        released = true;
        mainHandler.removeCallbacksAndMessages(null);
        MediaPlayer mp = mediaPlayer;
        LibVLC vlc = libVLC;
        mediaPlayer = null;
        libVLC = null;
        if (mp != null) {
            try {
                mp.setEventListener(null);
            } catch (Throwable ignored) {
            }
            if (voutAttached) {
                try {
                    mp.getVLCVout().detachViews();
                } catch (Throwable ignored) {
                }
                voutAttached = false;
            }
            try {
                mp.stop();
            } catch (Throwable ignored) {
            }
            try {
                mp.release();
            } catch (Throwable ignored) {
            }
        }
        if (vlc != null) {
            try {
                vlc.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private void applyVolumeInternal() {
        if (released || mediaPlayer == null) return;
        try {
            mediaPlayer.setVolume((pendingPausedFirstFrame || muted) ? 0 : 100);
        } catch (Throwable ignored) {
        }
    }

    private void handleVlcEvent(MediaPlayer.Event event) {
        if (event == null || released) return;
        final int type = event.type;
        final long lenChanged = (type == MediaPlayer.Event.LengthChanged) ? event.getLengthChanged() : -1L;
        final long timeChanged = (type == MediaPlayer.Event.TimeChanged) ? event.getTimeChanged() : -1L;
        final int voutCount = (type == MediaPlayer.Event.Vout) ? event.getVoutCount() : 0;

        mainHandler.post(() -> {
            if (released || mediaPlayer == null) return;
            switch (type) {
                case MediaPlayer.Event.LengthChanged:
                    if (lenChanged > 0L) {
                        cachedDurationMs = (int) Math.min(Integer.MAX_VALUE, lenChanged);
                    }
                    ensurePreparedNotified();
                    break;

                case MediaPlayer.Event.Vout:
                    if (voutCount > 0) {
                        hasVout = true;
                        updateDurationFromPlayer();
                        ensurePreparedNotified();
                        if (pendingPausedFirstFrame) {
                            mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
                            if (realFrameRendered) {
                                finishPausedFirstFrame();
                            } else {
                                mainHandler.postDelayed(pausedFirstFrameTimeoutRunnable, 550L);
                            }
                        } else {
                            scheduleNoFrameWatchdog();
                        }
                    }
                    break;

                case MediaPlayer.Event.Playing:
                    endReached = false;
                    updateDurationFromPlayer();
                    ensurePreparedNotified();
                    if (pendingSeekAfterReloadMs > 0L) {
                        long target = pendingSeekAfterReloadMs;
                        pendingSeekAfterReloadMs = -1L;
                        try {
                            mediaPlayer.setTime(target);
                        } catch (Throwable ignored) {
                        }
                    }
                    if (pendingPausedFirstFrame) {
                        try {
                            mediaPlayer.setVolume(0);
                        } catch (Throwable ignored) {
                        }
                        if (realFrameRendered) {
                            finishPausedFirstFrame();
                        }
                    } else {
                        pausedAtInitialFrame = false;
                        applyVolumeInternal();
                        if (Math.abs(playbackSpeed - 1.0f) >= 0.02f) {
                            try {
                                mediaPlayer.setRate(playbackSpeed);
                            } catch (Throwable ignored) {
                            }
                        }
                        if (callback != null) callback.onPlayingChanged(true);
                        scheduleNoFrameWatchdog();
                    }
                    break;

                case MediaPlayer.Event.Paused:
                    if (!pendingPausedFirstFrame && callback != null) {
                        callback.onPlayingChanged(false);
                    }
                    break;

                case MediaPlayer.Event.TimeChanged:
                    if (pendingPausedFirstFrame) {
                        if (timeChanged >= 120L || realFrameRendered) {
                            mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
                            finishPausedFirstFrame();
                        }
                    } else if (!pausedAtInitialFrame && timeChanged >= 0L) {
                        lastTimeMs = (int) Math.min(Integer.MAX_VALUE, timeChanged);
                    }
                    ensurePreparedNotified();
                    break;

                case MediaPlayer.Event.EndReached:
                    mainHandler.removeCallbacks(noFrameWatchdogRunnable);
                    if (looping) {
                        restartFromBeginning();
                    } else {
                        endReached = true;
                        if (callback != null) {
                            callback.onPlayingChanged(false);
                            callback.onEndReached();
                        }
                    }
                    break;

                case MediaPlayer.Event.EncounteredError:
                    mainHandler.removeCallbacks(noFrameWatchdogRunnable);
                    mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
                    if (usingHwDecoder && !swFallbackAttempted && currentFile != null) {
                        swFallbackAttempted = true;
                        loadInternal(currentFile, !pendingPausedFirstFrame, muted, false, Math.max(0L, lastTimeMs));
                    } else if (callback != null) {
                        callback.onError();
                    }
                    break;
            }
        });
    }

    private void updateDurationFromPlayer() {
        if (released || mediaPlayer == null) return;
        try {
            long len = mediaPlayer.getLength();
            if (len > 0L) {
                cachedDurationMs = (int) Math.min(Integer.MAX_VALUE, len);
            }
        } catch (Throwable ignored) {
        }
    }

    private void ensurePreparedNotified() {
        if (!prepared && !released) {
            updateDurationFromPlayer();
            prepared = true;
            if (callback != null) {
                callback.onPrepared(cachedDurationMs);
            }
        }
    }

    private void markFirstFrameRendered() {
        if (!firstFrameNotified && !released) {
            firstFrameNotified = true;
            if (callback != null) {
                callback.onFirstFrameRendered();
            }
        }
    }

    private void finishPausedFirstFrame() {
        if (!pendingPausedFirstFrame || released || mediaPlayer == null) return;
        pendingPausedFirstFrame = false;
        pausedAtInitialFrame = true;
        mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
            }
        } catch (Throwable ignored) {
        }
        lastTimeMs = 0;
        applyVolumeInternal();
        if (callback != null) {
            callback.onPlayingChanged(false);
        }
    }
}
