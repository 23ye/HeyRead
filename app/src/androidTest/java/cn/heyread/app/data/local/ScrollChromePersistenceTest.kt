package cn.heyread.app.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScrollChromePersistenceTest {
  @get:Rule val recordsRule = RecordsTestRule()

  @Test
  fun floatingStyleSurvivesReopeningAndCanBeReverted() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    fun reopen() = LibraryStore(context, recordsRule.preferences, recordsRule.records)
    assertFalse(reopen().getStartupAppearance().floatingBottomBar)
    assertFalse(reopen().getStartupAppearance().floatingArticleActions)
    reopen().setFloatingArticleActions(true)
    assertTrue(reopen().getStartupAppearance().floatingArticleActions)
    assertFalse(reopen().getStartupAppearance().floatingBottomBar)
    assertFalse(reopen().getStartupAppearance().tabletRail)
    reopen().setTabletRail(true)
    reopen().setFloatingBottomBar(true)
    assertTrue(reopen().getStartupAppearance().floatingBottomBar)
    reopen().setFloatingArticleActions(false)
    assertFalse(reopen().getStartupAppearance().floatingArticleActions)
    assertTrue(reopen().getStartupAppearance().floatingBottomBar)
    assertTrue(reopen().getStartupAppearance().tabletRail)
    reopen().setFloatingBottomBar(false)
    assertTrue(reopen().getStartupAppearance().tabletRail)
    reopen().setTabletRail(false)
    assertFalse(reopen().getStartupAppearance().tabletRail)
    assertFalse(reopen().getStartupAppearance().floatingBottomBar)
  }

  @Test
  fun defaultsAndUnknownScopePreserveAnIndependentDisabledPreference() = runBlocking {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val store = LibraryStore(context, recordsRule.preferences, recordsRule.records)
    val initial = store.getStartupAppearance()
    assertTrue(initial.scrollChromeEnabled)
    assertEquals("both", initial.scrollChromeScope)

    store.setScrollChromeScope("bottom")
    store.setScrollChromeEnabled(false)
    val reopened = LibraryStore(context, recordsRule.preferences, recordsRule.records)
    val disabled = reopened.getStartupAppearance()
    assertFalse(disabled.scrollChromeEnabled)
    assertEquals("bottom", disabled.scrollChromeScope)

    recordsRule.preferences.edit {
      it[stringPreferencesKey("scroll_chrome_scope")] = "unknown"
    }
    val restored = reopened.getStartupAppearance()
    assertFalse(restored.scrollChromeEnabled)
    assertEquals("both", restored.scrollChromeScope)
    assertEquals(initial, restored.copy(scrollChromeEnabled = true))
  }
}
