package com.example.presentation.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.theme.CrashIntelligenceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config
class MainBottomBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsFiveShortArabicSectionsWithCurrentSelected() {
        val selected = mutableListOf<MainSection>()
        composeRule.setContent {
            CrashIntelligenceTheme(darkTheme = true) {
                MainBottomBar(current = MainSection.CRASHES, onSelect = { selected.add(it) })
            }
        }
        composeRule.waitForIdle()

        listOf("الرئيسية", "تطبيقاتي", "الأعطال", "المشكلات", "الإعدادات").forEach { label ->
            composeRule.onNodeWithText(label).assertIsDisplayed()
        }
        composeRule.onNodeWithTag("main_bottom_bar_crashes").assertIsSelected()

        // الضغط على القسم الحالي لا يفعل شيئاً حتى لا تتكرر الشاشة
        composeRule.onNodeWithTag("main_bottom_bar_crashes").performClick()
        assertEquals(emptyList<MainSection>(), selected)

        composeRule.onNodeWithTag("main_bottom_bar_settings").performClick()
        assertEquals(listOf(MainSection.SETTINGS), selected)
    }
}
