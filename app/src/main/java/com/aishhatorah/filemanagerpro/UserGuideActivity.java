package com.aishhatorah.filemanagerpro;

import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * מדריך למשתמש קליל וברור בעיצוב זכוכית נקייה מעל רקע מותאם,
 * עם כותרת מיושרת לימין (כולל שם האפליקציה ומספר הגרסה) ומחרוזות מ-strings.xml.
 */
public class UserGuideActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);
        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(10), dp(10), dp(14), dp(12));
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, getString(R.string.cd_back_to_about), 40, 8, v -> finish());
        topBar.addView(btnBack);

        ImageView heroIcon = new ImageView(this);
        heroIcon.setImageResource(R.drawable.ic_app_logo);
        int iconPx = dp(32);
        LinearLayout.LayoutParams hIcLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        hIcLp.setMarginStart(dp(6));
        hIcLp.setMarginEnd(dp(10));
        topBar.addView(heroIcon, hIcLp);

        LinearLayout headerText = new LinearLayout(this);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerText.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        headerText.setGravity(Gravity.RIGHT);

        TextView tvHeader = new TextView(this);
        tvHeader.setText(ThemeHelper.formatBidiRtlText(getString(R.string.user_guide_header_title)));
        tvHeader.setTextSize(ThemeHelper.spScaled(this, 17f));
        tvHeader.setTypeface(Typeface.DEFAULT_BOLD);
        tvHeader.setTextColor(textPrimary);
        ThemeHelper.applySmartRtlText(tvHeader);
        tvHeader.setGravity(Gravity.RIGHT);
        tvHeader.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        headerText.addView(tvHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tvSub = new TextView(this);
        tvSub.setText(ThemeHelper.formatBidiRtlText(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME));
        tvSub.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvSub.setTextColor(textSecondary);
        ThemeHelper.applySmartRtlText(tvSub);
        tvSub.setGravity(Gravity.RIGHT);
        tvSub.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        headerText.addView(tvSub, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        topBar.addView(headerText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(topBar);

        ScrollView mainScroll = new ScrollView(this);
        LinearLayout bodyOuter = new LinearLayout(this);
        bodyOuter.setOrientation(LinearLayout.VERTICAL);
        bodyOuter.setGravity(Gravity.CENTER_HORIZONTAL);
        bodyOuter.setPadding(dp(14), dp(12), dp(14), dp(24));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int bodyW = ThemeHelper.isCompactLandscape(this)
                ? Math.min(screenW - dp(28), dp(680))
                : ViewGroup.LayoutParams.MATCH_PARENT;
        bodyOuter.addView(body, new LinearLayout.LayoutParams(bodyW, ViewGroup.LayoutParams.WRAP_CONTENT));

        addGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec1_title), getString(R.string.guide_sec1_body));
        addGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec2_title), getString(R.string.guide_sec2_body));
        addGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec3_title), getString(R.string.guide_sec3_body));
        addGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec4_title), getString(R.string.guide_sec4_body));
        addGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec5_title), getString(R.string.guide_sec5_body));
        addGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec6_title), getString(R.string.guide_sec6_body));

        mainScroll.addView(bodyOuter);
        root.addView(mainScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }

    private void addGuideCard(LinearLayout parent, int theme, int textPrimary, int accent,
                              String title, String content) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 16f, true, false));
        card.setElevation(dp(2));

        TextView tvHdr = new TextView(this);
        tvHdr.setText(ThemeHelper.formatBidiRtlText(title));
        tvHdr.setTextColor(accent);
        tvHdr.setTextSize(ThemeHelper.spScaled(this, 15f));
        tvHdr.setTypeface(Typeface.DEFAULT_BOLD);
        tvHdr.setPadding(0, 0, 0, dp(6));
        ThemeHelper.applySmartRtlText(tvHdr);
        card.addView(tvHdr);

        TextView tvBody = new TextView(this);
        tvBody.setText(ThemeHelper.formatBidiRtlText(content));
        tvBody.setTextColor(textPrimary);
        tvBody.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvBody.setLineSpacing(dp(2), 1.2f);
        ThemeHelper.applySmartRtlText(tvBody);
        card.addView(tvBody);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        parent.addView(card, lp);
    }
}
