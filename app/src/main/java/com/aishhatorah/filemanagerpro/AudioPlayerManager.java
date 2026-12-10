package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * סעיפים 6, 22, 46 + 0.4.0: מנהל ניגון אודיו מתקדם המבוסס על Media3 ExoPlayer אסינכרוני
 * (ללא תקיעות prepare על ה-UI, עם KaraokeAudioProcessor משולב בשרשרת ה-PCM):
 * כולל תור השמעה דינאמי, טעינת עטיפת אלבום אסינכרונית ברקע, טיימר שינה, אקולייזר ובאס-בוסט.
 */
@OptIn(markerClass = UnstableApi.class)
public class AudioPlayerManager {

    public static final int REPEAT_OFF = 0;
    public static final int REPEAT_ONE = 1;
    public static final int REPEAT_FOLDER = 2;

    public interface PlaybackListener {
        void onPlaybackStateChanged();
    }

    private static final AudioPlayerManager INSTANCE = new AudioPlayerManager();

    public static AudioPlayerManager getInstance() {
        return INSTANCE;
    }

    private final Set<PlaybackListener> listeners = new CopyOnWriteArraySet<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<File> playlist = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, String> titleCache = new ConcurrentHashMap<>();
    private final ExecutorService metadataExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger trackLoadGen = new AtomicInteger(0);
    private final KaraokeAudioProcessor karaokeProcessor = new KaraokeAudioProcessor();

    private ExoPlayer exoPlayer;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private int lastAudioSessionId = C.AUDIO_SESSION_ID_UNSET;
    private int selectedPresetIndex = -1;
    private short bassStrength = 0;
    private short[] customBandLevels = null;

    private volatile File currentFile;
    private volatile int currentIndex = -1;
    private volatile Bitmap currentArtwork;
    private volatile float playbackSpeed = 1.0f;
    private volatile int repeatMode = REPEAT_FOLDER;
    private volatile boolean prepared = false;
    private volatile int cachedDurationMs = 0;
    private volatile int cachedPositionMs = 0;
    private volatile boolean cachedIsPlaying = false;
    private int consecutiveErrorCount = 0;

    private long sleepEndEpochMs = 0L;
    private final Runnable sleepCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (sleepEndEpochMs <= 0L) return;
            long rem = sleepEndEpochMs - System.currentTimeMillis();
            if (rem <= 0L) {
                sleepEndEpochMs = 0L;
                runOnMain(() -> {
                    if (exoPlayer != null && exoPlayer.isPlaying()) {
                        exoPlayer.pause();
                    }
                    cachedIsPlaying = false;
                    if (lastAppContext != null) {
                        syncForegroundService(lastAppContext);
                    }
                    notifyListeners();
                });
            } else {
                mainHandler.postDelayed(this, Math.min(rem, 1000L));
            }
        }
    };
    private Context lastAppContext;

    private AudioPlayerManager() {
    }

    private void runOnMain(Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            mainHandler.post(task);
        }
    }

    public static boolean isDeviceSilenced(Context context) {
        return false;
    }

    public boolean isPausedByDeviceSilence() {
        return false;
    }

    public void addListener(PlaybackListener l) {
        if (l != null) listeners.add(l);
    }

    public void removeListener(PlaybackListener l) {
        if (l != null) listeners.remove(l);
    }

    private void notifyListeners() {
        runOnMain(() -> {
            for (PlaybackListener l : listeners) {
                try {
                    l.onPlaybackStateChanged();
                } catch (Exception ignored) {
                }
            }
        });
    }

    public boolean hasActiveSession() {
        return currentFile != null && (exoPlayer != null || prepared);
    }

    public boolean isPlaying() {
        if (Looper.myLooper() == Looper.getMainLooper() && exoPlayer != null) {
            try {
                boolean now = exoPlayer.isPlaying();
                cachedIsPlaying = now;
                return now;
            } catch (Throwable ignored) {
            }
        }
        return cachedIsPlaying;
    }

    public File getCurrentFile() {
        return currentFile;
    }

    public static String stripExtension(String name) {
        if (name == null) return "";
        String trimmed = name.trim();
        int dot = trimmed.lastIndexOf('.');
        if (dot > 0 && dot < trimmed.length() - 1) {
            return trimmed.substring(0, dot);
        }
        return trimmed;
    }

    public static String resolveFallbackTitle(String filename) {
        return stripExtension(filename);
    }

    public String getDisplayTitle(File file) {
        if (file == null) return "";
        final String path = file.getAbsolutePath();
        String cached = titleCache.get(path);
        if (cached != null) return cached;
        final String fallback = resolveFallbackTitle(file.getName());
        titleCache.put(path, fallback);
        if (file.isFile()) {
            try {
                metadataExecutor.execute(() -> {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    try {
                        mmr.setDataSource(path);
                        String tagTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                        if (tagTitle != null) {
                            String clean = tagTitle.trim();
                            if (!clean.isEmpty() && !clean.equals(fallback)) {
                                titleCache.put(path, clean);
                                if (lastAppContext != null && currentFile != null
                                        && path.equals(currentFile.getAbsolutePath())) {
                                    mainHandler.post(() -> {
                                        if (lastAppContext != null) syncForegroundService(lastAppContext);
                                        notifyListeners();
                                    });
                                } else {
                                    notifyListeners();
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        try {
                            mmr.release();
                        } catch (Throwable ignored) {
                        }
                    }
                });
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

    public String getCurrentDisplayTitle() {
        return currentFile != null ? getDisplayTitle(currentFile) : "";
    }

    public Bitmap getCurrentArtwork() {
        return currentArtwork;
    }

    public float getPlaybackSpeed() {
        return playbackSpeed;
    }

    public int getRepeatMode() {
        return repeatMode;
    }

    public boolean isKaraokeEnabled() {
        return karaokeProcessor.isKaraokeEnabled();
    }

    public boolean isCurrentTrackMono() {
        return karaokeProcessor.isCurrentTrackMono();
    }

    public void setKaraokeEnabled(boolean enabled) {
        karaokeProcessor.setKaraokeEnabled(enabled);
        notifyListeners();
    }

    public boolean toggleKaraoke() {
        boolean next = !karaokeProcessor.isKaraokeEnabled();
        karaokeProcessor.setKaraokeEnabled(next);
        notifyListeners();
        return next;
    }

    public List<File> getPlaylistSnapshot() {
        return new ArrayList<>(playlist);
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public int getCurrentTrackNumber() {
        if (playlist.isEmpty() || currentIndex < 0) return 1;
        return Math.min(playlist.size(), currentIndex + 1);
    }

    public int getFolderTrackCount() {
        return Math.max(1, playlist.size());
    }

    public int getDurationMs() {
        if (Looper.myLooper() == Looper.getMainLooper() && exoPlayer != null) {
            try {
                long d = exoPlayer.getDuration();
                if (d != C.TIME_UNSET && d > 0) {
                    cachedDurationMs = (int) Math.min(Integer.MAX_VALUE, d);
                }
            } catch (Throwable ignored) {
            }
        }
        return cachedDurationMs;
    }

    public int getCurrentPositionMs() {
        if (Looper.myLooper() == Looper.getMainLooper() && exoPlayer != null) {
            try {
                long p = Math.max(0L, exoPlayer.getCurrentPosition());
                cachedPositionMs = (int) Math.min(Integer.MAX_VALUE, p);
            } catch (Throwable ignored) {
            }
        }
        return cachedPositionMs;
    }

    // ==================== תור ניגון דינאמי (סעיף 22) ====================

    public void playTrackAt(Context context, int idx) {
        if (idx < 0 || idx >= playlist.size()) return;
        currentIndex = idx;
        consecutiveErrorCount = 0;
        loadAndStartTrack(context.getApplicationContext(), playlist.get(idx));
    }

    public void addToQueue(Context context, File file) {
        if (file == null || !file.exists()) return;
        for (File f : playlist) {
            if (f.getAbsolutePath().equals(file.getAbsolutePath())) return;
        }
        playlist.add(file);
        notifyListeners();
    }

    public void removeFromQueue(int idx) {
        if (idx < 0 || idx >= playlist.size() || playlist.size() <= 1) return;
        if (idx == currentIndex) return;
        playlist.remove(idx);
        if (idx < currentIndex) currentIndex--;
        notifyListeners();
    }

    public void moveQueueItem(int fromIdx, int toIdx) {
        if (fromIdx < 0 || toIdx < 0 || fromIdx >= playlist.size() || toIdx >= playlist.size() || fromIdx == toIdx) return;
        File current = (currentIndex >= 0 && currentIndex < playlist.size()) ? playlist.get(currentIndex) : null;
        File item = playlist.remove(fromIdx);
        playlist.add(toIdx, item);
        if (current != null) {
            for (int i = 0; i < playlist.size(); i++) {
                if (playlist.get(i).getAbsolutePath().equals(current.getAbsolutePath())) {
                    currentIndex = i;
                    break;
                }
            }
        }
        notifyListeners();
    }

    // ==================== טיימר שינה (סעיף 22) ====================

    public void setSleepTimerMinutes(Context context, int minutes) {
        lastAppContext = context != null ? context.getApplicationContext() : lastAppContext;
        mainHandler.removeCallbacks(sleepCheckRunnable);
        if (minutes <= 0) {
            sleepEndEpochMs = 0L;
        } else {
            sleepEndEpochMs = System.currentTimeMillis() + (minutes * 60_000L);
            mainHandler.postDelayed(sleepCheckRunnable, 1000L);
        }
        notifyListeners();
    }

    public long getSleepTimerRemainingMs() {
        if (sleepEndEpochMs <= 0L) return 0L;
        return Math.max(0L, sleepEndEpochMs - System.currentTimeMillis());
    }

    // ==================== אקולייזר ובאס בוסט (סעיף 22) ====================

    public static boolean shouldEnableEqualizer(int selectedPresetIndex, short[] customBandLevels) {
        return selectedPresetIndex >= 0 || customBandLevels != null;
    }

    public boolean isEqualizerActive() {
        return shouldEnableEqualizer(selectedPresetIndex, customBandLevels);
    }

    private void attachAudioEffects(int sessionId) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) return;
        if (equalizer != null && lastAudioSessionId == sessionId) {
            return;
        }
        releaseAudioEffects();
        lastAudioSessionId = sessionId;
        try {
            equalizer = new Equalizer(0, sessionId);
            boolean eqActive = isEqualizerActive();
            short bands = equalizer.getNumberOfBands();
            if (customBandLevels != null && customBandLevels.length == bands) {
                for (short i = 0; i < bands; i++) {
                    equalizer.setBandLevel(i, customBandLevels[i]);
                }
            } else if (selectedPresetIndex >= 0 && selectedPresetIndex < equalizer.getNumberOfPresets()) {
                equalizer.usePreset((short) selectedPresetIndex);
            } else {
                for (short i = 0; i < bands; i++) {
                    equalizer.setBandLevel(i, (short) 0);
                }
            }
            equalizer.setEnabled(eqActive);

            bassBoost = new BassBoost(0, sessionId);
            bassBoost.setEnabled(bassStrength > 0);
            if (bassBoost.getStrengthSupported()) {
                bassBoost.setStrength(bassStrength);
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseAudioEffects() {
        try { if (equalizer != null) equalizer.release(); } catch (Throwable ignored) {}
        try { if (bassBoost != null) bassBoost.release(); } catch (Throwable ignored) {}
        equalizer = null;
        bassBoost = null;
        lastAudioSessionId = C.AUDIO_SESSION_ID_UNSET;
    }

    public int getEqBandCount() {
        try { return equalizer != null ? equalizer.getNumberOfBands() : 0; } catch (Throwable t) { return 0; }
    }

    public short getEqMinLevel() {
        try { return equalizer != null ? equalizer.getBandLevelRange()[0] : -1500; } catch (Throwable t) { return -1500; }
    }

    public short getEqMaxLevel() {
        try { return equalizer != null ? equalizer.getBandLevelRange()[1] : 1500; } catch (Throwable t) { return 1500; }
    }

    public int getEqCenterFreqHz(short band) {
        try { return equalizer != null ? equalizer.getCenterFreq(band) / 1000 : 1000; } catch (Throwable t) { return 1000; }
    }

    public short getEqBandLevel(short band) {
        try {
            if (customBandLevels != null && band >= 0 && band < customBandLevels.length) {
                return customBandLevels[band];
            }
            if (!isEqualizerActive()) {
                return 0;
            }
            return equalizer != null ? equalizer.getBandLevel(band) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    public void setEqBandLevel(short band, short level) {
        try {
            if (equalizer != null) {
                short count = equalizer.getNumberOfBands();
                if (band < 0 || band >= count) return;
                short min = getEqMinLevel();
                short max = getEqMaxLevel();
                short clamped = (short) Math.max(min, Math.min(max, level));
                if (customBandLevels == null || customBandLevels.length != count) {
                    customBandLevels = new short[count];
                    for (short i = 0; i < count; i++) {
                        customBandLevels[i] = selectedPresetIndex >= 0 ? equalizer.getBandLevel(i) : 0;
                        equalizer.setBandLevel(i, customBandLevels[i]);
                    }
                }
                customBandLevels[band] = clamped;
                equalizer.setEnabled(true);
                equalizer.setBandLevel(band, clamped);
                selectedPresetIndex = -1;
            }
        } catch (Throwable ignored) {
        }
    }

    public List<String> getEqPresetNames() {
        List<String> list = new ArrayList<>();
        try {
            if (equalizer != null) {
                short n = equalizer.getNumberOfPresets();
                for (short i = 0; i < n; i++) list.add(equalizer.getPresetName(i));
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    public void applyEqPreset(int presetIdx) {
        try {
            if (equalizer != null && presetIdx >= 0 && presetIdx < equalizer.getNumberOfPresets()) {
                selectedPresetIndex = presetIdx;
                customBandLevels = null;
                equalizer.setEnabled(true);
                equalizer.usePreset((short) presetIdx);
            }
        } catch (Throwable ignored) {
        }
    }

    public short getBassBoostStrength() {
        return bassStrength;
    }

    public void setBassBoostStrength(short strength) {
        this.bassStrength = (short) Math.max(0, Math.min(1000, strength));
        try {
            if (bassBoost != null) {
                bassBoost.setEnabled(this.bassStrength > 0);
                if (bassBoost.getStrengthSupported()) bassBoost.setStrength(this.bassStrength);
            }
        } catch (Throwable ignored) {
        }
    }

    public int getSelectedEqPresetIndex() {
        return selectedPresetIndex;
    }

    public void resetEqualizerToDefault() {
        selectedPresetIndex = -1;
        customBandLevels = null;
        try {
            if (equalizer != null) {
                short count = equalizer.getNumberOfBands();
                for (short i = 0; i < count; i++) {
                    equalizer.setBandLevel(i, (short) 0);
                }
                equalizer.setEnabled(false);
            }
        } catch (Throwable ignored) {
        }
        bassStrength = 0;
        try {
            if (bassBoost != null) {
                if (bassBoost.getStrengthSupported()) {
                    bassBoost.setStrength((short) 0);
                }
                bassBoost.setEnabled(false);
            }
        } catch (Throwable ignored) {
        }
        notifyListeners();
    }

    // ==================== Playback Core (ExoPlayer אסינכרוני) ====================

    private void ensurePlayerCreated(Context appCtx) {
        if (exoPlayer != null) return;
        DefaultRenderersFactory rf = new DefaultRenderersFactory(appCtx) {
            @Nullable
            @Override
            protected AudioSink buildAudioSink(
                    @NonNull Context context,
                    boolean enableFloatOutput,
                    boolean enableAudioTrackPlaybackParams
            ) {
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new AudioProcessor[]{karaokeProcessor})
                        .build();
            }
        };
        exoPlayer = new ExoPlayer.Builder(appCtx, rf)
                .setLooper(Looper.getMainLooper())
                .build();
        AudioAttributes audioAttrs = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();
        exoPlayer.setAudioAttributes(audioAttrs, true);
        exoPlayer.setHandleAudioBecomingNoisy(true);

        exoPlayer.addListener(new Player.Listener() {
            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                attachAudioEffects(audioSessionId);
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                Context ctx = lastAppContext;
                if (playbackState == Player.STATE_READY) {
                    prepared = true;
                    consecutiveErrorCount = 0;
                    if (exoPlayer != null) {
                        long dur = exoPlayer.getDuration();
                        cachedDurationMs = (dur != C.TIME_UNSET && dur > 0)
                                ? (int) Math.min(Integer.MAX_VALUE, dur) : 0;
                        cachedPositionMs = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, exoPlayer.getCurrentPosition()));
                        cachedIsPlaying = exoPlayer.isPlaying();
                        attachAudioEffects(exoPlayer.getAudioSessionId());
                    }
                    if (ctx != null) syncForegroundService(ctx);
                    notifyListeners();
                } else if (playbackState == Player.STATE_ENDED) {
                    cachedIsPlaying = false;
                    if (ctx != null) {
                        handleTrackCompleted(ctx);
                    }
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                cachedIsPlaying = isPlaying;
                if (lastAppContext != null) syncForegroundService(lastAppContext);
                notifyListeners();
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                Context ctx = lastAppContext;
                if (ctx != null) {
                    AppLogger.error(ctx, "Audio", "ExoPlayer error playing track", error);
                }
                prepared = false;
                cachedIsPlaying = false;
                consecutiveErrorCount++;
                if (ctx != null) {
                    Toast.makeText(ctx, ctx.getString(R.string.audio_playback_error), Toast.LENGTH_SHORT).show();
                    syncForegroundService(ctx);
                }
                notifyListeners();
            }
        });
    }

    public void playOrAttachFile(Context context, File file) {
        if (file == null || !file.exists()) return;
        final Context appCtx = context.getApplicationContext();
        lastAppContext = appCtx;
        consecutiveErrorCount = 0;

        if (currentFile != null
                && currentFile.getAbsolutePath().equals(file.getAbsolutePath())
                && exoPlayer != null) {
            runOnMain(() -> {
                if (exoPlayer == null) {
                    buildFolderPlaylistAsync(file);
                    loadAndStartTrack(appCtx, file);
                    return;
                }
                if (!exoPlayer.isPlaying()) {
                    exoPlayer.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
                    exoPlayer.play();
                    cachedIsPlaying = true;
                }
                syncForegroundService(appCtx);
                notifyListeners();
            });
            return;
        }

        // טוען את השיר שנבחר מיד ואת רשימת התיקייה ברקע כדי לא לתקוע את ה-UI בפתיחה
        playlist.clear();
        playlist.add(file);
        currentIndex = 0;
        buildFolderPlaylistAsync(file);
        loadAndStartTrack(appCtx, file);
    }

    private void buildFolderPlaylistAsync(final File target) {
        final File parent = target.getParentFile();
        if (parent == null || !parent.exists() || !parent.isDirectory()) return;
        try {
            metadataExecutor.execute(() -> {
                File[] siblings = parent.listFiles();
                if (siblings == null || siblings.length == 0) return;
                List<File> found = new ArrayList<>();
                for (File f : siblings) {
                    if (f != null && f.isFile() && isAudioFileName(f.getName())) {
                        found.add(f);
                    }
                }
                if (found.isEmpty()) return;
                Collections.sort(found, (a, b) -> StorageUtils.compareHebrewFirst(a.getName(), b.getName()));
                runOnMain(() -> {
                    if (currentFile == null || !currentFile.getAbsolutePath().equals(target.getAbsolutePath())) {
                        return;
                    }
                    playlist.clear();
                    playlist.addAll(found);
                    int foundIdx = 0;
                    String targetPath = target.getAbsolutePath();
                    for (int i = 0; i < found.size(); i++) {
                        if (found.get(i).getAbsolutePath().equals(targetPath)) {
                            foundIdx = i;
                            break;
                        }
                    }
                    currentIndex = foundIdx;
                    if (lastAppContext != null && prepared) {
                        syncForegroundService(lastAppContext);
                    }
                    notifyListeners();
                });
            });
        } catch (Throwable ignored) {
        }
    }

    private void loadAndStartTrack(Context appCtx, File file) {
        if (file == null || !file.exists()) return;
        lastAppContext = appCtx;
        final int loadGen = trackLoadGen.incrementAndGet();
        currentFile = file;
        currentArtwork = null;
        cachedDurationMs = 0;
        cachedPositionMs = 0;
        cachedIsPlaying = true;
        prepared = false;

        // חילוץ תמונת אלבום ברקע — מונע תקיעה של ה-UI
        try {
            metadataExecutor.execute(() -> {
                Bitmap art = FileThumbnailLoader.extractAudioEmbeddedArt(file, 720);
                runOnMain(() -> {
                    if (trackLoadGen.get() != loadGen || currentFile == null
                            || !file.getAbsolutePath().equals(currentFile.getAbsolutePath())) {
                        return;
                    }
                    currentArtwork = art;
                    syncForegroundService(appCtx);
                    notifyListeners();
                });
            });
        } catch (Throwable ignored) {
        }

        runOnMain(() -> {
            if (trackLoadGen.get() != loadGen) return;
            try {
                ensurePlayerCreated(appCtx);
                exoPlayer.stop();
                exoPlayer.clearMediaItems();
                exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)));
                exoPlayer.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
                exoPlayer.prepare();
                exoPlayer.setPlayWhenReady(true);
                prepared = true;
                syncForegroundService(appCtx);
                notifyListeners();
            } catch (Throwable e) {
                AppLogger.error(appCtx, "Audio", "Failed preparing track in ExoPlayer", e);
                releasePlayerOnly();
                notifyListeners();
            }
        });
    }

    private void handleTrackCompleted(Context appCtx) {
        if (repeatMode == REPEAT_ONE && currentFile != null) {
            if (exoPlayer != null) {
                exoPlayer.seekTo(0);
                exoPlayer.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
                exoPlayer.play();
                cachedIsPlaying = true;
                syncForegroundService(appCtx);
                notifyListeners();
                return;
            }
            loadAndStartTrack(appCtx, currentFile);
            return;
        }

        if (repeatMode == REPEAT_FOLDER && !playlist.isEmpty() && consecutiveErrorCount < playlist.size()) {
            currentIndex = (currentIndex + 1) % playlist.size();
            loadAndStartTrack(appCtx, playlist.get(currentIndex));
            return;
        }

        syncForegroundService(appCtx);
        notifyListeners();
    }

    public void setPlaybackSpeed(Context context, float speed) {
        this.playbackSpeed = Math.max(0.25f, Math.min(3.0f, speed));
        final Context appCtx = context != null ? context.getApplicationContext() : lastAppContext;
        runOnMain(() -> {
            if (exoPlayer != null) {
                try {
                    exoPlayer.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
                } catch (Throwable ignored) {
                }
            }
            if (appCtx != null) syncForegroundService(appCtx);
            notifyListeners();
        });
    }

    public void setRepeatMode(int mode) {
        this.repeatMode = mode;
        notifyListeners();
    }

    public int cycleRepeatMode() {
        repeatMode = (repeatMode + 1) % 3;
        notifyListeners();
        return repeatMode;
    }

    public void togglePlayPause(Context context) {
        if (currentFile == null) return;
        final Context appCtx = context != null ? context.getApplicationContext() : lastAppContext;
        if (appCtx != null) lastAppContext = appCtx;
        runOnMain(() -> {
            if (exoPlayer == null) {
                if (appCtx != null) loadAndStartTrack(appCtx, currentFile);
                return;
            }
            try {
                if (exoPlayer.isPlaying()) {
                    exoPlayer.pause();
                    cachedIsPlaying = false;
                } else {
                    if (exoPlayer.getPlaybackState() == Player.STATE_ENDED) {
                        exoPlayer.seekTo(0);
                    } else if (exoPlayer.getPlaybackState() == Player.STATE_IDLE) {
                        exoPlayer.prepare();
                    }
                    exoPlayer.setPlaybackParameters(new PlaybackParameters(playbackSpeed));
                    exoPlayer.play();
                    cachedIsPlaying = true;
                }
                if (appCtx != null) syncForegroundService(appCtx);
                notifyListeners();
            } catch (Throwable ignored) {
            }
        });
    }

    public void seekTo(int positionMs) {
        runOnMain(() -> {
            if (exoPlayer == null) return;
            try {
                int dur = getDurationMs();
                long clamped = dur > 0 ? Math.max(0, Math.min(dur, positionMs)) : Math.max(0, positionMs);
                exoPlayer.seekTo(clamped);
                cachedPositionMs = (int) Math.min(Integer.MAX_VALUE, clamped);
                if (lastAppContext != null) syncForegroundService(lastAppContext);
                notifyListeners();
            } catch (Throwable ignored) {
            }
        });
    }

    public void seekBy(int deltaMs) {
        seekTo(getCurrentPositionMs() + deltaMs);
    }

    public void playNext(Context context) {
        if (playlist.isEmpty() || currentFile == null) return;
        consecutiveErrorCount = 0;
        currentIndex = (currentIndex + 1) % playlist.size();
        loadAndStartTrack(context.getApplicationContext(), playlist.get(currentIndex));
    }

    public void playPrevious(Context context) {
        if (playlist.isEmpty() || currentFile == null) return;
        if (getCurrentPositionMs() > 4000) {
            seekTo(0);
            return;
        }
        consecutiveErrorCount = 0;
        currentIndex = (currentIndex - 1 + playlist.size()) % playlist.size();
        loadAndStartTrack(context.getApplicationContext(), playlist.get(currentIndex));
    }

    public void playPreviousTrackImmediate(Context context) {
        if (playlist.isEmpty() || currentFile == null) return;
        consecutiveErrorCount = 0;
        currentIndex = (currentIndex - 1 + playlist.size()) % playlist.size();
        loadAndStartTrack(context.getApplicationContext(), playlist.get(currentIndex));
    }

    public void stopAndDismiss(Context context) {
        mainHandler.removeCallbacks(sleepCheckRunnable);
        sleepEndEpochMs = 0L;
        trackLoadGen.incrementAndGet();
        karaokeProcessor.setKaraokeEnabled(false);
        runOnMain(this::releasePlayerOnly);
        currentFile = null;
        currentArtwork = null;
        cachedDurationMs = 0;
        cachedPositionMs = 0;
        cachedIsPlaying = false;
        if (context != null) {
            Intent stopIntent = new Intent(context.getApplicationContext(), AudioPlaybackService.class);
            stopIntent.setAction(AudioPlaybackService.ACTION_STOP_SERVICE);
            try {
                context.getApplicationContext().stopService(stopIntent);
            } catch (Exception ignored) {
            }
        }
        notifyListeners();
    }

    private void releasePlayerOnly() {
        prepared = false;
        cachedIsPlaying = false;
        releaseAudioEffects();
        if (exoPlayer != null) {
            try { exoPlayer.stop(); } catch (Throwable ignored) {}
            try { exoPlayer.release(); } catch (Throwable ignored) {}
            exoPlayer = null;
        }
    }

    private void syncForegroundService(Context appCtx) {
        if (appCtx == null) return;
        try {
            Intent svc = new Intent(appCtx, AudioPlaybackService.class);
            svc.setAction(AudioPlaybackService.ACTION_SYNC);
            if (isPlaying()) {
                ContextCompat.startForegroundService(appCtx, svc);
            } else {
                appCtx.startService(svc);
            }
        } catch (Exception ignored) {
        }
    }

    public static boolean isAudioFileName(String name) {
        return MediaFormatHelper.isAudioFile(name);
    }
}
