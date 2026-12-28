package dev.outofmilk.lists

import java.io.Reader
import java.util.Locale

fun parseCsv(content: Reader, name: String): Basket {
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
    return Basket(list, items)
}

private fun csvColumn(value: String) = value.trim().removeSurrounding("\"").lowercase(Locale.ROOT)

private fun csvRows(content: Reader): Sequence<List<String>> = sequence {
    fun readCharacter(): Int = content.read().also {
        require(it != '\u0000'.code && it != '\uFFFD'.code)
    }
    var next = readCharacter()
    while (next >= 0) {
        val row = mutableListOf<String>()
        do {
            val field = StringBuilder()
            if (next == '"'.code) {
                while (true) {
                    next = readCharacter()
                    require(next >= 0)
                    if (next == '"'.code) {
                        next = readCharacter()
                        if (next != '"'.code) break
                    }
                    field.append(next.toChar())
                }
                require(next < 0 || next.toChar() in ",\r\n")
            } else {
                while (next >= 0 && next.toChar() !in ",\r\n") {
                    require(next != '"'.code)
                    field.append(next.toChar())
                    next = readCharacter()
                }
            }
            row.add(field.toString())
            if (next != ','.code) break
            next = readCharacter()
        } while (true)
        if (next == '\r'.code) {
            next = readCharacter()
            if (next == '\n'.code) next = readCharacter()
        } else if (next == '\n'.code) {
            next = readCharacter()
        }
        yield(row)
    }
}
