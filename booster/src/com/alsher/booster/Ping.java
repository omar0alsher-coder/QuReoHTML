package com.alsher.booster;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * قياس بنج حقيقي: وقت إنشاء اتصال TCP مع سيرفر قريب.
 * الاتصال بيخرج من الشبكة الأساسية مباشرة (مش من الـ VPN المحلي).
 */
public class Ping {

    public static final String HOST = "1.1.1.1";
    public static final int PORT = 443;

    public static int measure(Context ctx) {
        Socket s = null;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return -1;
            Network best = null;
            Network[] all = cm.getAllNetworks();
            if (all == null) return -1;
            for (Network n : all) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c == null) continue;
                if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue;
                if (best == null || c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) best = n;
            }
            if (best == null) return -1;
            s = new Socket();
            best.bindSocket(s);
            s.setTcpNoDelay(true);
            long t = System.nanoTime();
            s.connect(new InetSocketAddress(HOST, PORT), 1500);
            long ms = (System.nanoTime() - t) / 1000000L;
            return (int) Math.max(1, ms);
        } catch (Throwable t) {
            return -1;
        } finally {
            if (s != null) try { s.close(); } catch (Throwable ignored) {}
        }
    }
}
