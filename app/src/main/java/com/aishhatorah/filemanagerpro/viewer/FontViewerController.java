package com.aishhatorah.filemanagerpro.viewer;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;

import com.aishhatorah.filemanagerpro.AppLogger;
import com.aishhatorah.filemanagerpro.FontManager;
import com.aishhatorah.filemanagerpro.StorageUtils;
import com.aishhatorah.filemanagerpro.ThemeHelper;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * מציג גופנים מובנה לקובצי .ttf / .otf / .ttc / .woff / .woff2:
 * תצוגה מקדימה אמיתית בכמה גדלים, הזנת טקסט חופשי וערכת דגימות בעברית ובאנגלית.
 * עבור קבצי .woff / .woff2 (שאינם נתמכים ישירות ע"י Typeface במערכת) משתמש במנוע @font-face ב-WebView מקומי.
 */
public class FontViewerController {

    private final AppCompatActivity activity;
    private final ViewerHost host;

    private float sampleSizeSp = 26f;
    private WebView activeWebView = null;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public FontViewerController(ViewerHost host) {
        this.host = host;
        this.activity = host.getActivity();
    }

    public void destroy() {
        cancelled.set(true);
        if (activeWebView != null) {
            try {
                activeWebView.stopLoading();
                activeWebView.loadUrl("about:blank");
                activeWebView.removeAllViews();
                activeWebView.destroy();
            } catch (Throwable ignored) {
            }
            activeWebView = null;
        }
    }

    public void render(LinearLayout contentArea, int cardColor, int textPrimary, int textSecondary, int accent, int theme) {
        contentArea.removeAllViews();
        contentArea.setGravity(Gravity.TOP);
        cancelled.set(false);

        File fontFile = host.getTargetFile();
        if (fontFile == null || !fontFile.exists()) {
            TextView tvErr = new TextView(activity);
            tvErr.setText("קובץ הגופן אינו זמין");
            tvErr.setTextColor(textSecondary);
            contentArea.addView(tvErr);
            return;
        }

        String lowerName = fontFile.getName().toLowerCase(Locale.ROOT);
        boolean isWebFontContainer = lowerName.endsWith(".woff2") || lowerName.endsWith(".woff");

        Typeface loadedTypeface = null;
        String loadError = null;
        if (!isWebFontContainer) {
            try {
                loadedTypeface = Typeface.createFromFile(fontFile);
            } catch (Throwable t) {
                loadError = t.getMessage();
                AppLogger.error(activity, "FontViewer", "Native Typeface load failed: " + fontFile.getName(), t);
            }
        }

        if (!isWebFontContainer && loadedTypeface != null) {
            renderNativeFontPreview(contentArea, fontFile, loadedTypeface, cardColor, textPrimary, textSecondary, accent, theme);
            return;
        }

        // טעינה דרך WebView @font-face עבור .woff2 / .woff (או כגיבוי אם Typeface.createFromFile נכשל)
        renderWebFontPreviewAsync(contentArea, fontFile, loadError, cardColor, textPrimary, textSecondary, accent, theme);
    }

    private void renderNativeFontPreview(
            LinearLayout contentArea,
            File fontFile,
            Typeface fontFace,
            int cardColor,
            int textPrimary,
            int textSecondary,
            int accent,
            int theme
    ) {
        boolean compact = ThemeHelper.isCompactLandscape(activity);
        boolean dark = ThemeHelper.isDarkSurface(activity, theme);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(dp(2), dp(2), dp(2), dp(compact ? 10 : 14));

        // כרטיס פרטי גופן
        String extraFlags = (fontFace.isBold() ? " • Bold" : "") + (fontFace.isItalic() ? " • Italic" : "");
        col.addView(buildMetaCard(fontFile, "נטען בהצלחה" + extraFlags, textSecondary, theme), sectionParams());

        // כרטיס בדיקה אינטראקטיבי + SeekBar לגודל
        LinearLayout interactiveCard = createGlassSection(theme);
        TextView tvSizeLabel = new TextView(activity);
        SeekBar sbSize = new SeekBar(activity);
        interactiveCard.addView(buildSizeBarRow(tvSizeLabel, sbSize, accent));

        EditText etSample = createSampleEditText(fontFace, cardColor, textPrimary, textSecondary, accent, dark, compact);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(8);
        interactiveCard.addView(etSample, etLp);

        interactiveCard.addView(buildPresetBar(accent, dark, presetText -> etSample.setText(presetText)));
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
            tvLine.setTag(FontManager.TAG_KEEP_FONT);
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
                tvSizeLabel.setText(ThemeHelper.formatBidiRtlText("גודל תצוגה: " + Math.round(sampleSizeSp) + "sp"));
                etSample.setTextSize(sampleSizeSp);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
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

    @SuppressLint("SetJavaScriptEnabled")
    private void renderWebFontPreviewAsync(
            LinearLayout contentArea,
            File fontFile,
            String previousNativeError,
            int cardColor,
            int textPrimary,
            int textSecondary,
            int accent,
            int theme
    ) {
        FrameLayout stage = new FrameLayout(activity);
        contentArea.addView(stage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout loadingOverlay = ViewerUiHelper.createDocumentLoadingOverlay(
                activity, theme, accent, textPrimary, () -> {
                    cancelled.set(true);
                    activity.finish();
                });
        stage.addView(loadingOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        host.getExecutor().execute(() -> {
            String base64 = null;
            String err = null;
            try {
                byte[] bytes = readFontBytesLimited(fontFile, 16 * 1024 * 1024);
                base64 = Base64.encodeToString(bytes, Base64.NO_WRAP);
            } catch (Throwable t) {
                err = t.getMessage();
                AppLogger.error(activity, "FontViewer", "Failed reading webfont bytes: " + fontFile.getName(), t);
            }
            final String finalBase64 = base64;
            final String finalErr = err;
            host.getUiHandler().post(() -> {
                if (cancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                stage.removeView(loadingOverlay);

                boolean compact = ThemeHelper.isCompactLandscape(activity);
                boolean dark = ThemeHelper.isDarkSurface(activity, theme);

                ScrollView scroll = new ScrollView(activity);
                scroll.setFillViewport(true);
                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                col.setPadding(dp(2), dp(2), dp(2), dp(compact ? 10 : 14));

                if (finalBase64 == null) {
                    col.addView(buildMetaCard(fontFile, "שגיאה בטעינת הגופן", textSecondary, theme), sectionParams());
                    LinearLayout errCard = createGlassSection(theme);
                    TextView tvErr = new TextView(activity);
                    String reason = finalErr != null ? finalErr : (previousNativeError != null ? previousNativeError : "פורמט לא נתמך");
                    tvErr.setText(ThemeHelper.formatBidiRtlText("לא ניתן לרנדר תצוגה מקדימה של קובץ הגופן (" + reason + ")."));
                    tvErr.setTextColor(textPrimary);
                    tvErr.setTextSize(ThemeHelper.spScaled(activity, 14f));
                    ThemeHelper.applySmartRtlText(tvErr);
                    errCard.addView(tvErr);
                    col.addView(errCard, sectionParams());
                    scroll.addView(col);
                    stage.addView(scroll, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    return;
                }

                col.addView(buildMetaCard(fontFile, "נטען בהצלחה (WebFont)", textSecondary, theme), sectionParams());

                // כרטיס קלט טקסט וגודל
                LinearLayout controlsCard = createGlassSection(theme);
                TextView tvSizeLabel = new TextView(activity);
                SeekBar sbSize = new SeekBar(activity);
                controlsCard.addView(buildSizeBarRow(tvSizeLabel, sbSize, accent));

                EditText etInput = createSampleEditText(null, cardColor, textPrimary, textSecondary, accent, dark, compact);
                etInput.setTextSize(ThemeHelper.spScaled(activity, 14f));
                LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                etLp.topMargin = dp(8);
                controlsCard.addView(etInput, etLp);

                controlsCard.addView(buildPresetBar(accent, dark, presetText -> etInput.setText(presetText)));
                col.addView(controlsCard, sectionParams());

                // כרטיס תצוגת @font-face חיה + סולם גדלים (WebView)
                LinearLayout previewCard = createGlassSection(theme);
                TextView tvLiveTitle = new TextView(activity);
                tvLiveTitle.setText("תצוגה מקדימה ודגימות לפי גודל");
                tvLiveTitle.setTextColor(accent);
                tvLiveTitle.setTextSize(ThemeHelper.spScaled(activity, 13f));
                tvLiveTitle.setTypeface(Typeface.DEFAULT_BOLD);
                tvLiveTitle.setPadding(0, 0, 0, dp(6));
                previewCard.addView(tvLiveTitle);

                WebView wv = new WebView(activity);
                activeWebView = wv;
                wv.setBackgroundColor(Color.TRANSPARENT);
                wv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                wv.setVerticalScrollBarEnabled(false);
                wv.setHorizontalScrollBarEnabled(false);
                WebSettings ws = wv.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setBlockNetworkLoads(true);
                ws.setAllowFileAccess(false);
                ws.setAllowContentAccess(false);
                ws.setAllowFileAccessFromFileURLs(false);
                ws.setAllowUniversalAccessFromFileURLs(false);
                ws.setUseWideViewPort(false);

                final boolean[] pageReady = {false};
                String html = buildWebFontHtml(fontFile.getName(), finalBase64, textPrimary, textSecondary, accent, dark);

                final Runnable pushLiveUpdate = () -> {
                    if (!pageReady[0] || activeWebView == null) return;
                    String raw = etInput.getText() != null ? etInput.getText().toString() : "";
                    String wf = raw.replace('\n', ' ').trim();
                    if (wf.isEmpty()) wf = "File Manager Pro — מנהל הקבצים המתקדם 0123456789";
                    if (raw.trim().isEmpty()) raw = wf;
                    String js = "window.updatePreview && window.updatePreview("
                            + Math.round(sampleSizeSp) + ","
                            + JSONObject.quote(raw) + ","
                            + JSONObject.quote(wf) + ");";
                    activeWebView.evaluateJavascript(js, null);
                };

                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                        return true;
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView view, String url) {
                        return true;
                    }

                    @Override
                    public void onPageFinished(WebView view, String url) {
                        pageReady[0] = true;
                        pushLiveUpdate.run();
                        view.postDelayed(view::requestLayout, 40L);
                    }
                });
                wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                previewCard.addView(wv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                col.addView(previewCard, sectionParams());

                sbSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                        sampleSizeSp = 14 + progress;
                        tvSizeLabel.setText(ThemeHelper.formatBidiRtlText("גודל תצוגה: " + Math.round(sampleSizeSp) + "sp"));
                        pushLiveUpdate.run();
                    }

                    @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                    @Override public void onStopTrackingTouch(SeekBar seekBar) {}
                });

                etInput.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        pushLiveUpdate.run();
                    }
                });

                scroll.addView(col);
                stage.addView(scroll, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            });
        });
    }

    private LinearLayout buildMetaCard(File fontFile, String statusNote, int textSecondary, int theme) {
        LinearLayout infoCard = createGlassSection(theme);
        TextView tvMeta = new TextView(activity);
        String ext = fontFile.getName().contains(".")
                ? fontFile.getName().substring(fontFile.getName().lastIndexOf('.') + 1).toUpperCase(Locale.ROOT)
                : "FONT";
        String infoText = "\u200Fפורמט: \u2066" + ext + "\u2069  •  נפח: \u2066"
                + StorageUtils.formatSize(fontFile.length()) + "\u2069  •  " + statusNote;
        tvMeta.setText(ThemeHelper.formatBidiRtlText(infoText));
        tvMeta.setTextColor(textSecondary);
        tvMeta.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        ThemeHelper.applySmartRtlText(tvMeta);
        infoCard.addView(tvMeta);
        return infoCard;
    }

    private LinearLayout buildSizeBarRow(TextView tvSizeLabel, SeekBar sbSize, int accent) {
        LinearLayout sizeRow = new LinearLayout(activity);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);

        tvSizeLabel.setText(ThemeHelper.formatBidiRtlText("גודל תצוגה: " + Math.round(sampleSizeSp) + "sp"));
        tvSizeLabel.setTextColor(accent);
        tvSizeLabel.setTextSize(ThemeHelper.spScaled(activity, 13f));
        tvSizeLabel.setTypeface(Typeface.DEFAULT_BOLD);
        sizeRow.addView(tvSizeLabel);

        ThemeHelper.applySeekBarTint(sbSize, accent);
        sbSize.setMax(40); // 14..54sp
        sbSize.setProgress(Math.round(sampleSizeSp) - 14);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sbLp.setMarginStart(dp(10));
        sizeRow.addView(sbSize, sbLp);
        return sizeRow;
    }

    private EditText createSampleEditText(
            Typeface fontFace,
            int cardColor,
            int textPrimary,
            int textSecondary,
            int accent,
            boolean dark,
            boolean compact
    ) {
        EditText etSample = new EditText(activity);
        if (fontFace != null) {
            etSample.setTag(FontManager.TAG_KEEP_FONT);
            etSample.setTypeface(fontFace);
            etSample.setTextSize(sampleSizeSp);
        }
        etSample.setTextColor(textPrimary);
        etSample.setHintTextColor(textSecondary);
        etSample.setHint("הקלד טקסט לבדיקת הגופן...");
        etSample.setText("אבגדהוזחטיכלמנסעפצקרשת\nAaBbCcDdEeFfGg 0123456789");
        etSample.setTextDirection(View.TEXT_DIRECTION_RTL);
        etSample.setGravity(Gravity.START | Gravity.TOP);
        etSample.setMinLines(compact ? 1 : 2);
        etSample.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setCornerRadius(dp(12));
        inputBg.setColor(ColorUtils.setAlphaComponent(cardColor, dark ? 140 : 190));
        inputBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, 110));
        etSample.setBackground(inputBg);
        return etSample;
    }

    private interface PresetClick {
        void onPick(String sampleText);
    }

    private HorizontalScrollView buildPresetBar(int accent, boolean dark, PresetClick onPick) {
        HorizontalScrollView presetScroll = new HorizontalScrollView(activity);
        presetScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout presetRow = new LinearLayout(activity);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, dp(10), 0, 0);

        String[][] presets = {
                {"עברית מלאה", "אבגדהוזחטיךכלםמןנסעףפץצקרשת\nשלום עולם! ניסיון גופן קריא ונעים."},
                {"English", "The quick brown fox jumps over the lazy dog.\nABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz"},
                {"ספרות וסימנים", "0123456789\n!@#$%^&*()_+-=[]{}|;':\",./<>?"},
                {"משולב", "File Manager Pro v0.3.85\nניהול קבצים חכם 12345 — ABC abc"}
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
            btn.setOnClickListener(v -> onPick.onPick(preset[1]));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.setMarginEnd(dp(6));
            presetRow.addView(btn, bLp);
        }
        presetScroll.addView(presetRow);
        return presetScroll;
    }

    private String buildWebFontHtml(
            String fileName,
            String base64,
            int textPrimary,
            int textSecondary,
            int accent,
            boolean dark
    ) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        String mime;
        String format;
        if (lower.endsWith(".woff2")) {
            mime = "font/woff2";
            format = "woff2";
        } else if (lower.endsWith(".woff")) {
            mime = "font/woff";
            format = "woff";
        } else if (lower.endsWith(".otf")) {
            mime = "font/otf";
            format = "opentype";
        } else {
            mime = "font/ttf";
            format = "truetype";
        }
        String priHex = toCssRgba(textPrimary, 1f);
        String secHex = toCssRgba(textSecondary, 1f);
        String accHex = toCssRgba(accent, 1f);
        String divHex = dark ? "rgba(255,255,255,0.12)" : "rgba(15,23,42,0.10)";

        String safeTitle = TextUtils.htmlEncode(fileName == null ? "Font" : fileName);
        return "<!DOCTYPE html><html dir=\"rtl\" lang=\"he\"><head><meta charset=\"utf-8\">"
                + "<title>" + safeTitle + "</title>"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1.0\">"
                + "<style>"
                + "@font-face { font-family: 'PreviewFont'; src: url('data:" + mime + ";base64," + base64 + "') format('" + format + "'); font-display: block; }"
                + "html, body { margin:0; padding:0; background:transparent; color:" + priHex + "; }"
                + ".live { font-family:'PreviewFont', sans-serif; font-size:" + Math.round(sampleSizeSp) + "px; line-height:1.45; white-space:pre-wrap; word-break:break-word; padding:6px 0 12px 0; border-bottom:1px solid " + divHex + "; unicode-bidi:plaintext; }"
                + ".lbl { font-family:monospace; font-size:11px; color:" + secHex + "; margin-top:10px; direction:ltr; text-align:right; }"
                + ".wf { font-family:'PreviewFont', sans-serif; color:" + priHex + "; line-height:1.4; word-break:break-word; padding:2px 0 6px 0; unicode-bidi:plaintext; }"
                + ".badge { color:" + accHex + "; font-size:12px; font-weight:bold; font-family:sans-serif; margin-bottom:4px; }"
                + "</style></head><body>"
                + "<div id=\"live\" class=\"live\">אבגדהוזחטיכלמנסעפצקרשת\nAaBbCcDdEeFfGg 0123456789</div>"
                + "<div class=\"lbl\">14sp</div><div id=\"w14\" class=\"wf\" style=\"font-size:14px;\"></div>"
                + "<div class=\"lbl\">18sp</div><div id=\"w18\" class=\"wf\" style=\"font-size:18px;\"></div>"
                + "<div class=\"lbl\">24sp</div><div id=\"w24\" class=\"wf\" style=\"font-size:24px;\"></div>"
                + "<div class=\"lbl\">32sp</div><div id=\"w32\" class=\"wf\" style=\"font-size:32px;\"></div>"
                + "<script>"
                + "window.updatePreview = function(sz, liveTxt, wfTxt) {"
                + "  var l = document.getElementById('live');"
                + "  if (l) { l.style.fontSize = sz + 'px'; l.textContent = liveTxt; }"
                + "  ['w14','w18','w24','w32'].forEach(function(id){ var el = document.getElementById(id); if (el) el.textContent = wfTxt; });"
                + "};"
                + "</script></body></html>";
    }

    private static String toCssRgba(int color, float alpha) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        return String.format(Locale.US, "rgba(%d,%d,%d,%.2f)", r, g, b, alpha);
    }

    private static byte[] readFontBytesLimited(File f, int maxBytes) throws IOException {
        try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(f));
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16 * 1024];
            int total = 0;
            int r;
            while ((r = bis.read(buf)) != -1) {
                total += r;
                if (total > maxBytes) {
                    throw new IOException("קובץ הגופן גדול מדי לתצוגה");
                }
                baos.write(buf, 0, r);
            }
            return baos.toByteArray();
        }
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
