package com.nidan.app.backend

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

/**
 * Manages the single persistent in-app Android WebView used as the Google AI Mode backend.
 *
 * It supports:
 * - Running searches silently in the background (while attached to the Compose hierarchy)
 * - Opening the same live WebView full-screen so the user can sign in, view AI Mode streaming,
 *   complete any Google consent/verification prompt themselves, or manually tap "Grab Result".
 */
class GoogleAiModeWebViewHolder(
    private val onStatusChange: (stage: NidanStage, status: SearchStatus, detail: String) -> Unit,
    private val onResultExtracted: (stage: NidanStage, url: String, rawText: String, durationMs: Long) -> Unit
) {
    var webView: WebView? = null
        private set

    var activeStage: NidanStage? = null
        private set
    var activeUrl: String = "https://www.google.com"
        private set
    var currentPageTitle: String = "Google AI Mode"
        private set
    var autoGrabEnabled: Boolean = true

    private var jobStartedMs: Long = 0L
    private var pollCount: Int = 0
    private var lastTextLen: Int = 0
    private var stablePolls: Int = 0
    private val handler = Handler(Looper.getMainLooper())
    private var pollingRunnable: Runnable? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(view: WebView) {
        if (webView === view) return
        webView = view

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)

        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) currentPageTitle = title
            }
        }

        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                url?.let { activeUrl = it }
                val stage = activeStage ?: return
                if (looksLikeVerificationOrSignIn(url.orEmpty())) {
                    stopPolling()
                    onStatusChange(
                        stage,
                        SearchStatus.NEEDS_USER_ACTION,
                        "Google requires sign-in or verification. Complete it in the In-App Browser."
                    )
                } else {
                    onStatusChange(stage, SearchStatus.LOADING, "Loading Google AI Mode…")
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                url?.let { activeUrl = it }
                val stage = activeStage ?: return
                if (looksLikeVerificationOrSignIn(url.orEmpty())) {
                    stopPolling()
                    onStatusChange(
                        stage,
                        SearchStatus.NEEDS_USER_ACTION,
                        "Action needed in Browser (Sign-in / consent / verification)."
                    )
                    return
                }
                if (autoGrabEnabled && url?.contains("google.com/search") == true) {
                    onStatusChange(stage, SearchStatus.EXTRACTING, "Waiting for AI Mode answer to finish streaming…")
                    startStabilityPolling(stage)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val stage = activeStage ?: return
                    stopPolling()
                    onStatusChange(
                        stage,
                        SearchStatus.ERROR,
                        error?.description?.toString() ?: "Network error loading Google AI Mode"
                    )
                }
            }
        }
    }

    fun startSearch(stage: NidanStage, url: String) {
        stopPolling()
        activeStage = stage
        activeUrl = url
        jobStartedMs = System.currentTimeMillis()
        pollCount = 0
        lastTextLen = 0
        stablePolls = 0
        onStatusChange(stage, SearchStatus.QUEUED, "Opening Google AI Mode for ${stage.label}…")
        webView?.loadUrl(url)
    }

    fun openSignIn() {
        stopPolling()
        activeStage = null
        activeUrl = "https://accounts.google.com/ServiceLogin?continue=https://www.google.com/search?udm%3D50"
        webView?.loadUrl(activeUrl)
    }

    fun extractNow(overrideStage: NidanStage? = null) {
        val stage = overrideStage ?: activeStage ?: NidanStage.WORKUP
        val view = webView ?: run {
            onStatusChange(stage, SearchStatus.ERROR, "In-app browser is not ready yet.")
            return
        }
        onStatusChange(stage, SearchStatus.EXTRACTING, "Grabbing rendered text from Google AI Mode…")
        view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
            val text = decodeJsString(rawJson)
            if (text.length < 25) {
                onStatusChange(
                    stage,
                    SearchStatus.NEEDS_USER_ACTION,
                    "Result text looks empty or still loading. Check the Browser tab and tap Grab again."
                )
            } else {
                stopPolling()
                val duration = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                onResultExtracted(stage, view.url ?: activeUrl, text, duration)
                onStatusChange(stage, SearchStatus.PARSED, "Grabbed ${text.length} chars and arranged for ${stage.label}.")
            }
        }
    }

    private fun startStabilityPolling(stage: NidanStage) {
        stopPolling()
        val runnable = object : Runnable {
            override fun run() {
                val view = webView ?: return
                pollCount++
                view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
                    val text = decodeJsString(rawJson)
                    val len = text.length
                    if (len >= 120 && len == lastTextLen) {
                        stablePolls++
                    } else {
                        stablePolls = 0
                    }
                    lastTextLen = len

                    when {
                        // Answer stabilized for ~2.6s (2 consecutive unchanged polls)
                        stablePolls >= 2 && len >= 120 -> {
                            stopPolling()
                            val duration = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                            onResultExtracted(stage, view.url ?: activeUrl, text, duration)
                            onStatusChange(stage, SearchStatus.PARSED, "AI Mode answer captured (${len} chars).")
                        }
                        // Timed out after ~20 seconds — take best effort if we got meaningful text
                        pollCount >= 16 -> {
                            stopPolling()
                            if (len >= 80) {
                                val duration = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                                onResultExtracted(stage, view.url ?: activeUrl, text, duration)
                                onStatusChange(stage, SearchStatus.PARSED, "Captured partial/complete text (${len} chars).")
                            } else {
                                onStatusChange(
                                    stage,
                                    SearchStatus.NEEDS_USER_ACTION,
                                    "Could not auto-grab AI Mode output. Open Browser to inspect or tap Grab."
                                )
                            }
                        }
                        else -> {
                            handler.postDelayed(this, 1300L)
                        }
                    }
                }
            }
        }
        pollingRunnable = runnable
        handler.postDelayed(runnable, 1800L)
    }

    fun stopPolling() {
        pollingRunnable?.let { handler.removeCallbacks(it) }
        pollingRunnable = null
    }

    fun goBack() {
        if (webView?.canGoBack() == true) webView?.goBack()
    }

    fun goForward() {
        if (webView?.canGoForward() == true) webView?.goForward()
    }

    fun reload() {
        webView?.reload()
    }

    private fun looksLikeVerificationOrSignIn(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/sorry/") ||
            lower.contains("consent.google.com") ||
            lower.contains("accounts.google.com") ||
            lower.contains("recaptcha")
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return try {
            // evaluateJavascript returns a JSON-encoded string literal
            JSONObject("{\"v\":$raw}").optString("v", "").trim()
        } catch (_: Exception) {
            raw.trim().removePrefix("\"").removeSuffix("\"")
        }
    }

    companion object {
        /**
         * Reads the richest text container from Google AI Mode (udm=50) or AI Overview / Search results.
         * Prefers main / AI response containers and strips nav/footer noise.
         */
        private const val EXTRACTION_JS = """
            (function() {
              try {
                var selectors = [
                  '[data-container-id="main-col"]',
                  '[data-attrid="wa:/description"]',
                  '#rso',
                  '#center_col',
                  'main',
                  '[role="main"]'
                ];
                var bestText = '';
                for (var i = 0; i < selectors.length; i++) {
                  var el = document.querySelector(selectors[i]);
                  if (el && el.innerText && el.innerText.trim().length > bestText.length) {
                    bestText = el.innerText.trim();
                  }
                }
                if (bestText.length < 100 && document.body && document.body.innerText) {
                  bestText = document.body.innerText.trim();
                }
                return bestText.slice(0, 12000);
              } catch (e) {
                return '';
              }
            })();
        """
    }
}
