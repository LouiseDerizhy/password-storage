package com.nikola.passwordstorage.ui.edit

import com.nikola.passwordstorage.domain.EntryField
import com.nikola.passwordstorage.domain.ValidatedEntry
import com.nikola.passwordstorage.domain.ValidationError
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
