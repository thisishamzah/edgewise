package app.edgewise

import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Everything Edgewise uses the internet for: currency rates, the name of a link you save, and your Spotify library if you connect it. */
object Net {
    class HttpError(val code: Int) : java.io.IOException("HTTP $code")

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var lastTry = 0L

    fun get(url: String, max: Int = 400_000, auth: String? = null): String = String(bytes(url, max, auth), Charsets.UTF_8)

    fun post(url: String, form: Map<String, String>): String =
        String(bytes(url, 200_000, null, form.entries.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }), Charsets.UTF_8)

    fun bytes(url: String, max: Int, auth: String? = null, body: String? = null): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Edgewise/2.0 (Android)")
        if (auth != null) { c.setRequestProperty("Authorization", auth); c.instanceFollowRedirects = false }
        try {
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            if (c.responseCode != 200) throw HttpError(c.responseCode)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            c.inputStream.use { while (out.size() < max) { val n = it.read(buf); if (n < 0) break; out.write(buf, 0, n) } }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    /** Fetches the full table, so the provider never sees which currencies or amounts you look up. */
    fun rates(app: App, done: (Boolean) -> Unit = {}) {
        val now = System.currentTimeMillis()
        if (!app.store.online || now - lastTry < 30_000) return done(false)
        lastTry = now
        worker.execute {
            val found = try {
                val o = JSONObject(get("https://open.er-api.com/v6/latest/EUR"))
                if (o.optString("result") != "success") null
                else o.getJSONObject("rates").let { r -> r.keys().asSequence().associateWith { r.getDouble(it) }.filterValues { it > 0 } }
            } catch (e: Exception) {
                Log.w("Edgewise", "Rates not updated", e)
                null
            }
            main.post {
                if (!found.isNullOrEmpty()) { app.store.rates = found; app.store.ratesAt = now; app.index.touch() }
                done(!found.isNullOrEmpty())
            }
        }
    }

    fun title(app: App, url: String, done: (String) -> Unit) {
        if (!app.store.online || !url.startsWith("https://")) return
        worker.execute {
            val name = try {
                val enc = URLEncoder.encode(url, "UTF-8")
                when {
                    url.contains("spotify.com/") || url.contains("spotify.link/") -> JSONObject(get("https://open.spotify.com/oembed?url=$enc")).optString("title")
                    url.contains("youtube.com/") || url.contains("youtu.be/") -> JSONObject(get("https://www.youtube.com/oembed?format=json&url=$enc")).optString("title")
                    else -> Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(get(url, 120_000))
                        ?.groupValues?.get(1)?.let { android.text.Html.fromHtml(it).toString() } ?: ""
                }.trim().take(80)
            } catch (e: Exception) {
                ""
            }
            if (name.isNotEmpty()) main.post { done(name) }
        }
    }
}
