package com.janeluo.launcher.data.adapter;

import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.Parcel;

import com.janeluo.launcher.util.L;

import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.List;

/**
 * 车机 WiFi ADB（无线调试）一键开启（4038 固件实测链路，反汇编确认）。
 *
 * <pre>
 * 界面点击 → aptiv.system binder（vendor.aptiv.system.ISystem）
 *         → SettingFactoryUSBMode(int)，transaction 4，mode=2
 *         → SetProperty("service.adb.tcp.port", "5555")
 *         → init.rc: on property:service.adb.tcp.port=5555 → stop/start adbd
 *         → adbd 在 0.0.0.0:5555 监听
 * </pre>
 *
 * platform_app 的 SELinux 已放行 aptivsystem_service 的 find 与
 * appdomain→binderservicedomain 的 binder call，不需要 root 或额外权限。
 * 模拟器 / 非 4038 固件没有 aptiv.system，{@link #available()} 返回 false，
 * 调用方降级提示，不影响桌面其它功能。
 */
public final class AdbWifiClient {
    private static final String SERVICE = "aptiv.system";
    private static final String DESCRIPTOR = "vendor.aptiv.system.ISystem";
    private static final int TX_SET_USB_MODE = 4;
    private static final int MODE_ADB_TCP = 2;

    public static final int PORT = 5555;

    private AdbWifiClient() {}

    /** 车机是否提供 APTIV system server（aptiv.system）通道。 */
    public static boolean available() {
        return service() != null;
    }

    /** 提交「USB 模式 = ADB TCP」指令；true 表示 binder 调用已被车机接收。 */
    public static boolean enable() {
        IBinder binder = service();
        if (binder == null) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(MODE_ADB_TCP);
            return binder.transact(TX_SET_USB_MODE, data, reply, 0);
        } catch (Throwable t) {
            L.w("wifi adb enable failed: " + t);
            return false;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /** service.adb.tcp.port 已为 5555（写入成功；adbd 重启为异步，通常 1s 内完成）。 */
    public static boolean configured() {
        return String.valueOf(PORT).equals(
                GwmAdapterClient.sysProp("service.adb.tcp.port", ""));
    }

    /** 本机 IPv4：优先 Wi-Fi 地址，其次任一非回环网卡；取不到返回 null。 */
    public static String localIpv4(WifiManager wifi) {
        if (wifi != null) {
            try {
                int ip = wifi.getConnectionInfo().getIpAddress();
                if (ip != 0) {
                    return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "."
                            + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
                }
            } catch (Throwable ignored) {}
        }
        try {
            List<NetworkInterface> nics =
                    Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface nic : nics) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nic.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static IBinder service() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method get = sm.getMethod("getService", String.class);
            return (IBinder) get.invoke(null, SERVICE);
        } catch (Throwable t) {
            L.w("wifi adb service lookup failed: " + t);
            return null;
        }
    }
}
