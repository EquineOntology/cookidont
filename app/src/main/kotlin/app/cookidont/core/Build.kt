package app.cookidont.core

import kotlin.math.ceil

data class Amount(val value: Double, val unit: String, val label: String)

data class Item(
    val ref: String,
    /** As short as it can be while still telling items apart. */
    val name: String,
    val fullName: String,
    /** The plainest wording among the recipes, in their language. */
    val original: String,
    val category: String,
    /** From rows not ticked in Cookidoo, or ticked on this shopping trip. */
    val needed: List<Amount>,
    /** From rows that were already ticked. */
    val ticked: List<Amount>,
    val recipes: List<String>,
    /** The rows one tap has to tick in Cookidoo. */
    val openRows: List<String>,
    val inBasket: Boolean,
    /** Your own items that may be the same thing. */
    val typed: List<String> = emptyList(),
    /** What to pick up, "1 testa", when a rule can tell; otherwise null. */
    val pieces: String? = null,
) {
    val open get() = openRows.isNotEmpty()
}

data class TypedItem(val id: String, val name: String, val inBasket: Boolean, val maybeFor: List<Item>)

data class Section(val category: String, val items: List<Item>)

data class ShoppingList(
    val buy: List<Section>,
    val typed: List<TypedItem>,
    val check: List<Item>,
    val have: List<Item>,
    val ignored: List<Item>,
    val typedTicked: Int,
)

private val stopwords = setOf("di", "da", "a", "al", "e", "o", "per", "con", "in", "il", "la", "le", "g", "kg", "ml", "l")
private val word = Regex("[a-zà-ÿ]+")
private val brackets = Regex("\\(.*?\\)")
private val leadingDi = Regex("^(di |d['’])", RegexOption.IGNORE_CASE)

/** "...Ingredient-rpf-269" is "269", "11-unit-rdpf3" is "11". */
internal fun number(ref: String?): String = when {
    ref.isNullOrEmpty() -> ""
    "-unit-" in ref -> ref.substringBefore('-')
    else -> ref.substringAfterLast('-')
}

/** Rough word stems without amounts or final vowels, so uovo and uova match. */
internal fun stems(text: String): Set<String> =
    word.findAll(brackets.replace(text.lowercase(), " ")).map { it.value }.filter { it !in stopwords }
        .map { w -> w.trimEnd('a', 'e', 'i', 'o', 'u', 'à', 'è', 'é', 'ì', 'ò', 'ù').ifEmpty { w } }.toSet()

private class Draft(val category: String) {
    val names = mutableListOf<String>()
    val partNames = mutableListOf<String>()
    val needed = mutableListOf<Amount>()
    val ticked = mutableListOf<Amount>()
    val recipes = linkedSetOf<String>()
    val openRows = mutableListOf<String>()
    var basketRows = 0
}

private fun MutableList<Amount>.add(value: Double, unit: String, label: String) {
    val at = indexOfFirst { it.unit == unit && it.label == label }
    if (at >= 0) this[at] = this[at].copy(value = this[at].value + value) else add(Amount(value, unit, label))
}

/**
 * Turns Cookidoo's list into one you can shop from. [basket] holds the ids
 * ticked on this trip: they stay in place, crossed out, whatever Cookidoo says.
 * [names] holds Cookidoo's standard names by ingredient number.
 */
fun build(
    raw: RawList, rules: Rules, basket: Set<String> = emptySet(),
    names: Map<String, String> = emptyMap(), words: Words = english,
): ShoppingList {
    val drafts = linkedMapOf<String, Draft>()
    for (recipe in raw.recipes + raw.customerRecipes) for (row in recipe.rows) {
        val ref = number(row.ingredientRef)
        val name = leadingDi.replace(row.ingredientNotation.trim(), "")
        val zestOf = rules.zestOf[ref]
        // Custom-recipe rows may have no ref; their text is the only key.
        val key = zestOf ?: ref.ifEmpty { "text:${name.lowercase()}" }
        val draft = drafts.getOrPut(key) { Draft(number(row.categoryRef)) }

        (if (zestOf == null) draft.names else draft.partNames).add(name)
        val unitNumber = number(row.unitRef).let { rules.unitAliases[it] ?: it }
        val unit = words.units[unitNumber] ?: row.unitNotation.orEmpty()
        val value = row.quantity?.run { listOf(value, to, from).firstOrNull { it != null && it != 0.0 } } ?: 0.0

        val inBasket = row.id in basket
        val open = !row.isOwned || inBasket
        (if (open) draft.needed else draft.ticked).add(value, unit, if (zestOf == null) "" else words.zest)
        if (open) draft.openRows.add(row.id)
        if (inBasket) draft.basketRows++
        draft.recipes.add(recipe.title)
    }

    val typedOpen = raw.additionalItems.filter { !it.isOwned || it.id in basket }
    val items = drafts.map { (key, d) ->
        // Recipes phrase one ingredient differently; the shortest is the plainest.
        // A part's name ("scorza di limone") is the last resort.
        val original = d.names.ifEmpty { d.partNames }.minBy { it.length }
        val full = rules.names[key] ?: names[key]?.ifEmpty { null } ?: original
        val open = d.openRows.isNotEmpty()
        Item(
            key, full.short(), full, original, d.category, d.needed, d.ticked, d.recipes.toList(), d.openRows,
            inBasket = open && d.basketRows == d.openRows.size,
            typed = if (open) typedOpen.filter { it matches original || it matches full }.map { it.name } else emptyList(),
            pieces = rules.pieces[key]?.count(d.needed, words.counted[key]),
        )
    }.let { all ->
        val clashes = all.groupBy { it.name.lowercase() }.filterValues { it.size > 1 }.keys
        all.map { if (it.name.lowercase() in clashes) it.copy(name = it.fullName) else it }
    }

    val (ignored, wanted) = items.partition { it.ref in rules.ignore }
    val (open, have) = wanted.partition { it.open }
    val (check, buy) = open.partition { it.ref in rules.staples }
    return ShoppingList(
        buy = buy.groupBy { it.category }
            .map { (c, list) -> Section(c, list.sortedBy { it.name.lowercase() }) }
            .sortedBy { s -> rules.aisles.indexOf(s.category).let { if (it < 0) 99 else it } },
        typed = typedOpen.map { t -> TypedItem(t.id, t.name, t.id in basket, items.filter { t matches it.original || t matches it.fullName }) },
        check = check, have = have, ignored = ignored,
        typedTicked = raw.additionalItems.size - typedOpen.size,
    )
}

/** "rice, white, type Carnaroli" is "rice, type Carnaroli": only the type changes what you pick up. */
private fun String.short(): String = replace(brackets, "").split(", ").map { it.trim() }
    .filterIndexed { n, part -> n == 0 || part.startsWith("type ") }.joinToString(", ").ifEmpty { this }

/** Null when an amount has a unit the rule does not know: better no number than a wrong one. */
private fun Piece.count(needed: List<Amount>, called: Counted?): String? {
    val (parts, plain) = needed.partition { it.label.isNotEmpty() }
    val total = plain.sumOf { it.value / (per[it.unit] ?: return null) }
    // Zest comes off a fruit you are buying anyway: it needs one, not one more.
    val count = maxOf(ceil(total - 0.01).toInt(), if (parts.isNotEmpty()) 1 else 0)
    return if (count == 0) null else "$count ${(if (count == 1) called?.one else called?.many).orEmpty()}".trim()
}

/**
 * Only when what you typed is as general or more general than the ingredient:
 * "Latte" matches "latte", "Latte di avena" does not.
 */
private infix fun RawTyped.matches(ingredient: String): Boolean =
    stems(name).let { it.isNotEmpty() && stems(ingredient).containsAll(it) }

/** The list as it will be once [ticks] (row id to ticked) reach Cookidoo. */
fun RawList.withTicks(ticks: Map<String, Boolean>): RawList {
    if (ticks.isEmpty()) return this
    fun List<RawRecipe>.apply() = map { r -> r.copy(rows = r.rows.map { it.copy(isOwned = ticks[it.id] ?: it.isOwned) }) }
    return copy(
        recipes = recipes.apply(),
        customerRecipes = customerRecipes.apply(),
        additionalItems = additionalItems.map { it.copy(isOwned = ticks[it.id] ?: it.isOwned) },
    )
}

val RawList.rowIds: Set<String> get() = (recipes + customerRecipes).flatMap { r -> r.rows.map { it.id } }.toSet()
val RawList.typedIds: Set<String> get() = additionalItems.map { it.id }.toSet()
