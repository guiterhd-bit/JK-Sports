package com.jk.sports

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** YouTube resmi oynatıcı: URL içindeki video kimliğini kullanır; dahili stream URL'si kazımaz. */
class YoutubePlayerActivity : AppCompatActivity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private lateinit var message: TextView
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        val videoId = extractVideoId(intent.getStringExtra(EXTRA_URL).orEmpty())
        if (videoId == null) {
            finish()
            return
        }
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Highlight bóng đá" }

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        web = WebView(this)
        configureWebView()
        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        progress = ProgressBar(this).apply { isIndeterminate = true }
        root.addView(progress, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))

        message = TextView(this).apply {
            text = "Đang tải video YouTube…"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
            setBackgroundColor(0xCC101820.toInt())
            visibility = View.GONE
            isFocusable = true
        }
        root.addView(message, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        val titleView = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 14f
            maxLines = 2
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setBackgroundColor(0xAA101820.toInt())
        }
        root.addView(titleView, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        setContentView(root)

        web.loadDataWithBaseURL(
            "https://www.youtube-nocookie.com/",
            playerHtml(videoId),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        web.setBackgroundColor(Color.BLACK)
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        web.requestFocus(View.FOCUS_DOWN)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadsImagesAutomatically = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            userAgentString = userAgentString // Dùng WebView UA chuẩn để YouTube nhận diện môi trường.
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
                message.visibility = View.GONE
                web.requestFocus(View.FOCUS_DOWN)
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) showLoadError()
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                val host = uri.host.orEmpty().lowercase()
                // Giữ điều hướng phát video trong trình phát nhúng; không tự bật trình duyệt ngoài.
                return !(host == "youtube.com" || host.endsWith(".youtube.com") ||
                    host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") ||
                    host == "googlevideo.com" || host.endsWith(".googlevideo.com") ||
                    host == "ytimg.com" || host.endsWith(".ytimg.com") ||
                    host == "google.com" || host.endsWith(".google.com"))
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.GONE
                hideSystemBars()
            }

            override fun onHideCustomView() {
                hideCustomView()
            }
        }
    }

    private fun hideCustomView() {
        customView?.let { root.removeView(it) }
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        web.visibility = View.VISIBLE
        hideSystemBars()
    }

    private fun showLoadError() {
        progress.visibility = View.GONE
        message.text = "Không tải được trình phát YouTube. Kiểm tra kết nối mạng rồi nhấn OK để thử lại."
        message.visibility = View.VISIBLE
        message.setOnClickListener { retry() }
        message.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_UP && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) {
                retry(); true
            } else false
        }
        message.requestFocus()
    }

    private fun retry() {
        message.visibility = View.GONE
        progress.visibility = View.VISIBLE
        web.reload()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && customView != null) {
            hideCustomView()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (customView != null) hideCustomView() else super.onBackPressed()
    }

    override fun onPause() {
        web.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            web.stopLoading()
            web.loadUrl("about:blank")
            web.clearHistory()
            web.removeAllViews()
            web.destroy()
        }
        super.onDestroy()
    }

    private fun playerHtml(videoId: String): String = """
        <!doctype html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>
          html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
          #player{position:absolute;inset:0;width:100%;height:100%;border:0}
          iframe{width:100%;height:100%;border:0}
          #error{display:none;position:absolute;left:5%;right:5%;bottom:5%;padding:16px 20px;
            color:#fff;background:rgba(12,20,32,.94);font:16px Arial,sans-serif;text-align:center;border-radius:10px}
        </style>
        </head><body>
          <div id="player">
            <iframe id="ytplayer"
              src="https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&controls=1&playsinline=1&rel=0&iv_load_policy=3&modestbranding=1&fs=1&enablejsapi=1&origin=https%3A%2F%2Fwww.youtube-nocookie.com"
              title="YouTube video player"
              allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen"
              referrerpolicy="strict-origin-when-cross-origin"
              allowfullscreen>
            </iframe>
          </div>
          <div id="error" role="status"></div>
          <script>
            function onYouTubeIframeAPIReady(){
              try {
                new YT.Player('ytplayer', { events: { onError: function(event){
                  var box=document.getElementById('error');
                  var text='Video không thể phát nhúng trong ứng dụng.';
                  if(event.data===101 || event.data===150) text='Chủ sở hữu video không cho phép phát nhúng. Hãy chọn video Highlight khác.';
                  else if(event.data===100) text='Video đã bị xóa hoặc đặt ở chế độ riêng tư.';
                  else if(event.data===153) text='YouTube không xác minh được nguồn phát. Hãy thử tải lại sau.';
                  box.textContent=text; box.style.display='block';
                }}});
              } catch(e) {}
            }
          </script>
          <script src="https://www.youtube.com/iframe_api" async></script>
        </body></html>
    """.trimIndent()

    private fun extractVideoId(raw: String): String? = runCatching {
        val uri = Uri.parse(raw.trim())
        val host = uri.host.orEmpty().lowercase().removePrefix("www.")
        val id = when {
            host == "youtu.be" -> uri.lastPathSegment
            host == "youtube.com" || host == "m.youtube.com" || host == "youtube-nocookie.com" -> {
                uri.getQueryParameter("v") ?: uri.pathSegments.let { parts ->
                    val marker = parts.indexOfFirst { it in listOf("embed", "shorts", "live", "v") }
                    if (marker >= 0) parts.getOrNull(marker + 1) else null
                }
            }
            else -> null
        }
        id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    }.getOrNull()

    companion object {
        const val EXTRA_URL = "youtube_url"
        const val EXTRA_TITLE = "youtube_title"
    }
}
