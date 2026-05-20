// Copyright 2026 Niantic Spatial.
package com.nianticspatial.nsdk.vps2e2e

import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import com.nianticspatial.nsdk.vps2e2e.auth.LoginManager
import com.nianticspatial.nsdk.vps2e2e.auth.NSSampleSessionManager
import com.nianticspatial.nsdk.vps2e2e.auth.SharedPrefsTokenStorage
import com.nianticspatial.nsdk.vps2e2e.common.PermissionsView

class MainActivity : ComponentActivity() {
    private lateinit var loginManager: LoginManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        NSSampleSessionManager.configure(SharedPrefsTokenStorage(this))

        loginManager = LoginManager(this)

        // Handle deep link callback if app was opened via OAuth redirect
        handleAuthCallback(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT)
        )

        setContent {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) {
                PermissionsView {
                    LandingView(activity = this@MainActivity)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Handle deep link callback if app was already running
        handleAuthCallback(intent)
    }

    private fun handleAuthCallback(intent: Intent) {
        print("authcallback: " + intent.data?.scheme)
        if (intent.data != null && intent.data?.scheme == "nsdk-external") {
            loginManager.handleCallback(intent)
        }
    }
}
