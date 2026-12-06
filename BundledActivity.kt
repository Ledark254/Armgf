package dev.armbat

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import java.io.File

/**
 * The only launcher entry of this build: starts the bundled game straight away.
 *
 * There is no library screen. On launch the game archive shipped in
 * assets/game.apk is put into the container's library (once, or again after the
 * app itself was updated), and GuestActivity -- the standalone, full-screen host
 * that runs in its own process and task -- is started with it. This activity
 * then finishes, so the player only ever sees the game.
 */
class BundledActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread({
            val app = runCatching { prepare() }
                .onFailure { ArmbatLog.e(TAG, "bundled prepare failed: $it") }
                .getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                if (app == null) {
                    showError("Failed to prepare the bundled game.")
                } else {
                    GuestActivity.start(this, app.path, app.label, app.iconPath)
                    finish()
                }
            }
        }, "armbat-bundled").start()
    }

    /** The bundled game as a library entry, importing it first if it is missing. */
    private fun prepare(): ApkInfo? {
        val library = Library(applicationContext)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val current = library.read().firstOrNull { it.packageName == GAME_PACKAGE }
        // A new build of this app may carry a newer game archive: drop the old
        // copy once per app version so the import below replaces it.
        if (current != null && prefs.getInt(KEY_CODE, -1) == containerVersion()) {
            return current
        }
        current?.let { library.delete(it) }

        val staged = File(filesDir, "bundled.apk")
        assets.open(ASSET).use { input ->
            staged.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
        }
        try {
            library.import(Uri.fromFile(staged))
        } finally {
            staged.delete()
        }
        val imported = library.read().firstOrNull { it.packageName == GAME_PACKAGE }
        if (imported != null) {
            prefs.edit().putInt(KEY_CODE, containerVersion()).apply()
        }
        return imported
    }

    /** The container's own version code, so a new build re-imports its game. */
    private fun containerVersion(): Int = runCatching {
        packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
    }.getOrDefault(0)

    private fun showError(message: String) {
        val inset = (24 * resources.displayMetrics.density).toInt()
        setContentView(TextView(this).apply {
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.rgb(0xD8, 0xA6, 0x57))
            typeface = Typeface.MONOSPACE
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(inset, inset, inset, inset)
            text = "$message\n\n${getString(R.string.tap_to_close)}"
            setOnClickListener { finish() }
        })
    }

    private companion object {
        const val TAG = "Armbat"
        const val ASSET = "game.apk"
        const val GAME_PACKAGE = "com.noodlecake.punchquest"
        const val PREFS = "armbat.bundled"
        const val KEY_CODE = "container_version"
    }
}
