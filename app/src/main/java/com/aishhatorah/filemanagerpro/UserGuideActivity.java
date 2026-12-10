package com.aishhatorah.filemanagerpro;

import android.graphics.Typeface;
import android.os.Bundle;
import android.transition.TransitionManager;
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
 * מדריך למשתמש אינטראקטיבי עם סעיפים מתקפלים בעיצוב זכוכית נקייה,
 * התאמה אוטומטית למהדורה (רגילה / כשרה), למסכים קטנים ולתצוגה לרוחב.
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
        String editionBadge = getString(BuildConfig.KOSHER ? R.string.about_badge_kosher : R.string.about_badge_official);
        tvSub.setText(ThemeHelper.formatBidiRtlText(
                getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME + " (" + editionBadge + ")"));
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

        if (BuildConfig.KOSHER) {
            addAccordionGuideCard(body, theme, textPrimary, accent,
                    getString(R.string.guide_kosher_diff_title), getString(R.string.guide_kosher_diff_body), true);
        }

        addAccordionGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec1_title), getString(R.string.guide_sec1_body), !BuildConfig.KOSHER);
        addAccordionGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec2_title), getString(R.string.guide_sec2_body), false);
        addAccordionGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec3_title), getString(R.string.guide_sec3_body), false);
        addAccordionGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec4_title), getString(R.string.guide_sec4_body), false);
        if (!BuildConfig.KOSHER) {
            addAccordionGuideCard(body, theme, textPrimary, accent,
                    getString(R.string.guide_sec5_title), getString(R.string.guide_sec5_body), false);
        }
        addAccordionGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec6_title), getString(R.string.guide_sec6_body), false);
        addAccordionGuideCard(body, theme, textPrimary, accent,
                getString(R.string.guide_sec7_title), getString(R.string.guide_sec7_body), false);

        mainScroll.addView(bodyOuter);
        root.addView(mainScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        FontManager.applyToViewTree(this, root);
        setContentView(root);
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }

    private void addAccordionGuideCard(
            LinearLayout parent,
            int theme,
            int textPrimary,
            int accent,
            String title,
            String content,
            boolean initialExpanded
    ) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 16f, true, false));
        card.setElevation(dp(2));

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(dp(36));

        TextView tvHdr = new TextView(this);
        tvHdr.setText(ThemeHelper.formatBidiRtlText(title));
        tvHdr.setTextColor(accent);
        tvHdr.setTextSize(ThemeHelper.spScaled(this, 14.5f));
        tvHdr.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvHdr);
        headerRow.addView(tvHdr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView ivChevron = new ImageView(this);
        ivChevron.setImageResource(R.drawable.ic_chevron_down);
        ivChevron.setColorFilter(accent);
        ivChevron.setRotation(initialExpanded ? 180f : 0f);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        chevLp.setMarginStart(dp(8));
        headerRow.addView(ivChevron, chevLp);
        card.addView(headerRow);

        TextView tvBody = new TextView(this);
        tvBody.setText(ThemeHelper.formatBidiRtlText(content));
        tvBody.setTextColor(textPrimary);
        tvBody.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvBody.setLineSpacing(dp(2), 1.22f);
        tvBody.setPadding(0, dp(8), 0, dp(2));
        ThemeHelper.applySmartRtlText(tvBody);
        tvBody.setVisibility(initialExpanded ? View.VISIBLE : View.GONE);
        card.addView(tvBody);

        final boolean[] expanded = new boolean[]{initialExpanded};
        headerRow.setOnClickListener(v -> {
            expanded[0] = !expanded[0];
            if (!PrefsManager.isReduceAnimations(this)) {
                TransitionManager.beginDelayedTransition(parent);
            }
            tvBody.setVisibility(expanded[0] ? View.VISIBLE : View.GONE);
            ivChevron.setRotation(expanded[0] ? 180f : 0f);
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        parent.addView(card, lp);
    }
}
