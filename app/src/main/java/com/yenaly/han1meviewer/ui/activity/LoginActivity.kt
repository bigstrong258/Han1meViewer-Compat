package com.yenaly.han1meviewer.ui.activity

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.google.firebase.analytics.FirebaseAnalytics
import com.yenaly.han1meviewer.R
import com.yenaly.han1meviewer.base.BaseActivity
import com.yenaly.han1meviewer.constant.FirebaseConstants
import com.yenaly.han1meviewer.constant.HANIME_LOGIN_URL
import com.yenaly.han1meviewer.constant.HanimeConstants.HANIME_URL
import com.yenaly.han1meviewer.constant.USER_AGENT
import com.yenaly.han1meviewer.logic.NetworkRepo
import com.yenaly.han1meviewer.logic.session.login
import com.yenaly.han1meviewer.logic.state.PageState
import com.yenaly.han1meviewer.ui.account.screen.login.LoginDialog
import com.yenaly.han1meviewer.ui.account.screen.login.LoginScreen
import com.yenaly.han1meviewer.ui.component.feedback.GlobalToasts
import com.yenaly.han1meviewer.ui.theme.HanimeTheme
import com.yenaly.han1meviewer.util.WebViewUpgradeUtil
import com.yenaly.han1meviewer.util.analytics.HAnalytics
import com.yenaly.han1meviewer.util.net.CookieString
import com.yenaly.han1meviewer.util.net.toLogString
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

private const val TAG = "LoginActivity"

@AndroidEntryPoint
class LoginActivity : BaseActivity() {
    private lateinit var manualCookieLauncher: ActivityResultLauncher<Intent>
    private var isRefreshing by mutableStateOf(true)
    private var loadingProgress by mutableIntStateOf(0)
    private var showLoginDialog by mutableStateOf(false)
    private var isLoggingIn by mutableStateOf(false)
    private var isPreparingWebView by mutableStateOf(true)
    private var activeWebView by mutableStateOf<WebView?>(null)
    private var webViewError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HAnalytics.logScreenView("Login", "LoginActivity")
        manualCookieLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                val cookie = result.data?.getStringExtra(ManualInputCookiesActivity.EXTRA_COOKIE)
                Log.i(TAG, "手动录入结果: ${CookieString(cookie.orEmpty()).toLogString()}")
                // 手动录入 Cookie 登录埋点（GA4 标准 login 事件）
                HAnalytics.logEvent(
                    FirebaseAnalytics.Event.LOGIN,
                    FirebaseConstants.PARAM_METHOD to "manual_cookie",
                    FirebaseConstants.PARAM_RESULT to "success",
                )
                login(cookie.toString())
                setResult(RESULT_OK)
                finish()
            }
        }

        runCatching {
            WebViewUpgradeUtil().prepare(this) {
                initWebView()
            }
        }.onFailure {
            it.printStackTrace()
            initWebView()
        }

        setContent {
            HanimeTheme {
                if (showLoginDialog) {
                    LoginDialog(
                        isLoggingIn = isLoggingIn,
                        onDismiss = { showLoginDialog = false },
                        onLogin = { username, password -> handleLogin(username, password) },
                    )
                }
                LoginScreen(
                    isRefreshing = isRefreshing,
                    progress = loadingProgress,
                    onBack = { onBackPressedDispatcher.onBackPressed() },
                    onRefresh = {
                        webView?.let { view ->
                            isRefreshing = true
                            view.loadUrl(HANIME_LOGIN_URL)
                        }
                    },
                    onShowLoginDialog = { showLoginDialog = true },
                    onOpenManualCookieInput = { openManualCookieInput() },
                    isPreparingWebView = isPreparingWebView ||
                        (activeWebView == null && webViewError == null),
                    webViewError = webViewError,
                    webViewFactory = {
                        val wv = activeWebView!!
                        (wv.parent as? ViewGroup)?.removeView(wv)
                        wv
                    },
                )
            }
        }
    }

    private var webView: WebView? = null

    private fun initWebView() {
        if (isDestroyed || isFinishing) return
        isPreparingWebView = false
        if (webView != null) return
        val usedBundled = WebViewUpgradeUtil.shouldUseBundledWebView(this)
        runCatching {
            createWebView()
        }.onSuccess { wv ->
            webView = wv
            activeWebView = wv
        }.onFailure { error ->
            Log.e(TAG, "Failed to initialize WebView", error)
            isRefreshing = false
            if (usedBundled) {
                WebViewUpgradeUtil.markBundledWebViewFailed(this, error)
                webViewError = getString(R.string.webview_init_failed_fallback_restart)
            } else {
                webViewError = getString(R.string.webview_init_failed_generic)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView {
        return WebView(this).apply {
            val wv = this
            val defaultUserAgent = settings.userAgentString
            val activeVersion = WebViewUpgradeUtil.getActiveWebViewVersion(defaultUserAgent)
            val activePackage = WebViewUpgradeUtil.getActiveWebViewPackageName()
            Log.i(TAG, "Login WebView package=$activePackage, version=$activeVersion")
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(wv, true)
            }
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = USER_AGENT

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    loadingProgress = 0
                    super.onPageStarted(view, url, favicon)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    loadingProgress = 100
                    isRefreshing = false
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val isSameUrl = HANIME_URL.contains(request.url.toString())
                    if (request.isRedirect && isSameUrl) {
                        val url = request.url
                        val cookieManager = CookieManager.getInstance().getCookie(url.host)
                        Log.d(
                            TAG,
                            "登录 cookie: ${CookieString(cookieManager.orEmpty()).toLogString()}"
                        )
                        // WebView Cookie 登录埋点（GA4 标准 login 事件）
                        HAnalytics.logEvent(
                            FirebaseAnalytics.Event.LOGIN,
                            FirebaseConstants.PARAM_METHOD to "webview_cookie",
                            FirebaseConstants.PARAM_RESULT to "success",
                        )
                        login(cookieManager)
                        setResult(RESULT_OK)
                        finish()
                        return true
                    }
                    return super.shouldOverrideUrlLoading(view, request)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true && !isDestroyed && !isFinishing) {
                        // 登录页加载失败，回退到密码登录弹窗
                        HAnalytics.logEvent(
                            FirebaseAnalytics.Event.LOGIN,
                            FirebaseConstants.PARAM_METHOD to "webview_cookie",
                            FirebaseConstants.PARAM_RESULT to "failure",
                            FirebaseConstants.PARAM_REASON to "webview_load_error",
                        )
                        loadingProgress = 100
                        isRefreshing = false
                        showLoginDialog = true
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadingProgress = newProgress
                }
            }
            loadUrl(HANIME_LOGIN_URL)
        }
    }

    private fun openManualCookieInput() {
        manualCookieLauncher.launch(Intent(this, ManualInputCookiesActivity::class.java))
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView?.canGoBack() == true) {
            webView?.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        activeWebView = null
        webView?.apply {
            (parent as? ViewGroup)?.removeView(this)
            stopLoading()
            webViewClient = WebViewClient()
            removeAllViews()
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun handleLogin(username: String, password: String) {
        isLoggingIn = true
        lifecycleScope.launch {
            NetworkRepo.login(username, password).collect { state ->
                when (state) {
                    PageState.NoMoreData, PageState.Empty -> Unit
                    PageState.Loading -> Unit

                    is PageState.Error -> {
                        isLoggingIn = false
                        state.throwable.printStackTrace()
                        // 密码登录失败埋点
                        HAnalytics.logEvent(
                            FirebaseAnalytics.Event.LOGIN,
                            FirebaseConstants.PARAM_METHOD to "password",
                            FirebaseConstants.PARAM_RESULT to "failure",
                            FirebaseConstants.PARAM_REASON to state.throwable.javaClass.simpleName,
                        )
                        if (state.throwable is IllegalStateException) {
                            GlobalToasts.show(
                                getString(R.string.account_or_password_wrong),
                                level = GlobalToasts.ToastLevel.ERROR
                            )
                        } else {
                            GlobalToasts.show(
                                getString(R.string.login_failed),
                                level = GlobalToasts.ToastLevel.ERROR
                            )
                        }
                    }

                    is PageState.Success -> {
                        // 密码登录成功埋点
                        HAnalytics.logEvent(
                            FirebaseAnalytics.Event.LOGIN,
                            FirebaseConstants.PARAM_METHOD to "password",
                            FirebaseConstants.PARAM_RESULT to "success",
                        )
                        login(state.info)
                        setResult(RESULT_OK)
                        showLoginDialog = false
                        GlobalToasts.show(
                            getString(R.string.login_success),
                            level = GlobalToasts.ToastLevel.SUCCESS
                        )
                        finish()
                    }
                }
            }
        }
    }
}
