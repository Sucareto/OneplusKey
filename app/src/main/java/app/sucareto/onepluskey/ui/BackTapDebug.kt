package app.sucareto.onepluskey.ui

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import app.sucareto.onepluskey.config.BackTapDetector
import app.sucareto.onepluskey.config.BackTapKind
import app.sucareto.onepluskey.config.Protocol

data class DebugEvent(val wallMs: Long, val kind: BackTapKind, val value: Float)

data class SystemReport(
    val listening: Boolean,
    val enabled: Boolean,
    val bound: Boolean,
    val screenOn: Boolean,
    val locked: Boolean,
    val sensor: String?,
    val rateHz: Int,
    val triggers: Int,
    val threshold: Int,
    val gapMs: Int,
    val events: List<DebugEvent>,
) {
    companion object {
        fun from(intent: Intent): SystemReport {
            val times = intent.getLongArrayExtra(Protocol.EXTRA_EVENT_TIMES) ?: LongArray(0)
            val kinds = intent.getStringArrayExtra(Protocol.EXTRA_EVENT_KINDS) ?: emptyArray()
            val values = intent.getFloatArrayExtra(Protocol.EXTRA_EVENT_VALUES) ?: FloatArray(0)
            val count = minOf(times.size, kinds.size, values.size)
            val events = (0 until count).mapNotNull { i ->
                BackTapKind.fromId(kinds[i])?.let { DebugEvent(times[i], it, values[i]) }
            }
            return SystemReport(
                listening = intent.getBooleanExtra(Protocol.EXTRA_LISTENING, false),
                enabled = intent.getBooleanExtra(Protocol.EXTRA_ENABLED, false),
                bound = intent.getBooleanExtra(Protocol.EXTRA_BOUND, false),
                screenOn = intent.getBooleanExtra(Protocol.EXTRA_SCREEN_ON, false),
                locked = intent.getBooleanExtra(Protocol.EXTRA_LOCKED, false),
                sensor = intent.getStringExtra(Protocol.EXTRA_SENSOR),
                rateHz = intent.getIntExtra(Protocol.EXTRA_RATE_HZ, 0),
                triggers = intent.getIntExtra(Protocol.EXTRA_TRIGGERS, 0),
                threshold = intent.getIntExtra(Protocol.EXTRA_THRESHOLD, 0),
                gapMs = intent.getIntExtra(Protocol.EXTRA_GAP_MS, 0),
                events = events,
            )
        }
    }
}

class BackTapProbe(context: Context) : SensorEventListener {
    companion object {
        const val CAPACITY = 800
        private const val MAX_EVENTS = 30
        private const val NS_PER_MS = 1_000_000L
        private const val RATE_WINDOW_NS = 1_000_000_000L
    }

    private val manager: SensorManager? = context.getSystemService(SensorManager::class.java)
    val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    private val detector = BackTapDetector { event ->
        if (event.kind == BackTapKind.TRIGGERED) {
            vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
        }
        val wall = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - event.timeNs) / NS_PER_MS
        events.add(0, DebugEvent(wall, event.kind, event.value))
        while (events.size > MAX_EVENTS) events.removeAt(events.lastIndex)
    }

    val events = mutableStateListOf<DebugEvent>()
    var rateHz by mutableIntStateOf(0)
        private set

    val samples = FloatArray(CAPACITY)
    var head = 0
        private set

    private var rateWindowStart = 0L
    private var rateSamples = 0

    fun setParams(threshold: Int, gapMs: Int) {
        detector.threshold = threshold.toFloat()
        detector.maxGapMs = gapMs.toLong()
    }

    fun start() {
        val target = sensor ?: return
        detector.reset()
        rateWindowStart = 0L
        rateSamples = 0
        rateHz = 0
        manager?.registerListener(this, target, SensorManager.SENSOR_DELAY_FASTEST)
    }

    fun stop() {
        manager?.unregisterListener(this)
    }

    fun clear() {
        events.clear()
    }

    fun peak(): Float = samples.max()

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values
        detector.process(event.timestamp, values[0], values[1], values[2])
        samples[head] = detector.highPassZ
        head = (head + 1) % CAPACITY
        if (rateWindowStart == 0L) rateWindowStart = event.timestamp
        rateSamples++
        if (event.timestamp - rateWindowStart >= RATE_WINDOW_NS) {
            rateHz = rateSamples
            rateSamples = 0
            rateWindowStart = event.timestamp
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
