package com.aishhatorah.filemanagerpro;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * מאמת תקינות קובץ עדכון (APK):
 * 1) בדיקת SHA-256 מול קובץ SHA256SUMS מהשחרור ב-GitHub.
 * 2) בדיקת התאמת תעודת החתימה מול האפליקציה המותקנת כעת לפני הפעלת ההתקנה.
 */
public final class ApkSecurityVerifier {

    private static final Pattern SHA256_LINE_PATTERN =
            Pattern.compile("^\\s*([a-fA-F0-9]{64})\\s+\\*?(.+?)\\s*$");

    private ApkSecurityVerifier() {
    }

    public static String computeSha256Hex(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("APK file missing for SHA-256 calculation");
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[32 * 1024];
            try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(file), 32 * 1024)) {
                int r;
                while ((r = bis.read(buf)) != -1) {
                    md.update(buf, 0, r);
                }
            }
            return toHexLower(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String sha256Hex(byte[] data) {
        if (data == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHexLower(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String parseExpectedSha256(String sumsContent, String targetFileName) {
        if (sumsContent == null || sumsContent.trim().isEmpty()) return null;
        String cleanTarget = targetFileName == null ? "" : leafName(targetFileName).toLowerCase(Locale.ROOT);
        String singleApkFallback = null;
        int apkLines = 0;

        String[] lines = sumsContent.split("\\r?\\n");
        for (String line : lines) {
            Matcher m = SHA256_LINE_PATTERN.matcher(line);
            if (!m.matches()) continue;
            String hex = m.group(1).toLowerCase(Locale.ROOT);
            String pathToken = m.group(2);
            String leaf = leafName(pathToken).toLowerCase(Locale.ROOT);
            if (!cleanTarget.isEmpty() && leaf.equals(cleanTarget)) {
                return hex;
            }
            if (leaf.endsWith(".apk")) {
                apkLines++;
                singleApkFallback = hex;
            }
        }
        if (apkLines == 1) {
            return singleApkFallback;
        }
        return null;
    }

    public static boolean verifyFileSha256(File file, String expectedHex) {
        if (file == null || !file.isFile() || expectedHex == null) return false;
        String normalized = expectedHex.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() != 64) return false;
        try {
            String actual = computeSha256Hex(file);
            return normalized.equals(actual);
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean verifyCertificateDigestsMatch(List<String> installedDigests, List<String> candidateDigests) {
        if (installedDigests == null || candidateDigests == null
                || installedDigests.isEmpty() || candidateDigests.isEmpty()) {
            return false;
        }
        List<String> a = new ArrayList<>(installedDigests);
        List<String> b = new ArrayList<>(candidateDigests);
        Collections.sort(a);
        Collections.sort(b);
        return a.equals(b);
    }

    public static boolean verifyApkMatchesCurrentAppSignature(Context context, File apkFile) {
        if (context == null || apkFile == null || !apkFile.isFile()) return false;
        try {
            PackageManager pm = context.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;

            PackageInfo installedInfo = pm.getPackageInfo(context.getPackageName(), flags);
            PackageInfo archiveInfo = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), flags);
            if (installedInfo == null || archiveInfo == null) {
                return false;
            }
            if (archiveInfo.packageName != null
                    && !context.getPackageName().equals(archiveInfo.packageName)) {
                return false;
            }

            List<String> installedDigests = extractCertDigests(installedInfo);
            List<String> archiveDigests = extractCertDigests(archiveInfo);
            return verifyCertificateDigestsMatch(installedDigests, archiveDigests);
        } catch (Throwable t) {
            AppLogger.error(context, "UpdateVerify", "Signature check failed", t);
            return false;
        }
    }

    private static List<String> extractCertDigests(PackageInfo info) {
        if (info == null) return Collections.emptyList();
        Signature[] sigs = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.signingInfo != null) {
            SigningInfo si = info.signingInfo;
            sigs = si.hasMultipleSigners()
                    ? si.getApkContentsSigners()
                    : si.getSigningCertificateHistory();
        }
        if (sigs == null || sigs.length == 0) {
            sigs = info.signatures;
        }
        if (sigs == null || sigs.length == 0) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>(sigs.length);
        for (Signature sig : sigs) {
            if (sig != null) {
                out.add(sha256Hex(sig.toByteArray()));
            }
        }
        return out;
    }

    private static String leafName(String raw) {
        if (raw == null) return "";
        String norm = raw.replace('\\', '/').trim();
        int idx = norm.lastIndexOf('/');
        return idx >= 0 ? norm.substring(idx + 1) : norm;
    }

    private static String toHexLower(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
