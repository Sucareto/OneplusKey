package app.sucareto.onepluskey.config

enum class Gesture(val id: String, val tapCount: Int) {
    SINGLE("single", 1),
    DOUBLE("double", 2),
    LONG("long", 0),
    BACK_TAP("back_tap", 0);

    val supportsNative: Boolean get() = this == SINGLE || this == LONG

    companion object {
        val taps = listOf(SINGLE, DOUBLE)
        val key = listOf(SINGLE, DOUBLE, LONG)

        fun forTaps(count: Int): Gesture? = taps.firstOrNull { it.tapCount == count }
    }
}
