package dev.outofmilk.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource as str
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.util.Locale

@Composable
internal fun GroupsPanel(basket: Basket, save: (previous: String, name: String) -> Unit) {
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var conflict by rememberSaveable { mutableStateOf(false) }
    val counts = basket.groupCounts()
    val current = group
    val count = counts[current]
    val locale = LocalConfiguration.current.locales[0]
    Heading(str(R.string.edit_groups))
    when {
        current != null && count != null && confirmDelete -> {
            Text(str(R.string.confirm_delete_group, current))
            Text(pluralStringResource(R.plurals.group_item_count, count, count))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { confirmDelete = false }) { Text(str(R.string.cancel)) }
                Button(
                    onClick = {
                        save(current, "")
                        group = null
                        confirmDelete = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(str(R.string.delete)) }
            }
        }
        current != null && count != null -> {
            Field(str(R.string.group), name) {
                name = it
                conflict = false
            }
            if (conflict) Text(str(R.string.group_conflict), color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text(str(R.string.delete_group), color = MaterialTheme.colorScheme.error)
                }
                Button(enabled = name.isNotBlank(), onClick = {
                    conflict = basket.groupNameTaken(current, name)
                    if (!conflict) {
                        save(current, name)
                        group = null
                    }
                }) { Text(str(R.string.save)) }
            }
            TextButton(onClick = { group = null }) { Text(str(R.string.back)) }
        }
        counts.isEmpty() -> Text(str(R.string.no_groups))
        else -> {
            val ordered = counts.keys.sortedWith(Collator.getInstance(locale))
            ordered.forEach { label ->
                val size = counts.getValue(label)
                Choice(label, supporting = pluralStringResource(R.plurals.group_item_count, size, size)) {
                    group = label
                    name = label
                    conflict = false
                }
            }
        }
    }
}

@Composable
internal fun ColumnScope.TransferPanel(
    source: Basket,
    targets: List<Basket>,
    locale: Locale,
    busy: Boolean,
    submit: (target: String, ids: Set<String>, move: Boolean, failed: () -> Unit) -> Unit
) {
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var choosingTarget by rememberSaveable { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf(false) }
    val selectedIds = selected.toSet()
    val target = targets.firstOrNull { it.info.id == targetId }

    val itemScroll = rememberLazyListState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (choosingTarget && !busy) {
            IconButton(onClick = { choosingTarget = false }) {
                Icon(painterResource(R.drawable.ic_back), str(R.string.back))
            }
        }
        Heading(str(R.string.transfer_title))
    }
    if (busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (targets.isEmpty()) {
        Text(str(R.string.no_target_lists))
        return
    }

    if (choosingTarget) {
        Text(str(R.string.choose_target_list), style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(targets, key = { it.info.id }) { basket ->
                Choice(basket.info.name, selected = basket.info.id == targetId, icon = basket.info.icon) {
                    targetId = basket.info.id
                    error = false
                }
            }
        }
        if (error) Text(str(R.string.transfer_error), color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (move in listOf(true, false)) {
                TextButton(
                    enabled = target != null,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    onClick = {
                        error = false
                        target?.let { submit(it.info.id, selectedIds, move) { error = true } }
                    }
                ) {
                    Text(str(if (move) R.string.move else R.string.copy), textAlign = TextAlign.Center)
                }
            }
        }
    } else {
        val sections = remember(source, locale) {
            listOf(source.section(false, locale = locale), source.section(true, locale = locale))
        }
        val shape = MaterialTheme.shapes.medium
        val listColor = if (LocalDarkTheme.current) Color(0xff4b3a40) else Color(0xfff6e8e4)
        ListWithScrollbar(
            itemScroll,
            Modifier.weight(1f, fill = false).fillMaxWidth().clip(shape).background(listColor)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = itemScroll,
                contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = 4.dp, bottom = 4.dp)
            ) {
                sections.forEachIndexed { index, products ->
                    item {
                        Text(
                            str(if (index == 0) R.string.buy else R.string.checked),
                            Modifier.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    if (products.isEmpty()) item { Text(str(R.string.empty)) }
                    items(products, key = { it.id }) { product ->
                        val checked = product.id in selectedIds
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, role = Role.Checkbox) {
                                    selected = if (it) selected + product.id else selected - product.id
                                }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(product.name)
                                val supporting = listOf(product.group, product.note).filter { it.isNotBlank() }
                                if (supporting.isNotEmpty()) {
                                    Text(supporting.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(str(R.string.selected_items, selected.size))
        TextButton(enabled = selected.isNotEmpty(), modifier = Modifier.align(Alignment.End), onClick = {
            choosingTarget = true
            error = false
        }) { Text(str(R.string.next)) }
    }
}
