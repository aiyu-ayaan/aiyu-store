package com.aiyu.store

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.aiyu.store.ui.Root
import com.aiyu.store.ui.StoreTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Opened from the notice about updates. */
    private var toUpdates by mutableStateOf(false)

    /** The splash screen is gone. Until then the welcome screen waits: building it would take the frames of the fade. */
    private var revealed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The system builds the mark to its end, over the app that already starts below.
        installSplashScreen().setOnExitAnimationListener { splash ->
            val left = if (ValueAnimator.areAnimatorsEnabled()) splash.iconAnimationStartMillis + splash.iconAnimationDurationMillis - System.currentTimeMillis() else 0
            splash.view.postDelayed({
                // The system draws the mark on a surface of its own, which does not fade with the view. It can also be missing.
                runCatching { splash.iconView }.getOrNull()?.animate()?.alpha(0f)?.setDuration(LEAVE)
                splash.view.animate().alpha(0f).scaleX(1.25f).scaleY(1.25f).setDuration(LEAVE).withEndAction {
                    splash.remove()
                    revealed = true
                }
            }, left.coerceIn(0, BUILT))
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        revealed = savedInstanceState != null
        if (savedInstanceState == null) toUpdates = intent.getBooleanExtra(UPDATES, false)
        setContent {
            StoreTheme {
                if (revealed || store.welcomed) Root(store, toUpdates) { toUpdates = false }
                // The system can leave the splash screen out, and then nothing ends it.
                LaunchedEffect(Unit) {
                    delay(BUILT + 2 * LEAVE)
                    revealed = true
                }
            }
        }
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
        /** How long the mark takes in `splash_mark.xml`, and how long it fades, in ms. */
        private const val BUILT = 960L
        private const val LEAVE = 220L
    }
}
