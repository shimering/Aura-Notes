package com.auranotes.android

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuraNotesUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun isTabletChromeVisible(): Boolean {
        composeRule.waitForIdle()
        return composeRule
            .onAllNodesWithContentDescription("Open notes")
            .fetchSemanticsNodes()
            .isNotEmpty()
    }

    @Test
    fun launchesAndRendersAdaptiveChromeWith48dpTargets() {
        composeRule.waitForIdle()
        if (isTabletChromeVisible()) {
            composeRule.onNodeWithContentDescription("Open notes")
                .assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
            composeRule.onNodeWithText("Draw")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            composeRule.onNodeWithText("Type").assertIsDisplayed()
            composeRule.onNodeWithText("Insert").assertIsDisplayed()
            composeRule.onNodeWithText("Paper").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Focus mode")
                .assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        } else {
            // Compact phone layout opens on the Miller-column notes browser
            composeRule.onNodeWithText("Aura Notes").assertIsDisplayed()
            composeRule.onNodeWithText("Templates")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun tabletRibbonTabsSidebarAndFocusModeRoundTrip() {
        if (!isTabletChromeVisible()) return

        // Switch through Insert and Paper tabs and return to Draw
        composeRule.onNodeWithText("Insert").performClick()
        composeRule.onNodeWithText("Text Box").assertIsDisplayed()
        composeRule.onNodeWithText("Table").assertIsDisplayed()

        composeRule.onNodeWithText("Paper").performClick()
        composeRule.onNodeWithText("Draw").performClick()

        // Open and close Miller-column notes drawer
        composeRule.onNodeWithContentDescription("Open notes").performClick()
        composeRule.onNodeWithText("Aura Notes").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Close notes drawer").performClick()
        composeRule.onNodeWithText("Draw").assertIsDisplayed()

        // Enter and exit Focus Mode
        composeRule.onNodeWithContentDescription("Focus mode").performClick()
        composeRule.onNodeWithContentDescription("Exit focus mode")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.onNodeWithText("Draw").assertIsDisplayed()
    }
}
