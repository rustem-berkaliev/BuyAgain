package dev.outofmilk.lists

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CsvImportTest {
    @Test fun importsProvidedOutOfMilkExport() {
        val text = File("../test-data/import/oom_list_export.csv").readText()
        val result = parseListImport(text.reader(), "OutOfMilk", "oom_list_export.csv")
        assertEquals(67, result.section(true).size)
        assertTrue(result.section(false).isEmpty())
        assertTrue(result.items.all { it.group.isEmpty() })
        assertTrue(result.items.any { it.name == "Мыло - Camay (Аромат черной орхидеи, 4 масел)" })
    }

    @Test fun preservesMixedStatusesQuotesNewlinesAndDuplicates() {
        val result = parseListImport(
            ("\uFEFFdescription,done,note,category\r\n" +
                "\"Чай, \"\"Эрл Грей\"\"\",False,\"2 пачки\r\nАкция\",Напитки\r\n" +
                "\"Чай, \"\"Эрл Грей\"\"\",True,,Uncategorized").reader(),
            "Импорт", "list.csv"
        )
        val active = result.section(false).single()
        val checked = result.section(true).single()
        assertEquals("Чай, \"Эрл Грей\"", active.name)
        assertEquals(active.name, checked.name)
        assertNotEquals(active.id, checked.id)
        assertEquals("2 пачки\r\nАкция", active.note)
        assertEquals("Напитки", active.group)
        assertEquals("", checked.group)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingStatus() {
        parseListImport("description,done\nХлеб,".reader(), "Ошибка", "list.csv")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnclosedQuotedField() {
        parseListImport("description,done\n\"Хлеб,True".reader(), "Ошибка", "list.csv")
    }
}
