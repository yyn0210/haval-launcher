package com.janeluo.launcher.util;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/** 局域网地址探测（探针报告 + 二维码下载服务共用）。 */
public final class NetInfo {

    /** 返回 "网卡名=IPv4" 列表，过滤回环/链路本地/p2p/蜂窝。 */
    public static List<String> ipv4Interfaces() {
        List<String> out = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            while (en != null && en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                if (ni == null || ni.isLoopback() || !ni.isUp()) continue;
                String name = ni.getName();
                if (name == null) continue;
                if (name.startsWith("p2p") || name.startsWith("tun") || name.startsWith("rmnet")
                        || name.startsWith("dummy") || name.startsWith("sit")) continue;
                List<InterfaceAddress> addrs = ni.getInterfaceAddresses();
                if (addrs == null) continue;
                for (InterfaceAddress ia : addrs) {
                    InetAddress a = ia.getAddress();
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ip == null || ip.startsWith("169.254.")) continue;
                    out.add(name + "=" + ip);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /**
     * 首选地址：wlan 开头 → ap/softap 开头 → eth 开头 → 其他。
     * 车机做热点时地址通常在 wlan0/ap0；作为 STA 连接手机热点时也在 wlan0。
     */
    public static String preferredIpv4() {
        String best = null;
        int bestScore = Integer.MAX_VALUE;
        for (String entry : ipv4Interfaces()) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String name = entry.substring(0, eq).toLowerCase(java.util.Locale.US);
            int score;
            if (name.startsWith("wlan")) score = 0;
            else if (name.startsWith("ap") || name.startsWith("softap")) score = 1;
            else if (name.startsWith("eth")) score = 2;
            else score = 3;
            if (score < bestScore) {
                bestScore = score;
                best = entry.substring(eq + 1);
            }
        }
        return best;
    }

    public static String ipOf(String ifaceEntry) {
        int eq = ifaceEntry == null ? -1 : ifaceEntry.indexOf('=');
        return eq >= 0 ? ifaceEntry.substring(eq + 1) : ifaceEntry;
    }

    private NetInfo() {}
}
