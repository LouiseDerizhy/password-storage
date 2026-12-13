package com.nikola.passwordstorage

import android.graphics.Color
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.nikola.passwordstorage.core.security.SecureWindow
import com.nikola.passwordstorage.ui.navigation.PasswordStorageApp
import com.nikola.passwordstorage.ui.theme.PasswordStorageTheme

public class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Set before any content is drawn so no frame is ever capturable.
        SecureWindow.apply(window)
        // Transparent bars; icon contrast follows the system dark/light setting, like the theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val lockStateManager = (application as App).container.lockStateManager
        setContent {
            val lockState by lockStateManager.state.collectAsState()
            PasswordStorageTheme {
                PasswordStorageApp(lockState)
            }
        }
    }
}
