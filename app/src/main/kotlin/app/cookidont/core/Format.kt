package app.cookidont.core

import kotlin.math.roundToInt

private val fractions = mapOf(25 to "¼", 33 to "⅓", 50 to "½", 67 to "⅔", 75 to "¾")

fun formatNumber(value: Double, decimal: Char): String {
    val hundredths = (value * 100).roundToInt()
    val whole = hundredths / 100
    val rest = hundredths % 100
    return when {
        rest == 0 -> "$whole"
        rest in fractions -> (if (whole == 0) "" else "$whole") + fractions[rest]
        else -> "$whole$decimal" + rest.toString().padStart(2, '0').trimEnd('0')
    }
}

/** [loose] names amounts that have no unit, such as cloves of garlic. */
fun List<Amount>.format(words: Words, loose: String = ""): String = filter { it.value > 0 }.joinToString(" + ") { a ->
    "${formatNumber(a.value, words.decimal)} ${a.unit.ifEmpty { loose }}".trim() + if (a.label.isEmpty()) "" else " (${a.label})"
}.ifEmpty { words.asNeeded }
