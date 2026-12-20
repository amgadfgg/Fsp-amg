package com.fsphannover.studio

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var rootContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var splashOverlay: LinearLayout
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lastBackPressedMs = 0L

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingAudioRequest: PermissionRequest? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == RESULT_OK) {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        } else null
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    private val speechRecLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val transcript = matches?.firstOrNull().orEmpty()
            evalJs("window.__androidSpeechResult && window.__androidSpeechResult(${JSONObject.quote(transcript)});")
        } else {
            evalJs("window.__androidSpeechError && window.__androidSpeechError('canceled');")
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val req = pendingAudioRequest
        pendingAudioRequest = null
        if (req != null) {
            if (granted) req.grant(req.resources) else req.deny()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#122d3c"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        splashOverlay = createSplashView()
        rootContainer.addView(webView)
        rootContainer.addView(splashOverlay)
        setContentView(rootContainer)

        applySystemBarsTheme(isDark = false)
        initTts()
        setupWebView()
        setupBackNavigation()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
            hideSplash()
        } else {
            webView.loadUrl("https://appassets.androidplatform.net/assets/web/index.html")
        }
    }

    private fun createSplashView(): LinearLayout {
        val density = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#122d3c"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )

            addView(TextView(context).apply {
                text = "✚"
                textSize = 44f
                setTextColor(Color.parseColor("#45bda8"))
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = "FSP Hannover Studio"
                textSize = 21f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, (12 * density).toInt(), 0, (6 * density).toInt())
            })
            addView(TextView(context).apply {
                text = "جاري تجهيز المكتبة الطبية..."
                textSize = 13f
                setTextColor(Color.parseColor("#a8c4c8"))
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, (18 * density).toInt())
            })
            addView(ProgressBar(context).apply {
                isIndeterminate = true
            })
        }
    }

    private fun hideSplash() {
        if (splashOverlay.visibility == View.VISIBLE) {
            splashOverlay.animate()
                .alpha(0f)
                .setDuration(220)
                .withEndAction { splashOverlay.visibility = View.GONE }
                .start()
        }
    }

    private fun initTts() {
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            engine.language = Locale.GERMANY
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    val id = utteranceId ?: return
                    evalJs("window.__androidTtsEvent && window.__androidTtsEvent(${JSONObject.quote(id)}, 'end');")
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    val id = utteranceId ?: return
                    evalJs("window.__androidTtsEvent && window.__androidTtsEvent(${JSONObject.quote(id)}, 'error');")
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    val id = utteranceId ?: return
                    evalJs("window.__androidTtsEvent && window.__androidTtsEvent(${JSONObject.quote(id)}, 'error');")
                }
            })
            ttsReady = true
            evalJs("window.__androidTtsReady && window.__androidTtsReady();")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            textZoom = 100
        }

        webView.addJavascriptInterface(AndroidNativeBridge(), "AndroidNative")

        webView.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                val url = request.url
                if (url.host == "appassets.androidplatform.net") {
                    return false
                }
                if (url.scheme == "http" || url.scheme == "https" || url.scheme == "mailto") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, url))
                    } catch (_: Exception) {}
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                hideSplash()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                return try {
                    fileChooserLauncher.launch(Intent.createChooser(intent, "اختر ملف النسخة الاحتياطية"))
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                        if (ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            request.grant(request.resources)
                        } else {
                            pendingAudioRequest = request
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    } else {
                        request.deny()
                    }
                }
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(window.__androidHandleBack ? window.__androidHandleBack() : 'exit')"
                ) { result ->
                    val clean = result?.trim('"') ?: "exit"
                    if (clean == "handled") return@evaluateJavascript
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressedMs < 2000L) {
                        finish()
                    } else {
                        lastBackPressedMs = now
                        Toast.makeText(
                            this@MainActivity,
                            "اضغط رجوع مرة أخرى للخروج",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        })
    }

    private fun applySystemBarsTheme(isDark: Boolean) {
        runOnUiThread {
            val bgColor = if (isDark) Color.parseColor("#0f1c29") else Color.parseColor("#ffffff")
            rootContainer.setBackgroundColor(bgColor)
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    private fun evalJs(script: String) {
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                webView.evaluateJavascript(script, null)
            }
        }
    }

    inner class AndroidNativeBridge {

        @JavascriptInterface
        fun setThemeMode(isDark: Boolean) {
            applySystemBarsTheme(isDark)
        }

        @JavascriptInterface
        fun ttsGetVoices(): String {
            val arr = JSONArray()
            val engine = tts
            if (ttsReady && engine != null) {
                val voices = try { engine.voices } catch (_: Exception) { null }
                val deVoices = voices?.filter { it.locale?.language == "de" }
                    ?.sortedBy { it.isNetworkConnectionRequired }
                    .orEmpty()
                deVoices.forEachIndexed { i, v ->
                    arr.put(JSONObject().apply {
                        put("name", v.name)
                        put("lang", v.locale.toLanguageTag())
                        put("voiceURI", v.name)
                        put("localService", !v.isNetworkConnectionRequired)
                        put("default", i == 0)
                    })
                }
            }
            if (arr.length() == 0) {
                arr.put(JSONObject().apply {
                    put("name", "Android Deutsch (de-DE)")
                    put("lang", "de-DE")
                    put("voiceURI", "de-DE")
                    put("localService", true)
                    put("default", true)
                })
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun ttsSpeak(id: String, text: String, rate: Float, pitch: Float, voiceName: String) {
            val engine = tts ?: return
            if (!ttsReady) {
                evalJs("window.__androidTtsEvent && window.__androidTtsEvent(${JSONObject.quote(id)}, 'error');")
                return
            }
            runOnUiThread {
                try {
                    if (voiceName.isNotBlank() && voiceName != "Android Deutsch (de-DE)") {
                        val match = engine.voices?.firstOrNull { it.name == voiceName }
                        if (match != null) engine.voice = match else engine.language = Locale.GERMANY
                    } else {
                        engine.language = Locale.GERMANY
                    }
                    engine.setSpeechRate(rate.coerceIn(0.65f, 1.5f))
                    engine.setPitch(pitch.coerceIn(0.7f, 1.4f))
                    val params = Bundle().apply {
                        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
                    }
                    engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
                } catch (_: Exception) {
                    evalJs("window.__androidTtsEvent && window.__androidTtsEvent(${JSONObject.quote(id)}, 'error');")
                }
            }
        }

        @JavascriptInterface
        fun ttsStop() {
            runOnUiThread {
                try { tts?.stop() } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun startSpeechRecognition(lang: String) {
            runOnUiThread {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.ifBlank { "de-DE" })
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "تحدث بالألمانية...")
                }
                try {
                    speechRecLauncher.launch(intent)
                } catch (_: Exception) {
                    evalJs("window.__androidSpeechError && window.__androidSpeechError('not-supported');")
                }
            }
        }

        @JavascriptInterface
        fun saveTextFile(fileName: String, content: String, mimeType: String) {
            val safeName = fileName.ifBlank { "fsp-backup.json" }
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val mime = mimeType.ifBlank { "application/json" }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Cannot create download entry")
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    FileOutputStream(File(dir, safeName)).use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "تم حفظ الملف في التنزيلات: $safeName",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "تعذر حفظ الملف: ${e.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun printPage() {
            runOnUiThread {
                try {
                    val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                    val adapter = webView.createPrintDocumentAdapter("FSP_Hannover_Mindmap")
                    printManager.print(
                        "FSP Hannover Studio",
                        adapter,
                        PrintAttributes.Builder().build()
                    )
                } catch (_: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "تعذر فتح الطباعة على هذا الجهاز",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        webView.destroy()
        super.onDestroy()
    }
}
