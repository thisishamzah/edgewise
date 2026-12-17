package app.edgewise

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors

/** Reads the user's own Spotify library with their own client ID. Sign-in is in the browser; no password reaches this app. */
object Spotify {
    const val PKG = "com.spotify.music"
    const val REDIRECT = "edgewise://spotify"
    private const val SCOPES = "playlist-read-private playlist-read-collaborative user-library-read user-follow-read"
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false

    class Entry(val uri: String, val name: String, val kind: String, val by: String, val image: String)

    // Tokens sit in the no-backup folder, so they never leave the phone in a backup.
    private fun tokens(c: Context) = File(c.noBackupFilesDir, "spotify.json")
    private fun login(c: Context) = File(c.noBackupFilesDir, "spotify-login.json")
    private fun library(c: Context) = File(c.filesDir, "spotify-library.json")

    fun connected(c: Context) = tokens(c).exists()

    private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }.let { b64(it) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    fun signIn(c: Context): Intent {
        val verifier = random(64)
        val state = random(16)
        login(c).writeText(JSONObject().put("verifier", verifier).put("state", state).toString())
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", c.edgewise.store.spotifyId).appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT).appendQueryParameter("scope", SCOPES).appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("code_challenge", challenge).build())
    }

    /** Called with the address Spotify sends the browser back to. */
    fun finish(app: App, back: Uri, done: (String) -> Unit) {
        val saved = try { JSONObject(login(app).readText()) } catch (e: Exception) { return done("That sign-in has expired. Try again.") }
        // Another app could open this address too, so only accept the sign-in that was started here.
        if (back.getQueryParameter("state") != saved.getString("state")) return done("That sign-in wasn't started here. Try again.")
        login(app).delete()
        val code = back.getQueryParameter("code") ?: return done("Spotify sign-in was cancelled")
        worker.execute {
            val ok = try {
                keep(app, Net.post("https://accounts.spotify.com/api/token", mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT,
                    "client_id" to app.store.spotifyId, "code_verifier" to saved.getString("verifier"))), null)
                true
            } catch (e: Exception) {
                Log.w("Edgewise", "Spotify sign-in failed", e)
                false
            }
            main.post { if (ok) sync(app, done) else done("Spotify refused the sign-in. Check the client ID and redirect address.") }
        }
    }

    private fun keep(c: Context, reply: String, old: String?) {
        val o = JSONObject(reply)
        tokens(c).writeText(JSONObject().put("access", o.getString("access_token")).put("refresh", o.optString("refresh_token").ifEmpty { old ?: "" })
            .put("until", System.currentTimeMillis() + (o.optLong("expires_in", 3600) - 60) * 1000).toString())
    }

    private fun access(app: App): String {
        val t = JSONObject(tokens(app).readText())
        if (t.getLong("until") > System.currentTimeMillis()) return t.getString("access")
        val refresh = t.getString("refresh")
        try {
            keep(app, Net.post("https://accounts.spotify.com/api/token", mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to app.store.spotifyId)), refresh)
        } catch (e: Net.HttpError) {
            if (e.code == 400) tokens(app).delete() // expired after 180 days, or access was removed
            throw e
        }
        return JSONObject(tokens(app).readText()).getString("access")
    }

    fun syncIfOld(app: App) {
        if (connected(app) && app.store.online && System.currentTimeMillis() - app.store.spotifyAt > 6 * 3_600_000L) sync(app) {}
    }

    fun sync(app: App, done: (String) -> Unit) {
        if (busy) return done("Already updating")
        if (!app.store.online) return done("Turn on internet use under Currency first")
        busy = true
        worker.execute {
            var message: String
            try {
                val token = access(app)
                val out = ArrayList<Entry>()
                var refused = 0
                for ((path, kind) in listOf("me/playlists?limit=50" to "Playlist", "me/albums?limit=50" to "Album", "me/shows?limit=50" to "Podcast", "me/following?type=artist&limit=50" to "Artist")) {
                    try { page(token, "https://api.spotify.com/v1/$path", kind, out) } catch (e: Net.HttpError) { if (e.code == 401 || e.code == 429) throw e; refused++ }
                }
                if (out.isEmpty() && refused > 0) throw Net.HttpError(403)
                val a = JSONArray()
                out.distinctBy { it.uri }.forEach { a.put(JSONObject().put("u", it.uri).put("n", it.name).put("k", it.kind).put("b", it.by).put("i", it.image)) }
                library(app).writeText(a.toString())
                message = "${a.length()} items from your Spotify library"
            } catch (e: Net.HttpError) {
                message = when (e.code) {
                    400, 401 -> "Sign in to Spotify again"
                    403 -> "Spotify refused. The developer app needs your account and an active Premium plan."
                    429 -> "Spotify asks to wait. Try again later."
                    else -> "Spotify had a problem (${e.code}). Try again later."
                }
                Log.w("Edgewise", "Spotify sync failed", e)
            } catch (e: Exception) {
                message = "Couldn't reach Spotify"
                Log.w("Edgewise", "Spotify sync failed", e)
            }
            main.post {
                busy = false
                app.store.spotifyAt = System.currentTimeMillis()
                app.index.refreshSpotify()
                done(message)
            }
        }
    }

    private fun page(token: String, first: String, kind: String, out: MutableList<Entry>) {
        var url: String? = first
        var pages = 0
        while (url != null && pages++ < 20) {
            val root = JSONObject(Net.get(url, 3_000_000, "Bearer $token"))
            val list = root.optJSONObject("artists") ?: root
            read(list.optJSONArray("items") ?: JSONArray(), kind, out)
            // The token only ever goes to Spotify, whatever the reply says.
            url = if (list.isNull("next")) null else list.optString("next").takeIf { it.startsWith("https://api.spotify.com/") }
        }
    }

    fun read(items: JSONArray, kind: String, out: MutableList<Entry>) {
        for (n in 0 until items.length()) {
            val row = items.optJSONObject(n) ?: continue // deleted playlists come back as null
            val o = row.optJSONObject("album") ?: row.optJSONObject("show") ?: row
            val uri = o.optString("uri")
            val name = o.optString("name").trim()
            if (!uri.startsWith("spotify:") || name.isEmpty()) continue
            val by = when (kind) {
                "Album" -> o.optJSONArray("artists")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") }.joinToString(", ") } ?: ""
                "Playlist" -> if (o.isNull("owner")) "" else o.getJSONObject("owner").let { if (it.isNull("display_name")) "" else it.optString("display_name") }
                else -> ""
            }
            val images = o.optJSONArray("images")
            val image = if (images == null || images.length() == 0) "" else images.optJSONObject(minOf(images.length() - 1, 1))?.optString("url") ?: ""
            out += Entry(uri, name, kind, by, image)
        }
    }

    fun saved(c: Context): List<Entry> = try {
        val a = JSONArray(library(c).readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { Entry(it.getString("u"), it.getString("n"), it.getString("k"), it.optString("b"), it.optString("i")) }
    } catch (e: Exception) {
        emptyList()
    }

    fun disconnect(app: App) {
        worker.execute { tokens(app).delete(); library(app).delete(); main.post { app.index.refreshSpotify() } }
    }
}

/** Spotify's browser page returns here after sign-in. */
class SpotifyReturn : android.app.Activity() {
    override fun onCreate(b: android.os.Bundle?) {
        super.onCreate(b)
        val app = edgewise
        intent.data?.let { uri -> Spotify.finish(app, uri) { android.widget.Toast.makeText(app, it, android.widget.Toast.LENGTH_LONG).show() } }
        startActivity(PageActivity.open(this, "spotify").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
