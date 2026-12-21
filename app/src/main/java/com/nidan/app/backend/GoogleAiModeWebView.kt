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
    private val onStatusChange: (stage: NidanStage, status: SearchStatus, detail: String, caseSeq: Long) -> Unit,
    private val onResultExtracted: (stage: NidanStage, url: String, rawText: String, durationMs: Long, caseSeq: Long) -> Unit
) {
    var webView: WebView? = null
        private set

    var activeStage: NidanStage? = null
        private set
    var activeCaseSeq: Long = 0L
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
            // Speed up background Google AI Mode grabs by skipping image fetches
            loadsImagesAutomatically = false
            blockNetworkImage = true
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
                val seq = activeCaseSeq
                if (looksLikeVerificationOrSignIn(url.orEmpty())) {
                    stopPolling()
                    onStatusChange(
                        stage,
                        SearchStatus.NEEDS_USER_ACTION,
                        "Sign-in or verification required in Browser.",
                        seq
                    )
                } else {
                    onStatusChange(stage, SearchStatus.LOADING, "Loading AI Mode…", seq)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                url?.let { activeUrl = it }
                val stage = activeStage ?: return
                val seq = activeCaseSeq
                if (looksLikeVerificationOrSignIn(url.orEmpty())) {
                    stopPolling()
                    onStatusChange(
                        stage,
                        SearchStatus.NEEDS_USER_ACTION,
                        "Action needed in Browser.",
                        seq
                    )
                    return
                }
                if (autoGrabEnabled && url?.contains("google.com/search") == true) {
                    onStatusChange(stage, SearchStatus.EXTRACTING, "Grabbing automatically…", seq)
                    startStabilityPolling(stage, seq)
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val stage = activeStage ?: return
                    val seq = activeCaseSeq
                    stopPolling()
                    onStatusChange(
                        stage,
                        SearchStatus.ERROR,
                        error?.description?.toString() ?: "Network error",
                        seq
                    )
                }
            }
        }
    }

    fun startSearch(stage: NidanStage, url: String, caseSeq: Long) {
        stopPolling()
        activeStage = stage
        activeCaseSeq = caseSeq
        activeUrl = url
        jobStartedMs = System.currentTimeMillis()
        pollCount = 0
        lastTextLen = 0
        stablePolls = 0
        webView?.settings?.apply {
            loadsImagesAutomatically = false
            blockNetworkImage = true
        }
        onStatusChange(stage, SearchStatus.QUEUED, "Fast search: ${stage.label}…", caseSeq)
        webView?.loadUrl(url)
        // Start fast polling immediately instead of waiting solely for onPageFinished
        if (autoGrabEnabled) {
            startStabilityPolling(stage, caseSeq)
        }
    }

    fun setVisibleBrowserMode(visible: Boolean) {
        webView?.settings?.apply {
            loadsImagesAutomatically = visible
            blockNetworkImage = !visible
        }
    }

    fun cancelInFlight() {
        stopPolling()
        activeStage = null
        activeCaseSeq++
        webView?.stopLoading()
    }

    fun openSignIn() {
        stopPolling()
        activeStage = null
        activeUrl = "https://accounts.google.com/ServiceLogin?continue=https://www.google.com/search?udm%3D50"
        webView?.loadUrl(activeUrl)
    }

    fun extractNow(overrideStage: NidanStage? = null) {
        val stage = overrideStage ?: activeStage ?: NidanStage.WORKUP
        val seq = activeCaseSeq
        val view = webView ?: run {
            onStatusChange(stage, SearchStatus.ERROR, "Browser not ready.", seq)
            return
        }
        onStatusChange(stage, SearchStatus.EXTRACTING, "Grabbing result…", seq)
        view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
            val text = decodeJsString(rawJson)
            if (text.length < 25) {
                onStatusChange(
                    stage,
                    SearchStatus.NEEDS_USER_ACTION,
                    "Still loading. Tap Grab again in a moment.",
                    seq
                )
            } else {
                stopPolling()
                val duration = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                onResultExtracted(stage, view.url ?: activeUrl, text, duration, seq)
                onStatusChange(stage, SearchStatus.PARSED, "Synced (${text.length} chars)", seq)
            }
        }
    }

    private fun startStabilityPolling(stage: NidanStage, seq: Long) {
        stopPolling()
        val runnable = object : Runnable {
            override fun run() {
                if (seq != activeCaseSeq) return
                val view = webView ?: return
                pollCount++
                val elapsedMs = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
                    if (seq != activeCaseSeq) return@evaluateJavascript
                    val text = decodeJsString(rawJson)
                    val len = text.length

                    // Stream partial result immediately as soon as meaningful text renders
                    if (len >= 70 && len > lastTextLen) {
                        onResultExtracted(stage, view.url ?: activeUrl, text, elapsedMs, seq)
                        onStatusChange(stage, SearchStatus.EXTRACTING, "Streaming (${len} chars · ${elapsedMs}ms)", seq)
                    }

                    if (len >= 100 && len == lastTextLen) {
                        stablePolls++
                    } else {
                        stablePolls = 0
                    }
                    lastTextLen = len

                    when {
                        // Fast settle: 2 identical polls (0.7s) once >= 100 chars
                        stablePolls >= 2 && len >= 100 -> {
                            stopPolling()
                            onResultExtracted(stage, view.url ?: activeUrl, text, elapsedMs, seq)
                            onStatusChange(stage, SearchStatus.PARSED, "Synced in ${"%.1f".format(elapsedMs / 1000.0)}s", seq)
                        }
                        // Hard 4.6s target cap: finalize whatever we already have if >= 60 chars
                        elapsedMs >= 4600L && len >= 60 -> {
                            stopPolling()
                            onResultExtracted(stage, view.url ?: activeUrl, text, elapsedMs, seq)
                            onStatusChange(stage, SearchStatus.PARSED, "Grabbed in ${"%.1f".format(elapsedMs / 1000.0)}s", seq)
                        }
                        // Extended safety timeout (~9s) if page was still blank
                        pollCount >= 26 -> {
                            stopPolling()
                            onStatusChange(
                                stage,
                                SearchStatus.NEEDS_USER_ACTION,
                                "Slow response — open Browser to inspect.",
                                seq
                            )
                        }
                        else -> handler.postDelayed(this, 350L)
                    }
                }
            }
        }
        pollingRunnable = runnable
        handler.postDelayed(runnable, 350L)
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
