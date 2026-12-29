package app.cookidont.core

import java.text.Normalizer

/** One of Cookidoo's ingredients, called [name] in the language you are typing in. */
data class Suggestion(val ref: String, val name: String, val aisle: String) {
    val picture get() = picture(ref)
}

/** Where Cookidoo keeps the picture of an ingredient, see [RawPicture]. */
internal fun picture(ref: String) = "https://assets.tmecosys.com/image/upload/{transformation}/icons/ingredient_icons/$ref"

private val accents = Regex("\\p{Mn}+")
private val letters = Regex("[\\p{L}\\p{N}]+")
/** At the end, as some ingredients have brackets of their own. The closing one may still be missing while you type. */
private val amount = Regex("\\s*\\(([^()]*)\\)?\\s*$")

/** What stands in brackets at the end. The closing one may still be missing while you type. */
private val ending = Regex("\\s*\\(([^()]*)\\)?\\s*$")

/** Without capitals, accents and punctuation. */
private fun String.words() = letters.findAll(Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(accents, "")).map { it.value }.toList()
private fun String.text() = words().joinToString(" ")

/** "Zucca (500 g)" is 500 g. */
fun amountIn(typed: String): String? = ending.find(typed)?.run { groupValues[1].trim().ifEmpty { null } }

/** The ingredient something you typed is, and how much, "500 g", if you put that in brackets after it. */
data class Read(val ref: String, val amount: String?)

/**
 * Finds Cookidoo's ingredients by what they are called, in any language. Cookidoo keeps only the
 * text of what you add yourself, so the text is all there is to tell which ingredient it was.
 */
class Lookup(own: Map<String, String>, columns: Collection<Map<String, String>>, private val aisles: Map<String, String>) {
    private class Entry(val ref: String, val name: String, val foreign: Boolean) {
        val words = name.words()
        val text = words.joinToString(" ")
        /** "olive (any type)" is olive. */
        val short = name.replace(ending, "")
        val shortWords = short.words()
        val shortText = shortWords.joinToString(" ")
    }

    private val entries = (listOf(own) + columns)
        .flatMapIndexed { n, names -> names.map { (ref, name) -> Entry(ref, name, foreign = n > 0) } }.distinctBy { it.ref to it.text }

    // Some names stand for several ingredients: your language goes first, then the older and more common ingredient.
    private val byRank = entries.sortedWith(compareBy({ it.foreign }, { it.ref.toInt() }))
    private val byText = byRank.groupBy({ it.text }, { it.ref })
    private val byShort = byRank.groupBy({ it.shortText }, { it.ref })
    private fun refs(name: String) = name.text().let { byText[it] ?: byShort[it] }

    fun aisle(ref: String) = aisles[ref] ?: OTHER_AISLE

    /** Only for a name just as Cookidoo has it. [wanted] decides between two of the same name. */
    fun read(typed: String, wanted: Set<String> = emptySet()): Read? {
        fun List<String>.best() = find { it in wanted } ?: first()
        return refs(typed)?.let { Read(it.best(), null) } ?: refs(typed.replace(ending, ""))?.let { Read(it.best(), amountIn(typed)) }
    }

    /** The best first. In your language if that has what you typed, and by the shortest name that [read] leads back to it. */
    fun suggest(typed: String, most: Int = 4): List<Suggestion> {
        val query = typed.replace(ending, "").words()
        if (query.sumOf { it.length } < 2) return emptyList()
        val text = query.joinToString(" ")
        fun Entry.offer() = listOf(short, name).find { read(it) == Read(ref, null) }?.let { Suggestion(ref, it, aisle(ref)) }
        val found = entries.mapNotNull { e -> e.rank(query, text)?.let { it to e } }
            .sortedWith(compareBy({ it.first }, { it.second.foreign }, { it.second.shortText.length }, { it.second.ref.toInt() })).map { it.second }
        return found.groupBy { it.ref }.values.asSequence()
            .mapNotNull { names -> names.sortedBy { it.foreign }.firstNotNullOfOrNull { it.offer() } }.take(most).toList()
    }

    /** Lower is better; null when a word you typed is not in there at all. */
    private fun Entry.rank(query: List<String>, text: String): Int? = when {
        this.text == text || shortText == text -> 0
        shortWords.size == query.size && shortWords.zip(query).all { (w, q) -> w == q || w.nearly(q) } -> 1
        this.text.startsWith(text) -> 2
        query.all { q -> words.any { it.startsWith(q) } } -> if (query.any { words.first().startsWith(it) }) 3 else 4
        query.all { q -> words.any { it.startsWith(q) || it.nearly(q) } } -> 5
        // German writes "Saft" at the end of "Zitronensaft".
        query.all { q -> words.any { it.startsWith(q) || q.length > 3 && q in it } } -> 6
        else -> null
    }

    /** One and several: cipolla and cipolle, onion and onions, Zwiebel and Zwiebeln. */
    private fun String.nearly(typed: String) = length > 3 && typed.length > 3 &&
        (typed.startsWith(this) && typed.length - length < 3 || length == typed.length && dropLast(1) == typed.dropLast(1))

    private companion object { const val OTHER_AISLE = "10" }
}
