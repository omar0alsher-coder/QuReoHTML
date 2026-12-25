package com.qureo.premium;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;

/**
 * Tamper detection: verifies the signing certificate and the SHA-256 hash of
 * every asset file. The expected values are generated at build time into
 * BuildIntegrity.java. Any repackaged / modified APK is rejected.
 */
public final class Integrity {
    private Integrity() {}

    private static String sha256(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static String getCertSha256(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = pi.signingInfo;
                if (si == null) return null;
                sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
            } else {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return null;
            return sha256(sigs[0].toByteArray());
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean verify(Context ctx) {
        try {
            String cert = getCertSha256(ctx);
            if (cert == null || !cert.equalsIgnoreCase(BuildIntegrity.CERT_SHA256)) return false;
            String[] paths = BuildIntegrity.ASSET_PATHS;
            String[] hashes = BuildIntegrity.ASSET_HASHES;
            if (paths == null || hashes == null || paths.length != hashes.length || paths.length == 0) return false;
            for (int i = 0; i < paths.length; i++) {
                InputStream is = ctx.getAssets().open(paths[i]);
                try {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                    String actual = sha256(bos.toByteArray());
                    if (!actual.equalsIgnoreCase(hashes[i])) return false;
                } finally {
                    try { is.close(); } catch (Exception e) {}
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
