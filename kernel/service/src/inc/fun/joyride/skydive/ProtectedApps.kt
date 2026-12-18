package inc.`fun`.joyride.skydive

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.TextView
import inc.`fun`.joyride.R

internal object ProtectedApps {
    private const val PACKAGES = "packages"

    private fun preferences(context: Context) =
        context.getSharedPreferences("protected_apps", Context.MODE_PRIVATE)

    fun selected(context: Context): Set<String> =
        preferences(context).getStringSet(PACKAGES, null).orEmpty().toSet()

    internal data class App(val packageName: String, val label: String)

    internal fun choices(launcher: List<App>, ownPackage: String, saved: Set<String>): List<App> {
        val apps = (launcher + saved.map { App(it, it) })
            .filterNot { it.packageName == ownPackage }
            .distinctBy { it.packageName }
        val counts = apps.groupingBy { it.label }.eachCount()
        return apps.map {
            if (counts[it.label] == 1) it else it.copy(label = "${it.label} (${it.packageName})")
        }.sortedBy { it.label.lowercase() }
    }

    fun show(context: Context): AlertDialog {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcher = pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            .distinctBy { it.activityInfo.packageName }
            .map {
                val info = it.activityInfo.applicationInfo
                App(info.packageName, info.loadLabel(pm).toString().trim().ifEmpty { info.packageName })
            }
        val saved = selected(context)
        val apps = choices(launcher, context.packageName, saved)
        val dialog = AlertDialog.Builder(context)
        val header = TextView(dialog.context).apply {
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding / 2)
            textSize = 16f
            setText(R.string.protected_apps_notice)
        }
        dialog.setCustomTitle(header)
            .setNegativeButton(android.R.string.cancel, null)
        if (apps.isEmpty()) {
            dialog.setMessage("No apps available to select.")
        } else {
            val checked = BooleanArray(apps.size) { apps[it].packageName in saved }
            dialog.setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, index, enabled ->
                checked[index] = enabled
            }.setPositiveButton("Save") { _, _ ->
                val packages = apps.indices.filter { checked[it] }.mapTo(mutableSetOf()) { apps[it].packageName }
                preferences(context).edit().putStringSet(PACKAGES, packages).apply()
            }
        }
        return dialog.show()
    }
}
