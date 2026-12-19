package com.derizhy.passwordstorage.ui.list

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.ImportedEntry
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.ui.components.SEARCH_FIELD_TAG
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v4-search.md §4: open search, type, see filtered rows, clear, see all rows, back closes search.
 * Drives the real VaultListViewModel + VaultListScreen over an in-memory store (no database, no lock).
 */
@RunWith(AndroidJUnit4::class)
class VaultListSearchTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val services = listOf("Instagram", "Google", "Gmail", "Bank", "Café")

    private fun str(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun launch(mode: SortMode = SortMode.ALPHA_ASC) {
        val sortModes = SortModeStore(MemoryDataStore())
        runBlocking { sortModes.setMode(mode) }
        val vm = VaultListViewModel(MemoryEntryStore(services), sortModes)
        compose.setContent { Host(vm) }
        compose.waitForIdle()
    }

    @Composable
    private fun Host(vm: VaultListViewModel) {
        val state by vm.state.collectAsStateWithLifecycle()
        PasswordStorageTheme {
            VaultListScreen(state = state, onEvent = vm::onEvent, onOpenEntry = {}, onAddEntry = {}, onOpenSettings = {})
        }
    }

    private fun openSearch() {
        compose.onNodeWithContentDescription(str(R.string.list_search)).performClick()
        compose.onNodeWithTag(SEARCH_FIELD_TAG).assertIsDisplayed()
    }

    /** Types into the search field. Results follow after the ViewModel's 150 ms debounce: wait with [waitUntil]. */
    private fun type(text: String) {
        compose.onNodeWithTag(SEARCH_FIELD_TAG).performTextInput(text)
        compose.waitForIdle()
    }

    private fun assertRowsShown(shown: List<String>) {
        services.forEach { name ->
            val count = if (name in shown) 1 else 0
            compose.onAllNodesWithText(name).assertCountEquals(count)
        }
    }

    @Test fun searchFiltersClearsAndBackCloses() {
        launch()
        assertRowsShown(services)

        openSearch()
        type("g") // Instagram, Google, Gmail
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Bank").fetchSemanticsNodes().isEmpty() }
        assertRowsShown(listOf("Instagram", "Google", "Gmail"))

        compose.onNodeWithContentDescription(str(R.string.search_clear)).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Bank").fetchSemanticsNodes().size == 1 }
        assertRowsShown(services)
        compose.onNodeWithTag(SEARCH_FIELD_TAG).assertIsDisplayed() // clearing keeps search open

        type("bank")
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Google").fetchSemanticsNodes().isEmpty() }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Bank").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag(SEARCH_FIELD_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription(str(R.string.list_search)).assertIsDisplayed()
        assertRowsShown(services)
        // Reopening starts empty: the query was cleared, not kept.
        openSearch()
        compose.onAllNodes(hasText("bank")).assertCountEquals(0)
    }

    @Test fun backArrowClosesSearch() {
        launch()
        openSearch()
        type("gram")
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Bank").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription(str(R.string.search_close)).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Bank").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag(SEARCH_FIELD_TAG).assertDoesNotExist()
        assertRowsShown(services)
    }

    @Test fun accentInsensitiveMatch() {
        launch()
        openSearch()
        type("cafe")
        compose.waitUntil(timeoutMillis = 5_000) { compose.onAllNodesWithText("Bank").fetchSemanticsNodes().isEmpty() }
        assertRowsShown(listOf("Café"))
    }

    @Test fun noResultsCaption() {
        launch()
        openSearch()
        type("zzz")
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(str(R.string.search_no_results, "zzz")).fetchSemanticsNodes().isNotEmpty()
        }
        assertRowsShown(emptyList())
    }

    @Test fun customOrderShowsClearToReorderWhileFiltering() {
        launch(SortMode.CUSTOM)
        openSearch()
        compose.onNodeWithText(str(R.string.search_clear_to_reorder)).assertDoesNotExist()
        type("g")
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(str(R.string.search_clear_to_reorder)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(str(R.string.search_clear)).performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText(str(R.string.search_clear_to_reorder)).fetchSemanticsNodes().isEmpty()
        }
    }
}

/** In-memory entries in the repository's orderings. Only what the list screen uses is implemented. */
private class MemoryEntryStore(services: List<String>) : EntryStore {
    private val entries = MutableStateFlow(
        services.mapIndexed { i, s -> Entry(i + 1L, s, "user$i", null, null, "pw", 0, 0, sortOrder = i) },
    )

    override fun observeEntries(mode: SortMode): Flow<List<Entry>> = entries.map { list ->
        when (mode) {
            SortMode.ALPHA_ASC -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.service })
            SortMode.ALPHA_DESC -> list.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.service })
            SortMode.CUSTOM -> list.sortedBy { it.sortOrder }
        }
    }

    override suspend fun getById(id: Long): Entry? = entries.value.firstOrNull { it.id == id }
    override suspend fun insert(entry: ValidatedEntry): Long = error("not used")
    override suspend fun update(id: Long, entry: ValidatedEntry): Boolean = error("not used")
    override suspend fun delete(id: Long): Boolean = error("not used")
    override suspend fun reorder(idsInOrder: List<Long>) {
        val position = idsInOrder.withIndex().associate { (i, id) -> id to i }
        entries.value = entries.value.map { e -> position[e.id]?.let { e.copy(sortOrder = it) } ?: e }
    }
    override suspend fun snapshot(): List<Entry> = entries.value.sortedBy { it.sortOrder }
    override suspend fun importEntries(rows: List<ImportedEntry>, replaceAll: Boolean): Unit = error("not used")
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        mutex.withLock { transform(state.value).also { state.value = it } }
}
