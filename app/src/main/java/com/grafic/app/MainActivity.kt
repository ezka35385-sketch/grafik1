package com.grafic.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.CookieHandler
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : Activity() {

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CookieHandler.setDefault(CookieManager())
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#12141c"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        setContentView(web)
        goImmersive()
        web.loadUrl("file:///android_asset/index.html")
    }

    private fun goImmersive() {
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goImmersive()
    }


    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.onBack&&window.onBack())?'1':'0'") { r ->
            if (r != "\"1\"") finish()
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun openAlerts() {
            runOnUiThread {
                startActivity(Intent(this@MainActivity, AlertActivity::class.java))
            }
        }

        @JavascriptInterface
        fun request(id: Int, method: String, fieldsJson: String) {
            Thread {
                val out = JSONObject()
                try {
                    out.put("ok", true)
                    out.put("data", post(method, fieldsJson))
                } catch (e: Exception) {
                    out.put("ok", false)
                    out.put("error", e.message ?: e.toString())
                }
                val js = "onNative($id, ${JSONObject.quote(out.toString())})"
                runOnUiThread { web.evaluateJavascript(js, null) }
            }.start()
        }
    }

    private val ua = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private val base = "https://www.dtek-oem.com.ua"

    @Volatile
    private var token: String? = null

    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun fetchToken(): String {
        val c = URL("$base/ua/shutdowns").openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept-Language", "uk,ru;q=0.8")
        c.connectTimeout = 25000
        c.readTimeout = 25000
        val html = c.inputStream.bufferedReader().readText()
        val m = Regex("name=\"csrf-token\"\\s+content=\"([^\"]+)\"").find(html)
            ?: throw RuntimeException("Сайт не отдал токен (возможно, включена защита от ботов).")
        return m.groupValues[1]
    }

    private fun doPost(body: String, t: String): String {
        val c = URL("$base/ua/ajax").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 25000
        c.readTimeout = 25000
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept-Language", "uk,ru;q=0.8")
        c.setRequestProperty("X-CSRF-Token", t)
        c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        c.setRequestProperty("Referer", "$base/ua/shutdowns")
        c.setRequestProperty("Origin", base)
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return c.inputStream.bufferedReader().readText()
    }

    private fun post(method: String, fieldsJson: String): String {
        val arr = JSONArray(fieldsJson)
        val sb = StringBuilder("method=").append(e(method))
        for (i in 0 until arr.length()) {
            val p = arr.getJSONArray(i)
            sb.append("&data[$i][name]=").append(e(p.getString(0)))
            sb.append("&data[$i][value]=").append(e(p.getString(1)))
        }
        for (attempt in 0..1) {
            val t = token ?: fetchToken().also { token = it }
            try {
                val r = doPost(sb.toString(), t)
                if (!r.trimStart().startsWith("<")) return r
            } catch (ex: IOException) {
                if (attempt == 1) throw ex
            }
            token = null
        }
        throw RuntimeException("Сайт вернул не данные, а страницу (возможно, защита от ботов).")
    }
}
