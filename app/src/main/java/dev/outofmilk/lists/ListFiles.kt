package dev.outofmilk.lists

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.Strictness
import java.io.PushbackReader
import java.io.Reader
import java.util.Locale

private const val FILE_VERSION = 1
private val json = GsonBuilder().setStrictness(Strictness.STRICT).serializeNulls().setPrettyPrinting().create()

fun Basket.exportFileName(): String {
    val slug = info.name.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(80).trimEnd('-')
        .ifEmpty { "list" }
    return "outofmilk.$slug.json"
}

fun Basket.exportJson(): String = json.toJson(JsonObject().apply {
    addProperty("version", FILE_VERSION)
    addProperty("name", info.name)
    addProperty("icon", info.icon.name)
    addProperty("buyOrder", info.buy.name)
    addProperty("checkedOrder", info.checked.name)
    add("items", JsonArray(items.size).apply {
        items.forEach { item ->
            add(JsonObject().apply {
                addProperty("name", item.name)
                addProperty("group", item.group)
                addProperty("comment", item.note)
                addProperty("checked", item.done)
                if (item.position == null) add("position", JsonNull.INSTANCE)
                else addProperty("position", item.position)
            })
        }
    })
})

fun parseListImport(reader: Reader, fallbackName: String, fileName: String?): Basket {
    val extension = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
    require(extension in listOf("", "json", "csv")) { "Unsupported list format" }
    val content = PushbackReader(reader.buffered())
    val first = content.read()
    if (first >= 0 && first != '\uFEFF'.code) content.unread(first)
    return when (extension) {
        "json" -> parseJson(content)
        "csv" -> parseCsv(content, fallbackName)
        else -> {
            var next = content.read()
            while (next >= 0 && next.toChar().isWhitespace()) next = content.read()
            if (next >= 0) content.unread(next)
            if (next == '{'.code) parseJson(content) else parseCsv(content, fallbackName)
        }
    }
}

private fun parseJson(content: Reader): Basket {
    val root = json.fromJson(content, JsonObject::class.java)
    require(root != null && root.integer("version") == FILE_VERSION)
    val list = ShoppingList(
        name = root.text("name").also { require(it.isNotBlank()) },
        icon = ListIcon.valueOf(root.text("icon")),
        buy = Order.valueOf(root.text("buyOrder")).also { require(it != Order.GROUP) },
        checked = Order.valueOf(root.text("checkedOrder")).also { require(it != Order.MANUAL) }
    )
    val records = requireNotNull(root["items"]).asJsonArray
    val items = records.map { record ->
        val item = record.asJsonObject
        val checked = requireNotNull(item["checked"]).asJsonPrimitive
        require(checked.isBoolean)
        Item(
            listId = list.id,
            name = item.text("name").also { require(it.isNotBlank()) },
            group = item.text("group"),
            note = item.text("comment"),
            done = checked.asBoolean,
            position = if (requireNotNull(item["position"]).isJsonNull) null
                else item.integer("position").also { require(it >= 0) }
        )
    }
    val positions = items.mapNotNull { it.position }
    require(positions.size == positions.toSet().size)
    require(items.none { it.done && it.position != null })
    val activeCount = items.count { !it.done }
    require(positions.isEmpty() || positions.size == activeCount)
    require(list.buy != Order.MANUAL || positions.size == activeCount)
    return Basket(list, items)
}

private fun JsonObject.text(name: String): String {
    val field = requireNotNull(get(name)).asJsonPrimitive
    require(field.isString)
    return field.asString
}

private fun JsonObject.integer(name: String): Int {
    val field = requireNotNull(get(name)).asJsonPrimitive
    require(field.isNumber)
    return requireNotNull(field.asString.toIntOrNull())
}
