package dev.outofmilk.lists

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class ShoppingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val english = context.localized(AppLanguage.ENGLISH)
    private val preferences = context.getSharedPreferences("shopping-ui-test", Context.MODE_PRIVATE)
    private val db = Room.inMemoryDatabaseBuilder(context, MilkDatabase::class.java).build()
    private val model by lazy { ListsModel(Repository(db.lists()) { "Shopping" }) }
    private val first = ShoppingList(name = "Pantry")
    private val second = ShoppingList(name = "Medicine", icon = ListIcon.PHARMACY)
    private val tea = Item(listId = first.id, name = "Tea")
    private val gauze = Item(listId = second.id, name = "Gauze")

    @After fun close() {
        compose.runOnIdle { model.viewModelScope.coroutineContext.cancel() }
        db.close()
        preferences.edit().clear().commit()
    }

    private fun start(items: List<Item> = listOf(tea), dark: Boolean = false): StateRestorationTester {
        runBlocking {
            db.lists().save(Basket(first, items))
            db.lists().save(Basket(second, listOf(gauze)))
        }
        check(preferences.edit().putString("lastListId", first.id).commit())
        val restoration = StateRestorationTester(compose)
        val activity = compose.activity
        restoration.setContent {
            CompositionLocalProvider(
                LocalContext provides english,
                LocalActivityResultRegistryOwner provides activity,
                LocalDarkTheme provides dark
            ) {
                MaterialTheme {
                    Shopping(model, "test", AppLanguage.ENGLISH, AppTheme.LIGHT, {}, {}, preferences)
                }
            }
        }
        compose.waitUntilAtLeastOneExists(hasText(first.name))
        return restoration
    }

    private fun switch(from: ShoppingList, to: ShoppingList) {
        compose.onNodeWithText(from.name).performClick()
        compose.onNodeWithText(to.name, substring = true).performClick()
    }

    @Test fun switchingListsClearsSearchBothWaysAndRestoresSelectionAndIcon() {
        val restoration = start()
        compose.onNode(hasSetTextAction()).performTextInput("Tea")
        switch(first, second)
        compose.onNodeWithText("Gauze").assertIsDisplayed()
        compose.onNodeWithText("Tea").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("Gauze")
        switch(second, first)
        compose.onNodeWithText("Tea").assertIsDisplayed()
        compose.onNodeWithText("Gauze").assertDoesNotExist()

        switch(first, second)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(second.name).assertIsDisplayed()
        compose.onNodeWithContentDescription(english.getString(R.string.icon_pharmacy)).assertIsDisplayed()
    }

    @Test fun undoRestoresItemAndBothSections() {
        start()
        compose.onNodeWithContentDescription(tea.name).assertIsOff().performClick()
        compose.onNodeWithContentDescription(tea.name).assertIsOn()
        compose.onNodeWithText(english.getString(R.string.undo)).performClick()
        compose.onNodeWithContentDescription(tea.name).assertIsOff()
        compose.onNodeWithText(english.getString(R.string.undo)).assertDoesNotExist()
    }

    @Test fun dragScrollsPastInitialViewportAndCancelKeepsOrder() {
        val items = (1..45).map { Item(listId = first.id, name = "Item %02d".format(it)) }
        start(items, dark = true)
        val root = compose.onRoot()
        val viewport = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        fun dragFrom(name: String, edge: Float) {
            val center = compose.onNodeWithContentDescription("Move $name").fetchSemanticsNode().boundsInRoot.center
            root.performTouchInput {
                down(center)
                moveTo(Offset(center.x, edge))
            }
        }
        compose.mainClock.autoAdvance = false
        dragFrom(items.first().name, viewport.bottom - 12)
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithContentDescription("Move Item 30").assertIsDisplayed()
        root.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithContentDescription("Move Item 30").assertIsDisplayed()
        assertEquals(Order.ASC, runBlocking { db.lists().find(first.id)?.info?.buy })

        val visible = compose.onAllNodes(hasContentDescription("Move Item", substring = true))
            .fetchSemanticsNodes().filter { it.boundsInRoot.height > 0 }
        val middle = visible[visible.size / 2]
        val center = middle.boundsInRoot.center
        val draggedName = middle.config[SemanticsProperties.ContentDescription]
            .single().removePrefix("Move ")
        root.performTouchInput {
            down(center)
            moveTo(Offset(center.x, viewport.top + 12))
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithContentDescription("Move Item 10").assertIsDisplayed()
        root.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) {
            runBlocking { db.lists().find(first.id)?.info?.buy == Order.MANUAL }
        }
        val moved = runBlocking { checkNotNull(db.lists().find(first.id)) }.section(false).map { it.name }
        assertTrue(moved.indexOf(draggedName) in 0 until 15)
    }
}
