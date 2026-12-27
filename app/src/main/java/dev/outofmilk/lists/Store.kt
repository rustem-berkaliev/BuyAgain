package dev.outofmilk.lists

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Dao
interface ListsDao {
    @Transaction
    @Query("SELECT * FROM ShoppingList ORDER BY rowid")
    fun observe(): Flow<List<Basket>>

    @Upsert suspend fun put(list: ShoppingList)
    @Insert suspend fun insert(items: List<Item>)
    @Query("DELETE FROM Item WHERE listId = :id") suspend fun clear(id: String)
    @Delete suspend fun delete(list: ShoppingList)

    @Transaction
    suspend fun save(basket: Basket) {
        put(basket.info)
        clear(basket.info.id)
        insert(basket.items)
    }
}

@Database(entities = [ShoppingList::class, Item::class], version = 2, exportSchema = false)
abstract class MilkDatabase : RoomDatabase() {
    abstract fun lists(): ListsDao
}

private val iconMigration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE ShoppingList ADD COLUMN icon TEXT NOT NULL DEFAULT 'GENERAL'")
    }
}

class MilkApp : Application() {
    val repository by lazy {
        val db = Room.databaseBuilder(this, MilkDatabase::class.java, "milk.db")
            .addMigrations(iconMigration).build()
        Repository(db.lists(), getString(R.string.shopping))
    }
}

class Repository(private val dao: ListsDao, private val defaultName: String) {
    val lists = dao.observe().onEach {
        if (it.isEmpty()) dao.put(ShoppingList(name = defaultName))
    }.filter { it.isNotEmpty() }

    suspend fun save(basket: Basket) = dao.save(basket)
    suspend fun delete(basket: Basket) = dao.delete(basket.info)
}

class ListsModel(private val repo: Repository) : ViewModel() {
    val lists = repo.lists.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val lock = Mutex()
    private val pending = mutableMapOf<String,Basket>()
    private val _undo = MutableStateFlow<Basket?>(null)
    val undo = _undo.asStateFlow()
    private var timeout: Job? = null

    fun dismiss() {
        timeout?.cancel()
        _undo.value = null
    }

    fun save(basket: Basket, previous: Basket? = null) {
        dismiss()
        if (previous != null) {
            _undo.value = previous
            timeout = viewModelScope.launch { delay(5000); dismiss() }
        }
        pending[basket.info.id] = basket
        viewModelScope.launch { lock.withLock { repo.save(basket) } }
    }

    fun change(current: Basket, reversible: Boolean = true, transform: (Basket) -> Basket) {
        val before = pending[current.info.id] ?: current
        save(transform(before), before.takeIf { reversible })
    }

    fun delete(current: Basket) {
        dismiss()
        pending.remove(current.info.id)
        viewModelScope.launch { lock.withLock { repo.delete(current) } }
    }
}
