package com.aiyu.store

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.aiyu.store.ui.Root
import com.aiyu.store.ui.StoreTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Opened from the notice about updates. */
    private var toUpdates by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) toUpdates = intent.getBooleanExtra(UPDATES, false)
        setContent { StoreTheme { Root(store, toUpdates) { toUpdates = false } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        toUpdates = intent.getBooleanExtra(UPDATES, false)
    }

    override fun onStart() {
        super.onStart()
        store.visible = true
        lifecycleScope.launch { store.look() }
    }

    override fun onStop() {
        store.visible = false
        super.onStop()
    }

    companion object {
        const val UPDATES = "updates"
    }
}
