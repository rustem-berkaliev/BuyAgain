package dev.outofmilk.lists

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.annotation.DrawableRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as str
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.InputStreamReader
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.localized(newBase.appLanguage()))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = (application as MilkApp).repository
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        setContent {
            var theme by remember { mutableStateOf(appTheme()) }
            val dark = when (theme) {
                AppTheme.SYSTEM -> isSystemInDarkTheme()
                AppTheme.LIGHT -> false
                AppTheme.DARK -> true
            }
            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) {
                        SystemBarStyle.auto(0xe6ffffff.toInt(), 0x801b1b1b.toInt()) { true }
                    } else {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    }
                )
            }
            CompositionLocalProvider(LocalDarkTheme provides dark) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xffffb4ad))
                    else lightColorScheme(primary = Color(0xff793538))) {
                    val model = viewModel { ListsModel(repo) }
                    Shopping(model, version, appLanguage(), theme, setLanguage = { language ->
                        settings().edit { putString("language", language.name) }
                        recreate()
                    }, setTheme = { selected ->
                        settings().edit { putString("theme", selected.name) }
                        theme = selected
                    })
                }
            }
        }
    }
}

internal val LightHeaderColor = Color(0xff793538)

private enum class Panel { LISTS, MENU, NEW, EDIT, IMPORT, EXPORT, LANGUAGE, THEME, ABOUT, GROUPS, TRANSFER }

@Composable
internal fun Shopping(
    model: ListsModel,
    version: String,
    language: AppLanguage,
    theme: AppTheme,
    setLanguage: (AppLanguage) -> Unit,
    setTheme: (AppTheme) -> Unit,
    preferences: SharedPreferences = LocalContext.current.getSharedPreferences("lists", Context.MODE_PRIVATE)
) {
    val lists by model.lists.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var selected by remember { mutableStateOf(preferences.getString("lastListId", "")) }
    val current = lists.find { it.info.id == selected } ?: lists.firstOrNull()
    var panel by remember { mutableStateOf<Panel?>(null) }
    var preview by remember { mutableStateOf<Basket?>(null) }
    var editId by remember { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    val undo by model.undo.collectAsStateWithLifecycle()
    val transferring by model.transferring.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val resolver = context.contentResolver
    val importName = str(R.string.imported)
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                preview = withContext(Dispatchers.IO) {
                    val fileName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    InputStreamReader(requireNotNull(resolver.openInputStream(uri)), decoder).use { reader ->
                        parseListImport(reader, importName, fileName)
                    }
                }
                panel = Panel.IMPORT
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(context, R.string.import_error, Toast.LENGTH_LONG).show()
            }
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val id = exportId
        exportId = null
        if (uri != null && id != null) scope.launch {
            panel = null
            try {
                val basket = model.latest(model.lists.first { it.isNotEmpty() }.first { it.info.id == id })
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8)
                        .use { it.write(basket.exportJson()) }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Toast.makeText(context, R.string.export_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    if (current == null) return
    fun select(id: String) {
        if (id != current.info.id) focusManager.clearFocus()
        model.dismiss()
        selected = id
        preferences.edit { putString("lastListId", id) }
        panel = null
    }
    val dark = LocalDarkTheme.current
    val navigationBars = WindowInsets.navigationBars
    Column(Modifier.fillMaxSize().background(if (dark) Color(0xff382b24) else Color(0xfff2e5d9))
        .drawBehind {
            if (!dark) {
                val height = navigationBars.getBottom(this).toFloat().coerceAtMost(size.height)
                drawRect(LightHeaderColor, Offset(0f, size.height - height), Size(size.width, height))
                val right = navigationBars.getRight(this, layoutDirection).toFloat().coerceAtMost(size.width)
                drawRect(LightHeaderColor, Offset(size.width - right, 0f), Size(right, size.height))
                val left = navigationBars.getLeft(this, layoutDirection).toFloat().coerceAtMost(size.width)
                drawRect(LightHeaderColor, size = Size(left, size.height))
            }
        }
        .navigationBarsPadding().imePadding()) {
        key(current.info.id) {
            Column(Modifier.weight(1f)) {
                Products(current, model, { panel = Panel.LISTS }, { panel = Panel.MENU })
            }
        }
        undo?.let { offer ->
            key(offer.expiresAt) {
                SwipeToDismissBox(
                    state = rememberSwipeToDismissBoxState(),
                    backgroundContent = {},
                    modifier = Modifier.semantics {
                        dismiss {
                            model.dismiss()
                            true
                        }
                    },
                    onDismiss = { model.dismiss() }
                ) {
                    Snackbar(action = {
                        TextButton(onClick = model::undoChange) {
                            Text(str(R.string.undo), color = MaterialTheme.colorScheme.inversePrimary)
                        }
                    }) {
                        Text(str(R.string.undo_countdown, str(R.string.changed), offer.secondsLeft))
                    }
                }
            }
        }
    }
    val activePanel = panel ?: if (transferring) Panel.TRANSFER else return
    val info = current.info
    val panelTitle = when (activePanel) {
        Panel.LISTS -> str(R.string.lists)
        Panel.MENU -> str(R.string.menu)
        else -> null
    }
    val parentPanel = when (activePanel) {
        Panel.NEW, Panel.EDIT, Panel.IMPORT -> Panel.LISTS
        Panel.GROUPS, Panel.TRANSFER, Panel.EXPORT, Panel.LANGUAGE, Panel.THEME, Panel.ABOUT -> Panel.MENU
        Panel.LISTS, Panel.MENU -> null
    }
    val back: (() -> Unit)? = parentPanel?.let { parent ->
        {
            if (activePanel == Panel.IMPORT) preview = null
            panel = parent
        }
    }
    Sheet(
        back = if (transferring) ({}) else back,
        contentKey = activePanel,
        close = {
            if (activePanel == Panel.IMPORT) preview = null
            panel = null
        },
        title = panelTitle,
        scroll = activePanel != Panel.TRANSFER,
        dismissible = !transferring
    ) {
        when (activePanel) {
            Panel.LISTS -> {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ListPanelAction(
                        str(R.string.import_action), R.drawable.ic_import,
                        Modifier.weight(1f).fillMaxHeight()
                    ) {
                        open.launch(arrayOf("*/*"))
                    }
                    ListPanelAction(
                        str(R.string.create_action), R.drawable.ic_add,
                        Modifier.weight(1f).fillMaxHeight()
                    ) { panel = Panel.NEW }
                }
                HorizontalDivider()
                lists.forEach { list ->
                    val checked = list.items.count { it.done }
                    val active = list.info.id == info.id
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Choice(
                                list.info.name,
                                selected = active,
                                icon = list.info.icon,
                                supporting = str(R.string.list_counts, str(R.string.buy), list.items.size - checked,
                                    str(R.string.checked), checked, str(R.string.total_count, list.items.size))
                            ) { select(list.info.id) }
                        }
                        IconButton({
                            editId = list.info.id
                            panel = Panel.EDIT
                        }) { Icon(painterResource(R.drawable.ic_edit), str(R.string.edit_named_list, list.info.name)) }
                    }
                }
            }
            Panel.MENU -> {
                MenuGroup(str(R.string.menu_files), showDivider = false)
                MenuAction(str(R.string.copy_buy_items)) {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText(info.name, model.latest(current).buyText(locale)))
                    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
                    panel = null
                }
                MenuAction(str(R.string.save_full_list)) { panel = Panel.EXPORT }

                MenuGroup(str(R.string.menu_items))
                MenuAction(str(R.string.transfer_items)) { panel = Panel.TRANSFER }
                MenuAction(str(R.string.edit_groups)) { panel = Panel.GROUPS }

                MenuGroup(str(R.string.menu_app))
                MenuAction(str(R.string.language)) { panel = Panel.LANGUAGE }
                MenuAction(str(R.string.theme)) { panel = Panel.THEME }
                MenuAction(str(R.string.about)) { panel = Panel.ABOUT }
            }
            Panel.GROUPS -> GroupsPanel(model.latest(current), requireNotNull(back)) { previous, name ->
                model.change(current) { it.changeGroup(previous, name) }
            }
            Panel.TRANSFER -> TransferPanel(
                current, lists.filter { it.info.id != info.id }, locale, transferring, requireNotNull(back)
            ) { target, items, move, finished ->
                model.transfer(info.id, target, items, move, locale) { success ->
                    if (success) {
                        panel = null
                        Toast.makeText(context, if (move) R.string.items_moved else R.string.copied, Toast.LENGTH_SHORT).show()
                    } else {
                        finished()
                    }
                }
            }
            Panel.NEW, Panel.EDIT -> {
                val editing = lists.find { it.info.id == editId }.takeIf { activePanel == Panel.EDIT }
                ListForm(editing, requireNotNull(back), delete = {
                    if (editing != null) {
                        model.delete(editing)
                        if (editing.info.id == info.id) {
                            select(lists.firstOrNull { it.info.id != info.id }?.info?.id.orEmpty())
                        } else {
                            panel = Panel.LISTS
                        }
                    }
                }) { name, icon ->
                    if (editing == null) {
                        val newList = ShoppingList(name = name, icon = icon)
                        model.save(Basket(newList))
                        select(newList.id)
                    } else {
                        model.change(editing, reversible = false) { it.copy(info = it.info.copy(name = name, icon = icon)) }
                        panel = Panel.LISTS
                    }
                }
            }
            Panel.IMPORT -> preview?.let { source ->
                val checked = source.items.count { it.done }
                PanelHeading(str(R.string.load), back)
                Text(source.info.name, style = MaterialTheme.typography.titleMedium)
                Text(str(R.string.import_counts, str(R.string.buy), source.items.size - checked, str(R.string.checked), checked))
                FileActions(requireNotNull(back)) {
                    model.save(source)
                    preview = null
                    select(source.info.id)
                }
            }
            Panel.EXPORT -> {
                PanelHeading(str(R.string.save_full_list), back)
                Text(info.name, style = MaterialTheme.typography.titleMedium)
                Text(current.exportFileName(), style = MaterialTheme.typography.bodyMedium)
                FileActions(requireNotNull(back)) {
                    exportId = info.id
                    save.launch(current.exportFileName())
                }
            }
            Panel.LANGUAGE -> {
                PanelHeading(str(R.string.language), back)
                AppLanguage.entries.forEach { option ->
                    Choice(str(option.label), selected = option == language) {
                        panel = null
                        if (option != language) setLanguage(option)
                    }
                }
            }
            Panel.THEME -> {
                PanelHeading(str(R.string.theme), back)
                AppTheme.entries.forEach { option ->
                    Choice(str(option.label), selected = option == theme) { setTheme(option) }
                }
            }
            Panel.ABOUT -> {
                PanelHeading(str(R.string.about_version, str(R.string.app_name), version), back)
                Text(str(R.string.about_description))
                val url = str(R.string.about_repository)
                val linkStyle = SpanStyle(
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline
                )
                Text(buildAnnotatedString {
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(style = linkStyle))) {
                        append(url)
                    }
                })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListForm(editing: Basket?, back: () -> Unit, delete: () -> Unit, save: (String, ListIcon) -> Unit) {
    val info = editing?.info
    var name by rememberSaveable { mutableStateOf(info?.name.orEmpty()) }
    var icon by rememberSaveable { mutableStateOf(info?.icon ?: ListIcon.GENERAL) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val deleteColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
    if (editing != null && confirmDelete) {
        val cancel = { confirmDelete = false }
        SheetBackHandler(cancel)
        PanelHeading(str(R.string.remove_list) + "?", cancel)
        Text(editing.info.name, style = MaterialTheme.typography.titleMedium)
        val count = editing.items.size
        Text(pluralStringResource(R.plurals.delete_list_items, count, count))
        DeleteActions(delete, cancel)
        return
    }
    PanelHeading(str(if (info != null) R.string.edit_list else R.string.newlist), back)
    Field(str(R.string.name), name) { name = it }
    Text(str(R.string.icon_title), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ListIcon.entries.forEach { option ->
            FilterChip(
                selected = icon == option,
                onClick = { icon = option },
                label = { Text(str(option.label)) },
                leadingIcon = { ListGlyph(option, Modifier.size(20.dp)) }
            )
        }
    }
    if (editing == null) {
        Button(enabled = name.isNotBlank(), onClick = { save(name.trim(), icon) }) { Text(str(R.string.save)) }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { confirmDelete = true }, colors = deleteColors) { Text(str(R.string.delete)) }
            TextButton(enabled = name.isNotBlank(), onClick = { save(name.trim(), icon) }) { Text(str(R.string.save)) }
        }
    }
}

@Composable
private fun ListPanelAction(label: String, @DrawableRes icon: Int, modifier: Modifier, click: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    OutlinedButton(
        onClick = click,
        modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MenuGroup(label: String, showDivider: Boolean = true) {
    if (showDivider) HorizontalDivider()
    Text(
        label,
        Modifier.padding(start = 14.dp, top = 6.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    close: () -> Unit,
    title: String? = null,
    back: (() -> Unit)? = null,
    scroll: Boolean = true,
    dismissible: Boolean = true,
    contentKey: Any? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = LocalDarkTheme.current
    val sheetColor = if (dark) Color(0xff392d32) else BottomSheetDefaults.ContainerColor
    ModalBottomSheet(
        onDismissRequest = { if (dismissible) close() },
        sheetGesturesEnabled = dismissible,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = sheetColor,
        contentColor = if (dark) MaterialTheme.colorScheme.onSurface else contentColorFor(sheetColor),
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissible,
            shouldDismissOnClickOutside = dismissible,
            isAppearanceLightStatusBars = false,
            isAppearanceLightNavigationBars = !dark
        )
    ) {
        SheetBackHandler(back)
        val pane = if (title == null) Modifier else Modifier.semantics { paneTitle = title }
        key(contentKey) {
            val scrollModifier = if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(
                pane.fillMaxWidth().then(scrollModifier).padding(
                    start = 20.dp, end = 20.dp, top = if (title == null) 20.dp else 0.dp, bottom = 20.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                content = content
            )
        }
    }
}

@Composable
fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)

@Composable
internal fun SheetBackHandler(back: (() -> Unit)?) {
    // The modal sheet has its own window and dispatcher.
    val owner = LocalView.current.findViewTreeOnBackPressedDispatcherOwner() ?: return
    CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) {
        BackHandler(enabled = back != null) { back?.invoke() }
    }
}

@Composable
internal fun PanelHeading(text: String, back: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (back != null) {
            OutlinedIconButton(onClick = back) {
                Icon(painterResource(R.drawable.ic_back), str(R.string.back))
            }
        }
        Heading(text)
    }
}

@Composable
internal fun DeleteActions(delete: () -> Unit, cancel: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = delete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Text(str(R.string.delete))
        }
        TextButton(onClick = cancel) { Text(str(R.string.cancel)) }
    }
}

@Composable
private fun FileActions(cancel: () -> Unit, save: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = cancel) { Text(str(R.string.cancel)) }
        TextButton(onClick = save) { Text(str(R.string.save)) }
    }
}

@Composable
private fun MenuAction(label: String, click: () -> Unit) {
    Choice(label, startPadding = 30.dp, click = click)
}

@Composable
fun Choice(
    label: String,
    selected: Boolean = false,
    icon: ListIcon? = null,
    supporting: String? = null,
    enabled: Boolean = true,
    labelColor: Color = LocalContentColor.current,
    startPadding: androidx.compose.ui.unit.Dp = 14.dp,
    click: () -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .clickable(enabled = enabled, onClick = click)
        .padding(start = startPadding, end = 14.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) ListGlyph(icon)
        Column(Modifier.weight(1f)) {
            Text(label, color = if (enabled) labelColor else labelColor.copy(alpha = 0.54f))
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall)
        }
        if (selected) Text("✓")
    }
}

@Composable
fun Field(label: String, value: String, minLines: Int = 1, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = minLines == 1, minLines = minLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
}
