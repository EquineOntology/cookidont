package app.cookidont.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cookidont.BuildConfig
import app.cookidont.CookidontModel
import app.cookidont.core.*
import app.cookidont.core.Line
import app.cookidont.data.Saved
import coil3.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(model: CookidontModel, dark: Boolean) {
    val saved by model.saved.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val problem by model.problem.collectAsStateWithLifecycle()
    var openRef by remember { mutableStateOf<String?>(null) }
    /** Id and name. Kept apart from the list, which may change under the open sheet. */
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun edit(typed: RawTyped) { editing = typed.id to typed.name }
    fun open(line: Line) = line.yours?.let(::edit) ?: run { openRef = line.ref }
    var byRecipe by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    // Every tick syncs too; the spinner is only for when you asked.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { if (!busy) pulled = false }
    val byAisleScroll = rememberLazyListState()
    val byRecipeScroll = rememberLazyListState()
    /** Ingredients whose forms are unfolded, by block. */
    var unfolded by rememberSaveable { mutableStateOf(listOf<String>()) }
    val list = saved.list
    val words = saved.lang.words
    val everything = list?.run { buy.flatMap { it.items } + check + have + ignored }.orEmpty()
    val stall = remember(saved, byRecipe) { list?.stall(byRecipe, saved.basket, saved.rules, words, saved.families) }

    Scaffold(
        // While you type, a screen reader should not wander into the list behind.
        if (adding || editing != null) Modifier.clearAndSetSemantics {} else Modifier,
        topBar = {
            Title(list?.left, problem?.invoke(words), saved.fetchedAt, words, byRecipe, { byRecipe = it }) { settings = true }
        },
        bottomBar = { if (list != null) Bar(words, saved.basket.isNotEmpty(), { adding = true }, model::finishTrip) },
    ) { padding ->
        PullToRefreshBox(pulled, { pulled = true; model.sync() }, Modifier.padding(padding).fillMaxSize()) {
            CompositionLocalProvider(LocalFetchedAt provides saved.fetchedAt) {
                LazyColumn(Modifier.fillMaxSize(), if (byRecipe) byRecipeScroll else byAisleScroll) {
                    for (block in stall?.blocks.orEmpty()) {
                        stickyHeader("sign ${block.id}") { Sign(block.title, block.lines.size, block.picture, stallColours(block.category, dark)) }
                        if (block.lines.isEmpty()) item("none ${block.id}") { Small(block.nothing.orEmpty(), Modifier.padding(20.dp, 14.dp)) }
                        val ground = stallColours(block.category, dark).ground
                        for ((_, lines) in block.lines.groupBy { it.kind?.family?.key ?: "line ${it.id}" }) {
                            val family = lines.first().kind?.family
                            val id = "kinds ${block.id} ${family?.key}"
                            if (family != null) item(id) {
                                Kinds(family.title.capital(), lines, id in unfolded, ground, dark, words) {
                                    unfolded = if (id in unfolded) unfolded - id else unfolded + id
                                }
                            }
                            if (family == null || id in unfolded) items(lines, { it.id }) { line ->
                                Line(line, ground, dark, words, { model.toggle(line.rows) }) { open(line) }
                            }
                        }
                    }
                    val basket = stall?.basket.orEmpty()
                    if (basket.isNotEmpty()) stickyHeader("sign $BASKET") { Sign(words.basket, basket.size, null, stallColours(BASKET, dark)) }
                    // Other keys than above, so that the list does not scroll down after a line you tick.
                    items(basket, { "$BASKET ${it.id}" }) { line ->
                        Line(line, stallColours(BASKET, dark).ground, dark, words, { model.toggle(line.rows) }) { open(line) }
                    }
                    if (list != null) item("rest") {
                        Column(Modifier.padding(20.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (list.ignored.isNotEmpty()) Small("${words.leftOut.capital()}: " + list.ignored.joinToString { it.name })
                        }
                    }
                }
            }
        }
    }

    if (settings) ModalBottomSheet({ settings = false }) { Settings(saved, words, model) }
    if (adding) TypingSheet({ adding = false }) { Add(words, saved.lookup, dark, model::add) }
    editing?.let { (id, name) ->
        TypingSheet({ editing = null }) {
            Edit(name, words, { model.rename(id, it); editing = null }) { model.remove(id); editing = null }
        }
    }
    everything.find { it.ref == openRef }?.let { item ->
        ModalBottomSheet({ openRef = null }) {
            Details(item, stallColours(item.category, dark), words, item.ref in saved.rules.staples, { openRef = null; edit(it) }) {
                model.setStaple(item.ref, it)
            }
        }
    }
}

/** Stays in view: how much is left, which way the list is sorted, and whether Cookidoo knows. */
@Composable
private fun Title(
    left: Int?, problem: String?, fetchedAt: Long, words: Words, byRecipe: Boolean, onView: (Boolean) -> Unit, onSettings: () -> Unit,
) = Column(Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding().padding(start = 20.dp, end = 4.dp, bottom = 8.dp)) {
    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        SignText(
            when (left) { null -> words.title; 0 -> words.allDone; else -> words.left(left) }, 48.sp,
            Modifier.weight(1f).padding(end = 12.dp).semantics { heading() }, autoSize = TextAutoSize.StepBased(26.sp, 48.sp),
        )
        if (left != null) ViewSwitch(byRecipe, words, onView)
        TextButton(onSettings, Modifier.widthIn(min = 48.dp).semantics { contentDescription = words.settings }, contentPadding = PaddingValues(0.dp)) {
            Text("⋮", fontSize = 24.sp)
        }
    }
    // Always exactly one line: a message that came and went would move the list
    // under your finger and tick the wrong thing.
    val time = remember(fetchedAt) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(fetchedAt)) }
    Text(
        problem ?: if (fetchedAt == 0L) " " else words.updated(time), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = MaterialTheme.colorScheme.run { if (problem != null) error else onSurfaceVariant },
    )
}

@Composable
private fun ViewSwitch(byRecipe: Boolean, words: Words, onChoose: (Boolean) -> Unit) {
    val colours = MaterialTheme.colorScheme
    Row(Modifier.selectableGroup().clip(RoundedCornerShape(8.dp)).border(2.dp, colours.primary, RoundedCornerShape(8.dp))) {
        for ((label, spoken, value) in listOf(Triple(words.aislesTab, words.byCategory, false), Triple(words.recipesTab, words.byRecipe, true))) {
            val chosen = byRecipe == value
            Box(
                Modifier.background(if (chosen) colours.primary else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { onChoose(value) }.height(44.dp).padding(horizontal = 11.dp)
                    .semantics { contentDescription = spoken },
                Alignment.Center,
            ) { Text(label, color = if (chosen) colours.onPrimary else colours.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Bar(words: Words, canFinish: Boolean, onAdd: () -> Unit, onFinish: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).navigationBarsPadding().height(60.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val on = MaterialTheme.colorScheme.onPrimary
    Box(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = onAdd)
        .semantics { contentDescription = words.add }.padding(horizontal = 20.dp), Alignment.CenterStart) {
        Text("+  ${words.add}", color = on, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
    if (canFinish) Box(Modifier.fillMaxHeight().clickable(role = Role.Button, onClick = onFinish).padding(horizontal = 20.dp), Alignment.Center) {
        SignText(words.finish, 26.sp, color = on)
    }
}

@Composable
private fun SignText(
    text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface,
    maxLines: Int = 1, align: TextAlign? = null, autoSize: TextAutoSize? = null,
) = Text(
    text, modifier, color, autoSize, size, fontFamily = signFont, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.sp, textAlign = align,
    lineHeight = size, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Sign(title: String, count: Int, picture: String?, colours: StallColours) = Row(
    Modifier.fillMaxWidth().background(colours.sign).heightIn(min = if (picture == null) 50.dp else 64.dp).padding(end = 20.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    if (picture != null) Picture(picture, "t_web_shop_120x80_2x", Modifier.size(96.dp, 64.dp))
    val start = if (picture == null) 20.dp else 0.dp
    // Long names get two lines rather than an ending you cannot read.
    val size = if (picture == null && title.length < 28) 30.sp else 23.sp
    SignText(title, size, Modifier.weight(1f).padding(start = start).semantics { heading() }, colours.onSign, maxLines = 2)
    if (count > 0) SignText("$count", 30.sp, color = colours.onSign)
}

@Composable
private fun Settings(saved: Saved, words: Words, model: CookidontModel) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SignText(words.settings, 34.sp, Modifier.semantics { heading() })
        Choices(words.theme, Theme.entries, saved.theme, { words.themes.getValue(it) }, model::setTheme)
        Choices(words.language, Lang.entries, saved.lang, { it.label }, model::setLang)
        // Only German has different names per country.
        if (saved.lang == Lang.DE) Choices(words.country, Country.entries, saved.country, { it.label }, model::setCountry)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            TextButton({ model.sync() }, contentPadding = PaddingValues(0.dp)) { Text(words.refresh, fontSize = 16.sp) }
            TextButton({ model.signOut() }, contentPadding = PaddingValues(0.dp)) { Text(words.signOut, fontSize = 16.sp) }
        }
        Small("Cookidon't ${BuildConfig.VERSION_NAME}")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choices(title: String, all: List<T>, chosen: T?, label: (T) -> String, onChoose: (T) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Small(title)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            all.forEachIndexed { n, choice ->
                SegmentedButton(
                    choice == chosen, { onChoose(choice) }, SegmentedButtonDefaults.itemShape(n, all.size), icon = {},
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary, activeContentColor = MaterialTheme.colorScheme.onPrimary,
                        inactiveContainerColor = Color.Transparent, inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) { Text(label(choice), maxLines = 1, fontSize = 15.sp) }
            }
        }
    }

/** When the list last arrived: the moment to try again the pictures that failed. */
private val LocalFetchedAt = compositionLocalOf { 0L }

/** Straight from Cookidoo's picture server, which only knows the [size]s its own page uses. Kept on the phone for offline. */
@Composable
private fun Picture(address: String, size: String, modifier: Modifier) {
    var failed by remember(address) { mutableStateOf(false) }
    var attempt by remember(address) { mutableIntStateOf(0) }
    LaunchedEffect(LocalFetchedAt.current) { if (failed) { failed = false; attempt++ } }
    key(attempt) {
        AsyncImage(
            address.replace("{transformation}", size), null, modifier,
            onError = { failed = true }, contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun LazyItemScope.Line(line: Line, ground: Color, dark: Boolean, words: Words, onToggle: () -> Unit, onOpen: () -> Unit) {
    val done = line.inBasket
    val ink = MaterialTheme.colorScheme.run { if (done) onSurfaceVariant else onSurface }
    Row(
        // Forms of one ingredient stand a step further in, under its name.
        Modifier.animateItem().fillMaxWidth().background(ground).padding(start = if (line.kind != null) 32.dp else 0.dp)
            .combinedClickable(
                role = Role.Checkbox, onClick = onToggle, onLongClick = onOpen, onLongClickLabel = if (line.yours != null) words.edit else words.details,
            )
            .semantics { toggleableState = ToggleableState(done) }
            .heightIn(min = if (line.kind != null) 52.dp else 61.dp).padding(20.dp, 5.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Plate(line.picture, stallColours(line.category, dark), ground, done, if (line.kind != null) 42.dp else 50.dp)
        Column(Modifier.weight(1f)) {
            Text(
                line.kind?.label ?: line.name, color = ink, fontSize = if (line.kind != null) 17.sp else 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            )
            line.note?.let { Small(it) }
        }
        SignText(line.amount, 26.sp, Modifier.widthIn(max = 140.dp), ink, maxLines = 3, align = TextAlign.End)
    }
}

/** An ingredient you need in several forms. Folded, it still says which and how much. */
@Composable
private fun LazyItemScope.Kinds(title: String, lines: List<Line>, open: Boolean, ground: Color, dark: Boolean, words: Words, onFold: () -> Unit) = Row(
    Modifier.animateItem().fillMaxWidth().background(ground)
        .clickable(role = Role.Button, onClick = onFold)
        .semantics { if (open) collapse { onFold(); true } else expand { onFold(); true } }
        .heightIn(min = 61.dp).padding(20.dp, 5.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Plate(lines.firstNotNullOfOrNull { it.picture }, stallColours(lines.first().category, dark), ground, false, 50.dp)
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        if (!open) Small(lines.joinToString(" · ") { "${it.kind?.label} ${it.amount}".trim() })
    }
    Small(words.kinds(lines.size))
    val ink = MaterialTheme.colorScheme.onSurface
    Box(Modifier.size(16.dp, 9.dp).drawBehind {
        val (tip, ends) = if (open) 0f to size.height else size.height to 0f
        val arrow = Path().apply { moveTo(0f, ends); lineTo(size.width / 2, tip); lineTo(size.width, ends) }
        drawPath(arrow, ink, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    })
}

/** The picture on a round plate. An empty plate has a rim, so it still looks like something to tick. */
@Composable
private fun Plate(picture: String?, colours: StallColours, ground: Color, done: Boolean, size: Dp) {
    val paper = MaterialTheme.colorScheme.background
    val ink = MaterialTheme.colorScheme.onSurface
    val plate = if (done) MaterialTheme.colorScheme.surfaceContainerHighest else if (ground == paper) colours.ground else paper
    Box(
        Modifier.size(size).background(plate, CircleShape)
            .then(if (picture == null && !done) Modifier.border(2.dp, colours.sign, CircleShape) else Modifier),
        Alignment.Center,
    ) {
        if (picture != null) Picture(picture, "t_web_ingredient_48x48_2x", Modifier.fillMaxSize().padding(size / 9).alpha(if (done) .3f else 1f))
        // The tick goes on top of the picture, which fades.
        if (done) Box(Modifier.size(size * .42f).drawBehind {
            val h = this.size.height
            val tick = Path().apply { moveTo(h * .05f, h * .55f); lineTo(h * .38f, h * .88f); lineTo(h, h * .15f) }
            drawPath(tick, ink, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        })
    }
}

@Composable
private fun Details(
    item: Item, colours: StallColours, words: Words, staple: Boolean, onEdit: (RawTyped) -> Unit, onStaple: (Boolean) -> Unit,
) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(76.dp).background(colours.ground, CircleShape), Alignment.Center) {
                item.picture?.let { Picture(it, "t_web_ingredient_48x48_2x", Modifier.size(56.dp)) }
            }
            SignText(item.fullName.capital(), 32.sp, Modifier.weight(1f).semantics { heading() }, maxLines = 3)
        }
        if (item.recipes.isNotEmpty()) {
            // All of it can be ticked already when only you still need some.
            if (item.needed.isNotEmpty()) Text("${words.inRecipes}: ${item.needed.format(words)}", fontSize = 16.sp)
            else Text("${words.atHome.capital()}: ${item.ticked.format(words)}", fontSize = 16.sp)
            if (item.original != item.fullName) Small("\"${item.original}\"")
            Small(item.recipes.joinToString("\n"))
        }
        for (typed in item.yours) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${words.typedByYou}: ${typed.name}", Modifier.weight(1f), fontSize = 16.sp)
            TextButton({ onEdit(typed) }, contentPadding = PaddingValues(0.dp)) { Text(words.edit, fontSize = 16.sp) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(words.staple, fontSize = 16.sp)
                Small(words.stapleHint)
            }
            Switch(staple, onStaple)
        }
    }
}

/**
 * A sheet to type in. Unlike [ModalBottomSheet] it is part of the main window, not one of its own:
 * that one asks Android not to make room for the keyboard, and on some phones ended up under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypingSheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(BottomSheetDefaults.ScrimColor).pointerInput(Unit) { detectTapGestures { onClose() } }) {
        Surface(
            // Taps next to the field stay in the sheet.
            Modifier.align(Alignment.BottomCenter).widthIn(max = BottomSheetDefaults.SheetMaxWidth).fillMaxWidth().pointerInput(Unit) { detectTapGestures {} },
            BottomSheetDefaults.ExpandedShape, BottomSheetDefaults.ContainerColor,
        ) {
            // Above the keyboard, or above the navigation buttons when it is closed.
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(top = 24.dp)) { content() }
        }
    }
}

/** Stays open, so you can add several things in a row. */
@Composable
private fun Add(words: Words, lookup: Lookup, dark: Boolean, onAdd: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var added by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    val found = remember(name, lookup) { lookup.suggest(name) }
    fun add(typed: String = name) {
        val clean = cleanName(typed).ifEmpty { return }
        onAdd(clean)
        added = if (added.isEmpty()) clean else "$added, $clean"
        name = ""
    }
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Above the field, which stays where it is; the best is the nearest, and the last to go when there is little room.
        LazyColumn(Modifier.weight(1f, fill = false), reverseLayout = true) {
            items(found, { it.ref }) { s ->
                Offer(s, stallColours(s.aisle, dark), words) { add(s.name.capital() + amountIn(name)?.let { " ($it)" }.orEmpty()) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                name, { name = it }, Modifier.weight(1f).focusRequester(field), singleLine = true,
                placeholder = { Text(words.addHint) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
            TextButton({ add() }, enabled = name.isNotBlank()) { Text(words.add, fontSize = 16.sp) }
        }
        // Always there, so the field does not move after the first one.
        Small(if (added.isEmpty()) " " else "✓ $added")
    }
}

/** An ingredient Cookidoo knows, and the aisle it will be in. */
@Composable
private fun Offer(suggestion: Suggestion, colours: StallColours, words: Words, onPick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick).heightIn(min = 52.dp).padding(vertical = 4.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Plate(suggestion.picture, colours, MaterialTheme.colorScheme.background, false, 42.dp)
    Column(Modifier.weight(1f)) {
        Text(suggestion.name.capital(), fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        Small(words.aisles[suggestion.aisle] ?: words.other)
    }
}

/** The keyboard waits until you touch the text: you may only want to delete. */
@Composable
private fun Edit(was: String, words: Words, onSave: (String) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(was) }
    fun save() { if (cleanName(name).isNotEmpty()) onSave(name) }
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SignText(words.edit, 30.sp, Modifier.semantics { heading() })
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            TextButton(onDelete, contentPadding = PaddingValues(0.dp)) { Text(words.delete, color = MaterialTheme.colorScheme.error, fontSize = 16.sp) }
            TextButton(::save, enabled = name.isNotBlank()) { Text(words.save, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 19.sp)
