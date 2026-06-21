package com.example.networkhelper;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ============================================
 * NetworkLiveStateHelper (网络状态 LiveData - 修正版)
 * ============================================

 * 【核心定位】
 * 实时监听网络变化，具备防抖能力，避免电梯/地铁环境下的频繁回调。
 * 修正了原版本中的状态一致性、线程安全和逻辑偏差问题。

 * 【主要修正点】
 * 1. 修复防抖期间 currentRealState 更新滞后的问题
 * 2. 修复构造函数中 setValue() 的线程安全问题
 * 3. 统一网络可用性判断标准（移除 VALIDATED 检查，与 NetworkHelper 保持一致）
 * 4. 增加主动刷新接口 refresh()
 * 5. 优化状态更新逻辑，避免竞态条件

 * 【使用示例】
 * <pre>
 * // 在 ViewModel 中：
 * public class MainViewModel extends AndroidViewModel {
 *     private final NetworkLiveStateHelper networkLiveState;
 *
 *     public MainViewModel(@NonNull Application application) {
 *         super(application);
 *         networkLiveState = NetworkLiveStateHelper.getInstance(application);
 *     }
 *
 *     public LiveData<Boolean> getNetworkState() {
 *         return networkLiveState;
 *     }
 *
 *     // 可选：在 onResume 或重试时调用
 *     public void refreshNetworkState() {
 *         networkLiveState.refresh();
 *     }
 * }
 *
 * // 在 Activity 中：
 * viewModel.getNetworkState().observe(this, isConnected -> {
 *     banner.setVisibility(isConnected ? View.GONE : View.VISIBLE);
 * });
 * </pre>
 *
 * 【兼容性说明】
 * - API 24+：使用 registerDefaultNetworkCallback (推荐)
 * - API 23：使用 registerNetworkCallback
 * - API <23：使用 CONNECTIVITY_ACTION 广播（已废弃但兼容）
 * - 防抖延迟：默认 500ms，可通过 setDebounceDelay() 调整

 * 【重要说明】
 * - 本类仅表示“网络链路可用”，不保证一定能访问互联网
 * - 单例生命周期与应用一致，不支持多进程场景
 * - 与 NetworkHelper 的网络判断标准保持一致（不检查 NET_CAPABILITY_VALIDATED）
 */
public class NetworkLiveStateHelper extends LiveData<Boolean> {

    private static final String TAG = "NetworkLiveStateHelper";
    private static volatile long sDebounceDelay = 500L;

    private static volatile NetworkLiveStateHelper instance;
    private final Application application;
    private final ConnectivityManager connectivityManager;
    private final Handler handler;
    private ConnectivityManager.NetworkCallback networkCallback;
    private BroadcastReceiver legacyReceiver;

    /**
     * 当前真实的网络状态（线程安全）
     * 注意：此值会在收到系统回调时立即更新，不受防抖影响
     */
    private final AtomicBoolean currentRealState = new AtomicBoolean(false);

    /**
     * 防抖任务
     */
    private Runnable debounceRunnable;

    /**
     * 私有构造函数
     */
    private NetworkLiveStateHelper(Application application) {
        this.application = application;
        this.connectivityManager = (ConnectivityManager)
                application.getSystemService(Application.CONNECTIVITY_SERVICE);

        if (connectivityManager == null) {
            throw new IllegalStateException("ConnectivityManager is not available");
        }

        this.handler = new Handler(Looper.getMainLooper());

        // ✅ 修复：安全初始化，确保在主线程调用 setValue
        boolean initialState = NetworkHelper.isNetworkAvailable(application);
        currentRealState.set(initialState);

        if (Looper.myLooper() == Looper.getMainLooper()) {
            setValue(initialState);
        } else {
            postValue(initialState);
        }

        Log.d(TAG, "Initialized with state: " + initialState);
    }

    /**
     * 设置全局防抖延迟时间
     *
     * @param delayMillis 延迟毫秒数（建议 300-1000ms）
     */
    public static void setDebounceDelay(long delayMillis) {
        if (delayMillis < 0) {
            throw new IllegalArgumentException("Delay must not be negative");
        }
        sDebounceDelay = delayMillis;
        Log.d(TAG, "Debounce delay set to: " + delayMillis + "ms");
    }

    /**
     * 获取单例实例
     *
     * @param application Application 上下文
     * @return NetworkLiveStateHelper 单例
     */
    public static NetworkLiveStateHelper getInstance(Application application) {
        if (application == null) {
            throw new IllegalArgumentException("Application must not be null");
        }

        if (instance == null) {
            synchronized (NetworkLiveStateHelper.class) {
                if (instance == null) {
                    instance = new NetworkLiveStateHelper(application);
                }
            }
        }
        return instance;
    }

    /**
     * 主动刷新网络状态
     * 可用于 Activity/Fragment 的 onResume 或重试场景
     */
    public void refresh() {
        Log.d(TAG, "Manual refresh requested");
        updateCurrentState();
        // 立即通知，不经过防抖
        boolean newState = currentRealState.get();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            setValue(newState);
        } else {
            postValue(newState);
        }
    }

    /**
     * 当有一个活跃观察者时调用
     */
    @Override
    protected void onActive() {
        super.onActive();
        Log.d(TAG, "onActive: 注册网络监听");
        registerCallback();
    }

    /**
     * 当没有任何活跃观察者时调用
     */
    @Override
    protected void onInactive() {
        super.onInactive();
        Log.d(TAG, "onInactive: 注销网络监听");
        unregisterCallback();
        clearDebounceTask();
    }

    @SuppressLint("ObsoleteSdkInt")
    private void registerCallback() {
        try {
            // API 24+：使用默认网络回调（最准确）
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                networkCallback = createNetworkCallback();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    connectivityManager.registerDefaultNetworkCallback(networkCallback, handler);
                } else {
                    // API 24-25：没有带 handler 的重载
                    connectivityManager.registerDefaultNetworkCallback(networkCallback);
                }
            }
            // API 23：使用普通网络回调
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                networkCallback = createNetworkCallback();
                NetworkRequest request = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                connectivityManager.registerNetworkCallback(request, networkCallback, handler);
            }
            // API <23：使用广播（兼容旧系统）
            else {
                legacyReceiver = createLegacyReceiver();
                IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
                application.registerReceiver(legacyReceiver, filter);
            }

            // ✅ 立即同步一次状态，避免监听注册前的状态偏差
            updateCurrentState();

            Log.d(TAG, "Network callback registered, current state: " + currentRealState.get());

        } catch (Exception e) {
            Log.e(TAG, "注册网络监听失败", e);
            // 降级处理：使用当前已知状态
            postValue(currentRealState.get());
        }
    }

    private void unregisterCallback() {
        // 注销 NetworkCallback (API 23+)
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
                Log.v(TAG, "Network callback unregistered successfully");
            } catch (IllegalArgumentException e) {
                Log.v(TAG, "Network callback already unregistered");
            } catch (Exception e) {
                Log.e(TAG, "注销网络回调失败", e);
            } finally {
                networkCallback = null;
            }
        }

        // 注销广播接收器 (API <23)
        if (legacyReceiver != null) {
            try {
                application.unregisterReceiver(legacyReceiver);
                Log.v(TAG, "Legacy broadcast receiver unregistered successfully");
            } catch (IllegalArgumentException e) {
                Log.v(TAG, "Legacy broadcast receiver already unregistered");
            } catch (Exception e) {
                Log.e(TAG, "注销广播接收器失败", e);
            } finally {
                legacyReceiver = null;
            }
        }
    }

    /**
     * 创建 API 23+ 的网络回调
     */
    private ConnectivityManager.NetworkCallback createNetworkCallback() {
        return new ConnectivityManager.NetworkCallback() {

            @Override
            public void onAvailable(@NonNull Network network) {
                Log.d(TAG, "onAvailable: network available");
                // ✅ 立即更新真实状态
                updateCurrentState();
                // 防抖处理
                handleStateChange(currentRealState.get());
            }

            @Override
            public void onLost(@NonNull Network network) {
                Log.d(TAG, "onLost: network lost");
                // ✅ 立即更新真实状态
                updateCurrentState();
                // 防抖处理
                handleStateChange(currentRealState.get());
            }

            @Override
            public void onCapabilitiesChanged(@NonNull Network network,
                                              @NonNull NetworkCapabilities caps) {
                // ✅ 修复：移除 VALIDATED 检查，与 NetworkHelper 保持一致
                boolean hasInternet = caps.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET);

                Log.d(TAG, "onCapabilitiesChanged: hasInternet=" + hasInternet);

                // 立即更新真实状态
                updateCurrentState();
                // 防抖处理
                handleStateChange(currentRealState.get());
            }
        };
    }

    /**
     * 创建 API <23 的广播接收器
     */
    private BroadcastReceiver createLegacyReceiver() {
        return new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                Log.d(TAG, "Broadcast received: " + intent.getAction());
                updateCurrentState();
                handleStateChange(currentRealState.get());
            }
        };
    }

    /**
     * 更新当前真实网络状态（线程安全）
     */
    private void updateCurrentState() {
        boolean isAvailable = NetworkHelper.isNetworkAvailable(application);
        boolean oldState = currentRealState.getAndSet(isAvailable);

        if (oldState != isAvailable) {
            Log.d(TAG, "State changed: " + oldState + " -> " + isAvailable);
        }
    }

    /**
     * 防抖处理核心逻辑
     */
    private void handleStateChange(boolean newState) {
        clearDebounceTask();

        debounceRunnable = new Runnable() {
            @Override
            public void run() {
                // ✅ 关键修复：重新获取当前状态，避免竞态条件
                boolean currentState = currentRealState.get();

                Log.d(TAG, "防抖触发，发送状态: " + currentState +
                        " (target was: " + newState + ")");

                // 只有在主线程才能 setValue
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    setValue(currentState);
                } else {
                    postValue(currentState);
                }

                debounceRunnable = null;
            }
        };

        // 使用 handler.postDelayed 确保在主线程执行
        handler.postDelayed(debounceRunnable, sDebounceDelay);
    }

    private void clearDebounceTask() {
        if (debounceRunnable != null) {
            handler.removeCallbacks(debounceRunnable);
            debounceRunnable = null;
        }
    }
}
