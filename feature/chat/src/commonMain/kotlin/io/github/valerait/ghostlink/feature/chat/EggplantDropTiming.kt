package io.github.valerait.ghostlink.feature.chat

private const val SPLAT_HOLD_MILLIS = 1_000

internal data class EggplantDropTiming(
    val delayMillis: Int,
    val flightMillis: Int,
    val dripMillis: Int,
) {
    val landingMillis = delayMillis + flightMillis
    val dripStartMillis = landingMillis + SPLAT_HOLD_MILLIS
    val endMillis = dripStartMillis + dripMillis

    fun flightProgress(elapsedMillis: Float): Float = ((elapsedMillis - delayMillis) / flightMillis).coerceIn(0f, 1f)

    fun dripProgress(elapsedMillis: Float): Float = ((elapsedMillis - dripStartMillis) / dripMillis).coerceIn(0f, 1f)
}
