package id.klikotomatis.core

import kotlin.math.ceil

/** Persentil nearest-rank: selalu nilai yang benar-benar terukur, bukan hasil interpolasi. */
fun List<Double>.percentile(p: Double): Double {
    require(isNotEmpty())
    return sorted()[(ceil(p / 100 * size).toInt() - 1).coerceIn(0, size - 1)]
}
