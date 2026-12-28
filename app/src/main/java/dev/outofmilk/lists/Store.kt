package dev.outofmilk.lists

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID

@Dao
interface ListsDao {
    @Transaction
    @Query("SELECT * FROM ShoppingList ORDER BY rowid")
    fun observe(): Flow<List<Basket>>

    @Transaction
    @Query("SELECT * FROM ShoppingList WHERE id = :id")
    suspend fun find(id: String): Basket?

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

    @Transaction
    suspend fun transfer(
        sourceId: String,
        targetId: String,
        itemIds: Set<String>,
        move: Boolean,
        locale: Locale
    ): List<Basket> {
        require(sourceId != targetId && itemIds.isNotEmpty())
        val source = checkNotNull(find(sourceId))
        val target = checkNotNull(find(targetId))
        val chosen = (source.section(false, locale = locale) + source.section(true, locale = locale))
            .filter { it.id in itemIds }
        check(chosen.size == itemIds.size)
        val received = target.receive(
            if (move) chosen else chosen.map { it.copy(id = UUID.randomUUID().toString()) },
            locale
        )
        val updated = mutableListOf(received)
        if (move) {
            val remaining = source.copy(items = source.items.filterNot { it.id in itemIds })
            save(remaining)
            updated.add(remaining)
        }
        save(received)
        return updated
    }
}

@Database(entities = [ShoppingList::class, Item::class], version = 2, exportSchema = false)
abstract class MilkDatabase : RoomDatabase() {
    abstract fun lists(): ListsDao
}

internal val iconMigration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE ShoppingList ADD COLUMN icon TEXT NOT NULL DEFAULT 'GENERAL'")
    }
}

class MilkApp : Application() {
    val repository by lazy {
        val db = Room.databaseBuilder(this, MilkDatabase::class.java, "milk.db")
            .addMigrations(iconMigration).build()
        Repository(db.lists()) { localized(appLanguage()).getString(R.string.shopping) }
    }
}

class Repository(private val dao: ListsDao, private val defaultName: () -> String) {
    val lists = dao.observe().onEach {
        if (it.isEmpty()) dao.put(ShoppingList(name = defaultName()))
    }.filter { it.isNotEmpty() }

    suspend fun save(basket: Basket) = dao.save(basket)
    suspend fun delete(basket: Basket) = dao.delete(basket.info)
    suspend fun transfer(source: String, target: String, ids: Set<String>, move: Boolean, locale: Locale) =
        dao.transfer(source, target, ids, move, locale)
}

data class UndoOffer(val before: Basket, val expiresAt: Long, val secondsLeft: Int)

class ListsModel(private val repo: Repository) : ViewModel() {
    val lists = repo.lists.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val lock = Mutex()
    private val pending = mutableMapOf<String,Basket>()
    private val _undo = MutableStateFlow<UndoOffer?>(null)
    val undo = _undo.asStateFlow()
    private val _transferring = MutableStateFlow(false)
    val transferring = _transferring.asStateFlow()
    private var timeout: Job? = null

    fun dismiss() {
        timeout?.cancel()
        timeout = null
        _undo.value = null
    }

    fun undoChange() {
        val offer = _undo.value ?: return
        if (SystemClock.elapsedRealtime() < offer.expiresAt) save(offer.before)
        else dismiss()
    }

    fun save(basket: Basket, previous: Basket? = null) {
        dismiss()
        if (previous != null) {
            val durationSeconds = 5
            val expiresAt = SystemClock.elapsedRealtime() + durationSeconds * 1000L
            _undo.value = UndoOffer(previous, expiresAt, durationSeconds)
            timeout = viewModelScope.launch {
                while (true) {
                    val remainingMillis = expiresAt - SystemClock.elapsedRealtime()
                    if (remainingMillis <= 0) break
                    val seconds = ((remainingMillis + 999) / 1000).toInt()
                    _undo.value = UndoOffer(previous, expiresAt, seconds)
                    delay(remainingMillis - (seconds - 1) * 1000L)
                }
                dismiss()
            }
        }
        pending[basket.info.id] = basket
        viewModelScope.launch { lock.withLock { repo.save(basket) } }
    }

    fun latest(current: Basket): Basket = pending[current.info.id] ?: current

    fun change(current: Basket, reversible: Boolean = true, transform: (Basket) -> Basket) {
        val before = latest(current)
        save(transform(before), before.takeIf { reversible })
    }

    fun delete(current: Basket) {
        dismiss()
        pending.remove(current.info.id)
        viewModelScope.launch { lock.withLock { repo.delete(current) } }
    }

    fun transfer(
        source: String, target: String, ids: Set<String>, move: Boolean, locale: Locale,
        finished: (Boolean) -> Unit
    ) {
        if (_transferring.value) return
        _transferring.value = true
        dismiss()
        viewModelScope.launch {
            val success = try {
                lock.withLock {
                    repo.transfer(source, target, ids, move, locale).forEach { basket ->
                        pending[basket.info.id] = basket
                    }
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("OutOfMilk", "Item transfer failed", e)
                false
            } finally {
                _transferring.value = false
            }
            finished(success)
        }
    }
}
