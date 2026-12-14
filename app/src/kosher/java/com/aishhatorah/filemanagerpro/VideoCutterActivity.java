package com.aishhatorah.filemanagerpro;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * מחליף את מסך חיתוך הווידאו בגרסה הכשרה ללא תלות בספריות וידאו.
 */
public class VideoCutterActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_PATH = "extra_initial_path";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Toast.makeText(this, getString(R.string.kosher_video_blocked_msg), Toast.LENGTH_SHORT).show();
        finish();
    }
}
