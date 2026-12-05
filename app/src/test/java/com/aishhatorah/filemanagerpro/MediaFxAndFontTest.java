package com.aishhatorah.filemanagerpro;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * בדיקות יחידה לאקולייזר האודיו (True Bypass), מנהל הגופנים והזיהוי של הפתיחה הראשונה.
 */
public class MediaFxAndFontTest {

    @Test
    public void equalizer_defaultsToBypassUntilUserSelectsOrTweaks() {
        assertFalse(AudioPlayerManager.shouldEnableEqualizer(-1, null));
        assertTrue(AudioPlayerManager.shouldEnableEqualizer(0, null));
        assertTrue(AudioPlayerManager.shouldEnableEqualizer(-1, new short[]{0, 100, 0}));

        AudioPlayerManager mgr = AudioPlayerManager.getInstance();
        mgr.resetEqualizerToDefault();
        assertFalse(mgr.isEqualizerActive());
        assertEquals(-1, mgr.getSelectedEqPresetIndex());
        assertEquals((short) 0, mgr.getBassBoostStrength());
        assertEquals((short) 0, mgr.getEqBandLevel((short) 0));
    }

    @Test
    public void bundledFonts_allOptionsAndAssetFilesPresentWithValidHeaders() throws Exception {
        List<FontManager.FontOption> options = FontManager.getBuiltInOptions();
        assertTrue(options.size() >= 6);
        assertEquals(FontManager.KEY_SYSTEM, options.get(0).key);

        File assetsRoot = resolveAssetsDir();
        for (FontManager.FontOption opt : options) {
            assertNotNull(opt.shortNameHe);
            assertFalse(opt.shortNameHe.trim().isEmpty());
            if (FontManager.KEY_SYSTEM.equals(opt.key)) {
                continue;
            }
            assertNotNull(opt.assetPath);
            File fontFile = new File(assetsRoot, opt.assetPath);
            assertTrue("Missing bundled font asset: " + fontFile.getPath(),
                    fontFile.isFile() && fontFile.length() > 10_000L);
            byte[] hdr = new byte[4];
            try (FileInputStream fis = new FileInputStream(fontFile)) {
                assertEquals(4, fis.read(hdr));
            }
            assertTrue("Invalid font magic header in " + opt.assetPath,
                    FontManager.isValidFontHeader(hdr));
        }
    }

    @Test
    public void fontValidation_acceptsValidHeadersAndRejectsGarbage() {
        assertTrue(FontManager.isSupportedFontFileName("MyFont.ttf"));
        assertTrue(FontManager.isSupportedFontFileName("Custom.OTF"));
        assertFalse(FontManager.isSupportedFontFileName("bad.woff2"));
        assertFalse(FontManager.isSupportedFontFileName("bad.apk"));
        assertFalse(FontManager.isSupportedFontFileName(null));

        assertTrue(FontManager.isValidFontHeader(new byte[]{0x00, 0x01, 0x00, 0x00}));
        assertTrue(FontManager.isValidFontHeader(new byte[]{'O', 'T', 'T', 'O'}));
        assertTrue(FontManager.isValidFontHeader(new byte[]{'t', 'r', 'u', 'e'}));
        assertFalse(FontManager.isValidFontHeader(new byte[]{'P', 'K', 0x03, 0x04}));
        assertFalse(FontManager.isValidFontHeader(new byte[]{0x7F, 'E', 'L', 'F'}));
    }

    @Test
    public void onboardingTrigger_onlyFiresOnGenuineFreshInstall() {
        assertTrue(FirstLaunchOnboardingActivity.shouldShowOnFirstLaunch(false, false, ""));
        assertTrue(FirstLaunchOnboardingActivity.shouldShowOnFirstLaunch(false, false, null));
        assertFalse(FirstLaunchOnboardingActivity.shouldShowOnFirstLaunch(true, false, ""));
        assertFalse(FirstLaunchOnboardingActivity.shouldShowOnFirstLaunch(false, true, ""));
        assertFalse(FirstLaunchOnboardingActivity.shouldShowOnFirstLaunch(false, false, "0.3.87"));
    }

    private static File resolveAssetsDir() {
        File direct = new File("src/main/assets");
        if (direct.isDirectory()) return direct;
        return new File("app/src/main/assets");
    }
}
