package dev.outofmilk.lists

import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.res.stringResource as str
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        val repo = (application as MilkApp).repository
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xffffb4ad))
                else lightColorScheme(primary = Color(0xff793538))) {
                val model = viewModel { ListsModel(repo) }
                Shopping(model)
            }
        }
    }
}

private enum class Panel { LISTS, MENU, NEW, RENAME, DELETE, EXPORT, IMPORT }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Shopping(model: ListsModel) {
    val lists by model.lists.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("lists", Context.MODE_PRIVATE) }
    var selected by remember { mutableStateOf(preferences.getString("lastListId", "")) }
    val current = lists.find { it.info.id == selected } ?: lists.firstOrNull() ?: return
    var panel by remember { mutableStateOf<Panel?>(null) }
    var preview by remember { mutableStateOf<Basket?>(null) }
    var unmarked by remember { mutableStateOf(false) }
    val undo by model.undo.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val resolver = context.contentResolver
    fun fileError() = Toast.makeText(context, R.string.error, Toast.LENGTH_LONG).show()
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val imported = withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
                        val buffer = ByteArray(1048577)
                        var size = 0
                        while (size < buffer.size) {
                            val n = input.read(buffer,size,buffer.size-size)
                            if (n < 0) break
                            size += n
                        }
                        require(size < buffer.size)
                        String(buffer,0,size,Charsets.UTF_8).removePrefix("\uFEFF")
                    }
                    val fileName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    parseListImport(bytes, context.getString(R.string.imported),
                        isCsv = fileName?.endsWith(".csv", ignoreCase = true) == true ||
                            resolver.getType(uri) == "text/csv")
                }
                preview = imported.basket
                unmarked = imported.chooseSection
                panel = Panel.IMPORT
            } catch (e: Exception) { if (e is CancellationException) throw e else fileError() }
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(current.exportText()) }
                }
            } catch (e: Exception) { if (e is CancellationException) throw e else fileError() }
        }
    }
    fun select(id: String) {
        if (id != current.info.id) focusManager.clearFocus()
        model.dismiss()
        selected = id
        preferences.edit().putString("lastListId", id).apply()
        panel = null
    }
    Column(Modifier.fillMaxSize().background(if (isSystemInDarkTheme()) Color(0xff382b24) else Color(0xfff2e5d9))
        .navigationBarsPadding().imePadding()) {
        key(current.info.id) {
            Column(Modifier.weight(1f)) {
                Products(current,model,{ panel = Panel.LISTS },{ panel = Panel.MENU })
            }
        }
        undo?.let { offer ->
            Snackbar(action = {
                TextButton(onClick = model::undoChange) {
                    Text(str(R.string.undo),color = MaterialTheme.colorScheme.inversePrimary)
                }
            }) {
                Text(str(R.string.undo_countdown, str(R.string.changed), offer.secondsLeft))
            }
        }
    }
    val p = panel ?: return
    val info = current.info
    Sheet({ panel = null }) {
        when (p) {
            Panel.LISTS -> {
                Heading(str(R.string.lists))
                lists.forEach { list ->
                    val checked = list.items.count { it.done }
                    Choice(
                        list.info.name,
                        selected = list.info.id == info.id,
                        icon = list.info.icon,
                        supporting = str(R.string.list_counts, str(R.string.buy), list.items.size - checked,
                            str(R.string.checked), checked, str(R.string.total_count, list.items.size))
                    ) { select(list.info.id) }
                }
                Choice(str(R.string.newlist)) { panel = Panel.NEW }
            }
            Panel.MENU -> {
                Heading(info.name)
                Choice(str(R.string.rename)) { panel = Panel.RENAME }
                Choice(str(R.string.export)) { panel = Panel.EXPORT }
                Choice(str(R.string.load)) { panel = null; open.launch(arrayOf("*/*")) }
                if (current.items.any { it.done }) Choice(str(R.string.uncheck)) {
                    model.change(current) { it.prepend(it.section(true)) }
                    panel = null
                }
                HorizontalDivider()
                Choice(str(R.string.remove_list)) { panel = Panel.DELETE }
            }
            Panel.EXPORT -> {
                Heading(str(R.string.format))
                Choice(str(R.string.export)) { panel = null; save.launch(info.name + ".txt") }
                Choice(str(R.string.share)) {
                    panel = null
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT,current.exportText())
                    },null))
                }
            }
            Panel.DELETE -> {
                Heading(str(R.string.remove_list) + "?")
                Text(info.name + " · " + current.items.size)
                Choice(str(R.string.delete)) { model.delete(current); select(lists.firstOrNull { it.info.id != info.id }?.info?.id.orEmpty()) }
                Choice(str(R.string.cancel)) { panel = null }
            }
            else -> {
                val source = when (p) {
                    Panel.IMPORT -> preview ?: return@Sheet
                    Panel.RENAME -> current
                    else -> remember { Basket(ShoppingList(name = "")) }
                }
                var name by remember(p) { mutableStateOf(source.info.name) }
                var icon by remember(p) { mutableStateOf(source.info.icon) }
                Heading(str(when (p) {
                    Panel.IMPORT -> R.string.load
                    Panel.RENAME -> R.string.rename
                    else -> R.string.newlist
                }))
                Field(str(R.string.name),name) { name = it }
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
                if (p == Panel.IMPORT) {
                    if (unmarked) {
                        val checked = source.items.first().done
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, { value ->
                                preview = source.copy(items = source.items.map { it.copy(done = value) })
                            })
                            Text(str(R.string.checked))
                        }
                    }
                    Text(str(R.string.buy) + " · " + source.items.count { !it.done } +
                        "    " + str(R.string.checked) + " · " + source.items.count { it.done })
                    source.items.take(3).forEach { Text(it.name,maxLines = 1) }
                }
                Button(enabled = name.isNotBlank(),onClick = {
                    val updated = source.info.copy(name = name.trim(), icon = icon)
                    if (p == Panel.RENAME) model.change(current, reversible = false) { it.copy(info = it.info.copy(name = updated.name, icon = updated.icon)) }
                    else model.save(source.copy(info = updated))
                    select(source.info.id)
                }) { Text(str(R.string.save)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val sheetColor = if (dark) Color(0xff392d32) else BottomSheetDefaults.ContainerColor
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = sheetColor,
        contentColor = if (dark) MaterialTheme.colorScheme.onSurface else contentColorFor(sheetColor)
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),content = content)
    }
}

@Composable
fun Heading(text: String) = Text(text,style = MaterialTheme.typography.titleLarge)

@Composable
fun Choice(
    label: String,
    selected: Boolean = false,
    icon: ListIcon? = null,
    supporting: String? = null,
    click: () -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .clickable(onClick = click).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) ListGlyph(icon)
        Column(Modifier.weight(1f)) {
            Text(label)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall)
        }
        if (selected) Text("✓")
    }
}

@Composable
fun Field(label: String, value: String, multiline: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label = { Text(label) },singleLine = !multiline,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
}
