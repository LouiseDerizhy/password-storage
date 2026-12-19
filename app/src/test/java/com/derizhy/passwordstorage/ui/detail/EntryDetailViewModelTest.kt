package com.derizhy.passwordstorage.ui.detail

import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.ui.FakeClipboard
import com.derizhy.passwordstorage.ui.FakeEntryStore
import com.derizhy.passwordstorage.ui.entry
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

    // ---- PIN (v3-features.md §1) ------------------------------------------------------------------

    @Test fun `PIN row is hidden when the entry has no PIN`() = runTest(dispatcher) {
        start()
        assertFalse(vm.state.value.hasPin)
        assertTrue(vm.state.value.hasPassword)
        assertNull(vm.state.value.revealedPin)
    }

    @Test fun `PIN-only entry hides the password row and masks the PIN`() = runTest(dispatcher) {
        store.insert(ValidatedEntry("Card", "c", null, null, password = null, pin = "0042"))
        start(store.all.last().id)
        with(vm.state.value) {
            assertFalse(hasPassword)
            assertTrue(hasPin)
            assertTrue(pinMasked)
            assertNull(revealedPin)
            assertFalse(toString().contains("0042"))
        }
    }

    @Test fun `password and PIN reveal independently`() = runTest(dispatcher) {
        store.insert(ValidatedEntry("Bank", "me", null, null, password = "pw-both", pin = "0042"))
        start(store.all.last().id)
        vm.onEvent(EntryDetailEvent.TogglePinReveal)
        assertEquals("0042", vm.state.value.revealedPin) // leading zeros kept
        assertNull(vm.state.value.revealedPassword)
        vm.onEvent(EntryDetailEvent.ToggleReveal)
        assertEquals("pw-both", vm.state.value.revealedPassword)
        vm.onEvent(EntryDetailEvent.TogglePinReveal)
        assertNull(vm.state.value.revealedPin)
        assertEquals("pw-both", vm.state.value.revealedPassword)
        assertFalse(vm.state.value.toString().contains("0042"))
    }

    @Test fun `leaving the screen masks both again`() = runTest(dispatcher) {
        store.insert(ValidatedEntry("Bank", "me", null, null, password = "pw-both", pin = "0042"))
        start(store.all.last().id)
        vm.onEvent(EntryDetailEvent.ToggleReveal)
        vm.onEvent(EntryDetailEvent.TogglePinReveal)
        vm.onEvent(EntryDetailEvent.ScreenHidden)
        assertNull(vm.state.value.revealedPassword)
        assertNull(vm.state.value.revealedPin)
    }

    @Test fun `copying the PIN goes through the sensitive clipboard and reports Copied`() = runTest(dispatcher) {
        store.insert(ValidatedEntry("Card", "c", null, null, password = null, pin = "0042"))
        start(store.all.last().id)
        vm.onEvent(EntryDetailEvent.Copy(DetailField.PIN))
        vm.onEvent(EntryDetailEvent.Copy(DetailField.PASSWORD)) // none: nothing copied
        runCurrent()
        assertEquals(listOf("0042"), clipboard.copies)
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.Copied), effects)
    }

    @Test fun `unknown id leaves`() = runTest(dispatcher) {
        start(99)
        assertEquals(listOf<EntryDetailEffect>(EntryDetailEffect.Gone), effects)
    }
}
