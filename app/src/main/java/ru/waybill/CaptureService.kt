package ru.waybill

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CaptureService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: TextView? = null
    private var busy = false

    companion object {
        @Volatile var instance: CaptureService? = null
        private const val CH = "capture"
        private const val NID = 1

        // Подписи полей на карточке заявки. Всё, что идёт после подписи, — значение.
        private val LABELS = listOf(
            "№ Заявки", "Адрес", "Вид объекта", "Телефон", "Группа", "Содержание", "Необслуж"
        )
        private val SKIP = setOf("На карте", "Взять в работу", "Полный паспорт объекта")
    }

    override fun onServiceConnected() {
        instance = this
        createChannel()
        showOverlay()
        notify("Откройте карточку заявки и нажмите кнопку")
    }

    override fun onDestroy() {
        instance = null
        overlay?.let {
            try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {}
        }
        overlay = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) showOverlay()
    }

    override fun onInterrupt() {}

    fun capture() {
        if (busy) {
            toast("Уже считываю…")
            return
        }
        val parsed = readScreen()
        if (parsed == null) {
            toast("Не нашёл № заявки и адрес — откройте карточку заявки")
            return
        }
        busy = true
        overlay?.let {
            it.text = "…"
            it.alpha = 0.55f
        }
        toast("Считываю заявку…")
        scope.launch {
            val msg = try {
                withContext(Dispatchers.IO) {
                    Repo.get(applicationContext).addOrder(parsed.first, parsed.second)
                }
            } catch (e: Exception) {
                "Ошибка: ${e.message ?: e.javaClass.simpleName}"
            }
            busy = false
            overlay?.let {
                it.text = "ПЛ"
                it.alpha = 1f
            }
            notify(msg)
            toast(msg)
        }
    }

    private data class Item(val text: String, val rect: Rect)

    /** Окно чужого приложения: сначала активное, потом любое другое, в крайнем случае — текущее. */
    private fun pickRoot(): AccessibilityNodeInfo? {
        val wins = windows
        var pick: AccessibilityNodeInfo? = null
        var fallback: AccessibilityNodeInfo? = null
        if (wins != null) {
            for (w in wins) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) { w.recycle(); continue }
                val r = w.root
                if (r == null) { w.recycle(); continue }
                if (r.packageName == packageName) { r.recycle(); w.recycle(); continue }
                when {
                    w.isActive && pick == null -> pick = r
                    fallback == null -> fallback = r
                    else -> r.recycle()
                }
                w.recycle()
            }
        }
        return pick ?: fallback ?: rootInActiveWindow
    }

    /** Собирает все тексты окна сверху вниз и раскладывает по подписям. */
    private fun readScreen(): Pair<String, String>? {
        val root = pickRoot() ?: return null
        val items = mutableListOf<Item>()
        fun walk(n: AccessibilityNodeInfo) {
            val t = (n.text?.toString() ?: n.contentDescription?.toString()).orEmpty().trim()
            if (t.isNotEmpty()) {
                val r = Rect()
                n.getBoundsInScreen(r)
                items += Item(t, r)
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it); it.recycle() }
        }
        walk(root)
        root.recycle()
        items.sortWith(compareBy({ it.rect.top }, { it.rect.left }))

        val fields = mutableMapOf<String, StringBuilder>()
        var cur: String? = null
        for (item in items) {
            val label = LABELS.firstOrNull { item.text.startsWith(it, ignoreCase = true) }
            if (label != null) { cur = label; continue }
            if (cur == null || SKIP.any { item.text.equals(it, true) }) continue
            val sb = fields.getOrPut(cur) { StringBuilder() }
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(item.text)
        }

        val orderRaw = fields["№ Заявки"]?.toString()?.substringBefore('·')?.trim().orEmpty()
        val address = fields["Адрес"]?.toString()?.trim().orEmpty()
        if (orderRaw.isEmpty() || address.isEmpty()) return null
        return formatOrder(orderRaw) to address
    }

    /** "00001031202" -> "1031202" */
    private fun formatOrder(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return digits.trimStart('0').ifEmpty { "0" }
    }

    private fun showOverlay() {
        if (overlay != null) return
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val d = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            (64 * d).toInt(), (64 * d).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = (8 * d).toInt()
        }
        val v = TextView(this).apply {
            text = "ПЛ"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            elevation = 6 * d
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1565C0.toInt())
            }
            setOnClickListener {
                pulse()
                capture()
            }
        }
        try {
            wm.addView(v, params)
            overlay = v
        } catch (e: Exception) {
        }
    }

    /** Отклик на нажатие: сжатие, вспышка, вибрация. */
    private fun pulse() {
        val v = overlay ?: return
        v.animate().cancel()
        v.animate().scaleX(0.8f).scaleY(0.8f).setDuration(70).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
        }.start()
        (v.background?.mutate() as? GradientDrawable)?.setColor(0xFF42A5F5.toInt())
        v.postDelayed({
            (overlay?.background?.mutate() as? GradientDrawable)?.setColor(0xFF1565C0.toInt())
        }, 180)
        vibrate(25)
    }

    private fun vibrate(ms: Long) {
        val vib = getSystemService(VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(ms)
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH, "Считывание заявок", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun notify(msg: String) {
        val pi = PendingIntent.getBroadcast(
            this, 0, Intent(this, CaptureReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setContentTitle("Путевой лист")
            .setContentText(msg)
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Считать", pi)
            .build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NID, n)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
