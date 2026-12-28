package dev.outofmilk.lists

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as str
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private data class DragPreview(
    val id: String,
    val offset: Float,
    val from: Int,
    val to: Int,
    val height: Int
) {
    fun shift(index: Int): Float = when {
        index in (from + 1)..to -> -height.toFloat()
        index in to until from -> height.toFloat()
        else -> 0f
    }
}

@Composable
fun Products(basket: Basket, model: ListsModel, lists: () -> Unit, menu: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var editor by remember { mutableStateOf<Item?>(null) }
    var choose by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf<Boolean?>(null) }
    var already by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<DragPreview?>(null) }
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
                ListGlyph(info.icon, tint = Color.White)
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
    val indicatorColor = if (dark) Color(0xffe7b9b6) else LightHeaderColor
    LazyColumn(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .drawWithContent {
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
                    color = indicatorColor.copy(alpha = 0.8f),
                    topLeft = Offset(size.width - width - 2.dp.toPx(), (size.height - height) * fraction),
                    size = Size(width, height),
                    cornerRadius = CornerRadius(width / 2)
                )
            },
        state = state
    ) {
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
                else if (dark) Color(0xff1d342b) else Color(0xffe6f2e8)
            val tone = if (done) (if (dark) Color(0xfff1c49e) else Color(0xff784929))
                else if (dark) Color(0xff99dcbf) else Color(0xff226044)
            val all = basket.section(done, locale = locale)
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
                    val lifted = drag?.id == product.id
                    val shift by key(index) {
                        animateFloatAsState(
                            targetValue = if (done) 0f else drag?.shift(index) ?: 0f,
                            label = "Row shift"
                        )
                    }
                    Row(Modifier.fillMaxWidth()
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) drag?.offset ?: 0f else shift
                            shadowElevation = if (lifted) 6.dp.toPx() else 0f
                        }
                        .background(bg)
                        .drawBehind {
                            val start = 54.dp.toPx()
                            val end = size.width - 16.dp.toPx()
                            if (divider) drawLine(tone.copy(alpha = 0.22f),
                                Offset(start, size.height - 0.5f), Offset(end, size.height - 0.5f))
                        }
                        .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).semantics {
                            contentDescription = product.name
                            toggleableState = androidx.compose.ui.state.ToggleableState(done)
                        }.combinedClickable(role = Role.Checkbox, onLongClick = {}, onClick = {
                            if (done && term.isNotEmpty()) add(product)
                            else model.change(basket) { it.toggle(product, locale) }
                        }), contentAlignment = Alignment.Center) {
                            Checkbox(done,null,colors = CheckboxDefaults.colors(
                                checkedColor = tone,uncheckedColor = tone,checkmarkColor = bg))
                        }
                        Column(Modifier.weight(1f).heightIn(min = 54.dp)
                            .combinedClickable(onLongClick = {}, onClick = { editor = product })
                            .padding(vertical = 6.dp),verticalArrangement = Arrangement.Center) {
                            Text(product.name,color = if (dark) Color.White else Color(0xff292323),fontSize = 17.sp)
                            if (product.note.isNotEmpty()) Text(product.note,color = tone,fontSize = 14.sp,
                                maxLines = 1,overflow = TextOverflow.Ellipsis)
                            if (!done && term.isNotEmpty()) Text(str(R.string.duplicate),color = tone,fontSize = 13.sp)
                        }
                        if (!done && term.isEmpty() && all.size > 1) {
                            Grip(index, all, state, tone, { drag = it }) { target ->
                                val moved = all.toMutableList()
                                moved.add(target,moved.removeAt(index))
                                model.change(basket,false) { it.manual(moved) }
                            }
                        }
                    }
                }
            }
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
private fun Grip(
    index: Int,
    items: List<Item>,
    state: LazyListState,
    color: Color,
    preview: (DragPreview?) -> Unit,
    move: (Int) -> Unit
) {
    val id = items[index].id
    val currentMove by rememberUpdatedState(move)
    val currentPreview by rememberUpdatedState(preview)
    val up = str(R.string.up)
    val down = str(R.string.down)
    val label = str(R.string.move) + " " + items[index].name
    Box(Modifier.size(48.dp).semantics {
        contentDescription = label
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(up) { move(index - 1); true })
            if (index < items.lastIndex) add(CustomAccessibilityAction(down) { move(index + 1); true })
        }
    }.pointerInput(items) {
        val positions = items.mapIndexed { i, item -> item.id to i }.toMap()
        var delta = 0f
        var target = index
        var dragging = false
        try {
            detectDragGestures(
                onDragStart = {
                    dragging = true
                    delta = 0f
                    target = index
                    currentPreview(DragPreview(id, delta, index, index, 0))
                },
                onDragCancel = {
                    dragging = false
                    currentPreview(null)
                },
                onDragEnd = {
                    dragging = false
                    currentPreview(null)
                    if (target != index) currentMove(target)
                }
            ) { change, amount ->
                change.consume()
                delta += amount.y
                val rows = state.layoutInfo.visibleItemsInfo
                val source = rows.find { it.key == id }
                if (source != null) {
                    val center = source.offset + source.size / 2f + delta
                    val nearest = rows.filter { it.key in positions }
                        .minBy { kotlin.math.abs(it.offset + it.size / 2f - center) }
                    target = positions.getValue(nearest.key as String)
                    currentPreview(DragPreview(id, delta, index, target, source.size))
                }
            }
        } finally {
            if (dragging) currentPreview(null)
        }
    }, contentAlignment = Alignment.Center) {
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
