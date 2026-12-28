package app.cookidont.data

import android.content.Context
import app.cookidont.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** What survives closing the app, so the list opens with no signal. */
@Serializable
data class Saved(
    val raw: RawList? = null,
    val fetchedAt: Long = 0,
    /** Ticked on this shopping trip. */
    val basket: Set<String> = emptySet(),
    /** Ticks Cookidoo has not received yet. */
    val pending: Map<String, Tick> = emptyMap(),
    val rules: Rules = Rules(),
    /** Standard names by ingredient number; empty when Cookidoo has none. */
    val names: Map<String, String> = emptyMap(),
    val lang: Lang = Lang.EN,
) {
    val list: ShoppingList? by lazy { raw?.withTicks(pending.mapValues { it.value.owned })?.let { build(it, rules, basket, names, lang.words) } }
}

class Shopping(context: Context, private val cookidoo: Cookidoo) {
    private val file = File(context.filesDir, "list.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val syncing = Mutex()
    private val _saved = MutableStateFlow(read())
    val saved: StateFlow<Saved> = _saved

    private fun read(): Saved = try {
        if (file.exists()) json.decodeFromString(file.readText()) else Saved()
    } catch (_: SerializationException) {
        Saved()
    }

    @Synchronized
    private fun change(edit: (Saved) -> Saved) {
        _saved.update(edit)
        file.writeAtomically(json.encodeToString(_saved.value).encodeToByteArray())
    }

    /** Tick or untick everything behind one line of the list. */
    fun toggle(ids: List<String>) = change { s ->
        val tick = !s.basket.containsAll(ids)
        val now = System.currentTimeMillis()
        s.copy(
            basket = if (tick) s.basket + ids else s.basket - ids.toSet(),
            pending = s.pending + ids.associateWith { Tick(it, tick, now) },
        )
    }

    fun setStaple(ref: String, staple: Boolean) = change {
        it.copy(rules = it.rules.copy(staples = if (staple) it.rules.staples + ref else it.rules.staples - ref))
    }

    fun setLang(lang: Lang) = change { it.copy(lang = lang) }

    /** Shopping done: what is in the basket moves to "at home". */
    fun finishTrip() = change { it.copy(basket = emptySet()) }

    fun forget() = change { Saved(rules = it.rules, names = it.names, lang = it.lang) }

    /** Read first, so ticks for rows that no longer exist are dropped, then send. */
    @Throws(IOException::class, SignedOutException::class)
    suspend fun sync() = syncing.withLock {
        val fresh = cookidoo.readList()
        val known = fresh.rowIds + fresh.typedIds
        change {
            it.copy(
                raw = fresh, fetchedAt = System.currentTimeMillis(),
                basket = it.basket intersect known, pending = it.pending.filterKeys(known::contains),
            )
        }
        val (typed, rows) = _saved.value.pending.values.partition { it.id in fresh.typedIds }
        if (rows.isNotEmpty()) { cookidoo.tickRows(rows); sent(rows) }
        if (typed.isNotEmpty()) { cookidoo.tickTyped(typed); sent(typed) }
        learnNames(fresh)
    }

    /** One request per recipe with unknown ingredients. Last, and never a reason for a sync to fail. */
    private suspend fun learnNames(list: RawList) {
        for (recipe in list.recipes) {
            val wanted = recipe.rows.map { number(it.ingredientRef) }.filter { it.isNotEmpty() && it !in _saved.value.names }
            if (wanted.isEmpty() || recipe.id.isEmpty()) continue
            val found = try {
                cookidoo.readNames(recipe.id)
            } catch (_: HttpException) {
                continue
            } catch (_: SerializationException) {
                continue
            } catch (_: IOException) {
                return
            }
            change { s -> s.copy(names = s.names + wanted.associateWith { found[it].orEmpty() }) }
        }
    }

    /** Forget ticks that arrived, unless they changed again in the meantime. */
    private fun sent(ticks: List<Tick>) = change { s ->
        s.copy(
            raw = s.raw?.withTicks(ticks.associate { it.id to it.owned }),
            pending = s.pending.filterValues { it !in ticks },
        )
    }
}
