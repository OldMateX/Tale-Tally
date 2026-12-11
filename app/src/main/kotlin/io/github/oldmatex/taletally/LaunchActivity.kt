package io.github.oldmatex.taletally

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.StrictMode
import android.widget.Toast
import io.github.oldmatex.taletally.data.Store
import io.github.oldmatex.taletally.logic.Item
import io.github.oldmatex.taletally.logic.Rules
import java.io.File

/**
 * A widget tap lands here: it opens the book in KOReader or the game in Fabularium, then goes away at once.
 * (It has no screen of its own.)
 */
class LaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            handle()
        } catch (e: Exception) {
            Toast.makeText(this, "Tale Tally: could not open it (${e.message})", Toast.LENGTH_LONG).show()
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private fun handle() {
        val id = intent.getStringExtra(EXTRA_ID)
        val kind = intent.getStringExtra(EXTRA_KIND)
        val item: Item? = if (id != null) Store.open(this)?.use { it.item(id) } else null
        if (item == null) {
            // Nothing known yet: open Tale Tally itself so the data can be refreshed.
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (item.isGame || kind == Item.KIND_GAME) openGame(item) else openBook(item)
    }

    // ---- Fabularium: the game's IFID goes straight to its game screen.
    private fun openGame(item: Item) {
        val ifid = item.id.removePrefix("f:")
        val intent = Intent()
            .setComponent(ComponentName(FABULARIUM_PACKAGE, FABULARIUM_ACTIVITY))
            .putExtra(FABULARIUM_IFID_EXTRA, ifid)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            launchPackage(FABULARIUM_PACKAGE, "Fabularium")
        } catch (e: SecurityException) {
            launchPackage(FABULARIUM_PACKAGE, "Fabularium")
        }
    }

    // ---- KOReader: "open this file" straight to KOReader; if that is refused, just open KOReader.
    private fun openBook(item: Item) {
        val pkg = KOREADER_PACKAGES.firstOrNull { isInstalled(it) }
        if (pkg == null) {
            Toast.makeText(this, "KOReader is not installed", Toast.LENGTH_LONG).show()
            return
        }
        val path = item.path
        if (path != null && File(path).isFile) {
            // Android refuses to hand a plain file link to another app unless this check is off for a moment.
            // KOReader has all-files access, so it can read the path itself.
            val old = StrictMode.getVmPolicy()
            try {
                StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
                val view = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.fromFile(File(path)), Rules.mimeFor(path))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                view.component = ComponentName(pkg, KOREADER_ACTIVITY)
                if (tryStart(view)) return
                view.component = null
                view.setPackage(pkg)
                if (tryStart(view)) return
            } finally {
                StrictMode.setVmPolicy(old)
            }
        }
        launchPackage(pkg, "KOReader")
    }

    private fun tryStart(i: Intent): Boolean = try {
        startActivity(i)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private fun launchPackage(pkg: String, name: String) {
        val launch = packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            Toast.makeText(this, "$name is not installed", Toast.LENGTH_LONG).show()
        } else {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun isInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_KIND = "kind"

        const val FABULARIUM_PACKAGE = "io.github.oldmatex.fabularium.eink"
        const val FABULARIUM_ACTIVITY = "com.luxlunae.fabularium.play.PlayGameActivity"
        const val FABULARIUM_IFID_EXTRA = "io.github.oldmatex.fabularium.eink.IFID"

        val KOREADER_PACKAGES = listOf("org.koreader.launcher", "org.koreader.launcher.fdroid")
        const val KOREADER_ACTIVITY = "org.koreader.launcher.MainActivity"
    }
}
