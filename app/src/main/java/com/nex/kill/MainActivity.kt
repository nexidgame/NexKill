package com.nex.kill

import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.nex.kill.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var adapter: AppAdapter

    private var all: List<AppItem> = emptyList()

    /** Semua aplikasi pada kategori yang dicentang (Pengguna / Sistem); yang tidak berjalan tampil biasa tetapi tidak diproses. */
    private var tab: List<AppItem> = emptyList()

    /** tab setelah disaring kolom pencarian. */
    private var shown: List<AppItem> = emptyList()

    /** Aplikasi yang dicentang-keluar: tetap di daftar tetapi tidak ikut dihentikan. */
    private val excluded = LinkedHashSet<String>()

    private var incUser = true
    private var incSystem = true
    private var syncing = false
    private var query = ""
    private var loading = false
    private var first = true
    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("nexkill", MODE_PRIVATE) }

    private val ramTick = object : Runnable {
        override fun run() {
            updateRam()
            ui.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        WindowInsetsControllerCompat(window, b.root).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val i = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(i.left, i.top, i.right, i.bottom)
            insets
        }

        excluded.addAll(prefs.getStringSet("exc", emptySet()) ?: emptySet())
        adapter = AppAdapter(this, { !excluded.contains(it) }) { item ->
            if (!excluded.remove(item.pkg)) excluded.add(item.pkg)
            saveExc()
            updateBar()
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.list.setHasFixedSize(true)
        b.list.setItemViewCacheSize(16)
        (b.list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        b.search.doAfterTextChanged {
            query = it.toString().trim().lowercase()
            applyFilter()
        }

        incUser = prefs.getBoolean("incUser", true)
        incSystem = prefs.getBoolean("incSystem", true)
        syncing = true
        b.chipUser.isChecked = incUser
        b.chipSystem.isChecked = incSystem
        b.chipAll.isChecked = incUser && incSystem
        syncing = false
        b.chipAll.setOnCheckedChangeListener { _, c ->
            if (!syncing) {
                syncing = true
                b.chipUser.isChecked = c
                b.chipSystem.isChecked = c
                syncing = false
                incUser = c
                incSystem = c
                saveCats()
                applyFilter()
            }
        }
        b.chipUser.setOnCheckedChangeListener { _, c ->
            if (!syncing) {
                incUser = c
                syncAllChip()
                saveCats()
                applyFilter()
            }
        }
        b.chipSystem.setOnCheckedChangeListener { _, c ->
            if (!syncing) {
                incSystem = c
                syncAllChip()
                saveCats()
                applyFilter()
            }
        }

        b.cbAll.setOnClickListener { toggleAll() }
        b.banner.setOnClickListener { openAccessibilitySettings() }
        b.btnKill.setOnClickListener { onKill() }
        b.btnQuick.setOnClickListener { quickKill() }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        updateBar()
        load()
    }

    override fun onResume() {
        super.onResume()
        ui.post(ramTick)
        b.banner.visibility = if (KillAccessibilityService.instance == null) View.VISIBLE else View.GONE

        val r = KillController.takeResult()
        if (r != null) {
            ui.postDelayed({
                load()
                showResult(r.ok, r.skipped, r.ramBefore)
            }, 1200)
        } else if (first) {
            first = false
        } else if (!KillController.active) {
            load()
        }
    }

    override fun onPause() {
        ui.removeCallbacks(ramTick)
        super.onPause()
    }

    // ---------- RAM ----------

    private fun memInfo(): ActivityManager.MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi
    }

    private fun updateRam() {
        val m = memInfo()
        val used = (m.totalMem - m.availMem).coerceAtLeast(0L)
        val pct = if (m.totalMem > 0) (used * 100 / m.totalMem).toInt() else 0
        b.tvRamFree.text = Formatter.formatFileSize(this, m.availMem)
        b.tvRamDetail.text = getString(R.string.ram_detail, Formatter.formatFileSize(this, m.totalMem), pct)
        b.pbRam.setProgressCompat(pct, true)
        val color = when {
            pct >= 85 -> R.color.danger
            pct >= 70 -> R.color.warning
            else -> R.color.primary
        }
        b.pbRam.setIndicatorColor(getColor(color))
    }

    // ---------- Daftar ----------

    private fun load() {
        if (loading) return
        loading = true
        Thread {
            val list = AppRepo.load(applicationContext)
            runOnUiThread {
                loading = false
                all = list
                excluded.retainAll(list.map { it.pkg }.toSet())
                b.loading.visibility = View.GONE
                applyFilter()
            }
        }.start()
    }

    private fun saveExc() {
        prefs.edit().putStringSet("exc", HashSet(excluded)).apply()
    }

    private fun saveCats() {
        prefs.edit().putBoolean("incUser", incUser).putBoolean("incSystem", incSystem).apply()
    }

    private fun syncAllChip() {
        syncing = true
        b.chipAll.isChecked = incUser && incSystem
        syncing = false
    }

    /** Kotak centang Pengguna/Sistem menentukan aplikasi mana yang masuk daftar. */
    private fun inTab(a: AppItem) = (incUser && !a.system) || (incSystem && a.system)

    private fun updateCounts() {
        val run = all.filter { !it.stopped }
        b.chipAll.text = getString(R.string.filter_all_n, run.size, all.size)
        b.chipUser.text = getString(R.string.filter_user_n, run.count { !it.system }, all.count { !it.system })
        b.chipSystem.text = getString(R.string.filter_system_n, run.count { it.system }, all.count { it.system })
        b.tvRunCount.text = tab.count { !it.stopped }.toString()
    }

    private fun applyFilter() {
        tab = all.filter { inTab(it) }
        val list = if (query.isEmpty()) tab else tab.filter {
            it.label.lowercase().contains(query) || it.pkg.contains(query)
        }
        shown = list
        updateCounts()
        adapter.submitList(list) { updateBar() }
        b.empty.visibility = if (list.isEmpty() && b.loading.visibility == View.GONE) View.VISIBLE else View.GONE
        updateBar()
    }

    private fun updateBar() {
        val n = selectedItems().size
        b.tvSel.text = getString(R.string.selected_count, tab.count { it.pkg !in excluded }, tab.count { !it.stopped })
        b.btnKill.isEnabled = n > 0
        b.btnQuick.isEnabled = n > 0
        b.btnKill.text = if (n > 0) getString(R.string.btn_kill, n) else getString(R.string.btn_kill_none)
        b.cbAll.isChecked = shown.isNotEmpty() && shown.all { it.pkg !in excluded }
    }

    private fun toggleAll() {
        val vis = shown
        if (vis.isNotEmpty() && vis.all { it.pkg !in excluded }) {
            vis.forEach { excluded.add(it.pkg) }
        } else {
            vis.forEach { excluded.remove(it.pkg) }
        }
        saveExc()
        adapter.notifyItemRangeChanged(0, adapter.itemCount, AppAdapter.PAY)
        updateBar()
    }

    // ---------- Paksa berhenti ----------

    /** Yang dihentikan: hanya aplikasi berjalan pada kategori yang dicentang, kecuali yang dicentang-keluar. */
    private fun selectedItems(): List<AppItem> = tab.filter { !it.stopped && it.pkg !in excluded }

    private fun onKill() {
        val items = selectedItems()
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.toast_pick, Toast.LENGTH_SHORT).show()
            return
        }
        val sys = items.count { it.system }
        if (sys > 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dlg_sys_title)
                .setMessage(getString(R.string.dlg_sys_msg, sys))
                .setPositiveButton(R.string.dlg_go) { _, _ -> startKill(items) }
                .setNegativeButton(R.string.dlg_cancel, null)
                .show()
        } else {
            startKill(items)
        }
    }

    private fun startKill(items: List<AppItem>) {
        val before = memInfo().availMem
        b.btnKill.isEnabled = false
        Thread {
            if (RootShell.isRoot()) {
                RootShell.run(items.map { "am force-stop ${it.pkg}" })
                runOnUiThread { finishInstant(items.size, before) }
            } else {
                runOnUiThread { viaAccessibility(items, before) }
            }
        }.start()
    }

    private fun viaAccessibility(items: List<AppItem>, before: Long) {
        updateBar()
        val svc = KillAccessibilityService.instance
        if (svc == null) {
            showAccessibilityDialog()
            return
        }
        svc.startRun(items, before)
    }

    private fun finishInstant(count: Int, before: Long) {
        updateBar()
        ui.postDelayed({
            load()
            showResult(count, 0, before)
        }, 1200)
    }

    /** Hanya mematikan proses latar (tanpa layar Pengaturan); tidak butuh root/aksesibilitas. */
    private fun quickKill() {
        val items = selectedItems()
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.toast_pick, Toast.LENGTH_SHORT).show()
            return
        }
        val before = memInfo().availMem
        val am = getSystemService(ActivityManager::class.java)
        items.forEach { am.killBackgroundProcesses(it.pkg) }
        ui.postDelayed({
            val freed = (memInfo().availMem - before).coerceAtLeast(0L)
            Snackbar.make(b.root, getString(R.string.quick_done, Formatter.formatFileSize(this, freed)), Snackbar.LENGTH_LONG)
                .setAnchorView(b.bottomBar).show()
            updateRam()
            load()
        }, 1200)
    }

    private fun showResult(ok: Int, skipped: Int, before: Long) {
        val freed = (memInfo().availMem - before).coerceAtLeast(0L)
        val msg = getString(R.string.kill_done, ok, skipped, Formatter.formatFileSize(this, freed))
        Snackbar.make(b.root, msg, Snackbar.LENGTH_LONG).setAnchorView(b.bottomBar).show()
        updateRam()
    }

    private fun showAccessibilityDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dlg_acc_title)
            .setMessage(R.string.dlg_acc_msg)
            .setPositiveButton(R.string.dlg_open) { _, _ -> openAccessibilitySettings() }
            .setNegativeButton(R.string.dlg_cancel, null)
            .show()
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.dlg_acc_title, Toast.LENGTH_SHORT).show()
        }
    }
}
