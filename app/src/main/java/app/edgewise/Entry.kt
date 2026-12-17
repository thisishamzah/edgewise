package app.edgewise

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.util.Log
import android.widget.RemoteViews

/** Being the digital assistant is what lets a non-launcher app read other apps' live shortcuts. */
class AssistService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        edgewise.index.refresh()
    }
}

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = object : VoiceInteractionSession(this) {
        override fun onShow(args: Bundle?, flags: Int) {
            super.onShow(args, flags)
            try {
                context.startActivity(PanelActivity.intent(context, true, context.edgewise.store.left && !context.edgewise.store.right))
            } catch (e: Exception) {
                Log.w("Edgewise", "Assistant launch failed", e)
            }
            hide()
        }
    }
}

class SearchTile : TileService() {
    @Suppress("DEPRECATION")
    override fun onClick() {
        val i = PanelActivity.intent(this, true, false)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else startActivityAndCollapse(i)
    }
}

class SearchWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val open = PendingIntent.getActivity(c, 3, PanelActivity.intent(c, true, false), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        for (id in ids) {
            val v = RemoteViews(c.packageName, R.layout.widget)
            v.setOnClickPendingIntent(R.id.bar, open)
            m.updateAppWidget(id, v)
        }
    }
}

/** Dummy required by the voice-interaction metadata. It is never registered as a recogniser, so voice typing is unaffected. */
class NoRecognizer : android.speech.RecognitionService() {
    override fun onStartListening(i: Intent, l: Callback) = l.error(android.speech.SpeechRecognizer.ERROR_CLIENT)
    override fun onCancel(l: Callback) = Unit
    override fun onStopListening(l: Callback) = Unit
}

/**
 * The only screen other apps may open. It passes on plain text and nothing else, so no other app
 * can use Edgewise to place a call or open a pinned item.
 */
class InboxActivity : android.app.Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val i = intent
        if (i.action == Intent.ACTION_SEND) {
            val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            val url = Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+").find(text)?.value
            // "Listen to Blue by Joni Mitchell: https://…" still says what it is when there is no subject.
            val around = if (url != null) text.replace(url, "").trim().trimEnd(':', '-').trim() else ""
            val name = i.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() } ?: around.takeIf { it.length in 2..80 && !it.contains('\n') } ?: ""
            startActivity(Intent(this, MainActivity::class.java).putExtra("linkUrl", url ?: text.trim()).putExtra("linkName", name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } else {
            val go = PanelActivity.intent(this, true, false)
            if (i.action == Intent.ACTION_PROCESS_TEXT) go.putExtra("text", i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.take(300))
            startActivity(go)
        }
        finish()
    }
}
