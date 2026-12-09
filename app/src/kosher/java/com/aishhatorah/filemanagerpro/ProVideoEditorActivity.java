package com.aishhatorah.filemanagerpro;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * מחליף את עורך הווידאו בגרסה הכשרה ללא תלות בספריות וידאו.
 */
public class ProVideoEditorActivity extends AppCompatActivity {

    public static final String EXTRA_VIDEO_PATH = "extra_video_path";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Toast.makeText(this, getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
        finish();
    }
}
