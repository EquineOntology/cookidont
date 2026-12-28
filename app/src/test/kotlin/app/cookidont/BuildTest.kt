package app.cookidont

import app.cookidont.core.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class BuildTest {
    private val typedNames = listOf(
        "Fiocchi di avena", "Salmone affumicato", "Carne macinata mista (300/400 g)", "Prosciutto cotto", "Latte",
        "Frutta", "Filadelfia", "Tilsiter", "Risoncarnaroli o per risotto 400g", "Tagliatelle n16 barilla", "Speck",
        "Zucca (500 g)",
    )

    /** A real list from December 2026. */
    private val raw: RawList = run {
        val rows = javaClass.getResource("/snapshot.tsv")!!.readText().lines().filter { it.isNotBlank() }
            .mapIndexed { n, line ->
                val (recipe, ref, value, unitRef, unit) = line.split("\t")
                val (category, owned, name) = line.split("\t").drop(5)
                recipe to RawRow(
                    "row$n", name, owned == "1", RawQuantity(value.toDouble()), unit,
                    if (unitRef.isEmpty()) "" else "$unitRef-unit-rdpf3",
                    "com.vorwerk.ingredients.Ingredient-rpf-$ref", "ShoppingCategory-rpf-$category",
                )
            }
        RawList(
            recipes = rows.groupBy({ it.first }, { it.second }).map { (r, list) -> RawRecipe("r$r", "Ricetta $r", list) },
            additionalItems = typedNames.mapIndexed { n, t -> RawTyped("typed$n", t) } + RawTyped("old", "Banane", true),
        )
    }
    /** Without standard names, as when they have not been fetched yet, and in Italian. */
    private fun build(raw: RawList, rules: Rules, basket: Set<String> = emptySet()) =
        build(raw, rules, basket, emptyMap(), italian)
    private fun List<Amount>.format() = format(italian)
    private val list = build(raw, Rules())
    private val names = javaClass.getResource("/names.tsv")!!.readText().lines().filter { it.isNotBlank() }
        .associate { it.substringBefore('\t') to it.substringAfter('\t') }
    private fun ShoppingList.bought() = buy.flatMap { it.items }
    private fun List<Item>.ref(ref: String) = single { it.ref == ref }

    @Test fun `every ingredient lands in exactly one place`() {
        val all = list.bought() + list.check + list.have + list.ignored
        assertEquals(all.size, all.map { it.ref }.toSet().size)
        assertEquals(73, raw.recipes.sumOf { it.rows.size })
        assertEquals(raw.recipes.flatMap { it.rows }.filter { !it.isOwned }.map { it.id }.toSet(),
            (list.bought() + list.check).flatMap { it.openRows }.toSet())
        assertEquals(27, list.bought().size)
    }

    @Test fun `salt merges across unit spellings`() =
        assertEquals("3 pizzico + 2¼ cucchiaino + 10 g", list.have.ref("269").ticked.format())

    @Test fun `amounts add up across recipes`() =
        assertEquals("70 g", list.bought().ref("1446").needed.format())

    @Test fun `partly ticked ingredient is one open item`() {
        val oil = list.check.ref("306")
        assertEquals("80 g" to "120 g", oil.needed.format() to oil.ticked.format())
        assertEquals(2, oil.openRows.size)
    }

    @Test fun `zest is bought as lemon`() {
        val lemon = list.bought().ref("32")
        assertTrue(lemon.name, lemon.name.startsWith("limone"))
        assertEquals("1½ pezzi (scorza) + ½", lemon.needed.format())
    }

    @Test fun `typed items are flagged, never dropped`() {
        assertEquals(typedNames, list.typed.map { it.name })
        assertEquals(listOf("152"), list.typed.single { it.name.startsWith("Zucca") }.maybeFor.map { it.ref })
        assertEquals(listOf("555"), list.typed.single { it.name.startsWith("Salmone") }.maybeFor.map { it.ref })
        val oat = build(raw.copy(additionalItems = listOf(RawTyped("x", "Latte di avena"))), Rules())
        assertTrue(oat.typed.single().maybeFor.isEmpty())
    }

    @Test fun `basket items stay in place even after Cookidoo ticks them`() {
        val rows = list.bought().ref("1446").openRows.toSet()
        val synced = raw.copy(recipes = raw.recipes.map { r ->
            r.copy(rows = r.rows.map { if (it.id in rows) it.copy(isOwned = true) else it })
        })
        for (source in listOf(raw, synced)) {
            val item = build(source, Rules(), rows).bought().ref("1446")
            assertTrue(item.inBasket)
            assertEquals("70 g", item.needed.format())
        }
        assertTrue(build(synced, Rules()).have.any { it.ref == "1446" })
    }

    @Test fun `real response shape parses, custom rows without a ref survive`() {
        val json = """{"recipes":[],"customerRecipes":[{"id":"x","title":"Mia","new":1,"recipeIngredientGroups":
            [{"id":"c","ingredientNotation":"Fichi","isOwned":false,"quantity":null}]}],"additionalItems":[]}"""
        val item = build(Json { ignoreUnknownKeys = true }.decodeFromString(json), Rules()).bought().single()
        assertEquals("Fichi" to "q.b.", item.name to item.needed.format())
    }

    @Test fun `ticks waiting to be sent already count`() {
        val rows = list.bought().ref("1446").openRows
        val after = build(raw.withTicks(rows.associateWith { true }), Rules())
        assertTrue(after.have.any { it.ref == "1446" })
        assertEquals(26, after.bought().size)
    }

    @Test fun `loose amounts become things to pick up`() {
        fun pieces(ref: String) = list.bought().ref(ref).pieces
        assertEquals("1 testa", pieces("352"))
        assertEquals("zest and half a lemon are one lemon", "1", pieces("32"))
        assertEquals("1", pieces("10"))
        assertNull("no rule, no guess", pieces("1446"))
        val odd = RawRow("o", "di carota", unitNotation = "mazzetto", unitRef = "99-unit-rdpf3",
            quantity = RawQuantity(1.0), ingredientRef = "x-rpf-10")
        assertNull(build(RawList(listOf(RawRecipe("r", "R", listOf(odd)))), Rules()).bought().single().pieces)
    }

    @Test fun `names are short unless that makes two items look the same`() {
        assertEquals("limone", list.bought().ref("32").name)
        assertEquals("limone, preferibilmente biologico", list.bought().ref("32").fullName)
        val rows = listOf("di origano, fresco" to "1", "di origano, secco" to "2")
            .map { (n, ref) -> RawRow(ref, n, ingredientRef = "x-rpf-$ref") }
        val names = build(RawList(listOf(RawRecipe("r", "R", rows))), Rules()).bought().map { it.name }
        assertEquals(listOf("origano, fresco", "origano, secco"), names)
    }

    @Test fun `a new staple moves to the check section`() {
        val changed = build(raw, Rules().run { copy(staples = staples + "55") })
        assertTrue(changed.check.any { it.ref == "55" } && changed.bought().none { it.ref == "55" })
    }

    @Test fun `standard names are used in every language`() {
        for (lang in Lang.entries) {
            val all = build(raw, Rules(), names = names, words = lang.words).run { bought() + check + have + ignored }
            val name = all.associate { it.ref to it.name }
            assertEquals("lemon", name["32"])
            assertEquals("garlic", name["352"])
            assertEquals("the type decides what you buy", "rice, type Carnaroli", name["2634"])
            assertEquals("two red chillies keep their full names", "red chilli, fresh", name["103"])
            assertEquals("no two items look the same", all.size, name.values.map { it.lowercase() }.toSet().size)
            assertEquals("the recipe's wording is kept", "limone, preferibilmente biologico", all.ref("32").original)
        }
    }

    @Test fun `units and pieces follow the language`() {
        fun texts(lang: Lang) = build(raw, Rules(), names = names, words = lang.words).run {
            listOf(bought().ref("32").needed.format(lang.words), have.ref("269").ticked.format(lang.words), bought().ref("352").pieces)
        }
        assertEquals(listOf("1½ pieces (zest) + ½", "3 pinch + 2¼ tsp + 10 g", "1 head"), texts(Lang.EN))
        assertEquals(listOf("1½ Stück (Schale) + ½", "3 Prise + 2¼ TL + 10 g", "1 Knolle"), texts(Lang.DE))
        assertEquals("1 testa", texts(Lang.IT).last())
    }

    @Test fun `your Italian notes still match English names`() {
        val typed = build(raw, Rules(), names = names, words = english).typed
        assertEquals(listOf("152"), typed.single { it.name.startsWith("Zucca") }.maybeFor.map { it.ref })
        assertEquals(listOf("555"), typed.single { it.name.startsWith("Salmone") }.maybeFor.map { it.ref })
    }

    @Test fun `every language names every aisle and unit`() {
        for (lang in Lang.entries) {
            assertEquals(Rules().aisles.toSet(), lang.words.aisles.keys)
            assertEquals(english.units.keys, lang.words.units.keys)
        }
    }
}
