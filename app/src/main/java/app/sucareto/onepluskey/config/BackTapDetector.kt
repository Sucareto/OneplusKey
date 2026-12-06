package app.sucareto.onepluskey.config

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

enum class BackTapKind(val id: String) {
    TAP("tap"),
    TRIGGERED("triggered"),
    MOVING("moving"),
    RESTING_FLAT("flat"),
    TOO_MANY("too_many"),
    WEAK("weak"),
    OFF_AXIS("off_axis"),
    TOO_SLOW("too_slow");

    companion object {
        fun fromId(id: String?): BackTapKind? = entries.firstOrNull { it.id == id }
    }
}

data class BackTapEvent(val timeNs: Long, val kind: BackTapKind, val value: Float)

class BackTapDetector(private val onEvent: (BackTapEvent) -> Unit) {

    private companion object {
        const val MS = 1_000_000L
        const val BASELINE_TAU_NS = 50 * MS
        const val REFRACTORY_NS = 100 * MS
        const val PRE_WINDOW_START_NS = 400 * MS
        const val PRE_WINDOW_END_NS = 30 * MS
        const val PRE_MOTION_LIMIT = 2.5f
        const val POST_START_NS = 100 * MS
        const val POST_END_NS = 250 * MS
        const val FLAT_Z = 9.0f
        const val FLAT_XY = 1.5f
        const val DOMINANCE = 1.5f
        const val PEAK_WINDOW_NS = 15 * MS
        const val WEAK_RATIO = 0.6f
        const val SLOW_REPORT_NS = 1500 * MS
    }

    @Volatile
    var threshold: Float = ConfigKeys.DEFAULT_BACK_TAP_THRESHOLD.toFloat()

    @Volatile
    var maxGapMs: Long = ConfigKeys.DEFAULT_BACK_TAP_GAP_MS.toLong()

    var highPassX = 0f
        private set
    var highPassY = 0f
        private set
    var highPassZ = 0f
        private set

    private val base = FloatArray(3)
    private var lastNs = Long.MIN_VALUE

    private val historyTime = LongArray(512)
    private val historyMag = FloatArray(512)
    private var historyHead = 0
    private var historySize = 0

    private var refractoryUntil = Long.MIN_VALUE
    private var peakStart = Long.MIN_VALUE
    private var peakZ = 0f
    private var peakXY = 0f
    private var lastTap = Long.MIN_VALUE
    private var suppressUntil = Long.MIN_VALUE
    private var firstTap = Long.MIN_VALUE
    private var firstPreMotion = 0f
    private var pendingFirst = Long.MIN_VALUE
    private var pendingSecond = Long.MIN_VALUE
    private val postSum = FloatArray(3)
    private var postCount = 0

    fun reset() {
        lastNs = Long.MIN_VALUE
        historySize = 0
        refractoryUntil = Long.MIN_VALUE
        peakStart = Long.MIN_VALUE
        lastTap = Long.MIN_VALUE
        suppressUntil = Long.MIN_VALUE
        firstTap = Long.MIN_VALUE
        pendingSecond = Long.MIN_VALUE
    }

    fun process(timeNs: Long, x: Float, y: Float, z: Float) {
        if (lastNs == Long.MIN_VALUE || timeNs <= lastNs) {
            if (lastNs == Long.MIN_VALUE) {
                base[0] = x; base[1] = y; base[2] = z
            }
            lastNs = timeNs
            return
        }
        val dt = (timeNs - lastNs).toFloat()
        lastNs = timeNs
        val alpha = dt / (BASELINE_TAU_NS + dt)
        highPassX = x - base[0]
        highPassY = y - base[1]
        highPassZ = z - base[2]
        base[0] += alpha * highPassX
        base[1] += alpha * highPassY
        base[2] += alpha * highPassZ
        val magnitude = sqrt(highPassX * highPassX + highPassY * highPassY + highPassZ * highPassZ)
        remember(timeNs, magnitude)

        if (pendingSecond != Long.MIN_VALUE) collectPost(timeNs, x, y, z)

        if (peakStart != Long.MIN_VALUE) {
            if (highPassZ > peakZ) {
                peakZ = highPassZ
                peakXY = max(abs(highPassX), abs(highPassY))
            }
            if (timeNs - peakStart >= PEAK_WINDOW_NS) finishPeak()
        } else if (timeNs >= refractoryUntil && highPassZ > threshold * WEAK_RATIO) {
            peakStart = timeNs
            peakZ = highPassZ
            peakXY = max(abs(highPassX), abs(highPassY))
            refractoryUntil = timeNs + REFRACTORY_NS
        }
    }

    private fun finishPeak() {
        val start = peakStart
        peakStart = Long.MIN_VALUE
        when {
            peakZ < threshold -> onEvent(BackTapEvent(start, BackTapKind.WEAK, peakZ))
            peakZ <= DOMINANCE * peakXY -> onEvent(BackTapEvent(start, BackTapKind.OFF_AXIS, peakZ))
            else -> {
                onEvent(BackTapEvent(start, BackTapKind.TAP, peakZ))
                onTap(start)
            }
        }
    }

    private fun onTap(timeNs: Long) {
        val maxGapNs = maxGapMs * MS
        val previous = lastTap
        lastTap = timeNs
        if (timeNs < suppressUntil) {
            suppressUntil = timeNs + maxGapNs
            lastTap = Long.MIN_VALUE
            return
        }
        if (pendingSecond != Long.MIN_VALUE) {
            pendingSecond = Long.MIN_VALUE
            suppressUntil = timeNs + maxGapNs
            lastTap = Long.MIN_VALUE
            onEvent(BackTapEvent(timeNs, BackTapKind.TOO_MANY, 3f))
            return
        }
        if (firstTap != Long.MIN_VALUE && timeNs - firstTap <= maxGapNs) {
            val first = firstTap
            firstTap = Long.MIN_VALUE
            if (firstPreMotion > PRE_MOTION_LIMIT) {
                lastTap = Long.MIN_VALUE
                onEvent(BackTapEvent(timeNs, BackTapKind.MOVING, firstPreMotion))
                return
            }
            lastTap = Long.MIN_VALUE
            pendingFirst = first
            pendingSecond = timeNs
            postSum.fill(0f)
            postCount = 0
            return
        }
        if (previous != Long.MIN_VALUE && timeNs - previous in (maxGapNs + 1)..SLOW_REPORT_NS) {
            onEvent(BackTapEvent(timeNs, BackTapKind.TOO_SLOW, ((timeNs - previous) / MS).toFloat()))
        }
        firstTap = timeNs
        firstPreMotion = preMotion(timeNs)
    }

    private fun collectPost(timeNs: Long, x: Float, y: Float, z: Float) {
        val elapsed = timeNs - pendingSecond
        if (elapsed < POST_START_NS) return
        if (elapsed <= POST_END_NS) {
            postSum[0] += x; postSum[1] += y; postSum[2] += z
            postCount++
            return
        }
        val gapMs = ((pendingSecond - pendingFirst) / MS).toFloat()
        pendingSecond = Long.MIN_VALUE
        if (postCount > 0) {
            val gx = postSum[0] / postCount
            val gy = postSum[1] / postCount
            val gz = postSum[2] / postCount
            if (gz > FLAT_Z && abs(gx) < FLAT_XY && abs(gy) < FLAT_XY) {
                onEvent(BackTapEvent(timeNs, BackTapKind.RESTING_FLAT, gz))
                return
            }
        }
        onEvent(BackTapEvent(timeNs, BackTapKind.TRIGGERED, gapMs))
    }

    private fun remember(timeNs: Long, magnitude: Float) {
        historyTime[historyHead] = timeNs
        historyMag[historyHead] = magnitude
        historyHead = (historyHead + 1) % historyTime.size
        if (historySize < historyTime.size) historySize++
    }

    private fun preMotion(timeNs: Long): Float {
        var peak = 0f
        for (i in 0 until historySize) {
            val index = (historyHead - 1 - i + historyTime.size) % historyTime.size
            val age = timeNs - historyTime[index]
            if (age > PRE_WINDOW_START_NS) break
            if (age >= PRE_WINDOW_END_NS) peak = max(peak, historyMag[index])
        }
        return peak
    }
}
