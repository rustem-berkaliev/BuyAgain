package dev.outofmilk.lists

import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    private val source = basket("Prisma", listOf("Хлеб", "Вода"), listOf("Мёд", "Бананы"))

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
        val basket = basket("Дом", listOf("Молоко"), listOf("Молоко"))
        val milk = basket.exact("молоко")
        assertEquals(2,milk.size)
        assertNotEquals(milk[0].id,milk[1].id)
        val checked = basket.toggle(milk.first())
        assertEquals(2,checked.section(true).size)
        val restored = checked.toggle(checked.items.first())
        assertEquals(milk.last().id,restored.section(true).single().id)
        assertTrue(milk.last().copy(note = "Без лактозы").matches("ЛАКТ"))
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
    }


    private fun basket(name: String, active: List<String>, checked: List<String>): Basket {
        val list = ShoppingList(name = name)
        return Basket(list, active.map { Item(listId = list.id, name = it) } +
            checked.map { Item(listId = list.id, name = it, done = true) })
    }
}
