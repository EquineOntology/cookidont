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
    /** Your own items that are, or may be, the same thing. */
    val typed: List<String> = emptyList(),
    /** Your own items that are this ingredient. Their rows are among [openRows]. */
    val yours: List<RawTyped> = emptyList(),
    /** How much of it you asked for yourself, in your words. */
    val asked: List<String> = emptyList(),
    /** What to pick up, "1 testa", when a rule can tell; otherwise null. */
    val pieces: String? = null,
    /** Cookidoo's address for it, see [RawPicture]. */
    val picture: String? = null,
) {
    val open get() = openRows.isNotEmpty()
}

/** [item] is the ingredient it is, if that is known; by aisle it is on that line. */
data class TypedItem(val id: String, val name: String, val inBasket: Boolean, val maybeFor: List<Item>, val item: Item? = null)

data class Section(val category: String, val items: List<Item>)

/** One ingredient in one recipe: [item] says what it is, the rest only counts this recipe. */
data class RecipeLine(val item: Item, val needed: List<Amount>, val openRows: List<String>, val inBasket: Boolean)

data class RecipeSection(val title: String, val lines: List<RecipeLine>, val picture: String? = null)

data class ShoppingList(
    val buy: List<Section>,
    /** The same ingredients again, staples included, under the recipes that still need them. */
    val recipes: List<RecipeSection>,
    val typed: List<TypedItem>,
    val check: List<Item>,
    val have: List<Item>,
    val ignored: List<Item>,
    val typedTicked: Int,
) {
    /** How many lines are still to get. */
    val left get() = buy.sumOf { s -> s.items.count { !it.inBasket } } + typed.count { !it.inBasket && it.item == null }
}

private val stopwords = setOf("di", "da", "a", "al", "e", "o", "per", "con", "in", "il", "la", "le", "g", "kg", "ml", "l")
private val word = Regex("[a-zà-ÿ]+")
internal val brackets = Regex("\\(.*?\\)")
internal val leadingDi = Regex("^(di |d['’])", RegexOption.IGNORE_CASE)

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
    val yours = mutableListOf<RawTyped>()
    val asked = mutableListOf<String>()
    var basketRows = 0
    var picture: String? = null
    val inBasket get() = openRows.isNotEmpty() && basketRows == openRows.size
}

private fun MutableList<Amount>.add(value: Double, unit: String, label: String) {
    val at = indexOfFirst { it.unit == unit && it.label == label }
    if (at >= 0) this[at] = this[at].copy(value = this[at].value + value) else add(Amount(value, unit, label))
}

/**
 * Turns Cookidoo's list into one you can shop from. [basket] holds the ids
 * ticked on this trip: they stay in place, crossed out, whatever Cookidoo says.
 * [names] holds what to call ingredients, by number; others keep the recipe's wording.
 * [lookup] tells which ingredient something you typed is.
 */
fun build(
    raw: RawList, rules: Rules, basket: Set<String> = emptySet(),
    names: Map<String, String> = emptyMap(), words: Words = english, lookup: Lookup? = null,
): ShoppingList {
    val drafts = linkedMapOf<String, Draft>()
    val perRecipe = (raw.recipes + raw.customerRecipes).map { it to linkedMapOf<String, Draft>() }
    for ((recipe, own) in perRecipe) for (row in recipe.rows) {
        val ref = number(row.ingredientRef)
        val name = leadingDi.replace(row.ingredientNotation.trim(), "")
        val zestOf = rules.zestOf[ref]
        // Custom-recipe rows may have no ref; their text is the only key.
        val key = zestOf ?: ref.ifEmpty { "text:${name.lowercase()}" }
        val unitNumber = number(row.unitRef).let { rules.unitAliases[it] ?: it }
        val unit = words.units[unitNumber] ?: row.unitNotation.orEmpty()
        val value = row.quantity?.run { listOf(value, to, from).firstOrNull { it != null && it != 0.0 } } ?: 0.0

        val inBasket = row.id in basket
        val open = !row.isOwned || inBasket
        for (draft in listOf(drafts, own).map { it.getOrPut(key) { Draft(number(row.categoryRef)) } }) {
            (if (zestOf == null) draft.names else draft.partNames).add(name)
            (if (open) draft.needed else draft.ticked).add(value, unit, if (zestOf == null) "" else words.zest)
            if (open) draft.openRows.add(row.id)
            if (inBasket) draft.basketRows++
            draft.recipes.add(recipe.title)
            // The lemon's own picture wins over the one for its zest.
            draft.picture = if (zestOf == null) row.icon ?: draft.picture else draft.picture ?: row.icon
        }
    }

    val typedOpen = raw.additionalItems.filter { !it.isOwned || it.id in basket }
    val inRecipes = drafts.keys.toSet()
    val read = typedOpen.mapNotNull { t -> lookup?.read(t.name, inRecipes)?.let { t.id to it } }.toMap()
    val refs = read.mapValues { it.value.ref }
    for (t in typedOpen) read[t.id]?.let { (ref, amount) ->
        val draft = drafts.getOrPut(ref) { Draft(lookup!!.aisle(ref)).apply { picture = picture(ref) } }
        draft.yours.add(t)
        amount?.let(draft.asked::add)
        draft.openRows.add(t.id)
        if (t.id in basket) draft.basketRows++
    }
    /** Only a guess, and none is needed when a recipe has the very ingredient. */
    fun RawTyped.maybe(key: String, vararg called: String) = key in inRecipes && refs[id] !in inRecipes && called.any { this matches it }

    val items = drafts.map { (key, d) ->
        // Recipes phrase one ingredient differently; the shortest is the plainest.
        // A part's name ("scorza di limone") is the last resort.
        val original = d.names.ifEmpty { d.partNames }.ifEmpty { d.yours.map { it.name } }.minBy { it.length }
        val full = names[key]?.ifEmpty { null } ?: original
        val open = d.openRows.isNotEmpty()
        Item(
            key, full.short(), full, original, d.category, d.needed, d.ticked, d.recipes.toList(), d.openRows,
            inBasket = d.inBasket,
            typed = if (open && key in inRecipes) typedOpen.filter { refs[it.id] == key || it.maybe(key, original, full) }.map { it.name } else emptyList(),
            yours = d.yours, asked = d.asked,
            pieces = rules.pieces[key]?.count(d.needed, words.counted[key]),
            picture = d.picture,
        )
    }.let { all ->
        val clashes = all.groupBy { it.name.lowercase() }.filterValues { it.size > 1 }.keys
        all.map { if (it.name.lowercase() in clashes) it.copy(name = it.fullName) else it }
    }

    // What you add yourself you want, even salt or water.
    val (ignored, wanted) = items.partition { it.ref in rules.ignore && it.yours.isEmpty() }
    val (open, have) = wanted.partition { it.open }
    val (check, buy) = open.partition { it.ref in rules.staples && it.yours.isEmpty() }
    val byRef = items.associateBy { it.ref }
    return ShoppingList(
        buy = buy.groupBy { it.category }
            .map { (c, list) -> Section(c, list.sortedBy { it.name.lowercase() }) }
            .sortedBy { s -> rules.aisles.indexOf(s.category).let { if (it < 0) 99 else it } },
        recipes = perRecipe.map { (recipe, own) ->
            val open = own.filter { (key, d) -> d.openRows.isNotEmpty() && key !in rules.ignore }
            RecipeSection(
                recipe.title, open.map { (key, d) -> RecipeLine(byRef.getValue(key), d.needed, d.openRows, d.inBasket) },
                recipe.pictures.firstNotNullOfOrNull { it.landscape ?: it.square },
            )
        }.sortedBy { it.title.lowercase() },
        typed = typedOpen.map { t ->
            val ref = refs[t.id]
            val same = items.filter { it.ref in inRecipes && it.ref == ref || t.maybe(it.ref, it.original, it.fullName) }
            TypedItem(t.id, t.name, t.id in basket, same, byRef[ref])
        },
        check = check, have = have, ignored = ignored,
        typedTicked = raw.additionalItems.size - typedOpen.size,
    )
}

/** "rice, white, type Carnaroli" is "rice, type Carnaroli": only the type changes what you pick up. */
private val type = Regex("(type|typ|tipo) .*", RegexOption.IGNORE_CASE)

private fun String.short(): String = replace(brackets, "").split(", ").map { it.trim() }
    .filterIndexed { n, part -> n == 0 || type.matches(part) }.joinToString(", ").ifEmpty { this }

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
