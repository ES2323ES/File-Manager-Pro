package com.aishhatorah.filemanagerpro;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import androidx.core.content.ContextCompat;

/**
 * מאזין בזמן אמת לחיבור/ניתוק של כונני USB OTG וכרטיסי SD:
 * משלב StorageVolumeCallback (Android 11+), אירועי מערכת MEDIA_MOUNTED/EJECT,
 * ואירועי USB_DEVICE_ATTACHED עם רענון מדורג קצר עד להשלמת ה-mount ב-vold.
 */
public final class StorageHotplugMonitor {

    private final Context appContext;
    private final Runnable onStorageChanged;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable fireRunnable;

    private BroadcastReceiver mediaReceiver;
    private BroadcastReceiver usbReceiver;
    private Object volumeCallback;
    private boolean registered = false;

    public StorageHotplugMonitor(Context context, Runnable onStorageChanged) {
        this.appContext = context.getApplicationContext();
        this.onStorageChanged = onStorageChanged;
        this.fireRunnable = () -> {
            FileScanCache.invalidate();
            if (onStorageChanged != null) {
                onStorageChanged.run();
            }
        };
    }

    public void register() {
        if (registered) return;
        registered = true;

        IntentFilter mediaFilter = new IntentFilter();
        mediaFilter.addAction(Intent.ACTION_MEDIA_MOUNTED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_EJECT);
        mediaFilter.addAction(Intent.ACTION_MEDIA_REMOVED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        mediaFilter.addDataScheme("file");

        mediaReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                scheduleStagedRefresh(true);
            }
        };
        try {
            ContextCompat.registerReceiver(appContext, mediaReceiver, mediaFilter, ContextCompat.RECEIVER_EXPORTED);
        } catch (Throwable ignored) {
        }

        IntentFilter usbFilter = new IntentFilter();
        usbFilter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        usbFilter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        usbReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                scheduleStagedRefresh(false);
            }
        };
        try {
            ContextCompat.registerReceiver(appContext, usbReceiver, usbFilter, ContextCompat.RECEIVER_EXPORTED);
        } catch (Throwable ignored) {
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                StorageManager sm = (StorageManager) appContext.getSystemService(Context.STORAGE_SERVICE);
                if (sm != null) {
                    StorageManager.StorageVolumeCallback cb = new StorageManager.StorageVolumeCallback() {
                        @Override
                        public void onStateChanged(StorageVolume volume) {
                            scheduleStagedRefresh(true);
                        }
                    };
                    sm.registerStorageVolumeCallback(ContextCompat.getMainExecutor(appContext), cb);
                    volumeCallback = cb;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void scheduleStagedRefresh(boolean immediate) {
        handler.removeCallbacks(fireRunnable);
        if (immediate) {
            handler.post(fireRunnable);
        }
        handler.postDelayed(fireRunnable, 300L);
        handler.postDelayed(fireRunnable, 950L);
        handler.postDelayed(fireRunnable, 2000L);
    }

    public void unregister() {
        if (!registered) return;
        registered = false;
        handler.removeCallbacksAndMessages(null);
        if (mediaReceiver != null) {
            try {
                appContext.unregisterReceiver(mediaReceiver);
            } catch (Throwable ignored) {
            }
            mediaReceiver = null;
        }
        if (usbReceiver != null) {
            try {
                appContext.unregisterReceiver(usbReceiver);
            } catch (Throwable ignored) {
            }
            usbReceiver = null;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && volumeCallback instanceof StorageManager.StorageVolumeCallback) {
            try {
                StorageManager sm = (StorageManager) appContext.getSystemService(Context.STORAGE_SERVICE);
                if (sm != null) {
                    sm.unregisterStorageVolumeCallback((StorageManager.StorageVolumeCallback) volumeCallback);
                }
            } catch (Throwable ignored) {
            }
            volumeCallback = null;
        }
    }
}
