package com.derizhy.passwordstorage.core.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * security.md §2 lock triggers: the whole app goes to background (ProcessLifecycleOwner ON_STOP,
 * which ignores configuration changes) and screen off. "Lock now" calls [LockStateManager.lock]
 * directly. Started once from App.onCreate.
 */
public class AutoLock(
    private val context: Context,
    private val lockState: LockStateManager,
) : DefaultLifecycleObserver {

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) lockState.lock()
        }
    }

    public fun start() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        // Registered in code (not in the manifest) and not exported: only the system can deliver it.
        ContextCompat.registerReceiver(
            context.applicationContext,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStop(owner: LifecycleOwner) {
        lockState.lock()
    }
}
