package dev.outofmilk.lists

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabasePersistenceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val filename = "persistence-${UUID.randomUUID()}.db"
    private val info = ShoppingList(
        id = "pantry", name = "Pantry", buy = Order.MANUAL, checked = Order.GROUP, icon = ListIcon.GROCERIES
    )
    private val tea = Item(id = "tea", listId = info.id, name = "Tea", group = "Drinks", note = "Green", position = 0)
    private val lemons = Item(id = "lemons", listId = info.id, name = "Lemons", group = "Fruit", done = true)

    private fun open() = Room.databaseBuilder(context, MilkDatabase::class.java, filename)
        .addMigrations(iconMigration)
        .build()

    private inline fun withDatabase(block: (MilkDatabase) -> Unit) {
        val db = open()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    @After fun deleteDatabase() {
        context.deleteDatabase(filename)
    }

    @Test fun commitsAndRollsBackListChangesAcrossReopen() = runBlocking {
        val original = Basket(info, listOf(tea, lemons))
        withDatabase { db ->
            db.withTransaction { db.lists().save(original) }
            val failure = runCatching {
                db.withTransaction {
                    db.lists().save(Basket(info.copy(name = "Renamed")))
                    error("Abort transaction")
                }
            }.exceptionOrNull()
            assertEquals("Abort transaction", failure?.message)
        }
        withDatabase { db ->
            val reopened = checkNotNull(db.lists().find(info.id))
            assertEquals(info, reopened.info)
            assertEquals(original.items.toSet(), reopened.items.toSet())
        }
    }

    @Test fun migratesVersionOneAndKeepsExistingItemsAndSortOrder() = runBlocking {
        context.openOrCreateDatabase(filename, 0, null).use { legacy: SQLiteDatabase ->
            legacy.execSQL("""
                CREATE TABLE ShoppingList (
                    id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL,
                    buy TEXT NOT NULL, checked TEXT NOT NULL
                )
            """.trimIndent())
            legacy.execSQL("""
                CREATE TABLE Item (
                    id TEXT NOT NULL PRIMARY KEY, listId TEXT NOT NULL, name TEXT NOT NULL,
                    `group` TEXT NOT NULL, note TEXT NOT NULL, done INTEGER NOT NULL, position INTEGER,
                    FOREIGN KEY(listId) REFERENCES ShoppingList(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            legacy.execSQL("CREATE INDEX index_Item_listId ON Item(listId)")
            legacy.execSQL("INSERT INTO ShoppingList VALUES ('pantry', 'Pantry', 'MANUAL', 'GROUP')")
            legacy.execSQL("INSERT INTO Item VALUES ('tea', 'pantry', 'Tea', 'Drinks', 'Green', 0, 0)")
            legacy.execSQL("INSERT INTO Item VALUES ('lemons', 'pantry', 'Lemons', 'Fruit', '', 1, NULL)")
            legacy.version = 1
        }
        withDatabase { db ->
            val migrated = checkNotNull(db.lists().find(info.id))
            assertEquals(info.copy(icon = ListIcon.GENERAL), migrated.info)
            assertEquals(listOf(tea), migrated.section(false))
            assertEquals(listOf(lemons), migrated.section(true))
        }
    }
}
