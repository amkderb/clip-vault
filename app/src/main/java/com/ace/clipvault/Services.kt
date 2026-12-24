package com.ace.clipvault

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ComponentName
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Bundle
import android.os.Looper
import android.service.chooser.ChooserTarget
import android.service.chooser.ChooserTargetService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat

const val ACTION_REFRESH = "com.ace.clipvault.ACTION_REFRESH"
const val ACTION_COPY_PINNED = "com.ace.clipvault.ACTION_COPY_PINNED"
const val ACTION_CAPTURE_NOW = "com.ace.clipvault.ACTION_CAPTURE_NOW"
const val ACTION_LOCK = "com.ace.clipvault.ACTION_LOCK"
const val ACTION_COPY_CLIP = "com.ace.clipvault.ACTION_COPY_CLIP"
const val ACTION_REMINDER = "com.ace.clipvault.ACTION_REMINDER"
const val CH_WATCH = "cv_watch"
const val CH_REMIND = "cv_remind"
const val NOTIF_ID = 11
const val ACTION_CLEAR_CLIPBOARD = "com.ace.clipvault.ACTION_CLEAR_CLIPBOARD"

object ClipClear {
    fun schedule(ctx: Context, expected: String, sec: Int) {
        try {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val i = baseIntent(ctx).putExtra("expect", expected)
            val pi = PendingIntent.getBroadcast(ctx, 77, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + sec * 1000L, pi)
        } catch (_: Throwable) {
        }
    }

    fun cancel(ctx: Context) {
        try {
            val pi = PendingIntent.getBroadcast(ctx, 77, baseIntent(ctx), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            ctx.getSystemService(AlarmManager::class.java)?.cancel(pi)
        } catch (_: Throwable) {
        }
    }

    private fun baseIntent(ctx: Context): Intent = Intent(ctx, ClipClearReceiver::class.java).setAction(ACTION_CLEAR_CLIPBOARD)
}

class ClipClearReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return
            if (!cm.hasPrimaryClip()) return
            val data = cm.primaryClip ?: return
            val label = data.description?.label?.toString() ?: ""
            if (label != "Clip Vault") return
            if (data.itemCount <= 0) return
            val txt = data.getItemAt(0).text?.toString() ?: ""
            val expect = intent?.getStringExtra("expect") ?: ""
            if (expect.isNotEmpty() && txt != expect) return
            if (Build.VERSION.SDK_INT >= 28) {
                cm.clearPrimaryClip()
            } else {
                @Suppress("DEPRECATION")
                cm.setPrimaryClip(ClipData.newPlainText("Clip Vault", ""))
            }
            ClipStore.get(context).lastSelfCopy = ""
        } catch (_: Throwable) {
        }
    }
}

object Reminders {
    fun schedule(ctx: Context, clipId: String, at: Long) {
        val whenAt = maxOf(at, System.currentTimeMillis() + 1000L)
        try {
            val am = ctx.getSystemService(AlarmManager::class.java) ?: return
            val pi = pending(ctx, clipId)
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenAt, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenAt, pi)
            }
        } catch (_: Throwable) {
            try {
                ctx.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC_WAKEUP, whenAt, pending(ctx, clipId))
            } catch (_: Throwable) {
            }
        }
    }

    fun cancel(ctx: Context, clipId: String) {
        try {
            ctx.getSystemService(AlarmManager::class.java)?.cancel(pending(ctx, clipId))
        } catch (_: Throwable) {
        }
    }

    private fun pending(ctx: Context, clipId: String): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_REMINDER).putExtra("clipId", clipId)
        return PendingIntent.getBroadcast(ctx, clipId.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

object WatcherCtl {
    fun start(ctx: Context) {
        try {
            val i = Intent(ctx, ClipboardWatcherService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        } catch (_: Throwable) {
        }
    }

    fun stop(ctx: Context) {
        try {
            ctx.stopService(Intent(ctx, ClipboardWatcherService::class.java))
        } catch (_: Throwable) {
        }
    }

    fun sync(ctx: Context) {
        val s = ClipStore.get(ctx)
        if (s.hasVault && s.watchOn) start(ctx) else stop(ctx)
    }
}

class ClipboardWatcherService : Service() {
    private lateinit var store: ClipStore
    private lateinit var cm: ClipboardManager
    private val handler = Handler(Looper.getMainLooper())
    private var lastSeen: String = ""
    private var lastNotifSig: String = ""
    private var sensorManager: SensorManager? = null
    private var shakeListener: SensorEventListener? = null
    private var lastShakeAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            pollOnce()
            handler.postDelayed(this, 1200)
        }
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { pollOnce() }

    override fun onCreate() {
        super.onCreate()
        store = ClipStore.get(this)
        cm = getSystemService(ClipboardManager::class.java)
        createChannel()
        startForeground(NOTIF_ID, buildNotification())
        try { cm.addPrimaryClipChangedListener(clipListener) } catch (_: Throwable) {}
        handler.post(tick)
        if (store.shakeOn) startShake()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REFRESH) updateNotification()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try { cm.removePrimaryClipChangedListener(clipListener) } catch (_: Throwable) {}
        handler.removeCallbacks(tick)
        stopShake()
        super.onDestroy()
    }

    private fun createChannel() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH_WATCH) == null) {
                val ch = NotificationChannel(CH_WATCH, "Clipboard watcher", NotificationManager.IMPORTANCE_LOW)
                ch.description = "Shows that Clip Vault is watching the clipboard, with the pinned clip"
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        } catch (_: Throwable) {
        }
    }

    private fun openIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(this, 20, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionPi(requestCode: Int, action: String): PendingIntent {
        val i = Intent(this, ClipActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(this, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildNotification(): Notification {
        val pinned = store.clips.firstOrNull { it.pinned && !it.hidden }
        val b = NotificationCompat.Builder(this, CH_WATCH)
            .setSmallIcon(R.drawable.ic_stat_clip)
            .setContentTitle("Clip Vault is watching your clipboard")
            .setContentIntent(openIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (pinned != null && store.notifyPinned) {
            val label = if (pinned.imagePath != null) "Image clip" else pinned.displayName()
            b.setContentText("[SYSTEM] Pinned: $label")
            if (pinned.imagePath == null) {
                b.addAction(0, "COPY PINNED", actionPi(21, ACTION_COPY_PINNED))
            }
        } else {
            b.setContentText("[SYSTEM] ${store.clips.size} clips saved")
        }
        b.addAction(0, "SAVE NOW", actionPi(22, ACTION_CAPTURE_NOW))
        val noteIntent = Intent(this, MainActivity::class.java)
            .setAction("com.ace.clipvault.ACTION_QUICK_NOTE")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        b.addAction(0, "NOTE", PendingIntent.getActivity(this, 23, noteIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        return b.build()
    }

    private fun updateNotification() {
        try {
            val pinned = store.clips.firstOrNull { it.pinned && !it.hidden }
            val sig = "${store.clips.size}|${pinned?.id}|${pinned?.title}|${pinned?.text?.take(30)}|${store.notifyPinned}"
            if (sig == lastNotifSig) return
            lastNotifSig = sig
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildNotification())
        } catch (_: Throwable) {
        }
    }

    private fun pollOnce() {
        try {
            if (store.hasVault && store.watchOn) {
                store.sweepExpired()
                if (cm.hasPrimaryClip()) {
                    val data = cm.primaryClip
                    val label = data?.description?.label?.toString() ?: ""
                    if (label != "Clip Vault" && data != null && data.itemCount > 0) {
                        val item = data.getItemAt(0)
                        val uri = item.uri
                        if (uri != null) {
                            val key = "uri:" + uri.toString()
                            if (key != lastSeen) {
                                lastSeen = key
                                store.captureImage(uri, "Clipboard")
                            }
                        } else {
                            val txt = item.text?.toString() ?: item.coerceToText(this)?.toString() ?: ""
                            if (txt.isNotBlank() && txt != lastSeen) {
                                lastSeen = txt
                                store.captureText(txt, "Clipboard")
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        updateNotification()
    }

    private fun startShake() {
        try {
            sensorManager = getSystemService(SensorManager::class.java)
            val acc = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            shakeListener = object : SensorEventListener {
                private var lastX = 0f
                private var lastY = 0f
                private var lastZ = 0f
                private var lastAt = 0L
                override fun onSensorChanged(event: SensorEvent) {
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    val now = System.currentTimeMillis()
                    if (now - lastAt > 120) {
                        val dx = x - lastX
                        val dy = y - lastY
                        val dz = z - lastZ
                        val speed = kotlin.math.sqrt((dx * dx + dy * dy + dz * dz).toDouble())
                        if (speed > 13.0 && now - lastShakeAt > 2600) {
                            lastShakeAt = now
                            store.captureClipboard("Shake")
                            store.feedback(true)
                        }
                        lastX = x; lastY = y; lastZ = z; lastAt = now
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            sensorManager?.registerListener(shakeListener, acc, SensorManager.SENSOR_DELAY_UI)
        } catch (_: Throwable) {
        }
    }

    private fun stopShake() {
        try {
            if (shakeListener != null) sensorManager?.unregisterListener(shakeListener)
        } catch (_: Throwable) {
        }
        shakeListener = null
    }
}

class ClipAccessibilityService : AccessibilityService() {
    private var lastText = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            val info = AccessibilityServiceInfo()
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            info.notificationTimeout = 400
            serviceInfo = info
        } catch (_: Throwable) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val store = ClipStore.get(this)
        if (!store.hasVault || !store.watchOn) return
        try {
            val cm = getSystemService(ClipboardManager::class.java)
            if (cm != null && cm.hasPrimaryClip()) {
                val data = cm.primaryClip
                val label = data?.description?.label?.toString() ?: ""
                if (label != "Clip Vault" && data != null && data.itemCount > 0) {
                    val txt = data.getItemAt(0).text?.toString() ?: ""
                    if (txt.isNotBlank() && txt != lastText) {
                        lastText = txt
                        store.main.post { store.captureText(txt, "Clipboard") }
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    override fun onInterrupt() {}
}

class ClipTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        try { qsTile?.label = "Save clipboard" } catch (_: Throwable) {}
    }

    override fun onClick() {
        super.onClick()
        val store = ClipStore.get(this)
        val ok = tryReadClipboard(store)
        if (!ok) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("capture_now", true)
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    val pi = PendingIntent.getActivity(this, 30, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(i)
                }
            } catch (_: Throwable) {
            }
        } else {
            store.lastMsg = "[SYSTEM] Clipboard saved"
        }
        try {
            val t: Tile? = qsTile
            if (t != null) {
                t.label = "Save clipboard"
                t.state = Tile.STATE_INACTIVE
            }
        } catch (_: Throwable) {
        }
    }

    private fun tryReadClipboard(store: ClipStore): Boolean {
        return try {
            val cm = getSystemService(ClipboardManager::class.java) ?: return false
            if (!cm.hasPrimaryClip()) return false
            val data = cm.primaryClip ?: return false
            val label = data.description?.label?.toString() ?: ""
            if (label == "Clip Vault") return false
            if (data.itemCount <= 0) return false
            val item = data.getItemAt(0)
            val uri = item.uri
            if (uri != null) return store.captureImage(uri, "Quick tile") != null
            val txt = item.text?.toString() ?: item.coerceToText(this)?.toString() ?: ""
            if (txt.isBlank()) return false
            return store.captureText(txt, "Quick tile") != null
        } catch (_: Throwable) {
            false
        }
    }
}

class ClipActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = ClipStore.get(context)
        when (intent?.action) {
            ACTION_COPY_PINNED -> {
                val pinned = store.clips.firstOrNull { it.pinned && !it.hidden && it.imagePath == null }
                if (pinned != null) store.copyClip(pinned.id)
            }
            ACTION_CAPTURE_NOW -> {
                val ok = store.captureClipboard("Notification")
                if (!ok) {
                    try {
                        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("capture_now", true)
                        context.startActivity(i)
                    } catch (_: Throwable) {
                    }
                }
            }
            ACTION_COPY_CLIP -> {
                val id = intent.getStringExtra("clipId")
                if (!id.isNullOrBlank()) store.copyClip(id)
            }
            ACTION_LOCK -> store.lock()
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val clipId = intent?.getStringExtra("clipId") ?: return
        val store = ClipStore.get(context)
        val clip = store.find(clipId)
        store.reminderFired(clipId)
        if (clip == null) return
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH_REMIND) == null) {
                val ch = NotificationChannel(CH_REMIND, "Clip reminders", NotificationManager.IMPORTANCE_HIGH)
                ch.description = "Reminders you set on a clip"
                nm.createNotificationChannel(ch)
            }
            val open = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("open_clip", clipId)
            val openPi = PendingIntent.getActivity(context, 60, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val text = if (clip.imagePath != null) "Image clip - tap to open" else clip.text.take(400)
            val b = NotificationCompat.Builder(context, CH_REMIND)
                .setSmallIcon(R.drawable.ic_stat_clip)
                .setContentTitle("[SYSTEM] Clip reminder")
                .setContentText(if (clip.imagePath != null) "Image clip" else clip.displayName())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
            if (clip.imagePath == null) {
                val cpi = PendingIntent.getBroadcast(
                    context, 61,
                    Intent(context, ClipActionReceiver::class.java).setAction(ACTION_COPY_CLIP).putExtra("clipId", clipId),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                b.addAction(0, "COPY", cpi)
            }
            nm.notify(500 + (Math.abs(clipId.hashCode()) % 400), b.build())
        } catch (_: Throwable) {
        }
    }
}

class ScreenOffReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_SCREEN_OFF) {
            val store = ClipStore.get(context)
            if (store.hasVault && store.lockOnLeave) store.lock()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            val store = ClipStore.get(context)
            if (store.hasVault && store.watchOn) WatcherCtl.start(context)
            store.rescheduleReminders()
        }
    }
}

@Suppress("DEPRECATION")
class ClipShareTargetService : ChooserTargetService() {
    override fun onGetChooserTargets(targetActivityName: ComponentName?, matchedIntentFilter: IntentFilter?): MutableList<ChooserTarget> {
        val out = mutableListOf<ChooserTarget>()
        try {
            val icon = Icon.createWithResource(this, R.mipmap.ic_launcher)
            out.add(ChooserTarget("Save to Clip Vault", icon, 1f, ComponentName(this, MainActivity::class.java), Bundle.EMPTY))
        } catch (_: Throwable) {
        }
        return out
    }
}
