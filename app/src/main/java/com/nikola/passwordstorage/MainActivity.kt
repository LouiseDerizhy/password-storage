package com.nikola.passwordstorage

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nikola.passwordstorage.core.security.SecureWindow
import com.nikola.passwordstorage.ui.navigation.PasswordStorageApp
import com.nikola.passwordstorage.ui.theme.PasswordStorageTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.FileNotFoundException

public class MainActivity : FragmentActivity() {

    /**
     * Export save picker (SAF, no storage permission). Registered on the activity, not a screen:
     * opening it backgrounds the app, which locks the vault and removes every vault screen, so the
     * result must land somewhere that survives the lock. The file is already encrypted at this point.
     */
    private lateinit var createExportFile: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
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

        setContent {
            val lockState by lockStateManager.state.collectAsState()
            PasswordStorageTheme {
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
    }
}
