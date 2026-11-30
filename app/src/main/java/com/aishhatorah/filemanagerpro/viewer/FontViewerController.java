package com.aishhatorah.filemanagerpro.viewer;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;

import com.aishhatorah.filemanagerpro.AppLogger;
import com.aishhatorah.filemanagerpro.PrefsManager;
import com.aishhatorah.filemanagerpro.StorageUtils;
import com.aishhatorah.filemanagerpro.ThemeHelper;

import java.io.File;
import java.util.Locale;

/**
 * מציג גופנים מובנה לקובצי .ttf / .otf / .ttc עם טעינת Typeface אמיתית,
 * תצוגה מקדימה בכמה גדלים, הזנת טקסט חופשי לבדיקה וערכת דגימות מהירות בעברית ובאנגלית.
 */
public class FontViewerController {

    private final AppCompatActivity activity;
    private final ViewerHost host;

    private float sampleSizeSp = 26f;

    public FontViewerController(ViewerHost host) {
        this.host = host;
        this.activity = host.getActivity();
    }

    public void render(LinearLayout contentArea, int cardColor, int textPrimary, int textSecondary, int accent, int theme) {
        contentArea.removeAllViews();
        contentArea.setGravity(Gravity.TOP);

        File fontFile = host.getTargetFile();
        if (fontFile == null || !fontFile.exists()) {
            TextView tvErr = new TextView(activity);
            tvErr.setText("קובץ הגופן אינו זמין");
            tvErr.setTextColor(textSecondary);
            contentArea.addView(tvErr);
            return;
        }

        Typeface loadedTypeface = null;
        String loadError = null;
        try {
            loadedTypeface = Typeface.createFromFile(fontFile);
        } catch (Throwable t) {
            loadError = t.getMessage();
            AppLogger.error(activity, "FontViewer", "Failed loading font: " + fontFile.getName(), t);
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(dp(2), dp(2), dp(2), dp(14));

        // כרטיס פרטי גופן
        LinearLayout infoCard = createGlassSection(theme);
        TextView tvMeta = new TextView(activity);
        String ext = fontFile.getName().contains(".")
                ? fontFile.getName().substring(fontFile.getName().lastIndexOf('.') + 1).toUpperCase(Locale.ROOT)
                : "FONT";
        String statusNote = loadedTypeface != null ? "נטען בהצלחה" : "שגיאה בטעינת הגופן";
        String infoText = "\u200Fפורמט: \u2066" + ext + "\u2069  •  נפח: \u2066"
                + StorageUtils.formatSize(fontFile.length()) + "\u2069  •  " + statusNote;
        if (loadedTypeface != null) {
            infoText += loadedTypeface.isBold() ? " • Bold" : "";
            infoText += loadedTypeface.isItalic() ? " • Italic" : "";
        }
        tvMeta.setText(infoText);
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvMeta.setTextDirection(View.TEXT_DIRECTION_RTL);
        infoCard.addView(tvMeta);
        col.addView(infoCard, sectionParams());

        if (loadedTypeface == null) {
            LinearLayout errCard = createGlassSection(theme);
            TextView tvErr = new TextView(activity);
            tvErr.setText("לא ניתן לרנדר תצוגה מקדימה של קובץ הגופן (" + (loadError != null ? loadError : "פורמט לא נתמך") + ").");
            tvErr.setTextColor(textPrimary);
            tvErr.setTextSize(ThemeHelper.spScaled(activity, 14f));
            tvErr.setTextDirection(View.TEXT_DIRECTION_RTL);
            errCard.addView(tvErr);
            col.addView(errCard, sectionParams());
            scroll.addView(col);
            contentArea.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }

        final Typeface fontFace = loadedTypeface;

        // כרטיס בדיקה אינטראקטיבי + SeekBar לגודל
        LinearLayout interactiveCard = createGlassSection(theme);

        LinearLayout sizeRow = new LinearLayout(activity);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvSizeLabel = new TextView(activity);
        tvSizeLabel.setText("\u200Fגודל תצוגה: \u2066" + Math.round(sampleSizeSp) + "sp\u2069");
        tvSizeLabel.setTextColor(accent);
        tvSizeLabel.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvSizeLabel.setTypeface(Typeface.DEFAULT_BOLD);
        sizeRow.addView(tvSizeLabel);

        SeekBar sbSize = new SeekBar(activity);
        sbSize.setMax(40); // 14..54sp
        sbSize.setProgress(Math.round(sampleSizeSp) - 14);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sbLp.setMarginStart(dp(10));
        sizeRow.addView(sbSize, sbLp);
        interactiveCard.addView(sizeRow);

        EditText etSample = new EditText(activity);
        etSample.setTypeface(fontFace);
        etSample.setTextSize(sampleSizeSp);
        etSample.setTextColor(textPrimary);
        etSample.setHintTextColor(textSecondary);
        etSample.setHint("הקלד טקסט לבדיקת הגופן...");
        etSample.setText("אבגדהוזחטיכלמנסעפצקרשת\nAaBbCcDdEeFfGg 0123456789");
        etSample.setTextDirection(View.TEXT_DIRECTION_RTL);
        etSample.setGravity(Gravity.START | Gravity.TOP);
        etSample.setMinLines(2);
        etSample.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setCornerRadius(dp(12));
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);
        inputBg.setColor(ColorUtils.setAlphaComponent(cardColor, dark ? 140 : 190));
        inputBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, 110));
        etSample.setBackground(inputBg);

        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(10);
        interactiveCard.addView(etSample, etLp);

        HorizontalScrollView presetScroll = new HorizontalScrollView(activity);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(activity);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, dp(10), 0, 0);

        String[][] presets = {
                {"עברית מלאה", "אבגדהוזחטיךכלםמןנסעףפץצקרשת\nשלום עולם! ניסיון גופן קריא ונעים."},
                {"English", "The quick brown fox jumps over the lazy dog.\nABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz"},
                {"ספרות וסימנים", "0123456789\n!@#$%^&*()_+-=[]{}|;':\",./<>?"},
                {"משולב", "File Manager Pro v0.3.8.3\nניהול קבצים חכם 12345 — ABC abc"}
        };
        for (String[] preset : presets) {
            Button btn = new Button(activity);
            btn.setText(preset[0]);
            btn.setAllCaps(false);
            btn.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
            btn.setTextColor(accent);
            btn.setMinHeight(0);
            btn.setMinimumHeight(0);
            btn.setPadding(dp(10), dp(5), dp(10), dp(5));
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setCornerRadius(dp(10));
            chipBg.setColor(ColorUtils.setAlphaComponent(accent, dark ? 34 : 20));
            chipBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, 95));
            btn.setBackground(chipBg);
            btn.setStateListAnimator(null);
            btn.setOnClickListener(v -> etSample.setText(preset[1]));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.setMarginEnd(dp(6));
            presetRow.addView(btn, bLp);
        }
        presetScroll.addView(presetRow);
        interactiveCard.addView(presetScroll);
        col.addView(interactiveCard, sectionParams());

        // כרטיס סולם גדלים (Waterfall)
        LinearLayout waterfallCard = createGlassSection(theme);
        TextView tvWfTitle = new TextView(activity);
        tvWfTitle.setText("דגימות לפי גודל");
        tvWfTitle.setTextColor(accent);
        tvWfTitle.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvWfTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvWfTitle.setPadding(0, 0, 0, dp(8));
        waterfallCard.addView(tvWfTitle);

        float[] sizes = {14f, 18f, 24f, 32f};
        final TextView[] wfViews = new TextView[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            TextView tvLbl = new TextView(activity);
            tvLbl.setText(Math.round(sizes[i]) + "sp");
            tvLbl.setTextColor(textSecondary);
            tvLbl.setTextSize(10.5f);
            tvLbl.setTextDirection(View.TEXT_DIRECTION_LTR);
            waterfallCard.addView(tvLbl);

            TextView tvLine = new TextView(activity);
            tvLine.setTypeface(fontFace);
            tvLine.setTextSize(sizes[i]);
            tvLine.setTextColor(textPrimary);
            tvLine.setTextDirection(View.TEXT_DIRECTION_RTL);
            tvLine.setText("File Manager Pro — מנהל הקבצים המתקדם 0123456789");
            tvLine.setPadding(0, dp(2), 0, dp(10));
            wfViews[i] = tvLine;
            waterfallCard.addView(tvLine);
        }
        col.addView(waterfallCard, sectionParams());

        sbSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                sampleSizeSp = 14 + progress;
                tvSizeLabel.setText("\u200Fגודל תצוגה: \u2066" + Math.round(sampleSizeSp) + "sp\u2069");
                etSample.setTextSize(sampleSizeSp);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        etSample.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String txt = s != null ? s.toString().replace('\n', ' ').trim() : "";
                if (txt.isEmpty()) txt = "File Manager Pro — מנהל הקבצים המתקדם 0123456789";
                for (TextView tv : wfViews) {
                    tv.setText(txt);
                }
            }
        });

        scroll.addView(col);
        contentArea.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout createGlassSection(int theme) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 16f, false, false));
        return card;
    }

    private LinearLayout.LayoutParams sectionParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private int dp(float v) {
        return ViewerUiHelper.dp(activity, v);
    }
}
