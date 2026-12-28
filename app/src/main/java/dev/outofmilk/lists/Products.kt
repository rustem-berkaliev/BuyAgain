package dev.outofmilk.lists

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as str
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private class DragAnchor(val id: String, val from: Int, val height: Int, val grabOffset: Float)

private data class DragPreview(
    val anchor: DragAnchor,
    val finger: Float,
    val to: Int = anchor.from
) {
    val top get() = finger - anchor.grabOffset

    fun shift(index: Int): Float = when {
        index in (anchor.from + 1)..to -> -anchor.height.toFloat()
        index in to until anchor.from -> anchor.height.toFloat()
        else -> 0f
    }
}

private fun LazyListLayoutInfo.buyTop(): Int =
    visibleItemsInfo.firstOrNull { it.key == "header-false" }
        ?.let { it.offset + it.size }
        ?.coerceIn(viewportStartOffset, viewportEndOffset) ?: viewportStartOffset

private fun LazyListLayoutInfo.buyBottom(): Int =
    visibleItemsInfo.firstOrNull { it.key == "header-true" }
        ?.offset?.coerceIn(viewportStartOffset, viewportEndOffset) ?: viewportEndOffset

private fun DragPreview.withTarget(layout: LazyListLayoutInfo, positions: Map<String, Int>): DragPreview {
    val start = layout.buyTop()
    val end = layout.buyBottom()
    val rows = layout.visibleItemsInfo.mapNotNull { row ->
        val index = positions[row.key as? String] ?: return@mapNotNull null
        if (row.offset + row.size <= start || row.offset >= end) return@mapNotNull null
        // Find the gaps in the list after removing the dragged row.
        val removedHeight = if (index > anchor.from) anchor.height else 0
        index to (row.offset + row.size / 2f - removedHeight)
    }.sortedBy { it.first }
    val first = rows.firstOrNull()?.first ?: return this
    val last = rows.last().first
    val next = rows.firstOrNull { (index, midpoint) -> index != anchor.from && top < midpoint }?.first
    val target = when {
        finger <= start -> first
        finger >= end || next == null -> last
        next > anchor.from -> next - 1
        else -> next
    }
    return copy(to = target.coerceIn(first, last))
}

@Composable
fun Products(basket: Basket, model: ListsModel, lists: () -> Unit, menu: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var editor by remember { mutableStateOf<Item?>(null) }
    var choose by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf<Boolean?>(null) }
    var already by remember { mutableStateOf(false) }
    var drag by remember(basket.info.id) { mutableStateOf<DragPreview?>(null) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val dark = LocalDarkTheme.current
    val locale = LocalConfiguration.current.locales[0]
    val info = basket.info
    val term = query.trim()
    val exact = basket.exact(term)
    val groups = basket.groupCounts().keys.sorted()
    fun reset() {
        query = ""
        already = false
        choose = false
        scope.launch { state.scrollToItem(0) }
    }
    fun add(item: Item) {
        val alreadyAdded = basket.items.contains(item) && !item.done
        if (!alreadyAdded) model.change(basket) { it.prepend(listOf(item), locale) }
        reset()
        already = alreadyAdded
    }
    fun submit() {
        if (term.isEmpty()) return
        if (exact.size > 1) choose = true
        else add(exact.firstOrNull() ?: Item(listId = info.id,name = term))
    }

    val statusBars = WindowInsets.statusBars
    val searchBackground = if (dark) Color(0xff4b3a40) else Color.Unspecified
    Column(Modifier.fillMaxWidth().background(if (dark) Color(0xff55292e) else LightHeaderColor)
        .drawBehind {
            val statusBarHeight = statusBars.getTop(this).toFloat().coerceAtMost(size.height)
            drawRect(Color.Black.copy(alpha = 0.12f), size = Size(size.width, statusBarHeight))
        }
        .statusBarsPadding().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        .padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClick = lists).padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ListGlyph(info.icon, tint = Color.White, description = str(info.icon.label))
                Text(info.name, Modifier.weight(1f, fill = false), color = Color.White,
                    fontSize = 25.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Canvas(Modifier.size(24.dp)) {
                    val halfWidth = 6.dp.toPx()
                    val halfHeight = 3.dp.toPx()
                    val tip = Offset(center.x, center.y + halfHeight)
                    val stroke = 2.dp.toPx()
                    drawLine(Color.White, Offset(center.x - halfWidth, center.y - halfHeight), tip,
                        stroke, StrokeCap.Round)
                    drawLine(Color.White, tip, Offset(center.x + halfWidth, center.y - halfHeight),
                        stroke, StrokeCap.Round)
                }
            }
            Text(
                str(R.string.total_count, basket.items.size),
                Modifier.padding(start = 8.dp)
                    .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
            val label = str(R.string.menu)
            IconButton(menu,Modifier.semantics { contentDescription = label }) {
                Canvas(Modifier.size(24.dp)) {
                    for (step in -1..1) {
                        drawCircle(Color.White, 2.dp.toPx(), Offset(center.x, center.y + step * 6.dp.toPx()))
                    }
                }
            }
        }
        TextField(query,{
            query = it
            already = false
            scope.launch { state.scrollToItem(0) }
        },Modifier.fillMaxWidth().padding(horizontal = 16.dp),singleLine = true,placeholder = { Text(str(R.string.find)) },
            shape = MaterialTheme.shapes.large,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = searchBackground,
                unfocusedContainerColor = searchBackground,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            trailingIcon = if (query.isEmpty()) null else ({
                Row {
                    IconButton(onClick = ::submit) {
                        Icon(painterResource(R.drawable.ic_confirm), str(R.string.confirm_input))
                    }
                    IconButton(onClick = ::reset) {
                        Icon(painterResource(R.drawable.ic_clear), str(R.string.clear))
                    }
                }
            }))
        if (already) Text(str(R.string.duplicate),Modifier.padding(horizontal = 16.dp),color = Color.White)
    }
    val activeItems = remember(basket, locale) { basket.section(false, locale = locale) }
    val checkedItems = remember(basket, locale) { basket.section(true, locale = locale) }
    val move: (String, Int) -> Unit = move@{ id, to ->
        val current = model.latest(basket)
        val active = current.section(false, locale = locale)
        if (active.map(Item::id) != activeItems.map(Item::id)) return@move
        val from = active.indexOfFirst { it.id == id }
        if (from == -1 || to !in active.indices || from == to) return@move
        val reordered = active.toMutableList()
        reordered.add(to, reordered.removeAt(from))
        model.save(current.manual(reordered))
    }
    val currentMove by rememberUpdatedState(move)
    val positions = remember(activeItems) { activeItems.mapIndexed { i, item -> item.id to i }.toMap() }
    val activeBackground = if (dark) Color(0xff1d342b) else Color(0xffe6f2e8)
    val activeTone = if (dark) Color(0xff99dcbf) else Color(0xff226044)
    val indicatorColor = if (dark) Color(0xffe7b9b6) else LightHeaderColor

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    LaunchedEffect(drag?.anchor, activeItems) {
        val anchor = drag?.anchor ?: return@LaunchedEffect
        val lastId = activeItems.lastOrNull()?.id ?: return@LaunchedEffect
        val edge = with(density) { 64.dp.toPx() }
        var previousFrame = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val elapsed = ((frame - previousFrame) / 1_000_000_000f).coerceAtMost(0.05f)
            previousFrame = frame
            val preview = drag?.takeIf { it.anchor === anchor } ?: break
            val layout = state.layoutInfo
            val headerBottom = layout.buyTop()
            val bottom = layout.viewportEndOffset
            val zone = edge.coerceAtMost((bottom - headerBottom) / 2f)
            if (zone <= 0f) continue
            val last = layout.visibleItemsInfo.firstOrNull { it.key == lastId }
            val distance = when {
                preview.finger < headerBottom + zone && state.canScrollBackward ->
                    -((headerBottom + zone - preview.finger) / zone).coerceAtMost(1f)
                preview.finger > bottom - zone && (last == null || last.offset + last.size > bottom) ->
                    ((preview.finger - (bottom - zone)) / zone).coerceAtMost(1f)
                else -> 0f
            }
            if (distance != 0f) {
                val step = sign(distance) * distance * distance * edge * 12 * elapsed
                val limited = if (step > 0 && last != null) {
                    step.coerceAtMost((last.offset + last.size - bottom).toFloat())
                } else step
                if (state.scrollBy(limited) != 0f) {
                    drag?.takeIf { it.anchor === anchor }?.let {
                        drag = it.withTarget(state.layoutInfo, positions)
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()
        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        .listScrollIndicator(state, indicatorColor)
        .clipToBounds()
        .pointerInput(activeItems, term, layoutDirection) {
            if (term.isNotEmpty() || activeItems.size < 2) return@pointerInput
            val gripWidth = 48.dp.toPx()
            val inset = 6.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val x = if (layoutDirection == LayoutDirection.Ltr) size.width - down.position.x else down.position.x
                if (x !in inset..(inset + gripWidth)) return@awaitEachGesture
                val layout = state.layoutInfo
                val y = down.position.y
                if (y < layout.buyTop() || y >= layout.buyBottom()) return@awaitEachGesture
                val row = layout.visibleItemsInfo.firstOrNull {
                    it.key in positions && abs(y - (it.offset + it.size / 2f)) <= gripWidth / 2f
                } ?: return@awaitEachGesture
                val id = row.key as? String ?: return@awaitEachGesture
                val from = positions[id] ?: return@awaitEachGesture
                // Lazy layouts can update item offsets in place while scrolling.
                val anchor = DragAnchor(id, from, row.size, y - row.offset)
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        if (!change.pressed) {
                            drag?.takeIf { it.anchor === anchor }?.let { currentMove(id, it.to) }
                            break
                        }
                        val delta = change.position - down.position
                        if (drag == null) {
                            if (abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) break
                            if (abs(delta.y) <= viewConfiguration.touchSlop) continue
                            model.dismiss()
                        }
                        if (!change.position.y.isFinite()) break
                        change.consume()
                        val currentTarget = drag?.takeIf { it.anchor === anchor }?.to ?: from
                        drag = DragPreview(anchor, change.position.y, currentTarget)
                            .withTarget(state.layoutInfo, positions)
                    }
                } finally {
                    if (drag?.anchor === anchor) drag = null
                }
            }
        }
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = state, userScrollEnabled = drag == null) {
            if (term.isNotEmpty()) item {
                Surface {
                    Column {
                        val name = term.substringBeforeLast(" #","").trim()
                        if (name.isNotEmpty()) groups.filter { it.key().startsWith(term.substringAfterLast(" #").key()) }
                            .take(4).forEach { group ->
                                Choice("$name · $group") { editor = Item(listId = info.id,name = name,group = group) }
                            }
                        Choice(str(if (exact.isEmpty()) R.string.details else R.string.another)) {
                            editor = Item(listId = info.id,name = term)
                        }
                    }
                }
            }
            for (done in listOf(false,true)) {
                val bg = if (done) (if (dark) Color(0xff382b24) else Color(0xfff2e5d9))
                    else activeBackground
                val tone = if (done) (if (dark) Color(0xfff1c49e) else Color(0xff784929))
                    else activeTone
                val all = if (done) checkedItems else activeItems
                val visible = all.filter { it.matches(term) }
                val order = if (done) info.checked else info.buy
                stickyHeader(key = "header-$done") {
                    Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(str(if (done) R.string.checked else R.string.buy),color = tone,style = MaterialTheme.typography.titleMedium)
                        SectionCount(
                            text = if (term.isEmpty()) all.size.toString() else str(R.string.count, visible.size, all.size),
                            textColor = bg,
                            background = tone
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton({ sorting = done }) { Text("⇅ " + str(order.label()),color = tone) }
                    }
                }
                if (visible.isEmpty()) item {
                    Text(str(if (term.isEmpty()) R.string.empty else R.string.missing),
                        Modifier.fillMaxWidth().background(bg).padding(18.dp),color = tone)
                }
                visible.forEachIndexed { index,product ->
                    if (order == Order.GROUP && visible.getOrNull(index-1)?.group != product.group) {
                        item { Text(product.group.ifEmpty { str(R.string.none) },
                            Modifier.fillMaxWidth().background(bg).padding(16.dp,6.dp),color = tone) }
                    }
                    item(key = product.id) {
                        val next = visible.getOrNull(index + 1)
                        val divider = next != null && (order != Order.GROUP || next.group == product.group)
                        val shift by key(index) {
                            animateFloatAsState(
                                targetValue = if (done) 0f else drag?.shift(index) ?: 0f,
                                label = "Row shift"
                            )
                        }
                        val lifted = !done && drag?.anchor?.id == product.id
                        ProductRow(
                            product, bg, tone, divider, term.isNotEmpty(),
                            Modifier.graphicsLayer {
                                translationY = shift
                                alpha = if (lifted) 0f else 1f
                            },
                            toggle = {
                                if (done && term.isNotEmpty()) add(product)
                                else model.change(basket) { it.toggle(product, locale) }
                            },
                            edit = { editor = product }
                        ) {
                            if (!done && term.isEmpty() && all.size > 1) {
                                Grip(index, all, tone) { move(product.id, it) }
                            }
                        }
                    }
                }
            }
        }
        val liftedShape = MaterialTheme.shapes.small
        drag?.let { preview ->
            val product = activeItems.getOrNull(preview.anchor.from)
                ?.takeIf { it.id == preview.anchor.id } ?: return@let
            ProductRow(
                product, if (dark) Color(0xff294438) else activeBackground, activeTone,
                divider = false, searching = false,
                modifier = Modifier.clearAndSetSemantics {}
                    .graphicsLayer {
                        val layout = state.layoutInfo
                        val top = layout.buyTop()
                        val bottom = (layout.buyBottom() - preview.anchor.height).coerceAtLeast(top)
                        translationY = preview.top.coerceIn(top.toFloat(), bottom.toFloat())
                        shadowElevation = if (dark) 0f else 8.dp.toPx()
                        shape = liftedShape
                        clip = true
                    },
                toggle = {}, edit = {}
            ) { GripBars(activeTone) }
        }
    }
    sorting?.let { done ->
        Sheet({ sorting = null }) {
            Heading(str(if (done) R.string.checked else R.string.buy))
            listOf(Order.ASC,Order.DESC,if (done) Order.GROUP else Order.MANUAL).forEach { mode ->
                val selected = mode == if (done) info.checked else info.buy
                Choice(str(mode.label()),selected) {
                    if (!selected) model.change(basket) { it.sort(done, mode, locale) }
                    sorting = null
                }
            }
        }
    }
    if (choose) Sheet({ choose = false }) {
        Heading(str(R.string.choose))
        exact.forEachIndexed { i,v ->
            val section = str(if (v.done) R.string.checked else R.string.buy)
            Choice(listOf("${i+1}. ${v.name}",section,v.group,v.note).filter(String::isNotBlank).joinToString(" · ")) { add(v) }
        }
        Choice(str(R.string.another)) { choose = false; editor = Item(listId = info.id,name = term) }
    }
    editor?.let { draft ->
        val existing = basket.items.any { it.id == draft.id }
        Editor(draft,existing,groups,{ editor = null }) { updated ->
            editor = null
            if (!existing && updated != null) add(updated)
            else model.change(basket) { old ->
                old.copy(items = old.items.mapNotNull { if (it.id == draft.id) updated else it })
            }
        }
    }
}

@Composable
private fun SectionCount(text: String, textColor: Color, background: Color) {
    val singleDigit = text.singleOrNull()?.isDigit() == true
    val lineHeight = 18.sp
    val diameter = with(LocalDensity.current) { lineHeight.toDp() } + 6.dp
    val size = if (singleDigit) Modifier.size(diameter) else Modifier.heightIn(min = diameter)
    Box(
        Modifier.padding(start = 8.dp)
            .then(size)
            .background(background, CircleShape)
            .padding(horizontal = if (singleDigit) 0.dp else 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = textColor, fontSize = 13.sp, lineHeight = lineHeight)
    }
}

private fun Order.label() = when (this) {
    Order.ASC -> R.string.asc
    Order.DESC -> R.string.desc
    Order.MANUAL -> R.string.manual
    Order.GROUP -> R.string.groups
}

@Composable
private fun ProductRow(
    product: Item,
    background: Color,
    tone: Color,
    divider: Boolean,
    searching: Boolean,
    modifier: Modifier,
    toggle: () -> Unit,
    edit: () -> Unit,
    grip: @Composable () -> Unit
) {
    Row(modifier.fillMaxWidth().background(background)
        .drawBehind {
            if (divider) drawLine(
                tone.copy(alpha = 0.22f),
                Offset(54.dp.toPx(), size.height - 0.5f),
                Offset(size.width - 16.dp.toPx(), size.height - 0.5f)
            )
        }.padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).semantics {
            contentDescription = product.name
            toggleableState = androidx.compose.ui.state.ToggleableState(product.done)
        }.combinedClickable(role = Role.Checkbox, onLongClick = {}, onClick = toggle),
            contentAlignment = Alignment.Center) {
            Checkbox(product.done, null, colors = CheckboxDefaults.colors(
                checkedColor = tone, uncheckedColor = tone, checkmarkColor = background))
        }
        Column(Modifier.weight(1f).heightIn(min = 54.dp)
            .combinedClickable(onLongClick = {}, onClick = edit)
            .padding(vertical = 6.dp), verticalArrangement = Arrangement.Center) {
            Text(product.name, color = if (LocalDarkTheme.current) Color.White else Color(0xff292323), fontSize = 17.sp)
            if (product.note.isNotEmpty()) Text(product.note, color = tone, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!product.done && searching) Text(str(R.string.duplicate), color = tone, fontSize = 13.sp)
        }
        grip()
    }
}

@Composable
private fun Grip(index: Int, items: List<Item>, color: Color, move: (Int) -> Unit) {
    val up = str(R.string.up)
    val down = str(R.string.down)
    val label = str(R.string.move) + " " + items[index].name
    GripBars(color, Modifier.semantics {
        contentDescription = label
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(up) { move(index - 1); true })
            if (index < items.lastIndex) add(CustomAccessibilityAction(down) { move(index + 1); true })
        }
    })
}

@Composable
private fun GripBars(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(2) { Spacer(Modifier.size(20.dp, 2.dp).background(color, MaterialTheme.shapes.small)) }
        }
    }
}

@Composable
private fun Editor(item: Item, existing: Boolean, groups: List<String>, close: () -> Unit, save: (Item?) -> Unit) {
    var name by rememberSaveable { mutableStateOf(item.name) }
    var group by rememberSaveable { mutableStateOf(item.group) }
    var note by rememberSaveable { mutableStateOf(item.note) }
    var confirm by remember { mutableStateOf(false) }
    Sheet(close) {
        if (confirm) {
            Heading(str(R.string.remove) + "?")
            Text(listOf(item.name,item.group,item.note).filter(String::isNotBlank).joinToString(" · "))
            Choice(str(R.string.delete)) { save(null) }
            Choice(str(R.string.cancel)) { confirm = false }
        } else {
            Heading(str(if (existing) R.string.edit else R.string.details))
            Field(str(R.string.name),name) { name = it }
            GroupField(group, groups) { group = it }
            Field(str(R.string.note), note, minLines = 2) { note = it }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (existing) Box(Modifier.weight(1f)) {
                    TextButton(onClick = { confirm = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Text(str(R.string.remove))
                    }
                } else Spacer(Modifier.weight(1f))
                Button(enabled = name.isNotBlank(), onClick = {
                    save(item.copy(name = name.trim(), note = note.trim(),
                        group = groups.find { it.key() == group.key() } ?: group.trim()))
                }) { Text(str(R.string.save)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupField(group: String, groups: List<String>, change: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = group,
            onValueChange = change,
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            label = { Text(str(R.string.group)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded,
                    Modifier.menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable))
            }
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(str(R.string.none)) }, onClick = {
                change("")
                expanded = false
            })
            groups.forEach { value ->
                DropdownMenuItem(text = { Text(value) }, onClick = {
                    change(value)
                    expanded = false
                })
            }
        }
    }
}

internal fun Modifier.listScrollIndicator(state: LazyListState, color: Color): Modifier =
    drawWithContent {
        drawContent()
        val indicator = state.scrollIndicatorState ?: return@drawWithContent
        val content = indicator.contentSize
        val viewport = indicator.viewportSize
        if (content == Int.MAX_VALUE || viewport <= 0 ||
            (!state.canScrollForward && !state.canScrollBackward)
        ) return@drawWithContent
        val travel = (content - viewport).coerceAtLeast(1)
        val fraction = when {
            !state.canScrollBackward -> 0f
            !state.canScrollForward -> 1f
            else -> (indicator.scrollOffset / travel.toFloat()).coerceIn(0f, 1f)
        }
        val width = 4.dp.toPx()
        val height = (size.height * viewport / content.coerceAtLeast(viewport))
            .coerceIn(24.dp.toPx().coerceAtMost(size.height), size.height)
        drawRoundRect(
            color = color.copy(alpha = 0.8f),
            topLeft = Offset(size.width - width - 2.dp.toPx(), (size.height - height) * fraction),
            size = Size(width, height),
            cornerRadius = CornerRadius(width / 2)
        )
    }
