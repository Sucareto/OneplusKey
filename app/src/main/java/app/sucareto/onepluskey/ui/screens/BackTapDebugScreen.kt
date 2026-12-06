package app.sucareto.onepluskey.ui.screens

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.sucareto.onepluskey.R
import app.sucareto.onepluskey.config.BackTapKind
import app.sucareto.onepluskey.config.ConfigKeys
import app.sucareto.onepluskey.config.Protocol
import app.sucareto.onepluskey.ui.BackTapProbe
import app.sucareto.onepluskey.ui.DebugEvent
import app.sucareto.onepluskey.ui.SystemReport
import app.sucareto.onepluskey.ui.components.SectionHeader
import app.sucareto.onepluskey.ui.components.SliderRow
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val QUERY_INTERVAL_MS = 1000L
private const val MAX_MISSED_REPLIES = 3
private const val VISIBLE_EVENTS = 10
private const val CHART_RANGE = 40f
private val timeFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTapDebugScreen(
    savedThreshold: Int,
    savedGapMs: Int,
    configurable: Boolean,
    onSave: (Int, Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var threshold by rememberSaveable { mutableIntStateOf(savedThreshold) }
    var gapMs by rememberSaveable { mutableIntStateOf(savedGapMs) }
    val probe = remember { BackTapProbe(context) }
    var report by remember { mutableStateOf<SystemReport?>(null) }
    var missed by remember { mutableIntStateOf(MAX_MISSED_REPLIES) }

    BackHandler(onBack = onBack)

    LaunchedEffect(threshold, gapMs) { probe.setParams(threshold, gapMs) }

    LifecycleStartEffect(probe) {
        probe.start()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (sentFromUid != Process.SYSTEM_UID) return
                report = SystemReport.from(intent)
                missed = 0
            }
        }
        context.registerReceiver(
            receiver, IntentFilter(Protocol.ACTION_BACK_TAP_REPORT), Context.RECEIVER_EXPORTED,
        )
        onStopOrDispose {
            probe.stop()
            context.unregisterReceiver(receiver)
            queryReport(context, debugging = false)
            missed = MAX_MISSED_REPLIES
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                queryReport(context, debugging = true)
                delay(QUERY_INTERVAL_MS)
                if (missed < MAX_MISSED_REPLIES) missed++
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.back_tap_debug)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(
                        onClick = { onSave(threshold, gapMs) },
                        enabled = configurable && (threshold != savedThreshold || gapMs != savedGapMs),
                    ) {
                        Text(stringResource(R.string.save))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(stringResource(R.string.back_tap_system))
            SystemCard(report.takeIf { missed < MAX_MISSED_REPLIES })

            SectionHeader(stringResource(R.string.back_tap_local))
            LocalCard(probe, threshold)

            SliderRow(
                title = stringResource(R.string.back_tap_threshold),
                valueMs = threshold,
                range = ConfigKeys.BACK_TAP_THRESHOLD_RANGE,
                formatRes = R.string.acceleration_format,
                onChange = { threshold = it },
            )
            SliderRow(
                title = stringResource(R.string.back_tap_gap),
                valueMs = gapMs,
                range = ConfigKeys.BACK_TAP_GAP_RANGE,
                onChange = { gapMs = it },
            )
            DebugHint(R.string.back_tap_debug_hint)
        }
    }
}

private fun queryReport(context: Context, debugging: Boolean) {
    val intent = Intent(Protocol.ACTION_BACK_TAP_QUERY)
        .setPackage(Protocol.SYSTEM_PACKAGE)
        .putExtra(Protocol.EXTRA_DEBUGGING, debugging)
    val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
    runCatching { context.sendBroadcast(intent, null, options) }
}

@Composable
private fun SystemCard(report: SystemReport?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (report == null) {
                Text(stringResource(R.string.back_tap_no_reply), style = MaterialTheme.typography.titleMedium)
                DebugHint(R.string.back_tap_no_reply_desc)
                return@Column
            }
            val status = when {
                report.listening -> stringResource(R.string.back_tap_listening, report.rateHz)
                report.sensor == null -> stringResource(R.string.back_tap_off_no_sensor)
                !report.enabled -> stringResource(R.string.back_tap_off_disabled)
                !report.bound -> stringResource(R.string.back_tap_off_unbound)
                !report.screenOn -> stringResource(R.string.back_tap_off_screen)
                report.locked -> stringResource(R.string.back_tap_off_locked)
                else -> stringResource(R.string.back_tap_off_unknown)
            }
            Text(status, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    R.string.back_tap_system_params,
                    report.sensor ?: "-", report.threshold, report.gapMs, report.triggers,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            EventList(report.events.asReversed())
        }
    }
}

@Composable
private fun LocalCard(probe: BackTapProbe, threshold: Int) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var frame by remember { mutableLongStateOf(0L) }
            LaunchedEffect(probe) {
                while (true) withFrameNanos { frame = it }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.back_tap_local_sensor, probe.sensor?.name ?: "-", probe.rateHz),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = probe::clear) { Text(stringResource(R.string.back_tap_clear)) }
            }
            Chart(probe, threshold.toFloat(), frame)
            val peak = remember(frame) { probe.peak() }
            Text(
                stringResource(R.string.back_tap_peak, peak),
                style = MaterialTheme.typography.bodyMedium,
            )
            EventList(probe.events)
        }
    }
}

@Composable
private fun Chart(probe: BackTapProbe, threshold: Float, frame: Long) {
    val line = MaterialTheme.colorScheme.primary
    val limit = MaterialTheme.colorScheme.error
    val axis = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = Modifier.fillMaxWidth().height(140.dp)) {
        if (frame < 0) return@Canvas
        val mid = size.height / 2
        val scale = mid / CHART_RANGE
        drawLine(axis, Offset(0f, mid), Offset(size.width, mid))
        val limitY = mid - threshold * scale
        drawLine(limit, Offset(0f, limitY), Offset(size.width, limitY), strokeWidth = 2f)
        val samples = probe.samples
        val head = probe.head
        val step = size.width / (BackTapProbe.CAPACITY - 1)
        val path = Path()
        for (i in 0 until BackTapProbe.CAPACITY) {
            val value = samples[(head + i) % BackTapProbe.CAPACITY].coerceIn(-CHART_RANGE, CHART_RANGE)
            val x = i * step
            val y = mid - value * scale
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, line, style = Stroke(width = 2f))
    }
}

@Composable
private fun EventList(events: List<DebugEvent>) {
    if (events.isEmpty()) {
        DebugHint(R.string.back_tap_no_events)
        return
    }
    events.take(VISIBLE_EVENTS).forEach { event ->
        val color = when (event.kind) {
            BackTapKind.TRIGGERED -> MaterialTheme.colorScheme.primary
            BackTapKind.TAP -> Color.Unspecified
            BackTapKind.WEAK, BackTapKind.OFF_AXIS, BackTapKind.TOO_SLOW -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.error
        }
        Text(
            text = timeFormat.format(Instant.ofEpochMilli(event.wallMs)) + "  " + eventText(event),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

@Composable
private fun eventText(event: DebugEvent): String = when (event.kind) {
    BackTapKind.TAP -> stringResource(R.string.back_tap_event_tap, event.value)
    BackTapKind.TRIGGERED -> stringResource(R.string.back_tap_event_triggered, event.value.toInt())
    BackTapKind.MOVING -> stringResource(R.string.back_tap_event_moving, event.value)
    BackTapKind.RESTING_FLAT -> stringResource(R.string.back_tap_event_flat)
    BackTapKind.TOO_MANY -> stringResource(R.string.back_tap_event_too_many)
    BackTapKind.WEAK -> stringResource(R.string.back_tap_event_weak, event.value)
    BackTapKind.OFF_AXIS -> stringResource(R.string.back_tap_event_off_axis, event.value)
    BackTapKind.TOO_SLOW -> stringResource(R.string.back_tap_event_too_slow, event.value.toInt())
}

@Composable
private fun DebugHint(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
