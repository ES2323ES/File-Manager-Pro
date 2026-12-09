package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * מעטפת מנוע LibVLC ייעודית להשמעת קובצי MTS / M2TS / TS בצורה חלקה,
 * עם מנגנון זיהוי פריימים אמיתי, גיבוי אוטומטי מפענוח חומרה לתוכנה ודילוג מהיר.
 */
public final class VlcMtsPlayerHelper {

    private static final ExecutorService VLC_RELEASE_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vlc-native-release");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicInteger PENDING_RELEASE_TASKS = new AtomicInteger(0);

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
    private SurfaceTexture attachedSurfaceTexture;
    private int attachedWidth = 0;
    private int attachedHeight = 0;
    private boolean voutAttached = false;

    private volatile boolean released = false;
    private final AtomicBoolean releaseRequested = new AtomicBoolean(false);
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
    private boolean usingNoDirectRender = false;
    private boolean directRenderFallbackAttempted = false;
    private boolean swFallbackAttempted = false;
    private boolean pendingLoadAfterAttach = false;
    private boolean pendingAutoPlayAfterAttach = false;
    private long pendingSeekAfterReloadMs = -1L;
    private float playbackSpeed = 1.0f;
    private int cachedDurationMs = 0;
    private int lastTimeMs = 0;
    private boolean videoTrackProbed = false;

    private int preProbedW = 0;
    private int preProbedH = 0;
    private float preProbedSar = 1.0f;
    private boolean preProbedInterlaced = false;
    private boolean streamInterlaced = false;

    private int knownVideoW = 0;
    private int knownVideoH = 0;
    private float knownSar = 1.0f;
    private int reportedVideoW = 0;
    private int reportedVideoH = 0;
    private float reportedSar = 1.0f;
    private int lastAppliedWinW = 0;
    private int lastAppliedWinH = 0;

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
            triggerDecoderFallback(false);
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
                if (!released) {
                    syncVideoSize(effW, effH, sar);
                }
            });
        };
        ArrayList<String> options = new ArrayList<>();
        options.add("--file-caching=1500");
        options.add("--android-display-chroma=RV32");
        options.add("--deinterlace=-1");
        options.add("--deinterlace-mode=yadif");
        options.add("--swscale-mode=2");
        options.add("--avcodec-skiploopfilter=0");
        options.add("--avcodec-threads=0");
        options.add("--no-video-title-show");
        this.libVLC = new LibVLC(context.getApplicationContext(), options);
        this.mediaPlayer = new MediaPlayer(this.libVLC);
        this.mediaPlayer.setEventListener(this::handleVlcEvent);
    }

    public void preApplyVideoGeometry(int width, int height, float sar, boolean interlaced) {
        if (released) return;
        this.streamInterlaced = interlaced;
        this.preProbedInterlaced = interlaced;
        if (width > 0 && height > 0) {
            float safeSar = (sar > 0.05f && !Float.isNaN(sar) && !Float.isInfinite(sar)) ? sar : 1.0f;
            this.preProbedW = width;
            this.preProbedH = height;
            this.preProbedSar = safeSar;
            this.knownVideoW = width;
            this.knownVideoH = height;
            this.knownSar = safeSar;
            applyMatchedWindowSize(true);
        }
    }

    public void setStreamInterlacedHint(boolean interlaced) {
        if (released) return;
        this.streamInterlaced = interlaced;
        this.preProbedInterlaced = interlaced;
    }

    public void attachSurface(Surface surface, int width, int height) {
        attachSurfaceTexture(surface == this.attachedSurface ? this.attachedSurfaceTexture : null, surface, width, height);
    }

    public void attachSurfaceTexture(SurfaceTexture surfaceTexture, Surface surface, int width, int height) {
        if (released || mediaPlayer == null) return;
        this.attachedSurfaceTexture = surfaceTexture;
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
            lastAppliedWinW = 0;
            lastAppliedWinH = 0;
            applyMatchedWindowSizeLocked(vout, true, false);
            vout.setVideoSurface(surface, null);
            applyMatchedWindowSizeLocked(vout, true, true);
            vout.attachViews(layoutListener);
            voutAttached = true;
            if (pendingLoadAfterAttach && currentFile != null) {
                File fileToLoad = currentFile;
                boolean autoStart = pendingAutoPlayAfterAttach;
                boolean useHw = usingHwDecoder;
                boolean noDr = usingNoDirectRender;
                long resumeMs = Math.max(0L, pendingSeekAfterReloadMs);
                pendingLoadAfterAttach = false;
                loadInternal(fileToLoad, autoStart, muted, useHw, noDr, resumeMs);
            }
        }
    }

    public void updateWindowSize(int width, int height) {
        if (width > 0) this.attachedWidth = width;
        if (height > 0) this.attachedHeight = height;
        applyMatchedWindowSize(true);
    }

    public void detachSurface() {
        this.attachedSurface = null;
        this.attachedSurfaceTexture = null;
        this.lastAppliedWinW = 0;
        this.lastAppliedWinH = 0;
        if (mediaPlayer != null && voutAttached) {
            try {
                mediaPlayer.getVLCVout().detachViews();
            } catch (Throwable ignored) {
            }
            voutAttached = false;
        }
    }

    private void applyMatchedWindowSize() {
        applyMatchedWindowSize(false);
    }

    private void applyMatchedWindowSize(boolean forceBufferSync) {
        if (released || mediaPlayer == null) return;
        try {
            applyMatchedWindowSizeLocked(mediaPlayer.getVLCVout(), forceBufferSync, voutAttached);
        } catch (Throwable ignored) {
        }
    }

    static int[] computeMatchedBufferSize(int videoW, int videoH, float sar, int viewW, int viewH) {
        if (videoW > 0 && videoH > 0) {
            float safeSar = (sar > 0.05f && !Float.isNaN(sar) && !Float.isInfinite(sar)) ? sar : 1.0f;
            int dispW;
            int dispH;
            if (safeSar >= 1.0f) {
                dispW = Math.max(1, Math.round((float) videoW * safeSar));
                dispH = videoH;
            } else {
                dispW = videoW;
                dispH = Math.max(1, Math.round((float) videoH / safeSar));
            }
            int maxDim = Math.max(dispW, dispH);
            if (maxDim > 3840) {
                float down = 3840f / (float) maxDim;
                dispW = Math.max(1, Math.round((float) dispW * down));
                dispH = Math.max(1, Math.round((float) dispH * down));
            }
            return new int[]{dispW, dispH};
        }
        return new int[]{Math.max(0, viewW), Math.max(0, viewH)};
    }

    private void applyMatchedWindowSizeLocked(IVLCVout vout, boolean forceBufferSync, boolean updateVout) {
        if (mediaPlayer == null) return;
        int[] target = computeMatchedBufferSize(knownVideoW, knownVideoH, knownSar, attachedWidth, attachedHeight);
        int winW = target[0];
        int winH = target[1];
        if (winW > 0 && winH > 0) {
            boolean sizeChanged = (winW != lastAppliedWinW || winH != lastAppliedWinH);
            if (attachedSurfaceTexture != null && (forceBufferSync || sizeChanged)) {
                try {
                    attachedSurfaceTexture.setDefaultBufferSize(winW, winH);
                } catch (Throwable ignored) {
                }
            }
            if (updateVout && vout != null && (forceBufferSync || sizeChanged)) {
                lastAppliedWinW = winW;
                lastAppliedWinH = winH;
                try {
                    mediaPlayer.setAspectRatio(null);
                    mediaPlayer.setScale(0f);
                } catch (Throwable ignored) {
                }
                vout.setWindowSize(winW, winH);
            }
        }
    }

    private void syncVideoSize(int width, int height, float sar) {
        if (released || width <= 0 || height <= 0) return;
        float safeSar = (sar > 0.05f && !Float.isNaN(sar) && !Float.isInfinite(sar)) ? sar : 1.0f;
        boolean upgradedSar = (knownVideoW == width && knownVideoH == height
                && Math.abs(knownSar - safeSar) > 0.005f
                && Math.abs(knownSar - 1.0f) < 0.005f);
        if (knownVideoW <= 0 || knownVideoH <= 0 || upgradedSar
                || knownVideoW != width || knownVideoH != height) {
            knownVideoW = width;
            knownVideoH = height;
            knownSar = safeSar;
            applyMatchedWindowSize(true);
        }
        if (reportedVideoW != knownVideoW || reportedVideoH != knownVideoH
                || Math.abs(reportedSar - knownSar) > 0.005f) {
            reportedVideoW = knownVideoW;
            reportedVideoH = knownVideoH;
            reportedSar = knownSar;
            if (callback != null) {
                callback.onVideoSizeChanged(reportedVideoW, reportedVideoH, reportedSar);
            }
        }
    }

    private void probeVideoTrackIfNeeded() {
        if (released || mediaPlayer == null || videoTrackProbed) return;
        if (knownVideoW > 0 && knownVideoH > 0 && Math.abs(knownSar - 1.0f) >= 0.005f) {
            videoTrackProbed = true;
            return;
        }
        try {
            IMedia.VideoTrack vtrack = mediaPlayer.getCurrentVideoTrack();
            if (vtrack != null && vtrack.width > 0 && vtrack.height > 0) {
                videoTrackProbed = true;
                boolean rotatedSwap = vtrack.orientation == IMedia.VideoTrack.Orientation.LeftBottom
                        || vtrack.orientation == IMedia.VideoTrack.Orientation.RightTop;
                int w = rotatedSwap ? vtrack.height : vtrack.width;
                int h = rotatedSwap ? vtrack.width : vtrack.height;
                float vtSar = (vtrack.sarNum > 0 && vtrack.sarDen > 0)
                        ? ((float) vtrack.sarNum / (float) vtrack.sarDen)
                        : 1.0f;
                if (knownVideoW <= 0 || knownVideoH <= 0
                        || (Math.abs(knownSar - 1.0f) < 0.005f && Math.abs(vtSar - 1.0f) >= 0.005f)) {
                    syncVideoSize(w, h, vtSar);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public void setLooping(boolean looping) {
        this.looping = looping;
    }

    public boolean isEndReached() {
        return endReached;
    }

    public boolean isReleased() {
        return released;
    }

    public static boolean hasPendingReleaseTasks() {
        return PENDING_RELEASE_TASKS.get() > 0;
    }

    public void notifyExternalFrameRendered() {
        if (released) return;
        realFrameRendered = true;
        if (!videoTrackProbed) {
            probeVideoTrackIfNeeded();
        }
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);
        markFirstFrameRendered();
        if (pendingPausedFirstFrame) {
            mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
            finishPausedFirstFrame();
        }
    }

    public void load(File file, boolean autoPlay, boolean startMuted) {
        this.directRenderFallbackAttempted = false;
        this.swFallbackAttempted = false;
        if (this.currentFile != null && !this.currentFile.equals(file)) {
            this.preProbedW = 0;
            this.preProbedH = 0;
            this.preProbedSar = 1.0f;
            this.preProbedInterlaced = false;
            this.streamInterlaced = false;
        }
        boolean preferNoDirectRender = streamInterlaced && (preProbedH <= 0 || preProbedH <= 1088);
        loadInternal(file, autoPlay, startMuted, true, preferNoDirectRender, 0L);
    }

    private void triggerDecoderFallback(boolean preservePausedState) {
        if (released || mediaPlayer == null || currentFile == null) return;
        long resumePos = Math.max(0L, lastTimeMs);
        boolean autoStart = preservePausedState ? !pendingPausedFirstFrame : true;
        if (usingHwDecoder && usingNoDirectRender && !directRenderFallbackAttempted) {
            directRenderFallbackAttempted = true;
            loadInternal(currentFile, autoStart, muted, true, false, resumePos);
        } else if (usingHwDecoder && !swFallbackAttempted) {
            swFallbackAttempted = true;
            loadInternal(currentFile, autoStart, muted, false, false, resumePos);
        } else if (callback != null) {
            callback.onError();
        }
    }

    private void loadInternal(File file, boolean autoPlay, boolean startMuted,
                              boolean hwDecoder, boolean disableDirectRender, long resumeAtMs) {
        if (released || mediaPlayer == null || libVLC == null || file == null) return;
        mainHandler.removeCallbacks(pausedFirstFrameTimeoutRunnable);
        mainHandler.removeCallbacks(noFrameWatchdogRunnable);

        this.currentFile = file;
        this.usingHwDecoder = hwDecoder;
        this.usingNoDirectRender = hwDecoder && disableDirectRender;
        this.prepared = false;
        this.hasVout = false;
        this.videoTrackProbed = false;
        this.realFrameRendered = false;
        this.firstFrameNotified = false;
        this.pendingPausedFirstFrame = !autoPlay;
        this.pausedAtInitialFrame = false;
        this.endReached = false;
        this.muted = startMuted;
        this.knownVideoW = preProbedW;
        this.knownVideoH = preProbedH;
        this.knownSar = preProbedSar > 0f ? preProbedSar : 1.0f;
        this.streamInterlaced = preProbedInterlaced;
        this.reportedVideoW = 0;
        this.reportedVideoH = 0;
        this.reportedSar = 1.0f;
        this.lastAppliedWinW = 0;
        this.lastAppliedWinH = 0;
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
        boolean viewsCurrentlyAttached = false;
        if (voutAttached) {
            try {
                IVLCVout vout = mediaPlayer.getVLCVout();
                viewsCurrentlyAttached = vout != null && vout.areViewsAttached();
            } catch (Throwable ignored) {
            }
        }
        if (!viewsCurrentlyAttached) {
            voutAttached = false;
            attachSurfaceTexture(attachedSurfaceTexture, attachedSurface, attachedWidth, attachedHeight);
        } else {
            applyMatchedWindowSize(true);
        }

        Media media = new Media(libVLC, file.getAbsolutePath());
        media.setHWDecoderEnabled(hwDecoder, false);
        if (!hwDecoder) {
            media.addOption(":no-hw-dec");
        } else if (this.usingNoDirectRender) {
            media.addOption(":no-mediacodec-dr");
        }
        media.addOption(":file-caching=1500");
        media.addOption(":android-display-chroma=RV32");
        media.addOption(":deinterlace=" + (streamInterlaced ? "1" : "-1"));
        media.addOption(":deinterlace-mode=yadif");
        media.addOption(":swscale-mode=2");
        media.addOption(":avcodec-skiploopfilter=0");
        media.addOption(":avcodec-threads=0");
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
            long delayMs = usingNoDirectRender ? 2800L : 3600L;
            mainHandler.postDelayed(noFrameWatchdogRunnable, delayMs);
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
        loadInternal(currentFile, true, muted, usingHwDecoder, usingNoDirectRender, 0L);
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
        if (!releaseRequested.compareAndSet(false, true)) return;
        released = true;
        mainHandler.removeCallbacksAndMessages(null);
        final MediaPlayer mp = mediaPlayer;
        final LibVLC vlc = libVLC;
        final boolean wasVoutAttached = voutAttached;
        mediaPlayer = null;
        libVLC = null;
        voutAttached = false;
        attachedSurface = null;
        attachedSurfaceTexture = null;
        lastAppliedWinW = 0;
        lastAppliedWinH = 0;

        if (mp != null) {
            try {
                mp.setEventListener(null);
            } catch (Throwable ignored) {
            }
            if (wasVoutAttached) {
                try {
                    mp.getVLCVout().detachViews();
                } catch (Throwable ignored) {
                }
            }
        }
        if (mp == null && vlc == null) return;
        PENDING_RELEASE_TASKS.incrementAndGet();
        VLC_RELEASE_EXECUTOR.execute(() -> {
            try {
                if (mp != null) {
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
            } finally {
                PENDING_RELEASE_TASKS.decrementAndGet();
            }
        });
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
                        probeVideoTrackIfNeeded();
                        applyMatchedWindowSize();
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
                    probeVideoTrackIfNeeded();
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
                    probeVideoTrackIfNeeded();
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
                    triggerDecoderFallback(true);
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
