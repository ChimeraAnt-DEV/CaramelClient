package org.chimeramc.client.core.cosmetics

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.HapticFeedbackConstants
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.chimeramc.client.launcher.core.mods.inbuilt.overlay.LastWorldProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Hosts the Rust + React character stage in a hardware-accelerated [WebView].
 *
 * <p>The Compose cosmetics slot used to show [CapePreviewView], a Java software rasteriser. This
 * view loads the built stage from `assets/stage/index.html`: a Three.js WebGL2 viewport driven by the
 * Rust `stage-core` wasm, with the React HUD drawn over it. The payload — the player's skin, the
 * equipped cape, the last-played world and the equipped cosmetic ids — crosses as one JSON object
 * pushed into `window.caramelStage.configure`.
 *
 * <p>Fail-closed: if the stage assets are absent, [isAvailable] returns false and the caller keeps the
 * patched [CapePreviewView], so a build that did not run the JS/web step still shows a character.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class ReactStageWebView(context: Context) : FrameLayout(context) {

    private val webView = WebView(context)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "caramel-stage") }
    private var pendingJson: String? = null
    private var injectAttempts = 0
    private var lastSignature: String? = null

    init {
        setBackgroundColor(Color.TRANSPARENT)
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            // The stage loads its wasm over XHR from file://; WebView requires this for that origin.
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            mediaPlaybackRequiresUserGesture = false
        }
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                injectAttempts = 0
                inject()
            }
        }
        webView.addJavascriptInterface(NativeBridge(), "CaramelNative")
        addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        webView.loadUrl(ENTRY)
    }

    /** Pushes a new stage payload. Bitmap encoding runs off the main thread. */
    fun setStage(skin: Bitmap?, cape: CosmeticCatalog.Cape?, world: LastWorldProvider.Info?) {
        worker.execute {
            val json = buildPayload(skin, cape, world, equippedIds())
            main.post {
                pendingJson = json
                inject()
            }
        }
    }

    /** Pushes a new payload with an explicit equipped-id list (so the caller controls the chips). */
    fun setStage(
        skin: Bitmap?,
        cape: CosmeticCatalog.Cape?,
        world: LastWorldProvider.Info?,
        ids: List<String>,
    ) {
        // Skip a recomposition that would rebuild the identical payload.
        val signature = System.identityHashCode(skin).toString() + "|" + (cape?.id ?: "") +
            "|" + (world?.name ?: "") + "|" + ids.joinToString(",")
        if (signature == lastSignature) return
        lastSignature = signature
        worker.execute {
            val json = buildPayload(skin, cape, world, ids)
            main.post {
                pendingJson = json
                inject()
            }
        }
    }

    private fun equippedIds(): List<String> {
        val store = CosmeticStore(context)
        return store.equippedIds()
    }

    private fun inject() {
        val json = pendingJson ?: return
        if (injectAttempts++ > 40) return
        val script = "(function(){var p=$json;" +
            "if(window.caramelStage){window.caramelStage.configure(p);return 'ok';}" +
            "window.__CARAMEL_PAYLOAD__=p;return 'wait';})()"
        webView.evaluateJavascript(script) { result ->
            if (result != null && result.contains("wait")) {
                main.postDelayed({ inject() }, 100)
            }
        }
    }

    fun release() {
        removeView(webView)
        webView.destroy()
        worker.shutdownNow()
    }

    private inner class NativeBridge {
        @JavascriptInterface
        fun haptic(@Suppress("UNUSED_PARAMETER") kind: String?) {
            main.post { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        }

        @JavascriptInterface
        fun sfx(@Suppress("UNUSED_PARAMETER") name: String?) {
            // Sound playback is owned by the launcher; the stage only signals the event.
        }
    }

    private fun buildPayload(
        skin: Bitmap?,
        cape: CosmeticCatalog.Cape?,
        world: LastWorldProvider.Info?,
        ids: List<String>,
    ): String {
        val root = JSONObject()
        root.put("skin", skin?.let { pngDataUrl(it) } ?: JSONObject.NULL)
        root.put("cape", cape?.let { capeJson(it) } ?: JSONObject.NULL)
        root.put("world", world?.let { worldJson(it) } ?: JSONObject.NULL)
        val cosmetics = JSONArray()
        for (id in ids) {
            cosmetics.put(JSONObject().put("id", id).put("slot", slotOf(id)))
        }
        root.put("cosmetics", cosmetics)
        return root.toString()
    }

    private fun capeJson(cape: CosmeticCatalog.Cape): JSONObject = JSONObject()
        .put("id", cape.id)
        .put("base", hex(cape.color))
        .put("accent", hex(cape.accentColor))
        .put("pattern", cape.pattern.name)
        .put("animated", cape.animated)

    private fun worldJson(info: LastWorldProvider.Info): JSONObject {
        val obj = JSONObject()
            .put("name", info.name)
            .put("line1", info.line1)
            .put("line2", info.line2)
        obj.put("icon", iconDataUrl(info) ?: JSONObject.NULL)
        return obj
    }

    private fun iconDataUrl(info: LastWorldProvider.Info): String? {
        val rgba = info.rgba ?: return null
        if (info.width <= 0 || info.height <= 0 || rgba.size < info.width * info.height * 4) return null
        val argb = IntArray(info.width * info.height)
        for (i in argb.indices) {
            val r = rgba[i * 4].toInt() and 0xFF
            val g = rgba[i * 4 + 1].toInt() and 0xFF
            val b = rgba[i * 4 + 2].toInt() and 0xFF
            val a = rgba[i * 4 + 3].toInt() and 0xFF
            argb[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bitmap = Bitmap.createBitmap(argb, info.width, info.height, Bitmap.Config.ARGB_8888)
        return pngDataUrl(bitmap).also { bitmap.recycle() }
    }

    private fun pngDataUrl(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return "data:image/png;base64,$b64"
    }

    private fun hex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    private fun slotOf(id: String): String = when {
        id.startsWith("cape") -> "cape"
        id.startsWith("pet") -> "pet"
        id.startsWith("wing") -> "wings"
        else -> "hat"
    }

    companion object {
        private const val ENTRY = "file:///android_asset/stage/index.html"

        /** Whether the built stage is packaged in this APK. */
        fun isAvailable(context: Context): Boolean = try {
            context.assets.open("stage/index.html").use { it.read() >= 0 }
        } catch (t: Throwable) {
            false
        }
    }
}
