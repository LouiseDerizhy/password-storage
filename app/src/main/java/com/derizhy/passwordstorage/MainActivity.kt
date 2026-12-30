package com.derizhy.passwordstorage

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.derizhy.passwordstorage.core.security.SecureWindow
import com.derizhy.passwordstorage.i18n.AppLocales
import com.derizhy.passwordstorage.ui.navigation.PasswordStorageApp
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import com.derizhy.passwordstorage.ui.theme.ThemeSystemSync
import com.derizhy.passwordstorage.ui.theme.isDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException

public class MainActivity : FragmentActivity() {

    /**
     * Export save picker (SAF, no storage permission). Registered on the activity, not a screen:
     * opening it backgrounds the app, which locks the vault and removes every vault screen, so the
     * result must land somewhere that survives the lock. The file is already encrypted at this point.
     */
    private lateinit var createExportFile: ActivityResultLauncher<String>

    /**
     * Import open picker (SAF OpenDocument, no storage permission). Registered here for the same
     * reason: the file is read and checked as soon as the picker returns, even while locked, and
     * parked in ImportHandoff until the vault is unlocked again.
     */
    private lateinit var openImportFile: ActivityResultLauncher<Array<String>>

    /** Android 8–12: apply the app language chosen in Settings (13+ uses the platform's LocaleManager). */
    override fun attachBaseContext(newBase: Context) {
        val store = (newBase.applicationContext as App).container.appearanceStore
        super.attachBaseContext(AppLocales.wrap(newBase, store))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Launched with Theme.PasswordStorage.Starting (the splash). Switch to the normal window
        // theme before anything is drawn; on Android 12+ the platform splash stays until the first frame.
        setTheme(R.style.Theme_PasswordStorage)
        // Set before any content is drawn so no frame is ever capturable.
        SecureWindow.apply(window)
        // Transparent bars; icon contrast follows the system dark/light setting, like the theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val container = (application as App).container
        val lockStateManager = container.lockStateManager
        val handoff = container.exportHandoff
        val importHandoff = container.importHandoff

        createExportFile = registerForActivityResult(ActivityResultContracts.CreateDocument(EXPORT_MIME)) { uri ->
            when {
                uri == null -> handoff.cancel()
                // The parked file was lost (process restarted while the picker was open): do not
                // leave an empty file behind.
                !handoff.hasPending -> container.applicationScope.launch(Dispatchers.IO) { deleteQuietly(uri) }
                else -> container.applicationScope.launch(Dispatchers.IO) {
                    // "wt": truncate, in case the user picked an existing file to overwrite.
                    handoff.deliver { contentResolver.openOutputStream(uri, "wt") }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                for (fileName in handoff.pickRequests) createExportFile.launch(fileName)
            }
        }

        openImportFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            // Cancelled: nothing to do (the user is back where they were, or on the lock screen).
            if (uri == null) return@registerForActivityResult
            container.applicationScope.launch(Dispatchers.IO) {
                importHandoff.deliver(container.backupCrypto) { contentResolver.openInputStream(uri) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    importHandoff.pickRequests.receive()
                    openImportFile.launch(IMPORT_MIMES)
                }
            }
        }

        // The stored theme is read once before the first frame (a few bytes of DataStore), so the
        // app never flashes the other theme; later changes from Settings arrive through the flow.
        val appearance = container.appearanceStore
        val initialTheme = runBlocking { appearance.themeMode.first() }
        ThemeSystemSync.apply(this, initialTheme)

        setContent {
            val lockState by lockStateManager.state.collectAsState()
            val themeMode by appearance.themeMode.collectAsState(initial = initialTheme)
            val dark = themeMode.isDark()
            LaunchedEffect(themeMode, dark) {
                ThemeSystemSync.apply(this@MainActivity, themeMode)
                // Bar icons must contrast with the app's background, not the device's setting.
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            PasswordStorageTheme(darkTheme = dark) {
                PasswordStorageApp(lockState)
            }
        }
    }

    private fun deleteQuietly(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (e: FileNotFoundException) {
            // Already gone.
        } catch (e: SecurityException) {
            // Provider does not allow deleting; nothing was written to it.
        } catch (e: UnsupportedOperationException) {
            // Provider does not support deleting; nothing was written to it.
        }
    }

    private companion object {
        const val EXPORT_MIME = "application/json"
        val IMPORT_MIMES = arrayOf("application/json", "application/octet-stream", "*/*")
    }
}
