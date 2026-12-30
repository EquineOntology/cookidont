package app.cookidont.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Cookidoo's shopping list as it arrives. Only the fields we use. */
@Serializable
data class RawList(
    val recipes: List<RawRecipe> = emptyList(),
    val customerRecipes: List<RawRecipe> = emptyList(),
    val additionalItems: List<RawTyped> = emptyList(),
)

@Serializable
data class RawRecipe(
    val id: String = "",
    val title: String = "",
    @SerialName("recipeIngredientGroups") val rows: List<RawRow> = emptyList(),
    @SerialName("descriptiveAssets") val pictures: List<RawPicture> = emptyList(),
    /** "de" or "it", for example: what its ingredients are written in. */
    val language: String = "",
)

/** An address with "{transformation}" where the size goes. */
@Serializable
data class RawPicture(val landscape: String? = null, val square: String? = null)

@Serializable
data class RawRow(
    val id: String,
    val ingredientNotation: String,
    val isOwned: Boolean = false,
    val quantity: RawQuantity? = null,
    val unitNotation: String? = null,
    @SerialName("unit_ref") val unitRef: String? = null,
    @SerialName("ingredient_ref") val ingredientRef: String? = null,
    @SerialName("shoppingCategory_ref") val categoryRef: String? = null,
    /** An address like those in [RawPicture]. */
    val icon: String? = null,
)

@Serializable
data class RawQuantity(val value: Double? = null, val from: Double? = null, val to: Double? = null)

/** The part of a recipe page that names its ingredients. */
@Serializable
data class RawDetails(val language: String = "", val ingredients: List<RawIngredient> = emptyList())

@Serializable
data class RawIngredient(
    val id: String,
    /** In the recipe's language. */
    val title: String? = null,
    /** Cookidoo's standard English name. */
    val defaultTitle: String? = null,
    @SerialName("shoppingCategory_ref") val categoryRef: String? = null,
)

@Serializable
data class RawTyped(val id: String, val name: String, val isOwned: Boolean = false)
