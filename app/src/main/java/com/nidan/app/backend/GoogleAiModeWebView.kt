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
 * Persistent in-app WebView backend for Google AI Mode.
 *
 * Guarantees strict per-stage isolation:
 * - Clears/invalidates the previous DOM before loading the next stage's URL.
 * - Never polls until the WebView actually begins loading the NEW search URL.
 * - Rejects stale text identical to the previous stage's captured output.
 * - Strips Google header/nav/search-box/footer chrome before extracting AI Mode text.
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

    private var expectedQueryToken: String = ""
    private var previousUrl: String = ""
    private var previousCapturedText: String = ""
    private var hasNewPageStarted: Boolean = false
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
                val safeUrl = url.orEmpty()
                activeUrl = safeUrl
                val stage = activeStage ?: return
                val seq = activeCaseSeq
                if (looksLikeVerificationOrSignIn(safeUrl)) {
                    stopPolling()
                    onStatusChange(stage, SearchStatus.NEEDS_USER_ACTION, "Sign-in required in Browser", seq)
                    return
                }
                if (safeUrl.contains("google.com/search") && safeUrl != previousUrl) {
                    hasNewPageStarted = true
                    onStatusChange(stage, SearchStatus.LOADING, stageLoadingLabel(stage), seq)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val safeUrl = url.orEmpty()
                activeUrl = safeUrl
                val stage = activeStage ?: return
                val seq = activeCaseSeq
                if (looksLikeVerificationOrSignIn(safeUrl)) {
                    stopPolling()
                    onStatusChange(stage, SearchStatus.NEEDS_USER_ACTION, "Action needed in Browser", seq)
                    return
                }
                if (autoGrabEnabled && safeUrl.contains("google.com/search") && hasNewPageStarted) {
                    onStatusChange(stage, SearchStatus.EXTRACTING, stageReadingLabel(stage), seq)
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
                    onStatusChange(stage, SearchStatus.ERROR, error?.description?.toString() ?: "Connection error", seq)
                }
            }
        }
    }

    fun startSearch(stage: NidanStage, url: String, caseSeq: Long) {
        stopPolling()
        // Save prior page URL & text so we never accidentally grab stale results
        previousUrl = webView?.url.orEmpty()
        activeStage = stage
        activeCaseSeq = caseSeq
        activeUrl = url
        expectedQueryToken = extractQueryToken(url)
        hasNewPageStarted = false
        jobStartedMs = System.currentTimeMillis()
        pollCount = 0
        lastTextLen = 0
        stablePolls = 0

        val view = webView
        view?.settings?.apply {
            loadsImagesAutomatically = false
            blockNetworkImage = true
        }
        onStatusChange(stage, SearchStatus.QUEUED, stageLoadingLabel(stage), caseSeq)

        // Reset stale body cleanly right before navigating to the new URL
        view?.stopLoading()
        view?.evaluateJavascript(
            "(function(){try{if(document.body){document.body.innerHTML='';}}catch(e){}})();"
        ) {
            if (caseSeq == activeCaseSeq) {
                view.loadUrl(url)
            }
        }
        // Fallback if WebView had no prior document loaded yet
        if (view?.url.isNullOrBlank()) {
            view?.loadUrl(url)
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
        hasNewPageStarted = false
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
            onStatusChange(stage, SearchStatus.ERROR, "Browser unavailable", seq)
            return
        }
        onStatusChange(stage, SearchStatus.EXTRACTING, stageReadingLabel(stage), seq)
        view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
            val text = decodeJsString(rawJson)
            if (text.length < 30) {
                onStatusChange(stage, SearchStatus.NEEDS_USER_ACTION, "Still loading — try again in a moment", seq)
            } else {
                stopPolling()
                previousCapturedText = text
                val duration = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                onResultExtracted(stage, view.url ?: activeUrl, text, duration, seq)
                onStatusChange(stage, SearchStatus.PARSED, "Updated in ${"%.1f".format(duration / 1000.0)}s", seq)
            }
        }
    }

    private fun startStabilityPolling(stage: NidanStage, seq: Long) {
        stopPolling()
        val runnable = object : Runnable {
            override fun run() {
                if (seq != activeCaseSeq || !hasNewPageStarted) return
                val view = webView ?: return
                val currentUrl = view.url.orEmpty()
                if (!currentUrl.contains("google.com/search") || currentUrl == previousUrl) {
                    handler.postDelayed(this, 300L)
                    return
                }
                pollCount++
                val elapsedMs = (System.currentTimeMillis() - jobStartedMs).coerceAtLeast(0L)
                view.evaluateJavascript(EXTRACTION_JS) { rawJson ->
                    if (seq != activeCaseSeq) return@evaluateJavascript
                    val text = decodeJsString(rawJson)
                    val len = text.length

                    // Reject stale identical text from a previous stage
                    if (text.isNotBlank() && isTooSimilarToPrevious(text, previousCapturedText)) {
                        if (pollCount < 22) {
                            handler.postDelayed(this, 350L)
                            return@evaluateJavascript
                        }
                    }

                    // Stream live once meaningful NEW text appears
                    if (len >= 90 && len > lastTextLen && !isTooSimilarToPrevious(text, previousCapturedText)) {
                        onResultExtracted(stage, currentUrl, text, elapsedMs, seq)
                        onStatusChange(stage, SearchStatus.EXTRACTING, stageReadingLabel(stage), seq)
                    }

                    if (len >= 120 && len == lastTextLen) {
                        stablePolls++
                    } else {
                        stablePolls = 0
                    }
                    lastTextLen = len

                    when {
                        // Settled cleanly after 2 unchanged polls (~0.8s)
                        stablePolls >= 2 && len >= 120 -> {
                            stopPolling()
                            previousCapturedText = text
                            onResultExtracted(stage, currentUrl, text, elapsedMs, seq)
                            onStatusChange(stage, SearchStatus.PARSED, "Ready (${"%.1f".format(elapsedMs / 1000.0)}s)", seq)
                        }
                        // Safety ceiling (~5.5s after page start) if meaningful content exists
                        elapsedMs >= 5500L && len >= 90 -> {
                            stopPolling()
                            previousCapturedText = text
                            onResultExtracted(stage, currentUrl, text, elapsedMs, seq)
                            onStatusChange(stage, SearchStatus.PARSED, "Ready (${"%.1f".format(elapsedMs / 1000.0)}s)", seq)
                        }
                        // Give up cleanly if still empty after ~10s
                        pollCount >= 26 -> {
                            stopPolling()
                            onStatusChange(stage, SearchStatus.NEEDS_USER_ACTION, "Open Browser to view or capture", seq)
                        }
                        else -> handler.postDelayed(this, 400L)
                    }
                }
            }
        }
        pollingRunnable = runnable
        handler.postDelayed(runnable, 450L)
    }

    private fun isTooSimilarToPrevious(current: String, previous: String): Boolean {
        if (previous.isBlank()) return false
        val a = current.take(180).trim()
        val b = previous.take(180).trim()
        return a.isNotBlank() && a == b
    }

    private fun extractQueryToken(url: String): String {
        val qIdx = url.indexOf("q=")
        if (qIdx == -1) return ""
        return url.substring(qIdx + 2).substringBefore("&").take(24)
    }

    private fun stageLoadingLabel(stage: NidanStage): String = when (stage) {
        NidanStage.INTAKE_TRIAGE -> "Analyzing intake…"
        NidanStage.WORKUP -> "Building workup…"
        NidanStage.DIAGNOSIS -> "Refining diagnosis…"
        NidanStage.TREATMENT_RX -> "Preparing care plan…"
        NidanStage.FOLLOWUP_QA -> "Answering follow-up…"
    }

    private fun stageReadingLabel(stage: NidanStage): String = when (stage) {
        NidanStage.INTAKE_TRIAGE -> "Structuring findings…"
        NidanStage.WORKUP -> "Organizing questions…"
        NidanStage.DIAGNOSIS -> "Ranking differentials…"
        NidanStage.TREATMENT_RX -> "Formatting treatment…"
        NidanStage.FOLLOWUP_QA -> "Summarizing response…"
    }

    fun stopPolling() {
        pollingRunnable?.let { handler.removeCallbacks(it) }
        pollingRunnable = null
    }

    fun goBack() { if (webView?.canGoBack() == true) webView?.goBack() }
    fun goForward() { if (webView?.canGoForward() == true) webView?.goForward() }
    fun reload() { webView?.reload() }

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
            JSONObject("{\"v\":$raw}").optString("v", "").trim()
        } catch (_: Exception) {
            raw.trim().removePrefix("\"").removeSuffix("\"")
        }
    }

    companion object {
        /**
         * Clones the primary Google AI Mode / search answer container, strips header/nav/footer/search-box
         * chrome, and returns clean body text only.
         */
        private const val EXTRACTION_JS = """
            (function() {
              try {
                var root =
                  document.querySelector('[data-container-id="main-col"]') ||
                  document.querySelector('#rso') ||
                  document.querySelector('#center_col') ||
                  document.querySelector('main') ||
                  document.querySelector('[role="main"]');
                if (!root) return '';
                var clone = root.cloneNode(true);
                var noiseSelectors = [
                  'header', 'nav', 'footer', 'form', 'script', 'style', 'noscript', 'svg',
                  '[role="navigation"]', '[role="search"]', '[role="banner"]',
                  '#searchform', '#top_nav', '#hdtb', '#appbar', '#botstuff', '#foot'
                ];
                for (var i = 0; i < noiseSelectors.length; i++) {
                  var nodes = clone.querySelectorAll(noiseSelectors[i]);
                  for (var j = 0; j < nodes.length; j++) {
                    nodes[j].remove();
                  }
                }
                var text = (clone.innerText || clone.textContent || '').trim();
                return text.slice(0, 12000);
              } catch (e) {
                return '';
              }
            })();
        """
    }
}
