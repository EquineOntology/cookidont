package app.cookidont.core

import java.util.concurrent.ConcurrentHashMap

/** Column of ingredients.tsv, "it" or "aisle", to what it says about each ingredient, by number. */
typealias Columns = Map<String, Map<String, String>>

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

    private fun read(file: String): Columns {
        val lines = javaClass.getResource("/$file")!!.readText().lines().filter { it.isNotEmpty() }.map { it.split('\t') }
        return lines.first().withIndex().drop(1).associate { (n, column) ->
            column to lines.drop(1).filter { it[n].isNotEmpty() }.associate { it[0] to it[n] }
        }
    }

    /**
     * [country] only matters where the language has a column for it: Marillen, not Aprikosen.
     * [learned] is what [learn] found out; here and below it only fills the gaps in the table.
     */
    fun names(lang: Lang, country: Country, learned: Columns = emptyMap()) = learned.found(lang.name.lowercase()) + table.names(lang, country)

    private val lookups = ConcurrentHashMap<Triple<Lang, Country, Columns>, Lookup>()

    fun lookup(lang: Lang, country: Country, learned: Columns = emptyMap()) = lookups.getOrPut(Triple(lang, country, learned)) {
        val all = table.mapValues { (column, known) -> learned.found(column) + known }
        Lookup(names(lang, country, learned), (all - "aisle").values, all.getValue("aisle"))
    }

    /** What the page of [recipe] can add to the table and to [learned]: the ingredients each column is missing. */
    fun gaps(recipe: RawRecipe, learned: Columns): Map<String, Set<String>> {
        val refs = recipe.rows.map { number(it.ingredientRef) }.filter { it.toIntOrNull() != null }.toSet()
        return listOfNotNull("en", "aisle", recipe.language.takeIf { it in titled })
            .associateWith { refs - table.getValue(it).keys - learned[it].orEmpty().keys }.filterValues { it.isNotEmpty() }
    }

    /** Fills [gaps] from a recipe's [page]. What is not there either is left empty, so nobody looks again. */
    fun learn(gaps: Map<String, Set<String>>, page: RawDetails): Columns {
        val found = page.ingredients.associateBy { number(it.id) }
        return gaps.mapValues { (column, refs) ->
            refs.associateWith { ref ->
                val it = found[ref]
                when (column) {
                    "en" -> plain(it?.defaultTitle.orEmpty())
                    "aisle" -> number(it?.categoryRef)
                    page.language -> it?.title.orEmpty().trim().let { name -> if (column == "it") leadingDi.replace(name, "") else name }
                    else -> ""
                }
            }
        }
    }

    /** The languages whose names come from recipes. English has Cookidoo's standard names. */
    private val titled = setOf("de", "it")

    private fun Columns.found(column: String) = this[column].orEmpty().filterValues { it.isNotEmpty() }

    private fun Columns.names(lang: Lang, country: Country): Map<String, String> {
        val main = lang.name.lowercase()
        return getValue(main) + this["${main}_${country.name.lowercase()}"].orEmpty()
    }

    /** Cookidoo's formal name for scampi, which nobody would look for in a shop. The table has the everyday one already. */
    private fun plain(name: String) = name.replace("Norway lobster", "scampi", ignoreCase = true)

    /**
     * By ingredient number. Cookidoo's English names all read "prawn, raw, peeled", so they tell
     * which belong together in any language.
     */
    fun families(lang: Lang, country: Country, learned: Columns = emptyMap()): Map<String, Family> {
        val inLanguage = titles.names(lang, country)
        return names(Lang.EN, country, learned).mapValues { (_, name) ->
            val base = name.replace(brackets, "").split(',', '"').first().trim()
            Family(base.lowercase(), inLanguage[base.lowercase()] ?: base)
        }
    }
}
