package com.nex.kill

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings

data class AppItem(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val stopped: Boolean
)

object AppRepo {
    // Aplikasi yang tidak ditampilkan agar proses otomatis dan sistem tidak rusak.
    private val hidden = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.shell"
    )
    private val labels = HashMap<String, String>()

    /** Seperti kill apps pada umumnya: launcher bawaan dan keyboard aktif tidak ikut dihentikan. */
    @Suppress("DEPRECATION")
    private fun protectedPkgs(ctx: Context): Set<String> {
        val out = HashSet<String>(hidden)
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.let { out.add(it) }
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let { out.add(it) }
        } catch (e: Exception) {
            // abaikan: daftar bawaan tetap dipakai
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun load(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val launcher = HashSet<String>()
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (r in pm.queryIntentActivities(main, 0)) launcher.add(r.activityInfo.packageName)

        val skip = protectedPkgs(ctx)
        val out = ArrayList<AppItem>()
        for (ai in pm.getInstalledApplications(0)) {
            val p = ai.packageName
            if (p == ctx.packageName || p in skip || !ai.enabled) continue
            val sys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val label = synchronized(labels) { labels[p] } ?: ai.loadLabel(pm).toString().also {
                synchronized(labels) { labels[p] = it }
            }
            // Sembunyikan paket sistem tanpa antarmuka (overlay/RRO dan sejenisnya).
            if (sys && p !in launcher &&
                (label == p || p.contains("overlay") || p.contains(".rro") || p.contains("_rro"))
            ) continue
            out.add(AppItem(p, label, sys, (ai.flags and ApplicationInfo.FLAG_STOPPED) != 0))
        }
        out.sortWith(compareBy<AppItem> { it.stopped }.thenBy { it.label.lowercase() })
        return out
    }
}
