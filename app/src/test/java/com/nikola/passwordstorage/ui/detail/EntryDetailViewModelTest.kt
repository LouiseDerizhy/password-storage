package com.nikola.passwordstorage.ui.detail

import com.nikola.passwordstorage.domain.ValidatedEntry
import com.nikola.passwordstorage.ui.FakeClipboard
import com.nikola.passwordstorage.ui.FakeEntryStore
import com.nikola.passwordstorage.ui.entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EntryDetailViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val secret = "  s3cret with spaces "
    private val store = FakeEntryStore(
        listOf(
            entry(1, "Google", email = "a@example.com", password = secret),
            entry(2, "Bank", username = "acct", email = "x@example.com", phone = "+6281234567"),
        ),
    )
    private val clipboard = FakeClipboard()
    private lateinit var vm: EntryDetailViewModel
    private val effects = mutableListOf<EntryDetailEffect>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.start(id: Long = 1) {
        vm = EntryDetailViewModel(id, store, clipboard)
        backgroundScope.launch { vm.effects.toList(effects) }
        runCurrent()
    }

    @Test fun `shows only filled fields and keeps the password out of the state while masked`() = runTest(dispatcher) {
        start()
        with(vm.state.value) {
            assertFalse(loading)
            assertEquals("Google", service)
            assertNull(username)
            assertEquals("a@example.com", email)
            assertNull(phone)
            assertTrue(passwordMasked)
            assertNull(revealedPassword)
        }
        assertFalse(vm.state.value.toString().contains("s3cret"))
    }

    @Test fun `reveal toggles the exact untrimmed password`() = runTest(dispatcher) {
        start()
        vm.onEvent(EntryDetailEvent.ToggleReveal)
        assertEquals(secret, vm.state.value.revealedPassword)
        assertFalse(vm.state.value.toString().contains("s3cret"))
        vm.onEvent(EntryDetailEvent.ToggleReveal)
        assertNull(vm.state.value.revealedPassword)
    }

    @Test fun `copy goes through the sensitive clipboard, also while masked`() = runTest(dispatcher) {
        start()
        vm.onEvent(EntryDetailEvent.Copy(DetailField.PASSWORD))
        vm.onEvent(EntryDetailEvent.Copy(DetailField.EMAIL))
        vm.onEvent(EntryDetailEvent.Copy(DetailField.USERNAME)) // empty: nothing copied
        runCurrent()
        assertEquals(listOf(secret, "a@example.com"), clipboard.copies)
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.Copied, EntryDetailEffect.Copied), effects)
    }

    @Test fun `delete asks first, dismiss keeps the entry`() = runTest(dispatcher) {
        start()
        vm.onEvent(EntryDetailEvent.DeleteClicked)
        assertTrue(vm.state.value.showDeleteDialog)
        vm.onEvent(EntryDetailEvent.DeleteDismissed)
        runCurrent()
        assertFalse(vm.state.value.showDeleteDialog)
        assertEquals(2, store.all.size)
    }

    @Test fun `confirmed delete removes it and reports Deleted only`() = runTest(dispatcher) {
        start()
        vm.onEvent(EntryDetailEvent.DeleteClicked)
        vm.onEvent(EntryDetailEvent.DeleteConfirmed)
        runCurrent()
        assertEquals(listOf(2L), store.all.map { it.id })
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.Deleted), effects)
    }

    @Test fun `failed delete reports and allows retry`() = runTest(dispatcher) {
        start()
        store.failWrites = true
        vm.onEvent(EntryDetailEvent.DeleteConfirmed)
        runCurrent()
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.DeleteFailed), effects)
        assertFalse(vm.state.value.deleting)
        store.failWrites = false
        vm.onEvent(EntryDetailEvent.DeleteConfirmed)
        runCurrent()
        assertEquals(EntryDetailEffect.Deleted, effects.last())
    }

    @Test fun `entry updated elsewhere refreshes, removed elsewhere leaves`() = runTest(dispatcher) {
        start(2)
        store.update(2, ValidatedEntry("Bank", null, "new@example.com", null, "pw"))
        runCurrent()
        assertEquals("new@example.com", vm.state.value.email)
        assertNull(vm.state.value.username)
        store.remove(2)
        runCurrent()
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.Gone), effects)
    }

    @Test fun `unknown id leaves`() = runTest(dispatcher) {
        start(99)
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.Gone), effects)
    }
}
