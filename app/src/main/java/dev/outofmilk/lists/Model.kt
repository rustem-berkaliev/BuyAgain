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

fun Basket.section(done: Boolean, order: Order = if (done) info.checked else info.buy): List<Item> {
    val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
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

fun Basket.prepend(block: List<Item>): Basket {
    val active = section(false)
    return manual(block + if (active.any { it.position == null }) active else active.sortedBy { it.position })
}

fun Basket.sort(done: Boolean, order: Order) = when {
    done -> copy(info = info.copy(checked = order))
    order == Order.MANUAL -> prepend(emptyList())
    else -> copy(info = info.copy(buy = order))
}

fun Basket.toggle(item: Item) = if (item.done) prepend(listOf(item))
    else copy(items = items.map { if (it.id == item.id) it.copy(done = true, position = null) else it })

fun Basket.exportText() = (section(false) + section(true)).joinToString("\n") {
    (if (it.done) "[x] " else "[ ] ") + it.name
}

private val marker = Regex("""^(\[[ xX]\]|☐|☑)""")
fun hasMarkers(text: String) = text.lineSequence().any { marker.containsMatchIn(it.trim()) }

fun parseText(text: String, name: String): Basket {
    require('\u0000' !in text && '\uFFFD' !in text)
    val info = ShoppingList(name = name)
    val items = text.lineSequence().mapNotNull { line ->
        val raw = line.trim()
        val prefix = marker.find(raw)?.value.orEmpty()
        val title = raw.removePrefix(prefix).trim()
        if (title.isEmpty()) null else Item(listId = info.id, name = title,
            done = prefix == "☑" || prefix.equals("[x]", true))
    }.take(3001).toList()
    require(items.size in 1..3000)
    return Basket(info,items)
}
