package com.alsher.booster;

import android.content.pm.PackageManager;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/**
 * يشغّل أوامر شل بصلاحية روت (su) أو بصلاحية شيزوكو.
 */
public class Shell {

    private static Boolean rootCache = null;
    public static volatile String lastError = "";

    public static boolean isRooted() {
        if (rootCache != null) return rootCache;
        boolean r = false;
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
            String out = readStream(p.getInputStream(), 2500);
            r = out != null && (out.contains("uid=0") || out.contains("uid=0(root)"));
        } catch (Throwable t) {
            r = false;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) {}
        }
        rootCache = r;
        return r;
    }

    public static void resetRootCache() {
        rootCache = null;
    }

    public static boolean shizukuReady() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean available() {
        return isRooted() || shizukuReady();
    }

    public static String exec(String cmd, int timeoutMs) {
        if (isRooted()) {
            String out = runRoot(cmd, timeoutMs);
            if (out != null) return out;
        }
        if (shizukuReady()) {
            return runShizuku(cmd, timeoutMs);
        }
        lastError = "شيزوكو مش متاح";
        return null;
    }

    private static String readStream(InputStream is, int timeoutMs) {
        final StringBuilder sb = new StringBuilder();
        final InputStream in = is;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = in.read(b)) > 0) sb.append(new String(b, 0, n));
                } catch (Throwable ignored) {}
                try { in.close(); } catch (Throwable ignored) {}
            }
        });
        t.setDaemon(true);
        t.start();
        try { t.join(timeoutMs); } catch (Throwable ignored) {}
        return sb.toString();
    }

    private static String runRoot(final String cmd, int timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            final StringBuilder sb = new StringBuilder();
            final InputStream is = p.getInputStream();
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        byte[] b = new byte[4096];
                        int n;
                        while ((n = is.read(b)) > 0) sb.append(new String(b, 0, n));
                    } catch (Throwable ignored) {}
                    try { is.close(); } catch (Throwable ignored) {}
                }
            });
            t.setDaemon(true);
            t.start();
            long end = System.currentTimeMillis() + timeoutMs;
            boolean exited = false;
            while (System.currentTimeMillis() < end) {
                try {
                    p.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException e) {
                    try { Thread.sleep(40); } catch (InterruptedException ie) { break; }
                }
            }
            if (!exited) {
                try { p.destroy(); } catch (Throwable ignored) {}
                return null;
            }
            try { t.join(300); } catch (Throwable ignored) {}
            return sb.toString();
        } catch (Throwable t) {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) {}
            return null;
        }
    }

    private static String runShizuku(String cmd, int timeoutMs) {
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Process p = (Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
            if (p == null) {
                lastError = "شيزوكو رجع فاضي";
                return null;
            }
            if (p instanceof ShizukuRemoteProcess) {
                boolean ok = ((ShizukuRemoteProcess) p).waitForTimeout(timeoutMs, TimeUnit.MILLISECONDS);
                if (!ok) {
                    try { p.destroy(); } catch (Throwable ignored) {}
                    lastError = "شيزوكو بطئ";
                    return null;
                }
            }
            String out = readStream(p.getInputStream(), 2000);
            try { p.destroy(); } catch (Throwable ignored) {}
            return out;
        } catch (Throwable t) {
            lastError = "شيزوكو: " + t.getClass().getSimpleName()
                    + (t.getMessage() != null ? " " + t.getMessage() : "");
            return null;
        }
    }
}
