package dev.outofmilk.lists

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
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

    private fun start(
        items: List<Item> = listOf(tea),
        dark: Boolean = false,
        order: Order = Order.ASC
    ): StateRestorationTester {
        runBlocking {
            db.lists().save(Basket(first.copy(buy = order), items))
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

    @Test fun dismissingUndoInEitherDirectionAndExpiryKeepTheChange() {
        start()
        val undo = hasText(english.getString(R.string.undo))
        val item = compose.onNodeWithContentDescription(tea.name)
        val root = compose.onRoot()
        val message = compose.onNodeWithText(english.getString(R.string.changed), substring = true)
        for (towardRight in listOf(false, true)) {
            item.performClick()
            val y = message.fetchSemanticsNode().boundsInRoot.center.y
            root.performTouchInput {
                val left = Offset(width * 0.15f, y)
                val right = Offset(width * 0.85f, y)
                swipe(if (towardRight) left else right, if (towardRight) right else left)
            }
            compose.waitUntilDoesNotExist(undo, 2_000)
            if (towardRight) item.assertIsOff() else item.assertIsOn()
        }
        item.performClick()
        compose.onNode(undo).assertIsDisplayed()
        compose.waitUntilDoesNotExist(undo, 6_000)
        item.assertIsOn()
    }

    @Test fun scrollbarReachesBothEndsOnMainScreenAndInTransferPanel() {
        val items = (1..45).map { index ->
            Item(
                listId = first.id,
                name = "Item %02d".format(index) +
                    if (index % 3 == 0) "\nSecond line\nThird line" else ""
            )
        }
        val dark = (compose.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        start(items, dark = dark)
        val scrollbar = hasTestTag("list-scrollbar")
        val firstItem = compose.onNodeWithText(items.first().name)
        val lastItem = compose.onNodeWithText(items.last().name)
        val thumb = hasTestTag("list-scrollbar-thumb")
        fun drag(bar: SemanticsNodeInteraction, handle: SemanticsNodeInteraction, down: Boolean) {
            val viewport = bar.fetchSemanticsNode().boundsInRoot
            val start = handle.fetchSemanticsNode().boundsInRoot.center - viewport.topLeft
            bar.performTouchInput {
                swipe(start, Offset(start.x, if (down) height - 6f else 6f), 700)
            }
        }
        val main = compose.onNode(scrollbar)
        val mainThumb = compose.onNode(thumb)
        fun thumbColors() = mainThumb.captureToImage().toPixelMap().let { pixels ->
            List(pixels.width) { x -> pixels[x, pixels.height / 2] }
        }
        val idleColors = thumbColors()
        mainThumb.performTouchInput { down(center) }
        val heldColors = thumbColors()
        assertTrue(heldColors.count { it != heldColors.first() } > idleColors.count { it != idleColors.first() })
        val wine = if (dark) Color(0xffc78091) else LightHeaderColor
        assertTrue(wine in heldColors)
        assertTrue(wine !in idleColors)
        mainThumb.performTouchInput { up() }
        assertEquals(idleColors, thumbColors())

        val start = mainThumb.fetchSemanticsNode().boundsInRoot.center.y
        main.performTouchInput {
            val edge = width - 6f
            swipe(Offset(edge, height * 0.8f), Offset(edge, height * 0.45f), 600)
        }
        assertTrue(mainThumb.fetchSemanticsNode().boundsInRoot.center.y > start)
        drag(main, mainThumb, down = true)
        lastItem.assertIsDisplayed()
        drag(main, mainThumb, down = false)
        firstItem.assertIsDisplayed()
        compose.onNodeWithContentDescription(english.getString(R.string.menu)).performClick()
        compose.onNodeWithText(english.getString(R.string.transfer_items)).performClick()
        val panel = compose.onNode(scrollbar and hasAnyAncestor(isDialog()))
        val panelThumb = compose.onNode(thumb and hasAnyAncestor(isDialog()))
        drag(panel, panelThumb, down = true)
        compose.onNode(hasText(items.last().name) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        drag(panel, panelThumb, down = false)
        compose.onNode(hasText(items.first().name) and hasAnyAncestor(isDialog())).assertIsDisplayed()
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
        val earlierRowsVisible = compose.onAllNodes(hasContentDescription("Move Item", substring = true))
            .fetchSemanticsNodes().any { node ->
                val label = node.config[SemanticsProperties.ContentDescription].single()
                node.boundsInRoot.height > 0 && label.substringAfterLast(' ').toInt() <= 15
            }
        assertTrue("Autoscroll should return to the first group of items", earlierRowsVisible)
        root.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) {
            runBlocking { db.lists().find(first.id)?.info?.buy == Order.MANUAL }
        }
        val moved = runBlocking { checkNotNull(db.lists().find(first.id)) }.section(false).map { it.name }
        assertTrue(moved.indexOf(draggedName) in 0 until 15)
    }

    @Test fun dropBetweenRowsOfDifferentHeightsKeepsPreviewedOrder() {
        val items = listOf(
            Item(listId = first.id, name = "Apples", position = 0),
            Item(listId = first.id, name = "Bread for tomorrow ".repeat(9).trim(), position = 1),
            Item(listId = first.id, name = "Cheese", position = 2),
            Item(listId = first.id, name = "Dates", position = 3)
        )
        start(items, order = Order.MANUAL)
        val bread = compose.onNodeWithContentDescription("Move ${items[1].name}")
            .fetchSemanticsNode().boundsInRoot.center
        val cheese = compose.onNodeWithContentDescription("Move Cheese")
        val cheeseCenter = cheese.fetchSemanticsNode().boundsInRoot.center
        val tallRow = compose.onNodeWithText(items[1].name).fetchSemanticsNode().boundsInRoot
        val delta = cheeseCenter.y - tallRow.bottom + 5
        val root = compose.onRoot()
        compose.mainClock.autoAdvance = false
        root.performTouchInput {
            down(bread)
            moveTo(bread + Offset(0f, delta))
        }
        compose.mainClock.advanceTimeBy(350)
        assertTrue(cheese.fetchSemanticsNode().boundsInRoot.center.y < bread.y)
        root.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        waitForOrder(listOf(items[0], items[2], items[1], items[3]))
    }

    @Test fun dropsAtBothEndsAfterAutoscrollAndPointerMovementOutsideViewport() {
        val items = (0 until 40).map {
            Item(listId = first.id, name = "Product %02d".format(it), position = it)
        }
        val checked = Item(listId = first.id, name = "Already checked", done = true)
        start(items + checked, order = Order.MANUAL)
        val root = compose.onRoot()
        val viewport = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val picked = items[4]
        fun moveToEdge(edge: Float, jitter: Float) {
            val center = compose.onNodeWithContentDescription("Move ${picked.name}")
                .fetchSemanticsNode().boundsInRoot.center
            compose.mainClock.autoAdvance = false
            root.performTouchInput {
                down(center)
                moveTo(Offset(center.x, edge))
            }
            compose.mainClock.advanceTimeBy(4_000)
            root.performTouchInput {
                moveTo(Offset(center.x, edge + jitter))
                up()
            }
            compose.mainClock.autoAdvance = true
        }
        moveToEdge(viewport.bottom + 40, -2f)
        waitForOrder(items.filterNot { it == picked } + picked)

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(items.size)
        compose.onNodeWithContentDescription("Move ${picked.name}").assertIsDisplayed()
        moveToEdge(viewport.top - 40, 2f)
        waitForOrder(listOf(picked) + items.filterNot { it == picked })
        assertEquals(listOf(checked), runBlocking { db.lists().find(first.id)?.section(true) })
    }

    @Test fun draggingOutsideViewportAfterReturningAnItemUsesTheCurrentList() {
        val apples = Item(listId = first.id, name = "Apples", position = 0)
        val bread = Item(listId = first.id, name = "Bread", position = 1)
        val milk = Item(listId = first.id, name = "Milk", done = true)
        start(listOf(apples, bread, milk), order = Order.MANUAL)
        compose.onNodeWithContentDescription(milk.name).performClick()
        waitForOrder(listOf(milk, apples, bread))

        val center = compose.onNodeWithContentDescription("Move Bread")
            .fetchSemanticsNode().boundsInRoot.center
        val top = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot.top
        compose.onRoot().performTouchInput {
            down(center)
            moveTo(Offset(center.x, top - 40))
            up()
        }
        waitForOrder(listOf(bread, milk, apples))
    }

    private fun waitForOrder(items: List<Item>) {
        val ids = items.map { it.id }
        compose.waitUntil(5_000) {
            runBlocking { db.lists().find(first.id)?.section(false)?.map { it.id } == ids }
        }
    }
}
