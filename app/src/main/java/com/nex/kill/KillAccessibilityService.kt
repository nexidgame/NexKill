package com.nex.kill

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import com.google.android.material.progressindicator.CircularProgressIndicator

/**
 * Membuka layar Info aplikasi tiap paket, menekan "Paksa berhenti" lalu konfirmasi OK.
 * Dipakai bila perangkat tidak root.
 */
class KillAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: KillAccessibilityService? = null

        private const val CH = "kill_progress"
        private const val NOTIF_ID = 1001
        private const val ACTION_CANCEL = "com.nex.kill.CANCEL"

        private val FORCE = listOf(
            "force stop", "force close", "paksa berhenti", "berhenti paksa", "hentikan paksa",
            "paksa henti", "forzar detención", "forcer l'arrêt", "beenden erzwingen",
            "forçar parada", "принудительно остановить", "强行停止", "强制停止", "強制停止", "강제 종료"
        )
        private val CONFIRM = listOf(
            "ok", "oke", "yes", "ya", "确定", "确认", "확인",
            "force stop", "paksa berhenti", "berhenti paksa", "hentikan paksa", "强行停止", "强制停止"
        )
    }

    private val h = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var ring: CircularProgressIndicator? = null
    private var tvPct: TextView? = null
    private var tvName: TextView? = null
    private var phase = 0 // 0 = cari tombol Paksa berhenti, 1 = cari konfirmasi
    private var phaseStart = 0L
    private var cancelReceiver: BroadcastReceiver? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        if (KillController.active) finishRun()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    fun startRun(items: List<AppItem>, ramBefore: Long) {
        if (KillController.active || items.isEmpty()) return
        KillController.begin(items, ramBefore)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                finishRun(false)
            }
        }
        try {
            registerReceiver(r, IntentFilter(ACTION_CANCEL), Context.RECEIVER_NOT_EXPORTED)
            cancelReceiver = r
        } catch (e: Exception) {
            cancelReceiver = null
        }
        showOverlay()
        next()
    }

    private fun next() {
        val c = KillController
        if (!c.active) return
        if (c.index >= c.queue.size) {
            finishRun()
            return
        }
        val item = c.queue[c.index]
        phase = 0
        phaseStart = SystemClock.uptimeMillis()
        val pct = (c.index + 1) * 100 / c.queue.size
        ring?.setProgressCompat(pct, true)
        tvPct?.text = "$pct%"
        tvName?.text = item.label
        postProgress(pct, item.label)
        try {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", item.pkg, null))
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            startActivity(i)
        } catch (e: Exception) {
            advance(false)
            return
        }
        h.postDelayed(tick, 400)
    }

    private fun advance(success: Boolean) {
        val c = KillController
        if (success) c.ok++ else c.skipped++
        c.index++
        h.postDelayed({ next() }, if (success) 600L else 150L)
    }

    private val tick = object : Runnable {
        override fun run() {
            val c = KillController
            if (!c.active) return
            val now = SystemClock.uptimeMillis()
            val root = rootInActiveWindow
            if (root != null && root.packageName?.toString() != packageName) {
                if (phase == 0) {
                    val label = c.queue.getOrNull(c.index)?.label.orEmpty()
                    // Pastikan layar yang terbuka memang milik aplikasi target (bukan layar sebelumnya).
                    val pageOk = now - phaseStart > 1500 || hasText(root, label)
                    val btn = if (pageOk) findForceStop(root) else null
                    if (btn != null) {
                        if (btn.isEnabled) {
                            clickNode(btn)
                            phase = 1
                            phaseStart = now
                        } else if (now - phaseStart > 2000) {
                            advance(false) // tombol nonaktif: sudah berhenti / tidak bisa dihentikan
                            return
                        }
                    }
                } else {
                    val ok = findConfirm(root)
                    if (ok != null) {
                        clickNode(ok)
                        advance(true)
                        return
                    }
                }
            }
            val limit = if (phase == 0) 7000L else 3000L
            if (now - phaseStart > limit) {
                advance(false)
                return
            }
            h.postDelayed(this, 300)
        }
    }

    private fun hasText(root: AccessibilityNodeInfo, t: String): Boolean =
        t.isNotEmpty() && root.findAccessibilityNodeInfosByText(t).isNotEmpty()

    private fun findForceStop(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("com.android.settings:id/right_button")
            .firstOrNull()?.let { return it }
        for (t in FORCE) {
            val hit = root.findAccessibilityNodeInfosByText(t).firstOrNull {
                it.isClickable || it.className?.toString()?.contains("Button") == true
            }
            if (hit != null) return hit
        }
        return null
    }

    private fun findConfirm(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("android:id/button1")
            .firstOrNull { it.isEnabled }?.let { return it }
        for (t in CONFIRM) {
            val hit = root.findAccessibilityNodeInfosByText(t).firstOrNull {
                val txt = it.text?.toString()?.trim()
                val id = it.viewIdResourceName.orEmpty()
                txt.equals(t, ignoreCase = true) && !id.startsWith("com.android.settings:id/") &&
                    (it.isClickable || it.className?.toString()?.contains("Button") == true)
            }
            if (hit != null) return hit
        }
        return null
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        while (x != null) {
            if (x.isClickable && x.isEnabled) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            x = x.parent
        }
        return false
    }

    private fun finishRun(openApp: Boolean = true) {
        h.removeCallbacksAndMessages(null)
        val wasActive = KillController.active
        if (wasActive) KillController.finish()
        cancelReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
                // sudah dilepas
            }
        }
        cancelReceiver = null
        if (wasActive) postDone()
        if (openApp) {
            try {
                startActivity(
                    Intent(this, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                )
            } catch (e: Exception) {
                // diabaikan: pengguna bisa membuka Nex Kill manual
            }
        }
        hideOverlay()
    }

    // ---------- Notifikasi progres (horizontal) saat berjalan di latar belakang ----------

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CH, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun postProgress(pct: Int, label: String) {
        try {
            ensureChannel()
            val open = PendingIntent.getActivity(
                this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val cancel = PendingIntent.getBroadcast(
                this, 1, Intent(ACTION_CANCEL).setPackage(packageName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat_kill)
                .setContentTitle(getString(R.string.kill_title))
                .setContentText("$pct% • $label")
                .setProgress(100, pct, false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(0, getString(R.string.kill_cancel), cancel)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        } catch (e: Exception) {
            // notifikasi tidak wajib
        }
    }

    private fun postDone() {
        try {
            ensureChannel()
            val c = KillController
            val n = Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat_kill)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notif_done, c.ok, c.skipped))
                .setAutoCancel(true)
                .setTimeoutAfter(6000)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        } catch (e: Exception) {
            // notifikasi tidak wajib
        }
    }

    private fun showOverlay() {
        if (overlay != null) return
        try {
            val ctx = ContextThemeWrapper(this, R.style.Theme_NexKill)
            val v = LayoutInflater.from(ctx).inflate(R.layout.overlay_progress, null)
            ring = v.findViewById<CircularProgressIndicator>(R.id.ring)
            tvPct = v.findViewById<TextView>(R.id.tvPct)
            tvName = v.findViewById<TextView>(R.id.tvName)
            v.findViewById<View>(R.id.btnCancel).setOnClickListener { finishRun() }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(v, lp)
            overlay = v
        } catch (e: Exception) {
            overlay = null
            ring = null
            tvPct = null
            tvName = null
        }
    }

    private fun hideOverlay() {
        val v = overlay
        if (v != null) {
            try {
                (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v)
            } catch (e: Exception) {
                // sudah dilepas
            }
        }
        overlay = null
        ring = null
        tvPct = null
        tvName = null
    }
}
