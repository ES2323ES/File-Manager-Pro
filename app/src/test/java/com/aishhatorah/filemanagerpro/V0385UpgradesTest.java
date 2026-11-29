package com.aishhatorah.filemanagerpro;

import com.aishhatorah.filemanagerpro.browser.AppBackupHelper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class V0385UpgradesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void formatBidiRtlTextWrapsEnglishPathsAndVersionsCleanly() {
        String empty = ThemeHelper.formatBidiRtlText("");
        assertEquals("", empty);

        String path = ThemeHelper.formatBidiRtlText("תיקייה /storage/emulated/0/Backups/App_1.2.apks");
        assertTrue(path.startsWith("\u200F"));
        assertTrue(path.contains("\u2066/storage/emulated/0/Backups/App_1.2.apks\u2069"));

        String paren = ThemeHelper.formatBidiRtlText("מסמך Report (1).pdf מוכן");
        assertTrue(paren.contains("\u2066Report (1).pdf\u2069"));

        // Idempotent when already formatted
        assertEquals(paren, ThemeHelper.formatBidiRtlText(paren));
    }

    @Test
    public void preferredBackupsDirUsesSdWhenWritableElseInternal() throws Exception {
        File sdRoot = tmp.newFolder("sdcard");
        File internalRoot = tmp.newFolder("internal");

        File chosenSd = StorageUtils.resolvePreferredBackupsDir(sdRoot, internalRoot, "apps");
        assertEquals(new File(new File(sdRoot, "backups"), "apps"), chosenSd);
        assertTrue(chosenSd.exists() && chosenSd.isDirectory());

        File missingSd = new File(tmp.getRoot(), "missing_sd");
        File chosenInternal = StorageUtils.resolvePreferredBackupsDir(missingSd, internalRoot, "apps");
        assertEquals(new File(new File(internalRoot, "backups"), "apps"), chosenInternal);
        assertTrue(chosenInternal.exists() && chosenInternal.isDirectory());
    }

    @Test
    public void splitAndSinglePackageVersionComparisonAndBackupStatusWork() {
        assertTrue(AppPackageInstaller.compareAppVersions(42L, "0.3.85", 41L, "0.3.85") > 0);
        assertTrue(AppPackageInstaller.compareAppVersions(40L, "0.3.8.1", 41L, "0.3.85") < 0);
        assertEquals(0, AppPackageInstaller.compareAppVersions(41L, "0.3.85", 41L, "0.3.85"));

        // Ties in versionCode fall back to semver
        assertTrue(AppPackageInstaller.compareAppVersions(10L, "2.1.0", 10L, "2.0.9") > 0);

        // Evaluate backup status: CURRENT when backup matches/exceeds installed, OUTDATED when installed is newer
        assertEquals(AppBackupHelper.BackupStatus.CURRENT,
                AppBackupHelper.evaluateBackupStatus(41L, "0.3.85", 41L, "0.3.85"));
        assertEquals(AppBackupHelper.BackupStatus.OUTDATED,
                AppBackupHelper.evaluateBackupStatus(42L, "0.3.9", 41L, "0.3.85"));
    }

    @Test
    public void installedAppsSortByInstallUpdateTimeAndSize() {
        AppBackupHelper.InstalledAppEntry a = new AppBackupHelper.InstalledAppEntry();
        a.appName = "Alpha";
        a.firstInstallTime = 1000L;
        a.lastUpdateTime = 2000L;
        a.sizeBytes = 500L;

        AppBackupHelper.InstalledAppEntry b = new AppBackupHelper.InstalledAppEntry();
        b.appName = "Beta";
        b.firstInstallTime = 500L;
        b.lastUpdateTime = 9000L;
        b.sizeBytes = 200L;

        List<AppBackupHelper.InstalledAppEntry> list = Arrays.asList(a, b);

        // Descending by install/update time -> b (9000) before a (2000)
        AppBackupHelper.sortInstalledApps(list, AppBackupHelper.SORT_APP_INSTALL_UPDATE_TIME, false);
        assertEquals("Beta", list.get(0).appName);

        // Ascending by size -> b (200) before a (500)
        AppBackupHelper.sortInstalledApps(list, AppBackupHelper.SORT_APP_SIZE, true);
        assertEquals("Beta", list.get(0).appName);

        // Ascending by name -> Alpha before Beta
        AppBackupHelper.sortInstalledApps(list, AppBackupHelper.SORT_APP_NAME, true);
        assertEquals("Alpha", list.get(0).appName);
    }

    @Test
    public void scopedSearchEnforcesExactDirectoryBoundary() {
        File docs = new File("/storage/emulated/0/Documents");
        File inside = new File("/storage/emulated/0/Documents/sub/note.txt");
        File siblingPrefixTrap = new File("/storage/emulated/0/DocumentsBackup/note.txt");
        File root = new File("/");

        assertTrue(FileBrowserActivity.isFileWithinScope(inside, docs));
        assertFalse(FileBrowserActivity.isFileWithinScope(siblingPrefixTrap, docs));
        assertFalse(FileBrowserActivity.isFileWithinScope(docs, docs));
        assertTrue(FileBrowserActivity.isFileWithinScope(inside, root));
        assertFalse(FileBrowserActivity.isFileWithinScope(null, docs));
    }

    @Test
    public void codeSyntaxHighlighterHighlightsLanguageSpecificRules() {
        String cssHtml = CodeSyntaxHighlighter.highlightCodeBlockToHtml(
                "@media screen { /* note */ color: #38bdf8; }", "css");
        assertTrue(cssHtml.contains("tok-anno"));
        assertTrue(cssHtml.contains("tok-com"));
        assertTrue(cssHtml.contains("tok-attr"));
        assertTrue(cssHtml.contains("tok-num"));

        String sqlHtml = CodeSyntaxHighlighter.highlightCodeBlockToHtml(
                "SELECT id FROM files -- query\nWHERE size > 10;", "sql");
        assertTrue(sqlHtml.contains("tok-kw"));
        assertTrue(sqlHtml.contains("tok-com"));
        assertTrue(sqlHtml.contains("tok-num"));

        String smaliHtml = CodeSyntaxHighlighter.highlightCodeBlockToHtml(
                ".method public run()V\n  const-string v0, \"hi\"\n.end method", "smali");
        assertTrue(smaliHtml.contains("tok-kw"));
        assertTrue(smaliHtml.contains("tok-attr"));
        assertTrue(smaliHtml.contains("tok-str"));

        String batHtml = CodeSyntaxHighlighter.highlightCodeBlockToHtml(
                "@echo off\nREM comment\nset OUT=%1", "bat");
        assertTrue(batHtml.contains("tok-com"));
    }
}
