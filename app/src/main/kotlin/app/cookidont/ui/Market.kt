package app.cookidont.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.cookidont.R
import app.cookidont.core.BASKET
import app.cookidont.core.CHECK
import app.cookidont.core.RECIPE
import app.cookidont.core.TYPED
import kotlin.math.abs

/** Hand-painted signs over the stalls, and the amounts below them. */
val signFont = FontFamily(Font(R.font.sofia_800, FontWeight.ExtraBold))
private val textFont = FontFamily(Font(R.font.hanken_400, FontWeight.Normal), Font(R.font.hanken_600, FontWeight.SemiBold))

private val ink = Color(0xFF14201A)
private val night = Color(0xFF0F1311)

val lightMarket = lightColorScheme(
    primary = ink, onPrimary = Color.White, background = Color.White, onBackground = ink, surface = Color.White, onSurface = ink,
    onSurfaceVariant = Color(0xFF56605A), surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHighest = Color(0xFFE6EAE6), outline = Color(0xFF7C867F), outlineVariant = Color(0xFFCFD6D0), error = Color(0xFFB3301B),
)
val darkMarket = darkColorScheme(
    primary = Color(0xFFF2F4EF), onPrimary = night, background = night, onBackground = Color(0xFFF2F4EF), surface = night,
    onSurface = Color(0xFFF2F4EF), onSurfaceVariant = Color(0xFFA9B3AC), surfaceContainerLow = Color(0xFF1A201D),
    surfaceContainer = Color(0xFF1A201D), surfaceContainerHighest = Color(0xFF313A35), outline = Color(0xFF8A948D),
    outlineVariant = Color(0xFF3A443E), error = Color(0xFFFF8A73),
)

/** The colour of each aisle's sign, taken from what lies there. By Cookidoo's category number. */
private val signs = mapOf(
    "1" to Color(0xFF2C6B3A), // vegetables
    "2" to Color(0xFFA9D3F0), // dairy
    "3" to Color(0xFF8F1D2C), // meat
    "5" to Color(0xFFB9470F), // spices: paprika
    "6" to Color(0xFF7A4B2A), // baking and nuts
    "7" to Color(0xFFD9B26A), // cereals
    "8" to Color(0xFFF5BD1F), // fruit
    "9" to Color(0xFF5B2A6E), // drinks: grapes
    "11" to Color(0xFF6A6C14), // oils: olives
    "12" to Color(0xFFE986B2), // sweets
    "14" to Color(0xFF155E85), // fish
    "15" to Color(0xFF6CCBDB), // frozen
    "16" to Color(0xFF3E4FA0), // tins
    "17" to Color(0xFFEE9AA0), // cold meat
    TYPED to Color(0xFFC2361F),
    CHECK to Color(0xFFE4DCC8), // a paper bag
)

class StallColours(val sign: Color, val onSign: Color, val ground: Color)

fun stallColours(category: String, dark: Boolean): StallColours {
    val paper = if (dark) night else Color.White
    val sign = signs[category] ?: when (category) {
        RECIPE -> if (dark) Color(0xFF2B3831) else ink
        BASKET -> if (dark) Color(0xFF262D29) else Color(0xFFDDE2DD)
        else -> Color(0xFF4A5560)
    }
    // Recipes hold things from every aisle, and the basket should stay quiet.
    val ground = if (category == RECIPE || category == BASKET) paper else sign.ground(dark)
    return StallColours(sign, if (sign.luminance() > .2f) ink else Color.White, ground)
}

/** The same hue, washed out. Mixing with white instead would turn the dark signs grey. */
private fun Color.ground(dark: Boolean): Color {
    val high = maxOf(red, green, blue)
    val low = minOf(red, green, blue)
    val span = high - low
    val hue = if (span == 0f) 0f else 60 * when (high) {
        red -> ((green - blue) / span).mod(6f)
        green -> (blue - red) / span + 2
        else -> (red - green) / span + 4
    }
    // Pale and dark signs each look dull to one of these measures.
    val strength = if (span == 0f) 0f else maxOf(span / high, span / (1 - abs(high + low - 1)))
    return if (dark) Color.hsl(hue, strength * .4f, .11f) else Color.hsl(hue, strength * .75f, .92f)
}

@Composable
fun MarketTheme(dark: Boolean, content: @Composable () -> Unit) {
    fun TextStyle.ours() = copy(fontFamily = textFont, letterSpacing = 0.sp)
    val type = Typography().run {
        copy(
            bodyLarge = bodyLarge.ours(), bodyMedium = bodyMedium.ours(), bodySmall = bodySmall.ours(),
            labelLarge = labelLarge.ours().copy(fontWeight = FontWeight.SemiBold), labelMedium = labelMedium.ours(), titleMedium = titleMedium.ours(),
        )
    }
    MaterialTheme(if (dark) darkMarket else lightMarket, typography = type, content = content)
}
