package cn.heyread.app.data.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.heyread.app.data.model.HomeLayout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeLayoutPersistenceTest {
    @get:Rule val recordsRule = RecordsTestRule()
    @Test
    fun styleRestoresFromStartupSnapshot() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun open() = LibraryStore(context, recordsRule.preferences, recordsRule.records)
        val original = open().getStartupAppearance()
        assertEquals(false, original.miuix)
        open().setMiuix(true)
        assertEquals(original.copy(miuix = true), open().getStartupAppearance())
        open().setMiuixMonet(true)
        assertEquals(original.copy(miuix = true, miuixMonet = true), open().getStartupAppearance())
        open().setMiuixGlass(false)
        assertEquals(false, open().getStartupAppearance().miuixGlass)
        open().setMiuixGlass(true)
        open().setMiuixHaptics(false)
        assertEquals(false, open().getStartupAppearance().miuixHaptics)
        open().setMiuixHaptics(true)
        open().setMiuixMonet(false)
        open().setMiuix(false)
        assertEquals(original, open().getStartupAppearance())
    }

    @Test
    fun homeLayoutPersistsIndependentlyOfOtherPreferencesAndHistories() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LibraryStore(context, recordsRule.preferences, recordsRule.records)
        val beforeLayout = store.getHomeLayout()
        val beforeTheme = store.getTheme()
        val beforeAccent = store.getThemeAccent()
        val beforeMotion = store.getMotionEnabled()
        val beforeNoImages = store.getNoImages()
        val beforeGateway = store.getGateway()
        val beforeSearch = store.searchHistory()
        val beforeReading = store.history()
        try {
            store.setHomeLayout(HomeLayout.C)
            val reopened = LibraryStore(context, recordsRule.preferences, recordsRule.records)

            assertEquals(HomeLayout.C, reopened.getHomeLayout())
            assertEquals(beforeTheme, reopened.getTheme())
            assertEquals(beforeAccent, reopened.getThemeAccent())
            assertEquals(beforeMotion, reopened.getMotionEnabled())
            assertEquals(beforeNoImages, reopened.getNoImages())
            assertEquals(beforeGateway, reopened.getGateway())
            assertEquals(beforeSearch, reopened.searchHistory())
            assertEquals(beforeReading, reopened.history())
        } finally {
            store.setHomeLayout(beforeLayout)
        }
    }

    @Test
    fun storedLayoutAReopensAndDoesNotOverwriteHistories() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LibraryStore(context, recordsRule.preferences, recordsRule.records)
        val beforeLayout = store.getHomeLayout()
        val beforeSearch = store.searchHistory()
        val beforeReading = store.history()
        try {
            store.setHomeLayout(HomeLayout.A)
            assertEquals(
                HomeLayout.A,
                LibraryStore(context, recordsRule.preferences, recordsRule.records).getHomeLayout(),
            )
            assertEquals(beforeSearch, store.searchHistory())
            assertEquals(beforeReading, store.history())
        } finally {
            store.setHomeLayout(beforeLayout)
        }
    }
}
