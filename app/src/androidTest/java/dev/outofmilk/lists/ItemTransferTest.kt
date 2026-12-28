package dev.outofmilk.lists

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ItemTransferTest {
    private lateinit var db: MilkDatabase
    private lateinit var dao: ListsDao

    private val source = ShoppingList(name = "Source")
    private val target = ShoppingList(name = "Target", buy = Order.MANUAL)
    private val active = Item(listId = source.id, name = "Tea", group = "Drinks", note = "Green")
    private val checked = active.copy(id = "checked", done = true, note = "Black")
    private val existing = Item(listId = target.id, name = "Tea", position = 3)

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, MilkDatabase::class.java
        ).build()
        dao = db.lists()
        dao.save(Basket(source, listOf(active, checked)))
        dao.save(Basket(target, listOf(existing)))
    }

    @After fun close() = db.close()

    @Test fun copiesAndMovesBothSectionsWithDuplicateNamesAndManualOrder() = runBlocking {
        val ids = setOf(active.id, checked.id)
        dao.transfer(source.id, target.id, ids, move = false, Locale.ENGLISH)
        val copied = checkNotNull(dao.find(target.id))
        assertEquals(setOf(active, checked), dao.find(source.id)?.items?.toSet())
        assertEquals(listOf("", "Green"), copied.section(false).map { it.note })
        assertEquals(listOf("Black"), copied.section(true).map { it.note })
        assertTrue(copied.items.none { it.id in ids })

        dao.transfer(source.id, target.id, ids, move = true, Locale.ENGLISH)
        val moved = checkNotNull(dao.find(target.id))
        assertTrue(checkNotNull(dao.find(source.id)).items.isEmpty())
        assertEquals(listOf("", "Green", "Green"), moved.section(false).map { it.note })
        assertEquals(2, moved.section(true).size)
        assertEquals(active.copy(listId = target.id, position = 2), moved.items.first { it.id == active.id })
        assertEquals(checked.copy(listId = target.id), moved.items.first { it.id == checked.id })
    }

    @Suppress("DEPRECATION")
    @Test fun rollsBackBothListsIfDestinationInsertFails() = runBlocking {
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER reject_transferred_item BEFORE INSERT ON Item
            WHEN NEW.listId = '${target.id}' AND NEW.name = 'Tea' AND NEW.note = 'Green'
            BEGIN SELECT RAISE(ABORT, 'destination write rejected'); END
        """.trimIndent())

        val failure = runCatching {
            dao.transfer(source.id, target.id, setOf(active.id, checked.id), move = true, Locale.ENGLISH)
        }.exceptionOrNull()

        assertTrue(failure?.message.orEmpty().contains("destination write rejected"))
        assertEquals(setOf(active, checked), dao.find(source.id)?.items?.toSet())
        assertEquals(Basket(target, listOf(existing)), dao.find(target.id))
    }
}
