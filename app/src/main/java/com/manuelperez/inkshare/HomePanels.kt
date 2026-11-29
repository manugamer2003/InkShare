package com.manuelperez.inkshare

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Keeps the bottom bar visible while displaying the original spoilers website. */
class HomePanels(private val activity: AppCompatActivity, saved: Bundle?) {
    private var selected = "home"
    private var web: WebView? = null
    private var failed = false
    private var restoredWeb = saved?.getBundle("newsWebState")
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (selected == "news" && web?.canGoBack() == true) web?.goBack() else select("home")
        }
    }
    private fun <T : View> ui(id: Int): T = activity.findViewById(id)
    init {
        activity.onBackPressedDispatcher.addCallback(activity, back)
        ui<View>(R.id.navHome).setOnClickListener { select("home") }
        ui<View>(R.id.navNews).setOnClickListener { select("news") }
        ui<View>(R.id.navSales).setOnClickListener { activity.startActivity(Intent(activity, Sales::class.java)) }
        ui<View>(R.id.navWishlist).setOnClickListener { activity.startActivity(Intent(activity, Wishlist::class.java)) }
        ui<View>(R.id.openTournament).setOnClickListener { activity.startActivity(Intent(activity, Torneos::class.java)) }
        ui<View>(R.id.futureBack).setOnClickListener { select("home") }
        ui<View>(R.id.reloadNews).setOnClickListener {
            if (web == null) createWeb() else web?.loadUrl(NEWS_URL)
        }
        ui<View>(R.id.externalNews).setOnClickListener { external(Uri.parse(web?.url ?: NEWS_URL)) }
        select(saved?.getString("homeTab")?.takeUnless { it in listOf("wishlist", "tournament") } ?: "home")
    }
    private fun select(tab: String) {
        selected = tab.takeIf { it in listOf("home", "news", "wishlist", "tournament") } ?: "home"
        ui<View>(R.id.homePanel).visibility = if (selected == "home") View.VISIBLE else View.GONE
        ui<View>(R.id.newsPanel).visibility = if (selected == "news") View.VISIBLE else View.GONE
        ui<View>(R.id.futurePanel).visibility = if (selected in listOf("wishlist", "tournament")) View.VISIBLE else View.GONE
        for ((id, name) in listOf(R.id.navHome to "home", R.id.navNews to "news", R.id.navWishlist to "wishlist")) {
            ui<View>(id).apply { isSelected = selected == name; alpha = if (isSelected) 1f else 0.65f }
        }
        if (selected == "wishlist" || selected == "tournament") {
            val wishlist = selected == "wishlist"
            ui<TextView>(R.id.futureTitle).text = if (wishlist) "Wishlist" else "Torneos"
            ui<TextView>(R.id.futureDescription).text = if (wishlist)
                "Aquí podrás organizar las cartas que quieres conseguir. Esta función estará disponible más adelante."
                else "Aquí encontrarás el apartado de torneos. Esta función estará disponible más adelante."
            ui<ImageView>(R.id.futureIcon).setImageResource(if (wishlist) R.drawable.home_wishlist else R.drawable.home_tournament)
        }
        if (selected == "news") { if (web == null) createWeb(); web?.onResume() } else web?.onPause()
        back.isEnabled = selected != "home"
    }
    @SuppressLint("SetJavaScriptEnabled")
    private fun createWeb() {
        try {
            val browser = WebView(activity)
            web = browser
            browser.settings.apply {
                javaScriptEnabled = true // The site's reveal tracker renders with JavaScript.
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                useWideViewPort = true
                loadWithOverviewMode = true
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(browser, false)
            browser.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (NewsNavigation.isInternal(uri.toString())) return false
                    if (request.isForMainFrame && request.hasGesture()) external(uri)
                    return true
                }
                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                    failed = false
                    ui<TextView>(R.id.newsError).visibility = View.GONE
                    ui<ProgressBar>(R.id.newsLoading).visibility = View.VISIBLE
                }
                override fun onPageFinished(view: WebView, url: String) {
                    ui<ProgressBar>(R.id.newsLoading).visibility = View.GONE
                    if (!failed) ui<TextView>(R.id.newsError).visibility = View.GONE
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) showError()
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame && response.statusCode >= 400) showError()
                }
                // SSL errors retain WebView's default cancellation; no native bridge is exposed.
            }
            browser.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, progress: Int) {
                    ui<ProgressBar>(R.id.newsLoading).progress = progress
                }
            }
            ui<FrameLayout>(R.id.newsWebHost).addView(browser,
                FrameLayout.LayoutParams(-1, -1))
            val restore = restoredWeb
            restoredWeb = null
            if (restore == null || browser.restoreState(restore) == null) browser.loadUrl(NEWS_URL)
        } catch (_: Exception) {
            web?.destroy(); web = null
            ui<FrameLayout>(R.id.newsWebHost).removeAllViews()
            showError()
        }
    }
    private fun showError() {
        failed = true
        ui<ProgressBar>(R.id.newsLoading).visibility = View.GONE
        ui<TextView>(R.id.newsError).apply {
            text = "No se ha podido cargar Illumineer Tales. Comprueba Internet y pulsa Recargar, o abre la página en tu navegador."
            visibility = View.VISIBLE
        }
    }
    private fun external(uri: Uri) {
        if (uri.scheme != "https" && uri.scheme != "http") return
        try { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(activity, "No hay un navegador disponible.", Toast.LENGTH_SHORT).show()
        }
    }
    fun save(out: Bundle) {
        out.putString("homeTab", selected)
        web?.let { browser -> out.putBundle("newsWebState", Bundle().also { browser.saveState(it) }) }
    }
    fun pause() { web?.onPause() }
    fun resume() { if (selected == "news") web?.onResume() }
    fun destroy() { ui<FrameLayout>(R.id.newsWebHost).removeAllViews(); web?.destroy(); web = null }
    companion object { const val NEWS_URL = "https://illumineertales.com/" }
}
