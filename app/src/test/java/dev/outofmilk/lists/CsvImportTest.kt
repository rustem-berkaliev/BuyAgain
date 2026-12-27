package dev.outofmilk.lists

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CsvImportTest {
    @Test fun importsProvidedOutOfMilkExport() {
        val text = File("../test-data/import/oom_list_export.csv").readText()
        val result = parseListImport(text, "OutOfMilk")
        assertFalse(result.chooseSection)
        assertEquals(67, result.basket.section(true).size)
        assertTrue(result.basket.section(false).isEmpty())
        assertTrue(result.basket.items.all { it.group.isEmpty() })
        assertTrue(result.basket.items.any { it.name == "Мыло - Camay (Аромат черной орхидеи, 4 масел)" })
    }

    @Test fun preservesMixedStatusesQuotesNewlinesAndDuplicates() {
        val result = parseListImport(
            "\uFEFFdescription,done,note,category\r\n" +
                "\"Чай, \"\"Эрл Грей\"\"\",False,\"2 пачки\r\nАкция\",Напитки\r\n" +
                "\"Чай, \"\"Эрл Грей\"\"\",True,,Uncategorized",
            "Импорт"
        )
        val active = result.basket.section(false).single()
        val checked = result.basket.section(true).single()
        assertFalse(result.chooseSection)
        assertEquals("Чай, \"Эрл Грей\"", active.name)
        assertEquals(active.name, checked.name)
        assertNotEquals(active.id, checked.id)
        assertEquals("2 пачки\r\nАкция", active.note)
        assertEquals("Напитки", active.group)
        assertEquals("", checked.group)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingStatus() {
        parseListImport("description,done\nХлеб,", "Ошибка", isCsv = true)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnclosedQuotedField() {
        parseListImport("description,done\n\"Хлеб,True", "Ошибка", isCsv = true)
    }

    @Test fun stillOffersSectionForPlainTextOnly() {
        assertTrue(parseListImport("Молоко\nХлеб", "TXT").chooseSection)
        assertFalse(parseListImport("[x] Молоко\nХлеб", "TXT").chooseSection)
    }
}
