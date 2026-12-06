package app.sucareto.onepluskey.xposed

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import app.sucareto.onepluskey.config.BackTapDetector
import app.sucareto.onepluskey.config.BackTapEvent
import app.sucareto.onepluskey.config.BackTapKind
import app.sucareto.onepluskey.config.Gesture
import app.sucareto.onepluskey.config.KeyConfig
import app.sucareto.onepluskey.config.Protocol
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal class BackTapService(
    private val config: KeyConfig,
    private val onTrigger: () -> Unit,
) : SensorEventListener {

    private companion object {
        const val SAMPLING_PERIOD_US = 2500
        const val MAX_REPORT_LATENCY_US = 50_000
        const val MAX_EVENTS = 30
        const val NS_PER_MS = 1_000_000L
        const val RATE_WINDOW_NS = 1_000_000_000L
        const val DEBUG_LEASE_MS = 2500L
    }

    private val thread = HandlerThread("OnePlusKeyBackTap").apply { start() }
    private val handler = Handler(thread.looper)
    private val started = AtomicBoolean(false)
    private val detector = BackTapDetector(::onDetectorEvent)

    private var sensorManager: SensorManager? = null
    private var sensor: Sensor? = null
    private var keyguard: KeyguardManager? = null

    @Volatile
    private var listening = false

    @Volatile
    private var screenOn = true

    @Volatile
    private var locked = false

    @Volatile
    private var debugUntil = 0L

    @Volatile
    private var rateHz = 0

    @Volatile
    private var triggers = 0

    private var rateWindowStart = 0L
    private var rateSamples = 0
    private val events = ArrayDeque<RecordedEvent>()

    private class RecordedEvent(val wallMs: Long, val kind: BackTapKind, val value: Float)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        handler.post {
            val context = SystemContext.context ?: run {
                started.set(false)
                Log.w("BackTap: no system context")
                return@post
            }
            val manager = context.getSystemService(SensorManager::class.java)
            sensorManager = manager
            sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            keyguard = context.getSystemService(KeyguardManager::class.java)
            screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
            locked = keyguardLocked() || keyguard?.isDeviceSecure == true
            val keyguardListened = listenKeyguard()
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                if (!keyguardListened) addAction(Intent.ACTION_USER_PRESENT)
            }
            runCatching {
                context.registerReceiver(object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        when (intent.action) {
                            Intent.ACTION_SCREEN_OFF -> screenOn = false
                            Intent.ACTION_SCREEN_ON -> {
                                screenOn = true
                                locked = keyguardLocked()
                            }
                            Intent.ACTION_USER_PRESENT -> {
                                screenOn = true
                                locked = false
                            }
                        }
                        update()
                    }
                }, filter, null, handler, Context.RECEIVER_EXPORTED)
            }.onFailure { Log.w("BackTap: screen receiver failed", it) }
            Log.i("BackTap started, sensor=${sensor?.name}, fifo=${sensor?.fifoMaxEventCount}")
            update()
        }
    }

    fun refresh() {
        if (started.get()) handler.post { update() }
    }

    fun setDebugging(active: Boolean) {
        debugUntil = if (active) SystemClock.elapsedRealtime() + DEBUG_LEASE_MS else 0L
    }

    private fun debugging(): Boolean = SystemClock.elapsedRealtime() < debugUntil

    private fun keyguardLocked(): Boolean = keyguard?.isKeyguardLocked ?: false

    @SuppressLint("MissingPermission")
    private fun listenKeyguard(): Boolean {
        val manager = keyguard ?: return false
        return runCatching {
            manager.addKeyguardLockedStateListener(Executor { handler.post(it) }) { isLocked ->
                locked = isLocked
                update()
            }
            Log.i("BackTap: keyguard listener registered")
        }.onFailure { Log.w("BackTap: keyguard listener failed, falling back to USER_PRESENT", it) }.isSuccess
    }

    private fun wanted(): Boolean =
        config.enabled && config.binding(Gesture.BACK_TAP).isActive && screenOn && !locked

    private fun update() {
        detector.threshold = config.backTapThreshold.toFloat()
        detector.maxGapMs = config.backTapGapMs.toLong()
        val manager = sensorManager ?: return
        val target = sensor ?: return
        val want = wanted()
        if (want && !listening) {
            detector.reset()
            rateWindowStart = 0L
            rateSamples = 0
            listening = runCatching {
                val latency = if (target.fifoMaxEventCount > 0) MAX_REPORT_LATENCY_US else 0
                manager.registerListener(this, target, SAMPLING_PERIOD_US, latency, handler)
            }.getOrElse {
                Log.w("BackTap: register failed", it)
                false
            }
            if (listening) Log.i("BackTap listening")
        } else if (!want && listening) {
            manager.unregisterListener(this)
            listening = false
            rateHz = 0
            Log.i("BackTap stopped (screenOn=$screenOn, locked=$locked)")
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values
        detector.process(event.timestamp, values[0], values[1], values[2])
        if (rateWindowStart == 0L) rateWindowStart = event.timestamp
        rateSamples++
        if (event.timestamp - rateWindowStart >= RATE_WINDOW_NS) {
            rateHz = rateSamples
            rateSamples = 0
            rateWindowStart = event.timestamp
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun onDetectorEvent(event: BackTapEvent) {
        val wallMs = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - event.timeNs) / NS_PER_MS
        synchronized(events) {
            events.addLast(RecordedEvent(wallMs, event.kind, event.value))
            while (events.size > MAX_EVENTS) events.removeFirst()
        }
        if (event.kind != BackTapKind.TRIGGERED) return
        triggers++
        if (debugging()) {
            Log.i("BackTap triggered while debugging, gap=${event.value.toInt()}ms")
            return
        }
        if (keyguardLocked()) {
            Log.i("BackTap triggered while locked, ignored")
            locked = true
            update()
            return
        }
        Log.i("BackTap triggered, gap=${event.value.toInt()}ms")
        onTrigger()
    }

    fun report(): Bundle {
        val snapshot = synchronized(events) { events.toList() }
        return Bundle().apply {
            putBoolean(Protocol.EXTRA_LISTENING, listening)
            putBoolean(Protocol.EXTRA_ENABLED, config.enabled)
            putBoolean(Protocol.EXTRA_BOUND, config.binding(Gesture.BACK_TAP).isActive)
            putBoolean(Protocol.EXTRA_SCREEN_ON, screenOn)
            putBoolean(Protocol.EXTRA_LOCKED, locked)
            putString(Protocol.EXTRA_SENSOR, sensor?.name)
            putInt(Protocol.EXTRA_RATE_HZ, if (listening) rateHz else 0)
            putInt(Protocol.EXTRA_TRIGGERS, triggers)
            putInt(Protocol.EXTRA_THRESHOLD, config.backTapThreshold)
            putInt(Protocol.EXTRA_GAP_MS, config.backTapGapMs)
            putLongArray(Protocol.EXTRA_EVENT_TIMES, LongArray(snapshot.size) {
                snapshot[it].wallMs
            })
            putStringArray(Protocol.EXTRA_EVENT_KINDS, Array(snapshot.size) { snapshot[it].kind.id })
            putFloatArray(Protocol.EXTRA_EVENT_VALUES, FloatArray(snapshot.size) { snapshot[it].value })
        }
    }
}
