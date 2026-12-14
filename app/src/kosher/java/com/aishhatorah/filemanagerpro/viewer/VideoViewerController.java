package com.aishhatorah.filemanagerpro.viewer;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.aishhatorah.filemanagerpro.R;

/**
 * מחליף את בקר נגן הווידאו בגרסה הכשרה ללא תלות ב-LibVLC.
 */
public class VideoViewerController {

    private final ViewerHost host;

    public VideoViewerController(ViewerHost host) {
        this.host = host;
    }

    public void render(int theme, LinearLayout topBar) {
        if (host == null) return;
        AppCompatActivity activity = host.getActivity();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            Toast.makeText(activity, activity.getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
            activity.finish();
        }
    }

    public void destroy() {
    }

    public void onConfigurationChanged(boolean landscapeNow) {
    }

    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
    }

    public void showVideoPlusPopup(View anchor, int theme) {
    }

    public void showVideoSettingsDialog(View anchor, int theme) {
    }

    public void onHostControlsVisibilityChanged(boolean hidden) {
    }

    public void syncPlaybackButtonsNow() {
    }

    public boolean isAwaitingInitialVideoPlay() {
        return false;
    }

    public int getPlaylistSize() {
        return 0;
    }
}
