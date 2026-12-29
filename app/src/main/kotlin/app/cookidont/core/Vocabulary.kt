package app.cookidont.core

import java.util.concurrent.ConcurrentHashMap

/** What the forms of one ingredient share: raw and cooked prawns are both "prawn", in Italian under the title "gamberi". */
data class Family(val key: String, val title: String)

/**
 * What ingredients are called in each language and which aisle they are in, by the
 * number in Cookidoo's ingredient_ref. Read from ingredients.tsv, which tools/vocabulary.py writes.
 * families.tsv, written by hand, has a title for ingredients that come in several forms.
 */
object Vocabulary {
    private val table by lazy { read("ingredients.tsv") }
    private val titles by lazy { read("families.tsv") }

    /** Column name to the names in it. */
    private fun read(file: String): Map<String, Map<String, String>> {
        val lines = javaClass.getResource("/$file")!!.readText().lines().filter { it.isNotEmpty() }.map { it.split('\t') }
        return lines.first().withIndex().drop(1).associate { (n, column) ->
            column to lines.drop(1).filter { it[n].isNotEmpty() }.associate { it[0] to it[n] }
        }
    }

    /** [country] only matters where the language has a column for it: Marillen, not Aprikosen. */
    fun names(lang: Lang, country: Country) = table.names(lang, country)

    private val lookups = ConcurrentHashMap<Pair<Lang, Country>, Lookup>()

    fun lookup(lang: Lang, country: Country) = lookups.getOrPut(lang to country) {
        Lookup(names(lang, country), (table - "aisle").values, table.getValue("aisle"))
    }

    private fun Map<String, Map<String, String>>.names(lang: Lang, country: Country): Map<String, String> {
        val main = lang.name.lowercase()
        return getValue(main) + this["${main}_${country.name.lowercase()}"].orEmpty()
    }

    /** Cookidoo's formal name for scampi, which nobody would look for in a shop. The table has the everyday one already. */
    fun plain(name: String) = name.replace("Norway lobster", "scampi", ignoreCase = true)

    /**
     * By ingredient number. Cookidoo's English names all read "prawn, raw, peeled", so they tell
     * which belong together in any language. [learned] has the English names missing from the table.
     */
    fun families(lang: Lang, country: Country, learned: Map<String, String> = emptyMap()): Map<String, Family> {
        val inLanguage = titles.names(lang, country)
        return (learned + table.getValue("en")).filterValues { it.isNotEmpty() }.mapValues { (_, name) ->
            val base = name.replace(brackets, "").split(',', '"').first().trim()
            Family(base.lowercase(), inLanguage[base.lowercase()] ?: base)
        }
    }
}
