// Copyright 2026 Niantic Spatial.
package com.nianticspatial.nsdk.vps2e2e

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.nianticspatial.nsdk.NSDKSession
import com.nianticspatial.nsdk.vps2e2e.auth.AuthConstants
import com.nianticspatial.nsdk.vps2e2e.auth.AuthManager
import com.nianticspatial.nsdk.vps2e2e.common.OverlayContent
import com.nianticspatial.nsdk.vps2e2e.sites.SitesRoute
import com.nianticspatial.nsdk.vps2e2e.sites.SitesView
import com.nianticspatial.nsdk.vps2e2e.vps2.VPS2Route
import com.nianticspatial.nsdk.vps2e2e.vps2.VPS2View

private const val TAG = "LandingView"

// Paste the name of your playback dataset here to enable playback mode (e.g. "playback/MyDataset").
// Leave empty to use live AR mode instead.
private const val PLAYBACK_DATASET_PATH = "playback/PUT_DATASET_NAME_HERE"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LandingView(modifier: Modifier = Modifier, activity: Activity) {
    val navController = rememberNavController()
    val sessionManager = remember {
        ARSessionManager(
            activity = activity,
            playbackDatasetPath = PLAYBACK_DATASET_PATH
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current

    // sessionManager always needs lifecycle events regardless of session state
    DisposableEffect(lifecycleOwner, sessionManager) {
        lifecycleOwner.lifecycle.addObserver(sessionManager)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(sessionManager)
        }
    }

    // Wait for the playback dataset to finish loading before creating the session.
    // In live mode, isPlaybackLoading is always false so this is a no-op.
    val isPlaybackLoading = sessionManager.isPlaybackLoading
    if (isPlaybackLoading) return

    val depthAvailability = sessionManager.depthAvailability
    val nsdkSession = remember(depthAvailability) {
        NSDKSession(
            accessToken = AuthConstants.accessToken,
            useLidar = depthAvailability
        )
    }

    val nsdkSessionManager = remember(nsdkSession, sessionManager) {
        NSDKSessionManager(activity, nsdkSession, sessionManager)
    }

    DisposableEffect(lifecycleOwner, nsdkSessionManager) {
        lifecycleOwner.lifecycle.addObserver(nsdkSessionManager)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(nsdkSessionManager)
        }
    }

    val authManager = remember(nsdkSession) { AuthManager(nsdkSession) }
    val isLoggedIn = authManager.isLoggedIn

    DisposableEffect(lifecycleOwner, authManager) {
        lifecycleOwner.lifecycle.addObserver(authManager)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(authManager)
        }
    }

    val navContent: @Composable BoxScope.(overlayContentState: MutableState<OverlayContent?>) -> Unit = { overlayContentState ->
        // Handle global navigation based on auth state
        LaunchedEffect(isLoggedIn) {
            if (isLoggedIn) {
                if (navController.currentDestination?.route == LoginRoute::class.qualifiedName) {
                    navController.navigate(SitesRoute)
                }
            } else {
                navController.navigate(LoginRoute)
            }
        }

        NavHost(navController = navController, startDestination = if (isLoggedIn) SitesRoute else LoginRoute, modifier) {
            Modifier.fillMaxSize()
            composable<LoginRoute> { backStackEntry ->
                LaunchedEffect(Unit) { sessionManager.setEnabled(false) }
                LoginView(authManager, topBarTrailingContent = null)
            }

            composable<VPS2Route> { backStackEntry ->
                LaunchedEffect(Unit) { sessionManager.setEnabled(true) }
                val args = backStackEntry.toRoute<VPS2Route>()
                BackHelpScaffold(navController) { helpContentState ->
                    VPS2View(activity, nsdkSessionManager, sessionManager, helpContentState, args.payload)
                }
            }

            composable<SitesRoute> { backStackEntry ->
                Modifier.fillMaxSize()
                LaunchedEffect(Unit) { sessionManager.setEnabled(false) }
                SitesView(nsdkSessionManager, authManager, navHostController = navController)
            }

        }
    }
    ARSceneView(modifier = Modifier.fillMaxSize(), sessionManager = sessionManager, content = navContent)
}
