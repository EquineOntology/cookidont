package app.cookidont

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.cookidont.ui.darkMarket
import app.cookidont.ui.lightMarket
import app.cookidont.ui.stallColours
import app.cookidont.core.*
import app.cookidont.data.Saved
import app.cookidont.data.Tick
import app.cookidont.data.received
import app.cookidont.data.remove
import app.cookidont.data.rename
import app.cookidont.data.savedJson
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class BuildTest {
    private val typedNames = listOf(
        "Yogurt bianco", "Salmone affumicato", "Tonno (2 scatole)", "Pane", "Latte", "Mele",
        "Miele", "Carta igienica", "Riso per risotto 1 kg", "Biscotti", "Burro", "Zucca (500 g)",
    )

    /** Seven recipes, partly ticked. */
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
    /** With only the recipes' own wording, and in Italian. */
    private fun build(raw: RawList, rules: Rules, basket: Set<String> = emptySet()) =
        build(raw, rules, basket, emptyMap(), italian)
    private fun List<Amount>.format() = format(italian)
    private val list = build(raw, Rules())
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

    @Test fun `ingredients follow the language`() {
        fun names(lang: Lang): Map<String, String> {
            val all = build(raw, Rules(), names = Vocabulary.names(lang, Country.DE), words = lang.words).run { bought() + check + have + ignored }
            assertEquals("no two items look the same in $lang", all.size, all.map { it.name.lowercase() }.toSet().size)
            assertEquals("the recipe's wording is kept", "limone, preferibilmente biologico", all.ref("32").original)
            return all.associate { it.ref to it.name }
        }
        val (en, de, it) = Lang.entries.map(::names)
        assertEquals(listOf("lemon", "Zitrone", "limone"), listOf(en, de, it).map { it["32"] })
        assertEquals(listOf("garlic", "Knoblauch", "aglio"), listOf(en, de, it).map { it["352"] })
        assertEquals("the type decides what you buy", "rice, type Carnaroli", en["2634"])
        assertEquals("two red chillies keep their full names", "red chilli, fresh", en["103"])
    }

    @Test fun `German follows the country`() {
        fun names(country: Country) = Vocabulary.names(Lang.DE, country).let { n -> listOf("10", "459", "434", "15273").map(n::get) }
        assertEquals(listOf("Karotten", "Marillen", "Karfiol", "Schlagobers"), names(Country.AT))
        assertEquals(listOf("Möhren", "Aprikosen", "Blumenkohl", "Sahne"), names(Country.DE))
        assertEquals("where a country has no word of its own, the German one", listOf("Karotten", "Aprikosen", "Blumenkohl", "Rahm"), names(Country.CH))
        for (lang in listOf(Lang.EN, Lang.IT)) assertEquals(Vocabulary.names(lang, Country.DE), Vocabulary.names(lang, Country.AT))
        for (country in Country.entries) {
            val all = build(raw, Rules(), names = Vocabulary.names(Lang.DE, country), words = german).run { bought() + check + have + ignored }
            assertEquals("no two items look the same in $country", all.size, all.map { it.name.lowercase() }.toSet().size)
        }
    }

    @Test fun `the country comes from the first code we know`() {
        assertEquals(Country.CH, Country.of("ch", "DE"))
        assertEquals("abroad, the phone's own region", Country.DE, Country.of("it", "DE"))
        assertEquals("no SIM", Country.AT, Country.of("", "US"))
    }

    @Test fun `the vocabulary knows this list in every language`() {
        val used = raw.recipes.flatMap { it.rows }.map { number(it.ingredientRef) }.toSet()
        for (lang in Lang.entries) assertEquals("$lang", emptySet<String>(), used - Vocabulary.names(lang, Country.DE).keys)
    }

    @Test fun `units and pieces follow the language`() {
        fun texts(lang: Lang) = build(raw, Rules(), names = Vocabulary.names(lang, Country.DE), words = lang.words).run {
            listOf(bought().ref("32").needed.format(lang.words), have.ref("269").ticked.format(lang.words), bought().ref("352").pieces)
        }
        assertEquals(listOf("1½ pieces (zest) + ½", "3 pinch + 2¼ tsp + 10 g", "1 head"), texts(Lang.EN))
        assertEquals(listOf("1½ Stück (Schale) + ½", "3 Prise + 2¼ TL + 10 g", "1 Knolle"), texts(Lang.DE))
        assertEquals("1 testa", texts(Lang.IT).last())
    }

    @Test fun `your Italian notes still match in English`() {
        val typed = build(raw, Rules(), names = Vocabulary.names(Lang.EN, Country.DE), words = english).typed
        assertEquals(listOf("152"), typed.single { it.name.startsWith("Zucca") }.maybeFor.map { it.ref })
        assertEquals(listOf("555"), typed.single { it.name.startsWith("Salmone") }.maybeFor.map { it.ref })
    }

    @Test fun `by recipe, the same rows are left to tick`() {
        assertEquals(raw.recipes.size, list.recipes.size)
        val lines = list.recipes.flatMap { it.lines }
        assertEquals((list.bought() + list.check).flatMap { it.openRows }.sorted(), lines.flatMap { it.openRows }.sorted())
        val shared = lines.filter { it.item.ref == "1446" }
        assertTrue(shared.size > 1)
        assertEquals("each recipe counts only its own", 70.0, shared.sumOf { it.needed.single().value }, 0.0)
        assertTrue("water is never bought", lines.none { it.item.ref == "54" })
    }

    @Test fun `ticking one recipe leaves the others open`() {
        val row = list.bought().ref("1446").openRows.first()
        val after = build(raw, Rules(), setOf(row))
        assertEquals(1, after.recipes.flatMap { it.lines }.count { it.inBasket })
        assertFalse(after.bought().ref("1446").inBasket)
    }

    @Test fun `a recipe on the list twice shows twice, one with nothing missing stays`() {
        val twice = build(RawList(listOf(raw.recipes[0], raw.recipes[0], RawRecipe("z", "Zuppa"))), Rules())
        assertEquals(listOf("Ricetta 0", "Ricetta 0", "Zuppa"), twice.recipes.map { it.title })
        assertTrue(twice.recipes.last().lines.isEmpty())
    }

    private val milk = Added("new:1", "Milk")
    private val was = RawTyped("a", "Milk")

    @Test fun `an added item is on the list at once and can be ticked`() {
        val saved = Saved(raw = raw, added = listOf(milk), pending = mapOf("new:1" to Tick("new:1", true, 1)), basket = setOf("new:1"))
        assertTrue(saved.list!!.typed.single { it.name == "Milk" }.inBasket)
        val synced = saved.received(raw)
        assertEquals("not sent yet: nothing is lost", saved, synced)
    }

    @Test fun `an item whose reply got lost is not added twice`() {
        val list = RawList(additionalItems = listOf(was, RawTyped("b", "Milk")))
        val sent = Saved(
            added = listOf(milk.copy(before = setOf("a"))), basket = setOf("new:1"), pending = mapOf("new:1" to Tick("new:1", true, 1)),
        )
        val synced = sent.received(list)
        assertTrue(synced.added.isEmpty())
        assertEquals("the tick moves to Cookidoo's id", mapOf("b" to Tick("b", true, 1)), synced.pending)
        assertEquals(setOf("b"), synced.basket)
        assertEquals("it never arrived: send it again", 1, sent.received(RawList(additionalItems = listOf(was))).added.size)
    }

    @Test fun `milk that was already there is not mistaken for new milk`() {
        assertTrue(listOf(milk).arrived(listOf(was)).isEmpty())
        val two = listOf(milk, Added("new:2", "Milk")).map { it.copy(before = setOf("a")) }
        assertEquals("one arrived, one did not", mapOf("new:1" to "b"), two.arrived(listOf(was, RawTyped("b", "Milk"))))
    }

    private val list1 = RawList(additionalItems = listOf(was, RawTyped("b", "Bred")))
    private fun Saved.names() = list!!.typed.map { it.name }

    @Test fun `corrections and deletions show at once and wait for Cookidoo`() {
        val edited = Saved(raw = list1, basket = setOf("a"), pending = mapOf("a" to Tick("a", true, 1))).rename("b", " Bread ").remove("a")
        assertEquals(listOf("Bread"), edited.names())
        assertTrue("a deleted item has no ticks to send", edited.basket.isEmpty() && edited.pending.isEmpty())
        assertTrue(edited.unsent)
        assertEquals("an older list from Cookidoo does not undo them", edited, edited.received(list1))
        val gone = edited.received(RawList())
        assertTrue("deleted elsewhere meanwhile: nothing left to send", !gone.unsent && gone.names().isEmpty())
        assertEquals("an empty name changes nothing", edited, edited.rename("b", "  "))
        assertEquals("they survive closing the app", edited, Json.decodeFromString<Saved>(Json.encodeToString(edited)))
    }

    @Test fun `an item that never left the phone is changed without Cookidoo hearing of it`() {
        val saved = Saved(raw = RawList(), added = listOf(milk))
        assertEquals(listOf(milk.copy(name = "Oat milk")), saved.rename("new:1", "Oat milk").run { assertTrue(renamed.isEmpty()); added })
        assertTrue(!saved.remove("new:1").unsent)
    }

    @Test fun `an item changed while it is being sent`() {
        val sending = Saved(raw = RawList(), added = listOf(milk.copy(before = emptySet())))
        val renamed = sending.rename("new:1", "Oat milk")
        val removed = sending.remove("new:1")
        assertEquals(listOf("Oat milk") to emptyList<String>(), renamed.names() to removed.names())
        val there = RawList(additionalItems = listOf(was))
        assertEquals("it arrived under its old name", mapOf("a" to "Oat milk"), renamed.received(there).renamed)
        assertEquals(setOf("a"), removed.received(there).removed)
        assertEquals("it did not: send it corrected", listOf("Oat milk"), renamed.received(RawList()).run { assertTrue(this.renamed.isEmpty()); added.map { it.name } })
        assertTrue("or not at all", !removed.received(RawList()).unsent)
        // The sheet still has our id when Cookidoo's arrives.
        val late = sending.received(there)
        assertEquals(listOf("Oat milk") to emptyList<String>(), late.rename("new:1", "Oat milk").names() to late.remove("new:1").names())
    }

    @Test fun `typed names are tidied`() {
        assertEquals("Oat milk", cleanName("  Oat \n milk "))
        assertEquals("", cleanName("   "))
        assertEquals(100, cleanName("x".repeat(150)).length)
    }

    @Test fun `a list saved by an older version still opens`() {
        val old = savedJson.decodeFromString<Saved>("""{"names":{"454":"vermouth, extra dry"},"basket":["x"],"pending":{"x":{"id":"x","isOwned":true,"ownedTimestamp":1}}}""")
        assertEquals(setOf("x") to emptyList<Added>(), old.basket to old.added)
    }

    @Test fun `ticked things go below everything unticked, the last one first`() {
        val carrots = list.bought().ref("10").openRows
        val lemon = list.bought().ref("32").openRows
        val basket = (carrots + "typed1" + lemon).toSet()
        val now = build(raw, Rules(), basket)
        val before = list.stall(false, emptySet(), Rules(), italian)
        val after = now.stall(false, basket, Rules(), italian)
        assertEquals(listOf("32", "typed1", "10"), after.basket.map { it.id })
        assertTrue(after.blocks.flatMap { it.lines }.none { it.inBasket })
        assertEquals("nothing lost", before.blocks.flatMap { it.lines }.map { it.id }.toSet(),
            (after.blocks.flatMap { it.lines } + after.basket).map { it.id }.toSet())
    }

    @Test fun `forms of one ingredient are nested under its name`() {
        fun row(ref: String, grams: Double, aisle: String = "14") = RawRow(
            "row-$ref", "x", quantity = RawQuantity(grams), unitRef = "11-unit-rdpf3", ingredientRef = "x-rpf-$ref", categoryRef = "x-rpf-$aisle",
        )
        // Prawns raw and peeled, cooked and peeled; scampi; ground pepper and bell peppers.
        val raw = RawList(listOf(RawRecipe("r", "R", listOf(row("1040", 300.0), row("5846", 200.0), row("1613", 500.0), row("24", 1.0, "5"), row("65", 1.0, "1")))))
        fun stall(lang: Lang, basket: Set<String> = emptySet()) = build(raw, Rules(), basket, Vocabulary.names(lang, Country.AT), lang.words)
            .stall(false, basket, Rules(), lang.words, Vocabulary.families(lang, Country.AT))
        fun lines(lang: Lang, basket: Set<String> = emptySet()) = stall(lang, basket).blocks.flatMap { it.lines }
        val en = lines(Lang.EN)
        assertEquals(listOf("prawn" to "Cooked, peeled", "prawn" to "Raw, peeled"), en.mapNotNull { l -> l.kind?.let { it.family.title to it.label } })
        assertEquals("one kind needs no nesting", "Scampi", en.single { it.ref == "1613" && it.kind == null }.name)
        assertEquals("unlike things in other aisles", listOf(null, null), en.filter { it.ref in listOf("24", "65") }.map { it.kind })
        assertEquals(setOf("gamberi"), lines(Lang.IT).mapNotNull { it.kind?.family?.title }.toSet())
        assertEquals(listOf("Roh, geschält", "Geschält, gegart").toSet(), lines(Lang.DE).mapNotNull { it.kind?.label }.toSet())
        assertEquals("the last one stays nested", listOf("Raw, peeled"), lines(Lang.EN, setOf("row-5846")).mapNotNull { it.kind?.label })
        val ticked = stall(Lang.EN, setOf("row-5846")).basket.single()
        assertEquals("the basket has no heading to say what it is", "Prawn, cooked, peeled" to null, ticked.name to ticked.kind)
    }

    @Test fun `scampi missing from the table join the others`() {
        val rows = listOf("1613", "900001", "900002").map { RawRow("row-$it", "x", quantity = RawQuantity(1.0), ingredientRef = "x-rpf-$it", categoryRef = "x-rpf-14") }
        val saved = Saved(
            raw = RawList(listOf(RawRecipe("r", "R", rows))), country = Country.AT,
            learned = Vocabulary.learn(mapOf("en" to setOf("900001", "900002")), RawDetails(ingredients = listOf(
                RawIngredient("x-rpf-900001", defaultTitle = "Norway lobster, cooked"), RawIngredient("x-rpf-900002", defaultTitle = "Norway lobster, raw, peeled"),
            ))),
        )
        for (lang in Lang.entries) saved.copy(lang = lang).run {
            val lines = list!!.stall(false, basket, rules, lang.words, families).blocks.flatMap { it.lines }
            assertEquals("$lang", listOf("scampi"), lines.map { it.kind?.family?.title?.lowercase() }.distinct())
            assertEquals("$lang", 3, lines.map { it.kind?.label }.toSet().size)
            if (lang == Lang.EN) assertEquals(listOf("Cooked", "Raw, peeled", "Raw, unpeeled"), lines.map { it.kind?.label })
        }
    }

    @Test fun `every family with several forms has a title in every language`() {
        val en = Vocabulary.families(Lang.EN, Country.DE)
        val several = en.values.groupingBy { it.key }.eachCount().filterValues { it > 1 }.keys
        assertTrue(several.size > 150)
        for (lang in listOf(Lang.DE, Lang.IT)) {
            val titles = Vocabulary.families(lang, Country.DE).values.associate { it.key to it.title }
            val same = several.filter { titles[it].equals(en.values.first { f -> f.key == it }.title, ignoreCase = true) }
            // The same word in both languages, such as Mango, is fine; a missing title would be English too.
            assertTrue("$lang: $same", same.size < 30)
        }
    }

    @Test fun `by recipe, ticked lines name their recipe and an empty recipe keeps its sign`() {
        val first = list.recipes.first { it.lines.isNotEmpty() }
        val basket = first.lines.flatMap { it.openRows }.toSet()
        val stall = build(raw, Rules(), basket).stall(true, basket, Rules(), italian)
        val sign = stall.blocks.first { it.title == first.title }
        assertEquals(emptyList<Line>() to italian.allDone, sign.lines to sign.nothing)
        assertEquals(setOf(first.title), stall.basket.map { it.note }.toSet())
        assertEquals(first.lines.size, stall.basket.size)
    }

    @Test fun `every sign and stall is readable in both themes`() {
        fun contrast(a: Color, b: Color) = listOf(a, b).map { it.luminance() + .05f }.let { it.max() / it.min() }
        for (dark in listOf(false, true)) for (c in Rules().aisles + listOf(TYPED, CHECK, RECIPE, BASKET)) {
            val s = stallColours(c, dark)
            val text = (if (dark) darkMarket else lightMarket)
            val lowest = listOf(contrast(s.onSign, s.sign), contrast(text.onSurface, s.ground), contrast(text.onSurfaceVariant, s.ground)).min()
            assertTrue("$c, dark $dark: $lowest", lowest >= 4.5f)
        }
    }

    @Test fun `pictures come from Cookidoo and a missing one is fine`() {
        val zest = Rules().zestOf.entries.first { it.value == "32" }.key
        fun row(ref: String) = """{"id":"$ref","ingredientNotation":"x","ingredient_ref":"I-rpf-$ref","icon":"pic/$ref"}"""
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val raw = json.decodeFromString<RawList>("""{"recipes":[
            {"title":"A","descriptiveAssets":[{"square":"s","landscape":"l","type":"image"}],"recipeIngredientGroups":[${row("32")},${row(zest)}]},
            {"title":"B","descriptiveAssets":[{"square":"s"}],"recipeIngredientGroups":[{"id":"1","ingredientNotation":"y"}]},
            {"title":"C","descriptiveAssets":null}]}""")
        val list = build(raw, Rules())
        assertEquals(listOf("l", "s", null), list.recipes.map { it.picture })
        assertEquals("the lemon, not its zest", listOf("pic/32", null), list.recipes.flatMap { it.lines }.map { it.item.picture })
    }

    private fun lookup(lang: Lang = Lang.IT, country: Country = Country.AT) = Vocabulary.lookup(lang, country)

    @Test fun `typing finds ingredients in any language, the plainest first`() {
        fun found(typed: String, lang: Lang = Lang.IT) = lookup(lang).suggest(typed).map { it.ref }
        assertEquals(listOf("46", "7310"), found("succo di limone").take(2))
        assertEquals("words may be missing, unfinished or unaccented", "46", found("SUCCO limon").first())
        assertEquals("Italian while the app is in English", "46", found("succo di limone", Lang.EN).first())
        assertEquals("46", found("Zitronensaft").first())
        assertTrue("the end of a German word", "46" in lookup(Lang.DE).suggest("zitronensaf", 9).map { it.ref } && "46" in lookup(Lang.DE).suggest("saft", 99).map { it.ref })
        assertEquals("one or several", listOf("18", "18", "18"), listOf(found("cipolle"), found("onions", Lang.EN), found("Zwiebel", Lang.DE)).map { it.first() })
        assertEquals("the amount is not part of the name", found("zucca"), found("zucca (500 g"))
        assertEquals("Italian has the word too", "2574" to "fagioli cannellini", lookup().suggest("cannellin").first().run { ref to name.take(18) })
        assertEquals("one letter says nothing", emptyList<String>(), found("l"))
        assertEquals(emptyList<String>(), found("carta igienica"))
    }

    @Test fun `brackets in Cookidoo's names are not amounts`() {
        val lookup = lookup()
        assertEquals("panna", lookup.suggest("panna").first().name)
        assertEquals(Read("16", null) to Read("16", "200 ml"), lookup.read("Panna") to lookup.read("panna (200 ml)"))
        assertEquals("three kinds would share the short name, which is a fourth", setOf("620", "187", "439", "49"),
            lookup.suggest("panna acida (", 9).filter { it.name.startsWith("panna acida") }.map { lookup.read(it.name)!!.ref }.toSet())
    }

    @Test fun `every name on offer leads back to its ingredient`() {
        // Only German differs by country.
        for (lang in Lang.entries) for (country in if (lang == Lang.DE) Country.entries else listOf(Country.AT)) {
            val lookup = lookup(lang, country)
            val names = Vocabulary.names(lang, country)
            for (name in names.values) for (s in lookup.suggest(name)) {
                assertEquals("$lang $country: ${s.name}", Read(s.ref, null), lookup.read(cleanName(s.name.capital())))
                assertEquals("with an amount", Read(s.ref, "2 kg"), lookup.read(cleanName("${s.name} (2 kg)")))
            }
        }
    }

    @Test fun `every ingredient has an aisle the app knows`() {
        val aisles = Vocabulary.names(Lang.EN, Country.AT).keys.map { lookup().aisle(it) }
        assertEquals(emptySet<String>(), aisles.toSet() - Rules().aisles.toSet())
        for (item in list.bought()) assertEquals(item.name, item.category, lookup().aisle(item.ref))
    }

    private fun typed(vararg names: String, recipes: List<RawRecipe> = emptyList(), basket: Set<String> = emptySet(), rules: Rules = Rules()) =
        build(RawList(recipes, additionalItems = names.map { RawTyped("t $it", it) }), rules, basket, Vocabulary.names(Lang.IT, Country.AT), italian, lookup())
    private fun ShoppingList.stall(byRecipe: Boolean = false, basket: Set<String> = emptySet()) = stall(byRecipe, basket, Rules(), italian)
    private fun row(ref: String, name: String, owned: Boolean = false) = RawRow(
        "row $ref", name, owned, RawQuantity(200.0), "g", "11-unit-rdpf3", "x-rpf-$ref", "x-rpf-${lookup().aisle(ref)}",
    )

    @Test fun `what you add goes to its own aisle`() {
        val list = typed("Succo di limone", "Latte (2 l)", "Carta igienica")
        assertEquals(3, list.left)
        val lines = list.stall().blocks.flatMap { b -> b.lines.map { it.name to (it.category to it.amount) } }.toMap()
        assertEquals("2" to "2 l", lines["Latte"])
        assertEquals("" , lines.getValue("Succo di limone").second)
        assertEquals("unknown things stay together", TYPED to "", lines["Carta igienica"])
        val milk = list.stall().blocks.flatMap { it.lines }.single { it.name == "Latte" }
        assertEquals("a long press edits what you typed", RawTyped("t Latte (2 l)", "Latte (2 l)"), milk.yours)
        assertTrue(milk.picture!!.endsWith("/14"))
        assertEquals("by recipe there are no aisles", listOf(3), list.stall(byRecipe = true).blocks.map { it.lines.size })
    }

    @Test fun `what you add joins the ingredient a recipe needs`() {
        val recipes = listOf(RawRecipe("r", "R", listOf(row("46", "di succo di limone"), row("7310", "di succo di limone, spremuto fresco"))))
        val list = typed("Succo di limone (1 l)", recipes = recipes)
        val juice = list.bought().ref("46")
        assertEquals("one tap ticks both", listOf("row 46", "t Succo di limone (1 l)"), juice.openRows)
        assertEquals("200 g", juice.needed.format())
        assertEquals("no guessing about others", emptyList<String>(), list.bought().ref("7310").typed)
        val line = list.stall().blocks.flatMap { it.lines }.single { it.ref == "46" }
        assertEquals("your amount is not lost", "hai scritto anche: Succo di limone (1 l)", line.note)
        assertNull("the line is not only yours", line.yours)
        assertEquals(2, list.left)
        assertEquals("ticked under its recipe, yours is still to get", false, typed("Succo di limone", recipes = recipes, basket = setOf("row 46")).bought().ref("46").inBasket)
        assertEquals("a tick by recipe leaves yours alone", listOf("row 46"), list.recipes.single().lines.first().openRows)
    }

    @Test fun `what you add is wanted even if it is at home`() {
        val recipes = listOf(RawRecipe("r", "R", listOf(row("306", "di olio extravergine di oliva"), row("54", "di acqua"), row("46", "di succo di limone", owned = true))))
        val names = Vocabulary.names(Lang.IT, Country.AT)
        val before = typed(recipes = recipes)
        assertEquals(listOf(listOf("306"), listOf("54"), listOf("46")), listOf(before.check, before.ignored, before.have).map { l -> l.map { it.ref } })
        val list = typed(names.getValue("306"), names.getValue("54"), names.getValue("46"), recipes = recipes)
        assertEquals(setOf("306", "54", "46"), list.bought().map { it.ref }.toSet())
        assertEquals("già in casa: 200 g", list.stall().blocks.flatMap { it.lines }.single { it.ref == "46" }.note!!.substringAfter(" · "))
    }

    // Not in the table. Poultry broth, 135, is there without an Italian name.
    private val vermouth = RawIngredient("x.Ingredient-rpf-454", "di Vermouth extra dry", "vermouth, extra dry", "com.vorwerk.categories.ShoppingCategory-rpf-9")
    private val broth = RawIngredient("x.Ingredient-rpf-135", "di brodo di pollame", "something else", "x-rpf-1")
    private fun recipe(language: String, vararg refs: String) =
        RawRecipe("r", "R", refs.map { RawRow("row $it", "di qualcosa $it", ingredientRef = "x-rpf-$it", categoryRef = "x-rpf-9") }, language = language)
    private fun Columns.after(recipe: RawRecipe, vararg found: RawIngredient): Columns =
        this + Vocabulary.learn(Vocabulary.gaps(recipe, this), RawDetails(recipe.language, found.toList())).mapValues { (column, new) -> this[column].orEmpty() + new }

    @Test fun `an ingredient the table does not know is learned from a recipe`() {
        val recipe = recipe("it", "454", "46")
        val learned = emptyMap<String, Map<String, String>>().after(recipe, vermouth)
        assertEquals(mapOf("en" to mapOf("454" to "vermouth, extra dry"), "aisle" to mapOf("454" to "9"), "it" to mapOf("454" to "Vermouth extra dry")), learned)
        assertEquals("nothing left to ask", emptyMap<String, Set<String>>(), Vocabulary.gaps(recipe, learned))
        assertEquals(emptyList<Suggestion>(), lookup().suggest("vermouth extra"))
        val lookup = Vocabulary.lookup(Lang.IT, Country.AT, learned)
        assertEquals(Suggestion("454", "Vermouth extra dry", "9"), lookup.suggest("vermouth extra").first())
        assertEquals(Read("454", "50 ml"), lookup.read("vermouth extra dry (50 ml)"))
        val saved = Saved(raw = RawList(additionalItems = listOf(RawTyped("a", "Vermouth extra dry"))), learned = learned, lang = Lang.IT)
        assertEquals("in its aisle, with no recipe on the list", "9" to "Vermouth extra dry", saved.list!!.buy.single().run { category to items.single().name })
        assertEquals("it survives closing the app", saved, Json.decodeFromString<Saved>(Json.encodeToString(saved)))
    }

    @Test fun `a recipe fills a gap in its own language and changes nothing else`() {
        val learned = emptyMap<String, Map<String, String>>().after(recipe("it", "135", "46"), broth, vermouth)
        assertEquals("the table has the rest", mapOf("it" to mapOf("135" to "brodo di pollame")), learned)
        val names = Vocabulary.names(Lang.IT, Country.AT)
        assertEquals(names + ("135" to "brodo di pollame"), Vocabulary.names(Lang.IT, Country.AT, learned))
        assertEquals(Vocabulary.names(Lang.DE, Country.AT), Vocabulary.names(Lang.DE, Country.AT, learned))
        assertEquals("a German recipe has no Italian name for it", emptyMap<String, Set<String>>(), Vocabulary.gaps(recipe("de", "135"), emptyMap()))
        val german = emptyMap<String, Map<String, String>>().after(recipe("de", "454"), vermouth.copy(title = "Wermut, extra trocken"))
        assertEquals("an Italian recipe adds its own name later", mapOf("it" to setOf("454")), Vocabulary.gaps(recipe("it", "454"), german))
        assertEquals("a language the app does not speak", setOf("en", "aisle"), Vocabulary.gaps(recipe("fr", "454"), emptyMap()).keys)
    }

    @Test fun `what Cookidoo does not say is asked only once`() {
        val recipe = recipe("it", "454", "999999", "")
        val learned = emptyMap<String, Map<String, String>>().after(recipe, vermouth.copy(title = null, categoryRef = null))
        assertEquals(emptyMap<String, Set<String>>(), Vocabulary.gaps(recipe, learned))
        assertEquals("10", Vocabulary.lookup(Lang.IT, Country.AT, learned).aisle("454"))
        val items = Saved(raw = RawList(listOf(recipe)), learned = learned, lang = Lang.IT).list!!.bought().associate { it.ref to it.fullName }
        assertEquals("English before the recipe's wording, and that before nothing", "vermouth, extra dry" to "qualcosa 999999", items["454"] to items["999999"])
    }

    @Test fun `of two ingredients with the same name, the one a recipe needs`() {
        assertEquals("83", lookup().read("petto di pollo")!!.ref)
        assertEquals("2993", lookup().read("petto di pollo", setOf("2993"))!!.ref)
    }

    @Test fun `the same thing added twice is one line with both to edit`() {
        val list = typed("Latte", "latte")
        assertEquals(1, list.left)
        assertEquals(listOf("t Latte", "t latte"), list.bought().single().run { yours.map { it.id }.also { assertEquals(openRows, it) } })
        assertNull(list.stall().blocks.single().lines.single().yours)
    }

    @Test fun `every language names every aisle and unit`() {
        for (lang in Lang.entries) {
            assertEquals(Rules().aisles.toSet(), lang.words.aisles.keys)
            assertEquals(english.units.keys, lang.words.units.keys)
            assertEquals(Theme.entries.toSet(), lang.words.themes.keys)
        }
    }
}
