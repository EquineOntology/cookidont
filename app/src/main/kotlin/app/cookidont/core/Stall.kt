package app.cookidont.core

/** One line on the screen. Ticking it ticks [rows] in Cookidoo; [ref] opens the details. */
data class Line(
    val id: String, val name: String, val picture: String?, val category: String, val amount: String, val note: String?,
    val rows: List<String>, val inBasket: Boolean, val ref: String? = null, val kind: Kind? = null,
    /** Set when the whole line is one thing you typed: yours to correct or delete, unlike what recipes need. */
    val yours: RawTyped? = null,
)

/** Set when the same block has other forms of this ingredient. [label] is only what sets this one apart: "raw, peeled". */
data class Kind(val family: Family, val label: String)

/** Lines under one sign. [category] is an aisle number or one of the names below. */
data class Block(
    val id: String, val title: String, val category: String, val lines: List<Line>,
    val picture: String? = null, /** Instead of lines, when none are left. */ val nothing: String? = null,
)

/** What is still to get, and below all of it what is already ticked. */
data class Stall(val blocks: List<Block>, val basket: List<Line>)

const val TYPED = "typed"
const val CHECK = "check"
const val RECIPE = "recipe"
const val BASKET = "basket"

fun String.capital() = replaceFirstChar { it.uppercase() }

/** [basket] is in the order things were ticked: the last one comes first, so a slip is easy to find. */
fun ShoppingList.stall(
    byRecipe: Boolean, basket: Set<String>, rules: Rules, words: Words, families: Map<String, Family> = emptyMap(),
): Stall {
    fun Item.line() = line(words, this@stall.typed.filter { it.item?.ref == ref }.flatMap { it.maybeFor }.filter { it.ref != ref }.distinctBy { it.ref })

    /** Ticked forms count too, so that a group does not fall apart while you tick it. */
    fun List<Item>.lines(): List<Line> {
        val groups = filter { it.ref in families }.groupBy { families.getValue(it.ref) }.filterValues { it.size > 1 }
        if (groups.isEmpty()) return map { it.line() }
        return map { item ->
            val family = families[item.ref]?.takeIf { it in groups } ?: return@map item.line()
            val labels = groups.getValue(family).map { it.fullName.within(family) }
            val label = item.fullName.within(family).takeIf { l -> labels.count { it == l } == 1 } ?: item.fullName
            item.line().copy(kind = Kind(family, label.capital()))
        }.sortedWith(compareBy({ (it.kind?.family?.title ?: it.name).lowercase() }, { it.kind?.label }))
    }

    // By aisle, what is known to be an ingredient is on that ingredient's line.
    val typedBlock = Block(TYPED, words.typedByYou, TYPED, typed.filter { byRecipe || it.item == null }.map { t ->
        Line(
            t.id, t.name, t.item?.picture, TYPED, "", t.maybeFor.maybe(words), listOf(t.id), t.inBasket, yours = RawTyped(t.id, t.name),
        )
    })
    val all = if (byRecipe) recipes.mapIndexed { n, recipe ->
        // By position: the same recipe can be on the list twice.
        Block("$RECIPE $n", recipe.title, RECIPE, recipe.lines.map { (item, needed, openRows, inBasket) ->
            Line(
                "$RECIPE $n: ${item.ref}", item.name.capital(), item.picture, item.category,
                needed.format(words, words.counted[item.ref]?.loose.orEmpty()),
                if (inBasket) recipe.title else if (item.ref in rules.staples) words.checkAtHome else null,
                openRows, inBasket, item.ref,
            )
        }, recipe.picture, if (recipe.lines.any { it.inBasket }) words.allDone else words.atHome.capital())
    } + typedBlock else buy.map { s ->
        Block("aisle ${s.category}", words.aisles[s.category] ?: words.other, s.category, s.items.lines())
    } + typedBlock + Block(CHECK, words.checkAtHome, CHECK, check.lines())

    val order = basket.withIndex().associate { (n, id) -> id to n }
    return Stall(
        all.map { b -> b.copy(lines = b.lines.filter { !it.inBasket }) }.filter { it.lines.isNotEmpty() || it.nothing != null },
        // Nothing is nested in the basket, so each line has its whole name.
        all.flatMap { it.lines }.filter { it.inBasket }.map { it.copy(kind = null) }.sortedByDescending { l -> l.rows.maxOf { order[it] ?: -1 } },
    )
}

/** "maybe for: zucca 500 g", or null when there is nothing it may be for. */
private fun List<Item>.maybe(words: Words): String? = ifEmpty { null }?.joinToString(prefix = "${words.maybeFor}: ") {
    "${it.name} ${it.needed.ifEmpty { it.ticked }.format(words)}" + if (it.needed.isEmpty()) " (${words.atHome})" else ""
}

private fun Item.line(words: Words, maybeFor: List<Item>): Line {
    // Only you asked for it: how much is what you put in brackets, if anything.
    val exact = if (needed.isEmpty()) asked.joinToString(" + ") else needed.format(words, words.counted[ref]?.loose.orEmpty())
    val notes = listOfNotNull(
        maybeFor.maybe(words),
        pieces?.takeIf { it != exact }?.let { words.forAmount(exact) },
        typed.takeIf { it.isNotEmpty() }?.joinToString(prefix = "${words.alsoTyped}: "),
        ticked.takeIf { it.isNotEmpty() }?.let { "${words.atHome}: ${it.format(words)}" },
    )
    return Line(ref, name.capital(), picture, category, pieces ?: exact, notes.joinToString(" · ").ifEmpty { null }, openRows, inBasket, ref,
        yours = yours.singleOrNull()?.takeIf { recipes.isEmpty() })
}

/** "prawn, raw, peeled" is "raw, peeled" under Prawn; "code di gambero" stays as it is under Gamberi. */
private fun String.within(family: Family): String {
    val plain = replace(brackets, "").trim()
    val start = listOf(family.title, family.key).firstOrNull { plain.startsWith("$it,", ignoreCase = true) } ?: return plain
    return plain.drop(start.length + 1).trim().ifEmpty { plain }
}
