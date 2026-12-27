package dev.outofmilk.lists

import java.io.PushbackReader
import java.util.Locale

data class ListImport(val basket: Basket, val chooseSection: Boolean)

fun parseListImport(text: String, name: String, isCsv: Boolean = false): ListImport {
    val content = text.removePrefix("\uFEFF")
    val header = content.lineSequence().first().split(',').map(::csvColumn)
    if (!isCsv && !header.containsAll(listOf("description", "done"))) {
        return ListImport(parseText(content, name), !hasMarkers(content))
    }

    require('\u0000' !in content && '\uFFFD' !in content)
    val rows = csvRows(content).iterator()
    require(rows.hasNext())
    val columns = rows.next().map(::csvColumn)
    val description = columns.indexOf("description")
    val checked = columns.indexOf("done")
    val group = columns.indexOf("category")
    val note = columns.indexOf("note")
    require(description >= 0 && checked >= 0 && columns.toSet().size == columns.size)
    val list = ShoppingList(name = name)
    val items = mutableListOf<Item>()
    while (rows.hasNext()) {
        val fields = rows.next()
        if (fields == listOf("")) continue
        require(fields.size == columns.size && items.size < 3000)
        val title = fields[description]
        require(title.isNotBlank())
        val done = when (fields[checked].trim().lowercase(Locale.ROOT)) {
            "true", "1" -> true
            "false", "0" -> false
            else -> throw IllegalArgumentException("Invalid item status")
        }
        items += Item(
            listId = list.id,
            name = title,
            group = fields.getOrNull(group).orEmpty().takeUnless { it.equals("Uncategorized", true) }.orEmpty(),
            note = fields.getOrNull(note).orEmpty(),
            done = done
        )
    }
    require(items.isNotEmpty())
    return ListImport(Basket(list, items), chooseSection = false)
}

private fun csvColumn(value: String) = value.trim().removeSurrounding("\"").lowercase(Locale.ROOT)

private fun csvRows(text: String): Sequence<List<String>> = sequence {
    val reader = PushbackReader(text.reader())
    var next = reader.read()
    while (next >= 0) {
        val row = mutableListOf<String>()
        do {
            val field = StringBuilder()
            if (next == '"'.code) {
                while (true) {
                    next = reader.read()
                    require(next >= 0)
                    if (next == '"'.code) {
                        next = reader.read()
                        if (next != '"'.code) break
                    }
                    field.append(next.toChar())
                }
                require(next < 0 || next.toChar() in ",\r\n")
            } else {
                while (next >= 0 && next.toChar() !in ",\r\n") {
                    require(next != '"'.code)
                    field.append(next.toChar())
                    next = reader.read()
                }
            }
            row.add(field.toString())
            if (next != ','.code) break
            next = reader.read()
        } while (true)
        if (next == '\r'.code) {
            next = reader.read()
            if (next == '\n'.code) next = reader.read()
        } else if (next == '\n'.code) {
            next = reader.read()
        }
        yield(row)
    }
}
