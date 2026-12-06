package app.sucareto.onepluskey.config

object Protocol {
    const val PACKAGE = "app.sucareto.onepluskey"
    const val SYSTEM_PACKAGE = "android"

    const val ACTION_SHELL = "$PACKAGE.action.SHELL"
    const val ACTION_CONFIG = "$PACKAGE.action.CONFIG"
    const val ACTION_BACK_TAP_QUERY = "$PACKAGE.action.BACK_TAP_QUERY"
    const val ACTION_BACK_TAP_REPORT = "$PACKAGE.action.BACK_TAP_REPORT"
    const val EXTRA_CONFIG = "config"
    const val EXTRA_LISTENING = "listening"
    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_BOUND = "bound"
    const val EXTRA_SCREEN_ON = "screen_on"
    const val EXTRA_LOCKED = "locked"
    const val EXTRA_DEBUGGING = "debugging"
    const val EXTRA_SENSOR = "sensor"
    const val EXTRA_RATE_HZ = "rate_hz"
    const val EXTRA_TRIGGERS = "triggers"
    const val EXTRA_THRESHOLD = "threshold"
    const val EXTRA_GAP_MS = "gap_ms"
    const val EXTRA_EVENT_TIMES = "event_times"
    const val EXTRA_EVENT_KINDS = "event_kinds"
    const val EXTRA_EVENT_VALUES = "event_values"
    const val EXTRA_COMMAND = "command"
    const val EXTRA_ROOT = "root"
}
