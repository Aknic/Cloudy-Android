package com.cloudy.player

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.cloudy.player.ui.CloudyApp
import org.junit.Rule
import org.junit.Test

class HomeSwipeTest {
  @get:Rule val compose = createComposeRule()

  @Test fun swipeBothWaysAndTap() {
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication
    compose.setContent { CloudyApp(app) }
    fun tab(label: String) = compose.onNode(hasContentDescription(label) and hasClickAction() and SemanticsMatcher.keyIsDefined(
      androidx.compose.ui.semantics.SemanticsProperties.Selected))
    fun settled(label: String) {
      compose.mainClock.advanceTimeBy(1300)
      compose.waitUntil(5000) { compose.onAllNodes(hasContentDescription(label) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
    }
    tab("发现").performClick()
    settled("发现")
    fun slide(left: Boolean, target: String) {
      compose.onNodeWithTag("mainPager").performTouchInput {
        // Start above the horizontal recommendation carousels, which own their scroll.
        val start = percentOffset(.88f, .18f)
        val end = percentOffset(.12f, .18f)
        if (left) swipe(start, end) else swipe(end, start)
      }
      settled(target)
    }
    slide(true, "搜索")
    slide(true, "我的")
    slide(false, "搜索")
    slide(false, "发现")
    tab("我的").performClick()
    settled("我的")
  }

  @Test fun calendarDeckSwipesUpAndDown() {
    val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CloudyApplication
    compose.setContent { CloudyApp(app) }
    val deck = compose.onNodeWithTag("calendar_deck_sheet")
    deck.assertIsDisplayed()
    val firstTitle = app.sessionStore.preferences.value.visibleDeckPages().first().label
    val lastTitle = app.sessionStore.preferences.value.visibleDeckPages().last().label
    val secondTitle = app.sessionStore.preferences.value.visibleDeckPages()[1].label

    // Swipe up -> next sheet
    deck.performTouchInput { swipeUp(startY = bottom * 0.85f, endY = top + height * 0.10f) }
    compose.waitUntil(3000) { compose.onAllNodesWithText(secondTitle).fetchSemanticsNodes().isNotEmpty() }

    // Swipe down -> back to previous (first) sheet
    deck.performTouchInput { swipeDown(startY = top + height * 0.15f, endY = bottom * 0.90f) }
    compose.waitUntil(3000) { compose.onAllNodesWithText(firstTitle).fetchSemanticsNodes().isNotEmpty() }

    // Swipe down from first sheet -> wraps to last sheet
    deck.performTouchInput { swipeDown(startY = top + height * 0.15f, endY = bottom * 0.90f) }
    compose.waitUntil(3000) { compose.onAllNodesWithText(lastTitle).fetchSemanticsNodes().isNotEmpty() }
  }
}
