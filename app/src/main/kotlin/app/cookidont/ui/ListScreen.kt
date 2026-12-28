package app.cookidont.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cookidont.CookidontModel
import app.cookidont.core.Item
import app.cookidont.core.Lang
import app.cookidont.core.Rules
import app.cookidont.core.Words
import app.cookidont.core.format
import java.text.DateFormat
import java.util.Date

/** A sheet of paper: ink, one red, hairlines. */
@Composable
fun SheetTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFFFF9A8F), onPrimary = Color(0xFF3A0A06), background = Color(0xFF141414),
        surface = Color(0xFF141414), surfaceContainerLow = Color(0xFF1E1E1E), surfaceContainer = Color(0xFF242424),
        surfaceContainerHighest = Color(0xFF363636), onBackground = Color(0xFFF1F1F1),
        onSurface = Color(0xFFF1F1F1), onSurfaceVariant = Color(0xFFA9A9A9), outlineVariant = Color(0xFF363636),
    ) else lightColorScheme(
        primary = Color(0xFFA32D2D), onPrimary = Color.White, background = Color.White,
        surface = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
        surfaceContainerHighest = Color(0xFFEDEDED), onBackground = Color(0xFF191919),
        onSurface = Color(0xFF191919), onSurfaceVariant = Color(0xFF666666), outlineVariant = Color(0xFFDADADA),
    )
    MaterialTheme(colorScheme = colors, content = content)
}

private fun String.capital() = replaceFirstChar { it.uppercase() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(model: CookidontModel) {
    val saved by model.saved.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val problem by model.problem.collectAsStateWithLifecycle()
    var openRef by remember { mutableStateOf<String?>(null) }
    val list = saved.list
    val words = saved.lang.words
    val everything = list?.run { buy.flatMap { it.items } + check + have + ignored }.orEmpty()

    Scaffold(
        bottomBar = {
            if (saved.basket.isNotEmpty()) Button(
                model::finishTrip, Modifier.navigationBarsPadding().padding(20.dp, 8.dp).fillMaxWidth().height(52.dp),
            ) { Text(words.finish, fontSize = 17.sp) }
        },
    ) { padding ->
        PullToRefreshBox(busy, { model.sync() }, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 32.dp)) {
                item("title") { Column {
                    val left = list?.run { buy.sumOf { s -> s.items.count { !it.inBasket } } + typed.count { !it.inBasket } }
                    Title(left, problem?.invoke(words), saved.fetchedAt, saved.lang, model)
                } }
                if (list == null) return@LazyColumn

                for (section in list.buy) {
                    header(words.aisles[section.category] ?: words.other)
                    lines(section.items, saved.rules, words, model) { openRef = it }
                }
                if (list.typed.isNotEmpty()) header(words.typedByYou)
                items(list.typed, key = { it.id }) { t ->
                    val note = t.maybeFor.joinToString {
                        "${it.name} ${it.needed.ifEmpty { it.ticked }.format(words)}" + if (it.open) "" else " (${words.atHome})"
                    }
                    Line(t.name, "", if (note.isEmpty()) null else "${words.maybeFor}: $note", t.inBasket, { model.toggle(listOf(t.id)) })
                }
                if (list.check.isNotEmpty()) header(words.checkAtHome)
                lines(list.check, saved.rules, words, model) { openRef = it }
                item("rest") {
                    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (list.have.isNotEmpty()) Small("${words.atHome.capital()}: " + list.have.joinToString { it.name })
                        if (list.ignored.isNotEmpty()) Small("${words.leftOut.capital()}: " + list.ignored.joinToString { it.name })
                    }
                }
            }
        }
    }

    everything.find { it.ref == openRef }?.let { item ->
        ModalBottomSheet({ openRef = null }) { Details(item, words, item.ref in saved.rules.staples) { model.setStaple(item.ref, it) } }
    }
}

@Composable
private fun Title(left: Int?, problem: String?, fetchedAt: Long, lang: Lang, model: CookidontModel) {
    val words = lang.words
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(words.title, Modifier.weight(1f).semantics { heading() }, fontSize = 30.sp, fontWeight = FontWeight.Medium)
        if (left != null) Small(if (left == 0) words.allDone else words.left(left))
        Box {
            TextButton({ menu = true }, Modifier.semantics { contentDescription = "Menu" }) { Text("⋮", fontSize = 22.sp) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(words.refresh) }, { menu = false; model.sync() })
                HorizontalDivider()
                for (choice in Lang.entries) DropdownMenuItem(
                    { Text(choice.label) }, { menu = false; model.setLang(choice) },
                    Modifier.semantics { selected = choice == lang },
                    trailingIcon = { if (choice == lang) Text("✓", color = MaterialTheme.colorScheme.primary) },
                )
                HorizontalDivider()
                DropdownMenuItem({ Text(words.signOut) }, { menu = false; model.signOut() })
            }
        }
    }
    // Always exactly one line: a message that came and went would move the list
    // under your finger and tick the wrong thing.
    val time = remember(fetchedAt) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(fetchedAt)) }
    Text(
        problem ?: if (fetchedAt == 0L) " " else words.updated(time), fontSize = 14.sp, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = MaterialTheme.colorScheme.run { if (problem != null) primary else onSurfaceVariant },
    )
}

private fun LazyListScope.header(text: String) = item("header:$text") {
    Text(
        text, Modifier.padding(top = 22.dp, bottom = 2.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
    )
}

private fun LazyListScope.lines(list: List<Item>, rules: Rules, words: Words, model: CookidontModel, onOpen: (String) -> Unit) =
    items(list, key = { it.ref }) { i ->
        val exact = i.needed.format(words, words.counted[i.ref]?.loose.orEmpty())
        val notes = listOfNotNull(
            i.pieces?.takeIf { it != exact }?.let { words.forAmount(exact) },
            i.typed.takeIf { it.isNotEmpty() }?.joinToString(prefix = "${words.alsoTyped}: "),
            i.ticked.takeIf { it.isNotEmpty() }?.let { "${words.atHome}: ${it.format(words)}" },
        )
        Line(
            i.name.capital(), i.pieces ?: exact, notes.joinToString(" · ").ifEmpty { null }, i.inBasket,
            { model.toggle(i.openRows) }, words.details, { onOpen(i.ref) },
        )
    }

@Composable
private fun Line(
    name: String, amount: String, note: String?, done: Boolean, onToggle: () -> Unit, openLabel: String? = null, onOpen: (() -> Unit)? = null,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = if (done) quiet else MaterialTheme.colorScheme.onSurface
    val rule = MaterialTheme.colorScheme.outlineVariant
    val red = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                role = Role.Checkbox, onClick = onToggle, onLongClick = onOpen, onLongClickLabel = openLabel,
            )
            .semantics { toggleableState = ToggleableState(done) }
            .drawBehind { drawLine(rule, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(30.dp).height(18.dp).drawBehind {
            if (done) {
                val h = size.height
                val tick = Path().apply { moveTo(h * .05f, h * .55f); lineTo(h * .38f, h * .88f); lineTo(h, h * .15f) }
                drawPath(tick, red, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        })
        Column(Modifier.weight(1f)) {
            Text(name, color = ink, fontSize = 18.sp, textDecoration = if (done) TextDecoration.LineThrough else null)
            note?.let { Small(it) }
        }
        Text(amount, Modifier.padding(start = 12.dp).widthIn(max = 150.dp), color = ink, fontSize = 16.sp, textAlign = TextAlign.End)
    }
}

@Composable
private fun Details(item: Item, words: Words, staple: Boolean, onStaple: (Boolean) -> Unit) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(item.fullName.capital(), fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Text("${words.inRecipes}: ${item.needed.format(words)}", fontSize = 16.sp)
        if (item.original != item.fullName) Small("\"${item.original}\"")
        Small(item.recipes.joinToString("\n"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(words.staple, fontSize = 16.sp)
                Small(words.stapleHint)
            }
            Switch(staple, onStaple)
        }
    }
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, modifier, color = color, fontSize = 14.sp)
