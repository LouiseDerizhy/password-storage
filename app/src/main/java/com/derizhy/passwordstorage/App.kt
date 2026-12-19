package com.derizhy.passwordstorage

import android.app.Application
import kotlinx.coroutines.launch

public class App : Application() {
    public lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // SQLCipher's native library must be loaded once before any database is opened.
        System.loadLibrary("sqlcipher")
        container = AppContainer(this)
        // Lock on background / screen off. Every cold start begins locked (or at setup).
        container.autoLock.start()
        container.applicationScope.launch { container.lockStateManager.initialize() }
    }
}
