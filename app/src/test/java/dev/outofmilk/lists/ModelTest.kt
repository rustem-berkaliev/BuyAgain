package dev.outofmilk.lists

import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    private val source = parseText("[ ] Хлеб\n[ ] Вода\n[x] Мёд\n[x] Бананы","Prisma")

    @Test fun manualSurvivesSortAndReturn() {
        val manual = source.manual(source.section(false, Order.DESC))
        val az = manual.sort(false,Order.ASC)
        assertEquals("Вода",az.section(false).first().name)
        assertEquals(manual,az.sort(false,Order.MANUAL))
        val before = az.sort(false,Order.DESC)
        val after = before.toggle(before.exact(" мед ").single())
        assertEquals(Order.MANUAL,after.info.buy)
        assertEquals(listOf("Мёд","Хлеб","Вода"),after.section(false).map { it.name })
        assertEquals(1,after.section(true).size)
        assertEquals(manual,before.sort(false,Order.MANUAL))
    }

    @Test fun duplicatesAndFilter() {
        val basket = parseText("Молоко\n☑ Молоко","Дом")
        val milk = basket.exact("молоко")
        assertEquals(2,milk.size)
        assertNotEquals(milk[0].id,milk[1].id)
        val checked = basket.toggle(milk.first())
        assertEquals(2,checked.section(true).size)
        val restored = checked.toggle(checked.items.first())
        assertEquals(milk.last().id,restored.section(true).single().id)
        assertTrue(milk.last().copy(note = "Без лактозы").matches("ЛАКТ"))
    }

    @Test fun transfer() {
        assertFalse(hasMarkers("Молоко\nКиви"))
        assertTrue(hasMarkers("Хлеб\n [x] Киви"))
        val imported = parseText("☐ Киви\n☑ Киви\n[X] Киви\nМанго #фр","A")
        val copy = parseText(imported.exportText(),"B")
        assertNotEquals(imported.info.id,copy.info.id)
        assertEquals(4,copy.items.map { it.id }.distinct().size)
        assertEquals(2,copy.section(true).size)
        assertEquals(3,copy.exact("Киви").size)
        assertEquals(imported.exportText(),copy.exportText())
    }

    @Test fun groupAndCommentSurviveToggle() {
        val fruit = source.exact("Бананы").single().copy(group = "Фрукты",note = "4 шт.")
        val grouped = source.copy(items = source.items.map { if(it.id == fruit.id) fruit else it })
            .sort(true, Order.GROUP)
        assertEquals(fruit,grouped.section(true).first())
        val moved = grouped.toggle(fruit)
        val back = moved.toggle(moved.section(false).first())
        assertEquals(fruit,back.section(true).first())
        assertTrue(fruit.matches("фру"))
        assertEquals(0,back.prepend(back.section(true)).section(true).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyImport() { parseText("  \n[x] ","empty") }
}
