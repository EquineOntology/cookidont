package app.cookidont.data

import android.content.Context
import android.telephony.TelephonyManager
import app.cookidont.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

/** What survives closing the app, so the list opens with no signal. */
@Serializable
data class Saved(
    val raw: RawList? = null,
    val fetchedAt: Long = 0,
    /** Ticked on this shopping trip. */
    val basket: Set<String> = emptySet(),
    /** Ticks Cookidoo has not received yet. */
    val pending: Map<String, Tick> = emptyMap(),
    /** Added here, not in Cookidoo yet. */
    val added: List<Added> = emptyList(),
    /** Corrected and deleted here, not in Cookidoo yet. */
    val renamed: Map<String, String> = emptyMap(),
    val removed: Set<String> = emptySet(),
    /** Our ids to Cookidoo's: an item can arrive while you are still editing it. */
    @Transient val arrived: Map<String, String> = emptyMap(),
    val rules: Rules = Rules(),
    /** What was missing from [Vocabulary], from the recipes you planned; empty when Cookidoo has nothing either. */
    val learned: Columns = emptyMap(),
    val lang: Lang = Lang.EN,
    val theme: Theme = Theme.AUTO,
    /** Null until the phone has been asked where it is. */
    val country: Country? = null,
) {
    /** Better an English name than none, for what the table does not know at all. */
    private val names get() = learned["en"].orEmpty() + Vocabulary.names(lang, country ?: Country.of(), learned)
    /** Finds ingredients by name, for what you type and what you typed. */
    val lookup by lazy { Vocabulary.lookup(lang, country ?: Country.of(), learned) }
    val list: ShoppingList? by lazy { raw?.withAdded(added)?.withEdits(renamed, removed)?.withTicks(pending.mapValues { it.value.owned })?.let { build(it, rules, basket, names, lang.words, lookup) } }

    val families: Map<String, Family> by lazy { Vocabulary.families(lang, country ?: Country.of(), learned) }

    val unsent get() = pending.isNotEmpty() || added.isNotEmpty() || renamed.isNotEmpty() || removed.isNotEmpty()
}

/**
 * With [list] as what Cookidoo has now. Added items that made it take over Cookidoo's id,
 * ticks and corrections included; those for rows that no longer exist are dropped.
 */
internal fun Saved.received(list: RawList): Saved {
    val ids = added.arrived(list.additionalItems)
    // Not there after all, so it can go out corrected, or not at all.
    val waiting = added.filter { it.id !in ids && it.id !in removed }.map { a -> renamed[a.id]?.let { a.copy(name = it) } ?: a }
    val known = list.rowIds + list.typedIds + waiting.map { it.id }
    return copy(
        raw = list, added = waiting, arrived = arrived + ids,
        renamed = renamed.mapKeys { ids[it.key] ?: it.key }.filterKeys { it in list.typedIds },
        removed = removed.map { ids[it] ?: it }.toSet() intersect list.typedIds,
        basket = basket.map { ids[it] ?: it }.toSet() intersect known,
        pending = pending.values.map { it.copy(id = ids[it.id] ?: it.id) }.filter { it.id in known }.associateBy { it.id },
    )
}

/** One that never left is simply changed; one Cookidoo has, or may have, is put on the list of things to tell it. */
internal fun Saved.rename(id: String, typed: String): Saved {
    val now = arrived[id] ?: id
    val name = cleanName(typed).ifEmpty { return this }
    return if (added.any { it.id == now && it.before == null }) copy(added = added.map { if (it.id == now) it.copy(name = name) else it })
    else copy(renamed = renamed + (now to name))
}

internal fun Saved.remove(id: String): Saved {
    val now = arrived[id] ?: id
    val neverLeft = added.any { it.id == now && it.before == null }
    return copy(
        added = if (neverLeft) added.filter { it.id != now } else added,
        removed = if (neverLeft) removed else removed + now,
        renamed = renamed - now, basket = basket - now, pending = pending - now,
    )
}

/** Older versions saved things we no longer do. */
internal val savedJson = Json { ignoreUnknownKeys = true }

class Shopping(private val context: Context, private val cookidoo: Cookidoo) {
    private val file = File(context.filesDir, "list.json")
    private val syncing = Mutex()
    private val _saved = MutableStateFlow(read().let { it.copy(country = it.country ?: here()) })
    val saved: StateFlow<Saved> = _saved

    private fun read(): Saved = try {
        if (file.exists()) savedJson.decodeFromString(file.readText()) else Saved()
    } catch (_: SerializationException) {
        Saved()
    }

    /** From the mobile network and the phone's settings; neither needs a permission. */
    private fun here() = Country.of(
        context.getSystemService(TelephonyManager::class.java)?.networkCountryIso, Locale.getDefault().country,
    )

    @Synchronized
    private fun change(edit: (Saved) -> Saved) {
        _saved.update(edit)
        file.writeAtomically(savedJson.encodeToString(_saved.value).encodeToByteArray())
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

    /** False when there is nothing to add. */
    fun add(typed: String): Boolean {
        val name = cleanName(typed).ifEmpty { return false }
        change { it.copy(added = it.added + Added("new:${UUID.randomUUID()}", name)) }
        return true
    }

    fun rename(id: String, name: String) = change { it.rename(id, name) }

    fun remove(id: String) = change { it.remove(id) }

    fun setStaple(ref: String, staple: Boolean) = change {
        it.copy(rules = it.rules.copy(staples = if (staple) it.rules.staples + ref else it.rules.staples - ref))
    }

    fun setLang(lang: Lang) = change { it.copy(lang = lang) }

    fun setCountry(country: Country) = change { it.copy(country = country) }

    fun setTheme(theme: Theme) = change { it.copy(theme = theme) }

    /** Shopping done: what is in the basket leaves the list. */
    fun finishTrip() = change { it.copy(basket = emptySet()) }

    fun forget() = change { Saved(rules = it.rules, learned = it.learned, lang = it.lang, theme = it.theme, country = it.country) }

    /** Read first, so ticks for rows that no longer exist are dropped, then send. */
    @Throws(IOException::class, SignedOutException::class)
    suspend fun sync() = syncing.withLock {
        val fresh = cookidoo.readList()
        change { it.received(fresh).copy(fetchedAt = System.currentTimeMillis()) }
        val rows = _saved.value.pending.values.filter { it.id in fresh.rowIds }
        if (rows.isNotEmpty()) { cookidoo.tickRows(rows); sent(rows) }
        sendAdded(fresh.typedIds)
        // All of these after adding, so an item added and changed offline has Cookidoo's id.
        sendEdits()
        val typedIds = _saved.value.raw?.typedIds.orEmpty()
        val typed = _saved.value.pending.values.filter { it.id in typedIds }
        if (typed.isNotEmpty()) { cookidoo.tickTyped(typed); sent(typed) }
        learn(fresh)
    }

    private suspend fun sendEdits() {
        val removed = _saved.value.removed
        if (removed.isNotEmpty()) {
            cookidoo.remove(removed)
            change { it.copy(raw = it.raw?.withEdits(emptyMap(), removed), removed = it.removed - removed) }
        }
        val renamed = _saved.value.renamed
        if (renamed.isNotEmpty()) {
            cookidoo.rename(renamed)
            // Unless you corrected it again in the meantime.
            change { s -> s.copy(raw = s.raw?.withEdits(renamed, emptySet()), renamed = s.renamed.filter { (id, name) -> renamed[id] != name }) }
        }
    }

    private suspend fun sendAdded(before: Set<String>) {
        val ids = _saved.value.added.map { it.id }.toSet().ifEmpty { return }
        // Saved before sending: the reply may never come, or the app may be closed by then.
        change { s -> s.copy(added = s.added.map { if (it.id in ids) it.copy(before = before) else it }) }
        val reply = cookidoo.add(_saved.value.added.filter { it.id in ids }.map { it.name })
        change { s ->
            val list = s.raw ?: return@change s
            val now = s.received(list.copy(additionalItems = list.additionalItems + reply))
            now.copy(added = now.added.filter { it.id !in ids })
        }
    }

    /** One request per recipe with ingredients we know too little about. Last, and never a reason for a sync to fail. */
    private suspend fun learn(list: RawList) {
        val before = _saved.value.learned
        var learned = before
        for (recipe in list.recipes) {
            val gaps = Vocabulary.gaps(recipe, learned)
            if (gaps.isEmpty() || recipe.id.isEmpty()) continue
            val page = try {
                cookidoo.readDetails(recipe.id)
            } catch (_: HttpException) {
                continue
            } catch (_: SerializationException) {
                continue
            } catch (_: IOException) {
                break
            }
            learned = learned + Vocabulary.learn(gaps, page).mapValues { (column, new) -> learned[column].orEmpty() + new }
        }
        // All at once, as every change means going through all the names again.
        if (learned != before) change { it.copy(learned = learned) }
    }

    /** Forget ticks that arrived, unless they changed again in the meantime. */
    private fun sent(ticks: List<Tick>) = change { s ->
        s.copy(
            raw = s.raw?.withTicks(ticks.associate { it.id to it.owned }),
            pending = s.pending.filterValues { it !in ticks },
        )
    }
}
