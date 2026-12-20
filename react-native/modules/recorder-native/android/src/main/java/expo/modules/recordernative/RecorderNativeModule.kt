package expo.modules.recordernative

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.local.recorder.Bridge
import expo.modules.kotlin.Promise
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/**
 * Android side of Recorder. Recording, transcribing (whisper.cpp) and model downloads are the Java
 * app's own code in com.local.recorder; this module hands their state to the React Native screens,
 * plays recordings, and asks Android before touching recordings another app made.
 */
class RecorderNativeModule : Module() {
  private val context: Context
    get() = requireNotNull(appContext.reactContext) { "React context is not available" }

  private val prefs get() = context.getSharedPreferences("recorder", Context.MODE_PRIVATE)

  // A system prompt to delete or rename a recording another app made; its answer arrives in OnActivityResult.
  private var asking: Promise? = null
  private var afterYes: (() -> Unit)? = null

  private var player: MediaPlayer? = null
  private var playing = -1.0

  override fun definition() = ModuleDefinition {
    Name("RecorderNative")

    // ---- settings (the Java app's own, so they carry over) ----
    Function("prefs") {
      mapOf(
        "model" to prefs.getInt("model", 0),
        "lang" to (prefs.getString("lang", "auto") ?: "auto"),
        "auto" to prefs.getBoolean("auto", true),
        "autodel" to prefs.getBoolean("autodel", true),
        "chat" to prefs.getString("chat", null)
      )
    }
    Function("setInt") { key: String, v: Int -> prefs.edit().putInt(key, v).apply() }
    Function("setBool") { key: String, v: Boolean -> prefs.edit().putBoolean(key, v).apply() }
    Function("setString") { key: String, v: String -> prefs.edit().putString(key, v).apply() }

    // ---- recordings ----
    Function("readPermission") {
      if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
    }
    AsyncFunction("memos") { Bridge.memos(context) }
    Function("transcript") { id: Double -> Bridge.transcript(context, id.toLong()) }
    Function("markSent") { id: Double, title: String, date: Double -> Bridge.markSent(context, id.toLong(), title, date.toLong()) }
    Function("deleteTranscript") { id: Double -> Bridge.deleteTranscript(context, id.toLong()) }
    Function("languageName") { code: String -> Bridge.languageName(context, code) }

    AsyncFunction("cleanUp") { promise: Promise ->
      Thread {
        val ask = Bridge.cleanUp(context)
        if (ask.isEmpty()) promise.resolve(true)
        else askAndroid(MediaStore.createDeleteRequest(context.contentResolver, ask).intentSender, promise, null)
      }.start()
    }

    AsyncFunction("deleteRecording") { id: Double, uri: String, promise: Promise ->
      releasePlayer()
      // Always let Android ask first, as the Java app did; the recording only goes on a yes.
      askAndroid(MediaStore.createDeleteRequest(context.contentResolver, listOf(Uri.parse(uri))).intentSender, promise) {
        Bridge.deleteTranscript(context, id.toLong())
      }
    }

    AsyncFunction("rename") { uri: String, name: String, promise: Promise ->
      val u = Uri.parse(uri)
      val v = ContentValues().apply {
        put(MediaStore.Audio.Media.TITLE, name)
        put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.m4a")
      }
      try {
        promise.resolve(context.contentResolver.update(u, v, null, null) > 0)
      } catch (_: SecurityException) {
        askAndroid(MediaStore.createWriteRequest(context.contentResolver, listOf(u)).intentSender, promise) {
          context.contentResolver.update(u, v, null, null)
        }
      }
    }

    OnActivityResult { _, payload ->
      if (payload.requestCode != ASK) return@OnActivityResult
      val p = asking ?: return@OnActivityResult
      asking = null
      val yes = payload.resultCode == Activity.RESULT_OK
      if (yes) runCatching { afterYes?.invoke() }
      afterYes = null
      p.resolve(yes)
    }

    // ---- recording ----
    Function("record") { action: String ->
      if (action == "start") releasePlayer()
      Bridge.record(context, action)
    }

    // ---- transcripts ----
    Function("transcribe") { id: Double, uri: String, title: String, language: String, english: Boolean, model: Int ->
      Bridge.transcribe(context, id.toLong(), uri, title, language, english, model)
    }
    Function("stopTranscribe") { id: Double -> Bridge.stopTranscribe(id.toLong()) }

    // ---- speech models ----
    Function("models") { Bridge.models(context) }
    Function("download") { model: Int -> Bridge.download(context, model) }
    Function("stopDownload") { Bridge.stopDownload() }
    Function("clearDownloadResult") { Bridge.clearDownloadResult() }
    Function("removeModel") { model: Int -> Bridge.removeModel(context, model) }

    // ---- everything that changes over time, read a few times a second ----
    Function("status") {
      val s = HashMap(Bridge.status())
      val p = player
      s["playingId"] = if (p != null) playing else null
      s["isPlaying"] = runCatching { p?.isPlaying == true }.getOrDefault(false)
      s["position"] = runCatching { p?.currentPosition?.toDouble() ?: 0.0 }.getOrDefault(0.0)
      s
    }

    // ---- playing ----
    /** Plays or pauses; loads the recording first if another one was open. Returns false if it can't play. */
    Function("togglePlay") { id: Double, uri: String ->
      val p = ensurePlayer(id, uri) ?: return@Function false
      if (p.isPlaying) p.pause() else p.start()
      true
    }
    Function("seek") { id: Double, uri: String, ms: Double, start: Boolean ->
      val p = ensurePlayer(id, uri) ?: return@Function false
      p.seekTo(ms.toInt().coerceIn(0, p.duration))
      if (start && !p.isPlaying) p.start()
      true
    }
    Function("releasePlayer") { releasePlayer() }

    // ---- sharing ----
    Function("shareAudio") { uri: String, title: String ->
      val send = Intent(Intent.ACTION_SEND).setType("audio/*")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      start(Intent.createChooser(send, title))
    }
    Function("claudeInstalled") {
      try {
        context.packageManager.getPackageInfo(CLAUDE, 0); true
      } catch (_: PackageManager.NameNotFoundException) {
        false
      }
    }
    /** Copies the transcript and opens the chat in the Claude app. */
    Function("openClaudeChat") { link: String, label: String, text: String ->
      context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
      start(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(CLAUDE))
    }
    /** Hands the transcript to the Claude app, or to the Share menu if it isn't installed. */
    Function("sendText") { subject: String, text: String, toClaude: Boolean, chooserTitle: String ->
      val i = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
      if (toClaude) i.setPackage(CLAUDE)
      start(if (toClaude) i else Intent.createChooser(i, chooserTitle))
    }

    OnDestroy { releasePlayer() }
  }

  private fun start(i: Intent): Boolean {
    val a = appContext.currentActivity
    return try {
      if (a != null) a.startActivity(i) else context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      true
    } catch (_: Exception) {
      false
    }
  }

  private fun askAndroid(sender: android.content.IntentSender, promise: Promise, onYes: (() -> Unit)?) {
    val a = appContext.currentActivity
    if (a == null) {
      promise.resolve(false)
      return
    }
    asking?.resolve(false)
    asking = promise
    afterYes = onYes
    a.runOnUiThread {
      try {
        a.startIntentSenderForResult(sender, ASK, null, 0, 0, 0)
      } catch (_: Exception) {
        asking = null
        afterYes = null
        promise.resolve(false)
      }
    }
  }

  private fun ensurePlayer(id: Double, uri: String): MediaPlayer? {
    if (Bridge.recording()) return null
    player?.let { if (playing == id) return it }
    releasePlayer()
    val p = runCatching { MediaPlayer.create(context, Uri.parse(uri)) }.getOrNull() ?: return null
    player = p
    playing = id
    return p
  }

  private fun releasePlayer() {
    runCatching { player?.release() }
    player = null
    playing = -1.0
  }

  companion object {
    private const val ASK = 4711
    const val CLAUDE = "com.anthropic.claude"
  }
}
