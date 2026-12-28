package dev.outofmilk.lists

import org.junit.Assert.*
import org.junit.Test

class ListFilesTest {
    @Test fun roundTripPreservesDuplicatesAndManualOrderWhileSortedAlphabetically() {
        val info = ShoppingList(name = "Prisma", buy = Order.ASC, checked = Order.GROUP, icon = ListIcon.GROCERIES)
        val items = listOf(
            Item(listId = info.id, name = "Чай", group = "Напитки", note = "Зелёный\n50 г", position = 1),
            Item(listId = info.id, name = "Чай", group = "Напитки", note = "Чёрный", position = 0),
            Item(listId = info.id, name = "Чай", group = "Напитки", done = true),
            Item(listId = info.id, name = "Бананы", group = "Фрукты", position = 3)
        )
        val source = Basket(info, items)
        val restored = parseListImport(("\uFEFF" + source.exportJson()).reader(), "Fallback", source.exportFileName())

        assertEquals("outofmilk.prisma.json", source.exportFileName())
        assertNotEquals(info.id, restored.info.id)
        assertEquals(info, restored.info.copy(id = info.id))
        assertEquals(items.size, restored.items.map { it.id }.toSet().size)
        assertTrue(items.map { it.id }.intersect(restored.items.map { it.id }.toSet()).isEmpty())
        assertTrue(restored.items.all { it.listId == restored.info.id })
        assertEquals(items, restored.items.zip(items) { actual, original ->
            actual.copy(id = original.id, listId = info.id)
        })
        assertEquals(listOf("Чёрный", "Зелёный\n50 г", ""),
            restored.sort(false, Order.MANUAL).section(false).map { it.note })
    }

    @Test fun acceptsEmptyList() {
        val source = Basket(ShoppingList(name = "Аптека", icon = ListIcon.PHARMACY))
        val restored = parseListImport(source.exportJson().reader(), "", "list.json")
        assertTrue(restored.items.isEmpty())
        assertEquals(source.info, restored.info.copy(id = source.info.id))
    }

    @Test fun rejectsUnknownVersion() {
        val file = Basket(ShoppingList(name = "Prisma")).exportJson().replace("\"version\": 1", "\"version\": 2")
        assertThrows(IllegalArgumentException::class.java) { parseListImport(file.reader(), "", "list.json") }
    }

    @Test fun rejectsCorruptJsonAndTxt() {
        assertThrows(com.google.gson.JsonSyntaxException::class.java) {
            parseListImport("""{"version":1,"name":""".reader(), "", "list.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseListImport("[x] Чай".reader(), "", "list.txt")
        }
    }

    @Test fun clipboardUsesCurrentBuyOrderAndOneLinePerItem() {
        val info = ShoppingList(name = "Prisma", buy = Order.MANUAL)
        val basket = Basket(info, listOf(
            Item(listId = info.id, name = "Чай", note = "Зелёный\n50 г", position = 1),
            Item(listId = info.id, name = "Вода\n0,5 л", position = 0),
            Item(listId = info.id, name = "Хлеб", done = true)
        ))
        assertEquals("Вода 0,5 л\nЧай (Зелёный 50 г)", basket.buyText())
    }
}
