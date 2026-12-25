package com.openhandworld.sajuohaeng

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import org.json.JSONObject
import java.util.Locale

/**
 * 사주 오행 퍼즐 · 호쿠 — 단일 HTML(assets/index.html)을 WebView로 싣고
 * 하단 배너 + 전면(다음 스테이지 클릭 시점) + 보상형(오행 2배·스페셜 카드·이동 +5) 광고를 붙인다.
 *
 * JS 브리지 이름: window.AndroidBridge
 *   - showBanner()                 하단 배너 로드 (로비 진입 시 1회)
 *   - showInterstitial()           전면 광고 표시 (JS가 120초 쿨다운·세션 2회 제한)
 *   - showRewarded(reason)         보상형 광고 표시 → 결과는 window.onAdReward(reason) / window.onAdDismissed() 로 회신
 *   - openExternal(url)            개인정보처리방침 등 외부 링크를 기본 브라우저로 열기
 *   - exitApp()                    로비 루트에서 뒤로가기 → 앱 종료
 * 뒤로가기: JS의 popstate(가드 히스토리)가 오버레이 닫기·로비 이동을 처리하고, 맨 끝에서 exitApp()을 부른다.
 */
class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var adView: AdView
    private val mainHandler = Handler(Looper.getMainLooper())

    // ===== 배너 =====
    private var bannerRequested = false

    // ===== 전면 광고 =====
    private var interstitialAd: InterstitialAd? = null
    private var isLoadingInterstitial = false
    private var isInterstitialShowing = false
    private var lastInterstitialShownAt = 0L
    private var interstitialRetryAt = 0L
    private val interstitialReloadRunnable = Runnable { loadInterstitial() }

    // ===== 보상형 광고 =====
    private var rewardedAd: RewardedAd? = null
    private var isLoadingRewarded = false
    private var isRewardedShowing = false
    private var pendingRewardFeature: String? = null
    private var rewardEarnedForPending = false
    private var rewardTimeoutRunnable: Runnable? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // AdMob 초기화 (앱 ID는 AndroidManifest + strings.xml에서 관리)
        MobileAds.initialize(this) { }

        webView = findViewById(R.id.webView)
        adView = findViewById(R.id.adView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true            // 게임 기록·생년월일 로컬 저장(localStorage)
            allowFileAccess = true
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false   // BGM(WebAudio) 재생
            textZoom = 100
            // target=_blank 링크도 같은 WebView의 shouldOverrideUrlLoading을 거치게 한다
            setSupportMultipleWindows(false)
        }
        webView.setBackgroundColor(0xFF0A0F28.toInt())  // 로딩 중 흰 화면 깜빡임 방지

        webView.webViewClient = object : WebViewClient() {
            // assets 안의 페이지는 WebView에서, 외부 링크(개인정보처리방침·상세 사주풀이 등)는
            // WebView 내부가 아니라 기기의 기본 브라우저에서 연다.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                val scheme = url.scheme?.lowercase(Locale.US) ?: ""
                if (scheme == "file" || url.host == "localhost") return false
                if (scheme != "http" && scheme != "https") return true
                return openExternally(url)
            }
        }

        // 페이지 스크립트가 실행되기 전에 브리지를 등록해야 한다 (v4.1 index.html의 Ads 브리지와 연결)
        webView.addJavascriptInterface(GameBridge(), "AndroidBridge")

        webView.loadUrl("file:///android_asset/index.html")

        handleShowBanner()
        loadInterstitial()
        loadRewarded()
    }

    // ===== 배너 =====

    private fun handleShowBanner() {
        if (bannerRequested || isFinishing || isDestroyed) return
        bannerRequested = true
        if (::adView.isInitialized) adView.loadAd(AdRequest.Builder().build())
    }

    // ===== 전면 광고 =====

    private fun loadInterstitial() {
        if (interstitialAd != null || isLoadingInterstitial || isInterstitialShowing) return
        if (isFinishing || isDestroyed) return
        if (SystemClock.elapsedRealtime() < interstitialRetryAt) return
        isLoadingInterstitial = true
        InterstitialAd.load(
            this,
            getString(R.string.interstitial_ad_unit_id),
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    isLoadingInterstitial = false
                    interstitialAd = ad
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() {
                            isInterstitialShowing = false
                            interstitialAd = null
                            loadInterstitial()
                        }

                        override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                            Log.w(TAG, "Interstitial failed to show: ${adError.message}")
                            isInterstitialShowing = false
                            interstitialAd = null
                            scheduleInterstitialReload()
                        }
                    }
                }

                override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                    Log.w(TAG, "Interstitial failed to load: ${loadAdError.message}")
                    isLoadingInterstitial = false
                    interstitialAd = null
                    scheduleInterstitialReload()
                }
            }
        )
    }

    private fun scheduleInterstitialReload() {
        interstitialRetryAt = SystemClock.elapsedRealtime() + INTERSTITIAL_RETRY_MS
        mainHandler.removeCallbacks(interstitialReloadRunnable)
        mainHandler.postDelayed(interstitialReloadRunnable, INTERSTITIAL_RETRY_MS)
    }

    /** JS의 Ads.showInterstitial() — '운세 카드 확인 후 다음 스테이지' 클릭 시점에 불린다. */
    private fun handleShowInterstitial() {
        if (isInterstitialShowing || isFinishing || isDestroyed) return
        val ad = interstitialAd
        if (ad == null) {
            loadInterstitial()
            return
        }
        // 네이티브 안전장치: 최소 60초 간격 (JS는 120초 쿨다운·세션 2회 제한을 따로 건다)
        val now = SystemClock.elapsedRealtime()
        if (lastInterstitialShownAt != 0L && now - lastInterstitialShownAt < INTERSTITIAL_MIN_GAP_MS) return
        isInterstitialShowing = true
        lastInterstitialShownAt = now
        ad.show(this)
    }

    // ===== 보상형 광고 =====

    private fun loadRewarded() {
        if (rewardedAd != null || isLoadingRewarded || isRewardedShowing) return
        if (isFinishing || isDestroyed) return
        isLoadingRewarded = true
        RewardedAd.load(
            this,
            getString(R.string.rewarded_ad_unit_id),
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    isLoadingRewarded = false
                    rewardedAd = ad
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() {
                            isRewardedShowing = false
                            rewardedAd = null
                            val feature = pendingRewardFeature
                            val earned = rewardEarnedForPending
                            pendingRewardFeature = null
                            rewardEarnedForPending = false
                            cancelRewardTimeout()
                            notifyRewardResult(feature, earned)
                            loadRewarded()
                        }

                        override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                            Log.w(TAG, "Rewarded failed to show: ${adError.message}")
                            isRewardedShowing = false
                            rewardedAd = null
                            val feature = pendingRewardFeature
                            pendingRewardFeature = null
                            rewardEarnedForPending = false
                            cancelRewardTimeout()
                            notifyRewardResult(feature, false)
                            loadRewarded()
                        }
                    }
                    // 광고를 기다리던 요청이 있으면 바로 표시한다
                    if (pendingRewardFeature != null && !isRewardedShowing) showRewardedNow()
                }

                override fun onAdFailedToLoad(loadAdError: LoadAdError) {
                    Log.w(TAG, "Rewarded failed to load: ${loadAdError.message}")
                    isLoadingRewarded = false
                    rewardedAd = null
                    val feature = pendingRewardFeature
                    pendingRewardFeature = null
                    rewardEarnedForPending = false
                    cancelRewardTimeout()
                    notifyRewardResult(feature, false)
                    mainHandler.postDelayed({ loadRewarded() }, REWARDED_RETRY_MS)
                }
            }
        )
    }

    /** JS: 사용자가 '광고 보고 오행 2배 / 스페셜 카드 / 이동 +5' 버튼을 눌렀을 때. */
    private fun handleShowRewarded(featureId: String) {
        if (isRewardedShowing || isFinishing || isDestroyed) return
        if (pendingRewardFeature != null) {
            if (!isRewardedShowing) notifyRewardResult(featureId, false)
            return
        }
        pendingRewardFeature = featureId
        rewardEarnedForPending = false
        if (rewardedAd == null) {
            loadRewarded()
            scheduleRewardTimeout()
        } else {
            showRewardedNow()
        }
    }

    private fun showRewardedNow() {
        val ad = rewardedAd ?: return
        if (pendingRewardFeature == null) return
        isRewardedShowing = true
        cancelRewardTimeout()
        ad.show(this) { _ ->
            // 광고를 끝까지 보고 보상을 받음 → 광고가 닫힐 때 JS로 회신한다
            rewardEarnedForPending = true
        }
    }

    private fun scheduleRewardTimeout() {
        cancelRewardTimeout()
        val runnable = Runnable {
            if (pendingRewardFeature != null && !isRewardedShowing) {
                val feature = pendingRewardFeature
                pendingRewardFeature = null
                notifyRewardResult(feature, false)
            }
        }
        rewardTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, REWARDED_LOAD_TIMEOUT_MS)
    }

    private fun cancelRewardTimeout() {
        rewardTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        rewardTimeoutRunnable = null
    }

    /** 보상 지급 결과를 페이지의 window.onAdReward(reason) / window.onAdDismissed() 로 보낸다. */
    private fun notifyRewardResult(featureId: String?, granted: Boolean) {
        val id = featureId ?: return
        runOnUiThread {
            if (::webView.isInitialized) {
                val js = if (granted) {
                    "window.onAdReward && window.onAdReward(" + JSONObject.quote(id) + ")"
                } else {
                    "window.onAdDismissed && window.onAdDismissed(" + JSONObject.quote(id) + ")"
                }
                webView.evaluateJavascript(js, null)
            }
        }
    }

    private fun openExternally(uri: Uri): Boolean {
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (e: Exception) {
            Log.w(TAG, "외부 브라우저를 열 수 없습니다: $uri", e)
            true // WebView 안에서 외부 페이지를 열지 않도록 막는다
        }
    }

    // 뒤로가기: 페이지의 popstate 핸들러(오버레이 닫기 → 로비 → exitApp)가 처리한다.
    // JS가 깨져 있거나 히스토리가 없으면 canGoBack()이 false라 앱을 종료한다.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adView.isInitialized) adView.resume()
    }

    override fun onPause() {
        if (::adView.isInitialized) adView.pause()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (::adView.isInitialized) adView.destroy()
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    /** JS에서 호출하는 브리지 (window.AndroidBridge) */
    inner class GameBridge {
        @JavascriptInterface
        fun showBanner() {
            runOnUiThread { handleShowBanner() }
        }

        @JavascriptInterface
        fun showInterstitial() {
            runOnUiThread { handleShowInterstitial() }
        }

        @JavascriptInterface
        fun showRewarded(reason: String) {
            runOnUiThread { handleShowRewarded(reason) }
        }

        /** 개인정보처리방침 등 외부 링크 — 기본 브라우저에서 연다 */
        @JavascriptInterface
        fun openExternal(url: String) {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase(Locale.US) ?: ""
            if (scheme != "http" && scheme != "https") return
            runOnUiThread { openExternally(uri) }
        }

        /** 로비 루트에서 뒤로가기 → 앱 종료 */
        @JavascriptInterface
        fun exitApp() {
            runOnUiThread { finish() }
        }
    }

    companion object {
        private const val TAG = "SajuOhaeng"
        private const val INTERSTITIAL_MIN_GAP_MS = 60_000L
        private const val INTERSTITIAL_RETRY_MS = 30_000L
        private const val REWARDED_LOAD_TIMEOUT_MS = 20_000L
        private const val REWARDED_RETRY_MS = 20_000L
    }
}
