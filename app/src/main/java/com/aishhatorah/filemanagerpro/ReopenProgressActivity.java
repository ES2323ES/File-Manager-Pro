package com.aishhatorah.filemanagerpro;

import android.app.Activity;
import android.os.Bundle;

/**
 * פעילות מעבר שקופה לפתיחה מחדש של חלונית ההתקדמות בעת לחיצה על התראת פעולת הקבצים.
 */
public class ReopenProgressActivity extends Activity {

    public static final String EXTRA_OP_ID = "extra_op_id";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int opId = getIntent() != null ? getIntent().getIntExtra(EXTRA_OP_ID, -1) : -1;
        OperationProgressHelper.requestReopen(opId);
        finish();
        overridePendingTransition(0, 0);
    }
}
