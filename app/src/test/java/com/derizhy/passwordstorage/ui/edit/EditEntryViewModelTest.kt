package com.derizhy.passwordstorage.ui.edit

import com.derizhy.passwordstorage.domain.EntryField
import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.domain.ValidationError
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditEntryViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = FakeEntryStore(
        listOf(entry(5, "Google", username = "me", email = null, phone = "+628123456789", password = " pw ")),
    )
    private lateinit var vm: EditEntryViewModel
    private val effects = mutableListOf<EditEntryEffect>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.start(id: Long? = null) {
        vm = EditEntryViewModel(id, store)
        backgroundScope.launch { vm.effects.toList(effects) }
        runCurrent()
    }

    private fun set(field: EditField, value: String) = vm.onEvent(EditEntryEvent.Changed(field, value))
    private fun leave(field: EditField) = vm.onEvent(EditEntryEvent.FocusLost(field))
    private val errors get() = vm.state.value.visibleErrors

    // ---- password and/or PIN (v3-features.md §1) ----------------------------------------------

    @Test fun `Save enables with a PIN only`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "Bank card")
        set(EditField.USERNAME, "card")
        assertFalse(vm.state.value.canSave) // neither password nor PIN
        set(EditField.PIN, "0042")
        assertTrue(vm.state.value.canSave)
        vm.onEvent(EditEntryEvent.Save)
        runCurrent()
        assertEquals(listOf(ValidatedEntry("Bank card", "card", null, null, password = null, pin = "0042")), store.inserted)
    }

    @Test fun `neither password nor PIN shows one shared message after leaving either field`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "Bank")
        set(EditField.USERNAME, "me")
        assertTrue(errors.isEmpty())
        leave(EditField.PASSWORD)
        assertEquals(mapOf(EntryField.SECRET to ValidationError.SECRET_REQUIRED), errors)
        assertTrue(EntryField.PASSWORD !in errors)
        assertTrue(EntryField.PIN !in errors)
        set(EditField.PIN, "1234")
        assertTrue(errors.isEmpty())
    }

    @Test fun `leaving the PIN field alone also reveals the shared message`() = runTest(dispatcher) {
        start()
        leave(EditField.PIN)
        assertEquals(ValidationError.SECRET_REQUIRED, errors[EntryField.SECRET])
    }

    @Test fun `invalid PIN shows its own error after leaving it and blocks Save`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "Bank")
        set(EditField.USERNAME, "me")
        set(EditField.PASSWORD, "pw")
        set(EditField.PIN, "12")
        assertTrue(errors.isEmpty()) // still typing
        assertFalse(vm.state.value.canSave)
        leave(EditField.PIN)
        assertEquals(mapOf(EntryField.PIN to ValidationError.PIN_INVALID), errors)
    }

    @Test fun `editing a PIN-only entry loads the PIN and can add a password`() = runTest(dispatcher) {
        store.insert(ValidatedEntry("Card", "c", null, null, password = null, pin = "0042"))
        val id = store.all.last().id
        start(id)
        assertEquals("", vm.state.value.draft.password)
        assertEquals("0042", vm.state.value.draft.pin)
        assertFalse(vm.state.value.canSave) // unchanged
        set(EditField.PASSWORD, "pw")
        assertTrue(vm.state.value.canSave)
        vm.onEvent(EditEntryEvent.Save)
        runCurrent()
        assertEquals(id to ValidatedEntry("Card", "c", null, null, password = "pw", pin = "0042"), store.updated.last())
    }

    @Test fun `clearing the PIN of a PIN-only entry disables Save`() = runTest(dispatcher) {
        store.insert(ValidatedEntry("Card", "c", null, null, password = null, pin = "0042"))
        start(store.all.last().id)
        set(EditField.PIN, "")
        assertFalse(vm.state.value.canSave)
    }

    // ---- add -------------------------------------------------------------------------------------

    @Test fun `new form starts empty, with no errors and Save disabled`() = runTest(dispatcher) {
        start()
        with(vm.state.value) {
            assertTrue(isNew)
            assertFalse(loading)
            assertTrue(visibleErrors.isEmpty())
            assertFalse(canSave)
        }
    }

    @Test fun `errors appear only after leaving a field, then follow live`() = runTest(dispatcher) {
        start()
        set(EditField.EMAIL, "not-an")
        assertTrue(errors.isEmpty()) // still typing the first time
        leave(EditField.EMAIL)
        assertEquals(ValidationError.EMAIL_INVALID, errors[EntryField.EMAIL])
        set(EditField.EMAIL, "fixed@example.com")
        assertTrue(EntryField.EMAIL !in errors)
        set(EditField.EMAIL, "broken again")
        assertEquals(ValidationError.EMAIL_INVALID, errors[EntryField.EMAIL])
    }

    @Test fun `identity message shows once any identity field has been left`() = runTest(dispatcher) {
        start()
        leave(EditField.SERVICE)
        assertEquals(mapOf(EntryField.SERVICE to ValidationError.SERVICE_REQUIRED), errors)
        leave(EditField.PHONE)
        assertEquals(ValidationError.IDENTITY_REQUIRED, errors[EntryField.IDENTITY])
        set(EditField.USERNAME, "me")
        assertTrue(EntryField.IDENTITY !in errors)
    }

    @Test fun `Save enables only when valid`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "Mail")
        set(EditField.PASSWORD, "pw")
        assertFalse(vm.state.value.canSave) // no identity yet
        set(EditField.PHONE, "123")
        assertFalse(vm.state.value.canSave) // invalid phone
        set(EditField.PHONE, "+62 812-3456-789")
        assertTrue(vm.state.value.canSave)
    }

    @Test fun `add saves normalized values and never trims the password`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "  Mail ")
        set(EditField.EMAIL, " me@example.com ")
        set(EditField.PHONE, "+62 812-3456-789")
        set(EditField.PASSWORD, "  spaced pw  ")
        vm.onEvent(EditEntryEvent.Save)
        runCurrent()
        assertEquals(
            listOf(ValidatedEntry("Mail", null, "me@example.com", "+628123456789", "  spaced pw  ")),
            store.inserted,
        )
        assertEquals(listOf<EditEntryEffect>(EditEntryEffect.Saved), effects)
    }

    @Test fun `failed save reports and allows retry`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "Mail"); set(EditField.USERNAME, "me"); set(EditField.PASSWORD, "pw")
        store.failWrites = true
        vm.onEvent(EditEntryEvent.Save)
        runCurrent()
        assertEquals(listOf<EditEntryEffect>(EditEntryEffect.SaveFailed), effects)
        assertTrue(vm.state.value.canSave)
        assertFalse(vm.state.value.saving)
    }

    @Test fun `back on an untouched new form closes without asking`() = runTest(dispatcher) {
        start()
        vm.onEvent(EditEntryEvent.BackRequested)
        runCurrent()
        assertFalse(vm.state.value.showDiscardDialog)
        assertEquals(listOf<EditEntryEffect>(EditEntryEffect.Close), effects)
    }

    @Test fun `back with edits asks, keep editing stays, discard closes`() = runTest(dispatcher) {
        start()
        set(EditField.SERVICE, "x")
        vm.onEvent(EditEntryEvent.BackRequested)
        assertTrue(vm.state.value.showDiscardDialog)
        vm.onEvent(EditEntryEvent.DiscardDismissed)
        runCurrent()
        assertFalse(vm.state.value.showDiscardDialog)
        assertTrue(effects.isEmpty())
        vm.onEvent(EditEntryEvent.BackRequested)
        vm.onEvent(EditEntryEvent.DiscardConfirmed)
        runCurrent()
        assertEquals(listOf<EditEntryEffect>(EditEntryEffect.Close), effects)
        assertTrue(store.inserted.isEmpty())
    }

    // ---- edit ------------------------------------------------------------------------------------

    @Test fun `edit loads the entry with Save disabled while unchanged`() = runTest(dispatcher) {
        start(5)
        with(vm.state.value) {
            assertFalse(isNew)
            assertFalse(loading)
            assertEquals("Google", draft.service)
            assertEquals("", draft.email)
            assertEquals(" pw ", draft.password)
            assertFalse(canSave)
        }
    }

    @Test fun `changes that normalize back to the stored values keep Save disabled`() = runTest(dispatcher) {
        start(5)
        set(EditField.SERVICE, "Google  ")
        set(EditField.PHONE, "+62 812 3456 789")
        assertFalse(vm.state.value.canSave)
        // ...but leaving still asks, since the text differs.
        vm.onEvent(EditEntryEvent.BackRequested)
        assertTrue(vm.state.value.showDiscardDialog)
    }

    @Test fun `password whitespace is a real change`() = runTest(dispatcher) {
        start(5)
        set(EditField.PASSWORD, "pw")
        assertTrue(vm.state.value.canSave)
    }

    @Test fun `edit saves through update`() = runTest(dispatcher) {
        start(5)
        set(EditField.EMAIL, "me@example.com")
        vm.onEvent(EditEntryEvent.Save)
        runCurrent()
        assertEquals(listOf(5L to ValidatedEntry("Google", "me", "me@example.com", "+628123456789", " pw ")), store.updated)
        assertEquals(listOf<EditEntryEffect>(EditEntryEffect.Saved), effects)
        assertEquals("me@example.com", store.all.single().email)
    }

    @Test fun `editing a missing entry closes`() = runTest(dispatcher) {
        start(42)
        assertEquals(listOf<EditEntryEffect>(EditEntryEffect.Close), effects)
    }

    @Test fun `locked store does nothing`() = runTest(dispatcher) {
        store.locked = true
        start(5)
        assertTrue(vm.state.value.loading)
        assertTrue(effects.isEmpty())
    }
}
