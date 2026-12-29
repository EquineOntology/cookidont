package app.cookidont.core

import kotlinx.serialization.Serializable

/** Something you added that Cookidoo has not confirmed yet. */
@Serializable
data class Added(
    /** Ours, until Cookidoo gives it one. */
    val id: String,
    val name: String,
    /** The ids Cookidoo had just before this was sent; null if it never was. */
    val before: Set<String>? = null,
)

private val spaces = Regex("\\s+")

/** At most 100 characters, as on Cookidoo's own page. */
fun cleanName(typed: String): String = typed.trim().replace(spaces, " ").take(100).trim()

/**
 * Our id to Cookidoo's, for everything that made it. Unlike a tick, an item sent
 * twice is there twice, so when a reply gets lost this is how we know not to:
 * the item is in [list], and was not before we sent it.
 */
fun List<Added>.arrived(list: List<RawTyped>): Map<String, String> {
    val free = list.toMutableList()
    return buildMap {
        for (added in this@arrived) {
            val before = added.before ?: continue
            val match = free.find { cleanName(it.name) == added.name && it.id !in before } ?: continue
            free.remove(match)
            put(added.id, match.id)
        }
    }
}

/** With your corrections and without what you deleted, whether or not Cookidoo knows. */
fun RawList.withEdits(renamed: Map<String, String>, removed: Set<String>): RawList =
    if (renamed.isEmpty() && removed.isEmpty()) this
    else copy(additionalItems = additionalItems.filter { it.id !in removed }.map { t -> renamed[t.id]?.let { t.copy(name = it) } ?: t })

fun RawList.withAdded(added: List<Added>): RawList =
    if (added.isEmpty()) this else copy(additionalItems = additionalItems + added.map { RawTyped(it.id, it.name) })
