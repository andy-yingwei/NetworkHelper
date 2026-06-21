package com.example.networkhelper;

import androidx.annotation.NonNull;

/**
 * ============================================
 * 网络类型枚举
 * ============================================

 * 【说明】
 * 定义了当前设备网络连接的类型。
 * 用于在 UI 逻辑中区分 WiFi、移动网络等环境。

 * 【低版本兼容说明】
 * - API 23+：基于 NetworkCapabilities 判断
 * - API <23：基于 NetworkInfo 判断，CELLULAR/VPN/OTHER 统一视为计费网络
 */
public enum NetworkType {

    /** 无网络连接 */
    NONE,

    /** WiFi 网络 */
    WIFI,

    /** 移动网络 (2G/3G/4G/5G) */
    CELLULAR,

    /** 以太网 (Ethernet) */
    ETHERNET,

    /** VPN 网络 */
    VPN,

    /** 其他类型 (蓝牙共享、USB共享等) */
    OTHER;

    /**
     * 判断当前是否为计费网络（消耗流量）
     * @return true: 移动网络、VPN或其他未知网络; false: WiFi/以太网/无网
     */
    public boolean isMetered() {
        // 蓝牙共享、USB共享等其他网络类型通常也是计费的
        return this == CELLULAR || this == VPN || this == OTHER;
    }

    /**
     * 判断当前是否有网络
     * @return true: 除了 NONE 之外的所有状态
     */
    public boolean isConnected() {
        return this != NONE;
    }

    @NonNull
    @Override
    public String toString() {
        switch (this) {
            case WIFI: return "WiFi";
            case CELLULAR: return "移动网络";
            case ETHERNET: return "以太网";
            case VPN: return "VPN";
            case OTHER: return "其他网络";
            case NONE:
            default: return "无网络";
        }
    }
}