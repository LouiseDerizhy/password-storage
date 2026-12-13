package com.nikola.passwordstorage

import android.app.Application

public class App : Application() {
    public lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // SQLCipher's native library must be loaded once before any database is opened.
        System.loadLibrary("sqlcipher")
        container = AppContainer(this)
    }
}
