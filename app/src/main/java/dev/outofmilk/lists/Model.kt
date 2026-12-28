package dev.outofmilk.lists

import androidx.room.*
import java.text.Collator
import java.util.*

enum class ListIcon { GENERAL, GROCERIES, PHARMACY, HOUSEHOLD, CLOTHING }

enum class Order { ASC, DESC, MANUAL, GROUP }

@Entity
data class ShoppingList(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val buy: Order = Order.ASC,
    val checked: Order = Order.ASC,
    @ColumnInfo(defaultValue = "'GENERAL'") val icon: ListIcon = ListIcon.GENERAL
)

@Entity(
    foreignKeys = [ForeignKey(ShoppingList::class, ["id"], ["listId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("listId")]
)
data class Item(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val listId: String,
    val name: String,
    val group: String = "",
    val note: String = "",
    val done: Boolean = false,
    val position: Int? = null
)

data class Basket(
    @Embedded val info: ShoppingList,
    @Relation(parentColumn = "id", entityColumn = "listId") val items: List<Item> = emptyList()
)

fun String.key() = trim().lowercase(Locale.ROOT).replace('ё','е')
fun Item.matches(query: String) = listOf(name, group, note).any { query.key() in it.key() }
fun Basket.exact(query: String) = items.filter { it.name.key() == query.key() }

fun Basket.groupCounts(): Map<String, Int> =
    items.groupingBy { it.group }.eachCount().filterKeys { it.isNotBlank() }

fun Basket.groupNameTaken(previous: String, name: String): Boolean =
    items.any { it.group != previous && it.group.key() == name.key() }

fun Basket.changeGroup(previous: String, name: String): Basket {
    val trimmed = name.trim()
    require(trimmed.isEmpty() || !groupNameTaken(previous, trimmed))
    return copy(items = items.map { if (it.group == previous) it.copy(group = trimmed) else it })
}

fun Basket.section(done: Boolean, order: Order = if (done) info.checked else info.buy,
    locale: Locale = Locale.getDefault()
): List<Item> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
    val byName = Comparator<Item> { a,b -> collator.compare(a.name,b.name) }
    val comparator = when (order) {
        Order.ASC -> byName
        Order.DESC -> byName.reversed()
        Order.MANUAL -> compareBy { it.position }
        Order.GROUP -> compareBy<Item> { it.group.isEmpty() }
            .thenComparator { a,b -> collator.compare(a.group,b.group) }.then(byName)
    }
    return items.filter { it.done == done }.sortedWith(comparator.thenBy { it.id })
}

fun Basket.manual(active: List<Item>): Basket {
    val ids = active.map { it.id }.toSet()
    return Basket(info.copy(buy = Order.MANUAL),
        active.mapIndexed { i,item -> item.copy(done = false, position = i) } +
            items.filter { it.done && it.id !in ids })
}

fun Basket.prepend(block: List<Item>, locale: Locale = Locale.getDefault()): Basket {
    val active = section(false, locale = locale)
    return manual(block + if (active.any { it.position == null }) active else active.sortedBy { it.position })
}

fun Basket.sort(done: Boolean, order: Order, locale: Locale = Locale.getDefault()) = when {
    done -> copy(info = info.copy(checked = order))
    order == Order.MANUAL -> prepend(emptyList(), locale)
    else -> copy(info = info.copy(buy = order))
}

fun Basket.toggle(item: Item, locale: Locale = Locale.getDefault()) = if (item.done) prepend(listOf(item), locale)
    else copy(items = items.map { if (it.id == item.id) it.copy(done = true, position = null) else it })

private val lineBreaks = Regex("[\\r\\n]+")

fun Basket.buyText(locale: Locale = Locale.getDefault()) =
    section(false, locale = locale).joinToString("\n") { item ->
        val name = item.name.replace(lineBreaks, " ")
        val note = item.note.trim().replace(lineBreaks, " ")
        if (note.isEmpty()) name else "$name ($note)"
    }

fun Basket.receive(itemsToAdd: List<Item>, locale: Locale): Basket {
    val transferred = itemsToAdd.map { it.copy(listId = info.id, position = null) }
    val active = transferred.filterNot { it.done }
    if (active.isEmpty() || (info.buy != Order.MANUAL && items.none { it.position != null })) {
        return copy(items = items + transferred)
    }
    val existing = section(false, Order.MANUAL, locale)
    val updated = manual(existing + active)
    return copy(items = updated.items + transferred.filter { it.done })
}
