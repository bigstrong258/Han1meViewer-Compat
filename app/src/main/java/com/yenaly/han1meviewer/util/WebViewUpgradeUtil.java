package com.yenaly.han1meviewer.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import com.norman.webviewup.lib.UpgradeCallback;
import com.norman.webviewup.lib.WebViewUpgrade;
import com.norman.webviewup.lib.source.UpgradeAssetSource;
import com.norman.webviewup.lib.source.UpgradeSource;
import com.yenaly.han1meviewer.R;

import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class WebViewUpgradeUtil {

    private static final String TAG = "WebViewUpgradeUtil";
    private static final String UPGRADE_PACKAGE_KEY = "arm64-v8a";
    private static final String BUNDLED_PACKAGE_NAME = "com.google.android.webview";
    private static final String BUNDLED_VERSION_NAME = "146.0.7680.115";
    private static final String BUNDLED_ASSET_NAME = "com.google.android.webview.mp3";
    private static final String PREFS_NAME = "webview_upgrade_compat";
    private static final String KEY_DISABLED_BUNDLED_VERSION = "disabled_bundled_version";
    private static final long PREPARE_TIMEOUT_MS = 15_000L;

    private static final Map<String, List<UpgradeInfo>> UPGRADE_PACKAGE_MAP = new HashMap<>();

    static {
        UPGRADE_PACKAGE_MAP.put(UPGRADE_PACKAGE_KEY, List.of(
                new UpgradeInfo(BUNDLED_PACKAGE_NAME,
                        BUNDLED_VERSION_NAME,
                        BUNDLED_ASSET_NAME,
                        "内置")));
    }

    public static boolean isBundledWebViewEligible() {
        return !isSamsungDevice() && isHuaweiDevice() && supportsBundledWebView();
    }

    public static boolean isBundledWebViewDisabled(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return BUNDLED_VERSION_NAME.equals(prefs.getString(KEY_DISABLED_BUNDLED_VERSION, null));
    }

    public static boolean shouldUseBundledWebView(Context context) {
        return isBundledWebViewEligible() && !isBundledWebViewDisabled(context);
    }

    public static void markBundledWebViewFailed(Context context, Throwable error) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_DISABLED_BUNDLED_VERSION, BUNDLED_VERSION_NAME).apply();
        Log.e(
                TAG,
                "Disabled bundled WebView " + BUNDLED_VERSION_NAME + " on this device after init failure",
                error
        );
    }

    public void Upgrade(Context context) {
        prepare(context, null);
    }

    public void prepare(Context context, Runnable onReady) {
        Context appContext = context.getApplicationContext();
        Handler mainHandler = new Handler(Looper.getMainLooper());

        if (isSamsungDevice()) {
            showToast(mainHandler, appContext, R.string.webview_upgrade_samsung_unsupported, Toast.LENGTH_LONG);
            runOnMain(mainHandler, onReady);
            return;
        }

        if (!isHuaweiDevice()) {
            showToast(mainHandler, appContext, R.string.webview_upgrade_other_brand_hint, Toast.LENGTH_LONG);
            runOnMain(mainHandler, onReady);
            return;
        }

        if (!supportsBundledWebView()) {
            showToast(mainHandler, appContext, R.string.webview_upgrade_other_brand_hint, Toast.LENGTH_LONG);
            runOnMain(mainHandler, onReady);
            return;
        }

        if (isBundledWebViewDisabled(appContext)) {
            Log.w(TAG, "Bundled WebView " + BUNDLED_VERSION_NAME + " is disabled on this device; using system WebView.");
            runOnMain(mainHandler, onReady);
            return;
        }

        List<UpgradeInfo> upgradeInfoList = UPGRADE_PACKAGE_MAP.get(UPGRADE_PACKAGE_KEY);
        if (upgradeInfoList == null || upgradeInfoList.isEmpty()) {
            runOnMain(mainHandler, onReady);
            return;
        }

        UpgradeInfo upgradeInfo = upgradeInfoList.get(0);
        if (WebViewUpgrade.isCompleted()) {
            runOnMain(mainHandler, onReady);
            return;
        }

        final AtomicBoolean finished = new AtomicBoolean(false);
        final UpgradeCallback[] callbackHolder = new UpgradeCallback[1];
        final Runnable timeoutTask = () -> {
            if (finished.compareAndSet(false, true)) {
                Log.w(TAG, "Timed out waiting for WebViewUpgrade after " + PREPARE_TIMEOUT_MS + "ms; proceeding.");
                if (callbackHolder[0] != null) {
                    WebViewUpgrade.removeUpgradeCallback(callbackHolder[0]);
                }
                if (onReady != null) {
                    onReady.run();
                }
            }
        };

        UpgradeCallback callback = new UpgradeCallback() {
            private boolean hasShownProcessToast;

            @Override
            public void onUpgradeProcess(float percent) {
                if (!hasShownProcessToast) {
                    hasShownProcessToast = true;
                    showToast(mainHandler, appContext, R.string.webview_upgrade_processing, Toast.LENGTH_SHORT);
                }
            }

            @Override
            public void onUpgradeComplete() {
                showToast(mainHandler, appContext, R.string.webview_upgrade_complete, Toast.LENGTH_SHORT);
                WebViewUpgrade.removeUpgradeCallback(this);
                mainHandler.removeCallbacks(timeoutTask);
                if (finished.compareAndSet(false, true)) {
                    runOnMain(mainHandler, onReady);
                }
            }

            @Override
            public void onUpgradeError(Throwable throwable) {
                showToast(mainHandler, appContext, R.string.webview_upgrade_restart_required, Toast.LENGTH_LONG);
                Log.e(
                        TAG,
                        "message:" + (throwable != null ? throwable.getMessage() : "null")
                                + "\nstackTrace:" + Log.getStackTraceString(throwable)
                );
                WebViewUpgrade.removeUpgradeCallback(this);
                mainHandler.removeCallbacks(timeoutTask);
                if (finished.compareAndSet(false, true)) {
                    runOnMain(mainHandler, onReady);
                }
            }
        };
        callbackHolder[0] = callback;
        WebViewUpgrade.addUpgradeCallback(callback);
        mainHandler.postDelayed(timeoutTask, PREPARE_TIMEOUT_MS);

        if (!WebViewUpgrade.isProcessing()) {
            UpgradeSource upgradeSource = getUpgradeSource(upgradeInfo, appContext);
            WebViewUpgrade.upgrade(upgradeSource);
        }

        if (WebViewUpgrade.isCompleted() && finished.compareAndSet(false, true)) {
            WebViewUpgrade.removeUpgradeCallback(callback);
            mainHandler.removeCallbacks(timeoutTask);
            runOnMain(mainHandler, onReady);
        }
    }

    private static void runOnMain(Handler mainHandler, Runnable runnable) {
        if (runnable == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            mainHandler.post(runnable);
        }
    }

    private static void showToast(Handler mainHandler, Context appContext, int resId, int duration) {
        runOnMain(mainHandler, () -> Toast.makeText(appContext, resId, duration).show());
    }

    private static boolean isHuaweiDevice() {
        return containsIgnoreCase(Build.MANUFACTURER, "huawei")
                || containsIgnoreCase(Build.BRAND, "huawei");
    }

    private static boolean isSamsungDevice() {
        return containsIgnoreCase(Build.MANUFACTURER, "samsung")
                || containsIgnoreCase(Build.BRAND, "samsung");
    }

    private static boolean supportsBundledWebView() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a");
    }

    private static boolean containsIgnoreCase(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }

    private static UpgradeSource getUpgradeSource(UpgradeInfo upgradeInfo, Context appContext) {
        return new UpgradeAssetSource(
                appContext,
                upgradeInfo.url,
                new File(appContext.getFilesDir(), upgradeInfo.packageName + "/" + upgradeInfo.versionName + ".apk")
        );
    }

    static class UpgradeInfo {
        public UpgradeInfo(String packageName, String versionName, String url, String extraInfo) {
            this.title = packageName + "\n" + versionName;
            this.extraInfo = !TextUtils.isEmpty(extraInfo) ? extraInfo : "";
            if (!extraInfo.isEmpty()) {
                this.title = this.title + "\n" + extraInfo;
            }
            this.url = url;
            this.packageName = packageName;
            this.versionName = versionName;
        }

        public UpgradeInfo(String packageName, String versionName, String url) {
            this(packageName, versionName, url, "");
        }

        String title;
        String url;
        String packageName;
        String versionName;
        String extraInfo;
    }
}
