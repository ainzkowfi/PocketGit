package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.security.AppPreferences
import com.example.ui.PocketGitRoot
import com.example.ui.theme.PocketGitTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PocketGitApp).container
        setContent {
            val prefs by container.credentialVault.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = AppPreferences(),
            )
            PocketGitTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
            ) {
                PocketGitRoot(container = container)
            }
        }
    }
}
