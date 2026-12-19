package com.derizhy.passwordstorage.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLanguageTest {
    @Test fun `indonesian maps from both the modern and the legacy code`() {
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromLanguageCode("id"))
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromLanguageCode("in"))
        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromLanguageCode("ID"))
    }

    @Test fun `english maps, anything else is system`() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromLanguageCode("en"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageCode("fr"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageCode(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageCode(null))
    }

    @Test fun `tags are BCP-47, system has none`() {
        assertNull(AppLanguage.SYSTEM.tag)
        assertEquals("en", AppLanguage.ENGLISH.tag)
        assertEquals("id", AppLanguage.INDONESIAN.tag)
    }
}
