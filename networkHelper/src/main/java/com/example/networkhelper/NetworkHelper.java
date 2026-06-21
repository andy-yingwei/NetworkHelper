package com.example.networkhelper;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresPermission;

/**
 * ============================================
 * NetworkHelper (网络工具类 - 查询专用)
 * ============================================

 * 【核心定位】
 * 本类设计为“即查即用”的静态工具类。
 * ❌ 不注册系统监听
 * ❌ 不占用后台资源
 * ✅ 适合在点击按钮、发起请求前调用

 * 【对外方法一览】

 * 1. {@link #getNetworkType(Context)} (推荐)
 *    - 获取详细的网络类型 (WiFi/Cellular等)
 *    - 示例: if (NetworkHelper.getNetworkType(context) == NetworkType.WIFI) {...}

 * 2. {@link #isNetworkAvailable(Context)}
 *    - 判断是否有网 (快捷方法)
 *    - 示例: if (!NetworkHelper.isNetworkAvailable(context)) return;

 * 3. {@link #isWifi(Context)}
 *    - 判断是否 WiFi

 * 4. {@link #isCellular(Context)}
 *    - 判断是否移动网络

 * 5. {@link #isMetered(Context)}
 *    - 判断是否计费网络 (5G/4G/VPN)

 * 【权限要求】
 * <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

 * 【使用示例】
 * <pre>
 * // 在 Activity/Fragment 中点击按钮时：
 * button.setOnClickListener(v -> {
 *     if (!NetworkHelper.isNetworkAvailable(v.getContext())) {
 *         Toast.makeText(v.getContext(), "网络不可用", Toast.LENGTH_SHORT).show();
 *         return;
 *     }
 *
 *     if (NetworkHelper.isCellular(v.getContext())) {
 *         Toast.makeText(v.getContext(), "正在使用流量", Toast.LENGTH_SHORT).show();
 *     }
 *
 *     // 发起网络请求...
 * });
 * </pre>
 *
 * 【兼容性说明】
 * - API 23+：使用 NetworkCapabilities 新API
 * - API 16-22：使用 NetworkInfo 旧API（已废弃但兼容）
 * - API <16：isMetered() 默认返回 true（保守策略）
 */
public final class NetworkHelper {

    private static final String TAG = "NetworkHelper";

    // 私有构造函数，禁止实例化
    private NetworkHelper() {}

    // ============================================================
    // 核心查询方法
    // ============================================================

    /**
     * 获取当前网络类型
     *
     * @param context 上下文 (建议传入 Application Context)
     * @return NetworkType 枚举 (绝不为 null)
     */
    @SuppressLint("ObsoleteSdkInt")
    @NonNull
    @RequiresPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
    public static NetworkType getNetworkType(@NonNull Context context) {
        ConnectivityManager cm = getConnectivityManager(context);

        // Android M (API 23) 及以上使用新 API
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return getNetworkTypeApi23(cm);
        } else {
            // 低版本兼容：使用旧 API（虽已废弃，但必须兼容）
            return getNetworkTypeLegacy(cm);
        }
    }

    /**
     * API 23+ 获取网络类型（基于 NetworkCapabilities）
     */
    @NonNull
    @RequiresPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
    private static NetworkType getNetworkTypeApi23(@NonNull ConnectivityManager cm) {
        Network network = cm.getActiveNetwork();
        if (network == null) {
            return NetworkType.NONE;
        }

        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        if (caps == null) {
            return NetworkType.NONE;
        }

        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return NetworkType.WIFI;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            return NetworkType.CELLULAR;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            return NetworkType.ETHERNET;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return NetworkType.VPN;
        }
        return NetworkType.OTHER;
    }

    /**
     * API <23 获取网络类型（基于 NetworkInfo，兼容旧系统）
     */
    @NonNull
    @SuppressWarnings("deprecation")
    private static NetworkType getNetworkTypeLegacy(@NonNull ConnectivityManager cm) {
        NetworkInfo info = cm.getActiveNetworkInfo();
        if (info == null || !info.isConnected()) {
            return NetworkType.NONE;
        }

        int type = info.getType();
        if (type == ConnectivityManager.TYPE_WIFI) {
            return NetworkType.WIFI;
        }
        if (type == ConnectivityManager.TYPE_MOBILE) {
            return NetworkType.CELLULAR;
        }
        if (type == ConnectivityManager.TYPE_ETHERNET) {
            return NetworkType.ETHERNET;
        }
        if (type == ConnectivityManager.TYPE_VPN) {
            return NetworkType.VPN;
        }
        return NetworkType.OTHER;
    }

    // ============================================================
    // 快捷判断方法
    // ============================================================

    /**
     * 判断网络是否可用 (快捷方法)
     *
     * @param context 上下文
     * @return true: 有网; false: 无网
     */
    @RequiresPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
    public static boolean isNetworkAvailable(@NonNull Context context) {
        return getNetworkType(context).isConnected();
    }

    /**
     * 判断当前是否为 WiFi 环境
     */
    @RequiresPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
    public static boolean isWifi(@NonNull Context context) {
        return getNetworkType(context) == NetworkType.WIFI;
    }

    /**
     * 判断当前是否为移动网络环境
     */
    @RequiresPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
    public static boolean isCellular(@NonNull Context context) {
        return getNetworkType(context) == NetworkType.CELLULAR;
    }

    /**
     * 判断是否为计费网络 (如 4G/5G/VPN)
     * 通常用于提示用户流量消耗
     */
    @SuppressLint("ObsoleteSdkInt")
    @RequiresPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
    public static boolean isMetered(@NonNull Context context) {
        ConnectivityManager cm = getConnectivityManager(context);

        // API 16+ 支持此方法
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            return cm.isActiveNetworkMetered();
        } else {
            // API <16 兼容：移动网络和VPN通常都是计费的
            NetworkType type = getNetworkTypeLegacy(cm);
            return type == NetworkType.CELLULAR || type == NetworkType.VPN;
        }
    }

    // ============================================================
    // 内部辅助方法
    // ============================================================

    /**
     * 获取 ConnectivityManager 实例
     */
    @NonNull
    private static ConnectivityManager getConnectivityManager(@NonNull Context context) {
        ConnectivityManager cm = (ConnectivityManager) context
                .getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);

        if (cm == null) {
            Log.wtf(TAG, "ConnectivityManager is null – system service missing?");
            throw new IllegalStateException("ConnectivityManager is not available");
        }
        return cm;
    }
}
