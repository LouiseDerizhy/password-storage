package com.nikola.passwordstorage

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.nikola.passwordstorage.core.security.SecureWindow
import com.nikola.passwordstorage.ui.navigation.PasswordStorageApp
import com.nikola.passwordstorage.ui.theme.PasswordStorageTheme

public class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Set before any content is drawn so no frame is ever capturable.
        SecureWindow.apply(window)
        // Transparent bars; icon contrast follows the system dark/light setting, like the theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            PasswordStorageTheme {
                PasswordStorageApp()
            }
        }
    }
}
