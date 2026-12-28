package app.cookidont.core

import kotlinx.serialization.Serializable

/**
 * How a loose amount becomes things you pick up. [per] says how much of each
 * unit one piece covers; unitless amounts use the key "".
 */
@Serializable
data class Piece(val per: Map<String, Double>)

/**
 * Shopping rules, keyed by the number in Cookidoo's ingredient_ref
 * (com.vorwerk.ingredients.Ingredient-rpf-269 is "269").
 */
@Serializable
data class Rules(
    /** Order of the sections in the shop: ShoppingCategory-rpf numbers. */
    val aisles: List<String> = listOf("1", "8", "10", "17", "3", "14", "2", "7", "16", "6", "5", "11", "9", "12", "15"),
    /** Never bought: water. */
    val ignore: Set<String> = setOf("54"),
    /** Usually at home: salt, black pepper, white pepper, olive oil. */
    val staples: Set<String> = setOf("269", "23", "417", "306"),
    /** Units that are the same when shopping: cucchiaino raso is cucchiaino. */
    val unitAliases: Map<String, String> = mapOf("353" to "23"),
    /** Where the standard name is not what you would write on a list ("garlic clove"). */
    val names: Map<String, String> = mapOf("352" to "garlic", "55" to "egg", "14" to "milk"),
    /** Average weights, so only for things where one more or less is harmless. */
    val pieces: Map<String, Piece> = mapOf(
        "352" to Piece(mapOf("" to 10.0, "g" to 40.0)), // garlic
        "32" to Piece(mapOf("" to 1.0, "g" to 120.0)), // lemon
        "10" to Piece(mapOf("" to 1.0, "g" to 80.0)), // carrot
        "18" to Piece(mapOf("" to 1.0, "g" to 150.0)), // onion
        "238" to Piece(mapOf("" to 1.0, "g" to 30.0)), // shallot
    ),
    /** Bought as part of something else: lemon zest is a lemon. */
    val zestOf: Map<String, String> = mapOf("47" to "32"),
)
