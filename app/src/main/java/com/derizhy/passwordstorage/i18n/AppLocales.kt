package com.derizhy.passwordstorage.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import com.derizhy.passwordstorage.data.prefs.AppearanceStore
import com.derizhy.passwordstorage.domain.AppLanguage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.Locale

/** What Settings needs to read and change the app language. A fake is used in ViewModel tests. */
public interface LanguageSettings {
    public suspend fun current(): AppLanguage

    /** Applies [language]. Returns true when the caller must recreate the activity to show it. */
    public suspend fun set(language: AppLanguage): Boolean
}

/**
 * Per-app language without appcompat (excluded on purpose, see app/build.gradle.kts):
 * - Android 13+: the platform's LocaleManager. It persists the choice, recreates the activity, and
 *   the same setting appears in the phone's Settings → Apps → Language, so it is the source of truth.
 * - Android 8–12: the choice is stored in DataStore and applied in MainActivity.attachBaseContext
 *   ([wrap]); the caller recreates the activity after a change.
 * The choice is also always written to DataStore, so it survives an OS upgrade to 13+.
 */
internal class AppLocales(private val context: Context, private val store: AppearanceStore) : LanguageSettings {

    override suspend fun current(): AppLanguage =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) platformLanguage(context) else store.language.first()

    override suspend fun set(language: AppLanguage): Boolean {
        store.setLanguage(language)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setPlatformLanguage(context, language)
            return false // The platform recreates the activity itself.
        }
        return true
    }

    companion object {
        /**
         * For MainActivity.attachBaseContext on Android 8–12: returns [base] with the stored
         * language applied, or [base] unchanged for SYSTEM (and always on 13+).
         * Reads a few bytes of DataStore on the main thread, once per activity creation.
         */
        fun wrap(base: Context, store: AppearanceStore): Context {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
            val tag = runBlocking { store.language.first() }.tag ?: return base
            val config = Configuration(base.resources.configuration)
            config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
            return base.createConfigurationContext(config)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun platformLanguage(context: Context): AppLanguage {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales ?: return AppLanguage.SYSTEM
            return if (locales.isEmpty) AppLanguage.SYSTEM else AppLanguage.fromLanguageCode(locales[0].language)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        private fun setPlatformLanguage(context: Context, language: AppLanguage) {
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            manager.applicationLocales = language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        }
    }
}
