// Copyright 2026 Niantic Spatial.

package com.nianticspatial.nsdk.vps2e2e.sites

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mapbox.geojson.Point
import com.mapbox.maps.Style
import com.mapbox.maps.extension.compose.style.MapStyle
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.nianticspatial.nsdk.vps2e2e.NSDKSessionManager
import com.nianticspatial.nsdk.vps2e2e.auth.AuthManager
import com.nianticspatial.nsdk.vps2e2e.vps2.VPS2Route
import androidx.navigation.NavHostController
import com.google.android.gms.location.LocationServices
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.extension.compose.ComposeMapInitOptions
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.annotation.generated.PointAnnotation
import com.mapbox.maps.extension.compose.annotation.generated.PointAnnotationInteractionsState
import com.mapbox.maps.extension.compose.annotation.rememberIconImage
import com.mapbox.maps.plugin.locationcomponent.createDefault2DPuck
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.viewport.data.DefaultViewportTransitionOptions
import com.mapbox.maps.plugin.viewport.data.FollowPuckViewportStateOptions
import kotlinx.serialization.Serializable
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.createPointAnnotationManager
import com.nianticspatial.nsdk.vps2e2e.R


@Serializable
object SitesRoute

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SitesView(
    nsdkSessionManager: NSDKSessionManager,
    authManager: AuthManager,
    navHostController: NavHostController
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sitesManager = remember { SitesManager(nsdkSessionManager.session) }

    // Defaults to the Ferry Building in San Francisco as a starting location
    var defaultLatLng by remember { mutableStateOf(Point.fromLngLat(-122.39360033247367, 37.7955374600894)) }

    DisposableEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.addObserver(sitesManager)
        onDispose { lifecycleOwner.lifecycle.removeObserver(sitesManager) }
    }

    val navState by sitesManager::navState
    var selectedMapStyle by remember { mutableStateOf(MapStyleOption.Standard) }
    var selectedSite by remember { mutableStateOf<SiteWithVpsAsset?>(null) }
    var showHelpPopup by remember { mutableStateOf(false) }

    sitesManager.loadInitialData()

    val viewportState = rememberMapViewportState {
        setCameraOptions {
            zoom(12.0)
            pitch(0.0)
            bearing(0.0)
            center(defaultLatLng)
            padding(EdgeInsets(0.0, 0.0, 0.0, 0.0))
        }
    }

    LaunchedEffect(Unit) {
        fetchLocation(context) { loc ->
            loc?.let {
                defaultLatLng = Point.fromLngLat(it.longitude, it.latitude)
                viewportState.flyTo(
                    CameraOptions.Builder()
                        .center(defaultLatLng)
                        .zoom(12.0)
                        .build()
                )
            }
        }
    }

    LaunchedEffect(selectedSite) {
        selectedSite?.let {
            viewportState.flyTo(
                CameraOptions.Builder()
                    .center(Point.fromLngLat(it.site.longitude, it.site.latitude))
                    .zoom(16.0)
                    .pitch(0.0)
                    .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0))
                    .build(),
                MapAnimationOptions.mapAnimationOptions { duration(1000) }
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        MapboxMap(
            modifier = Modifier.fillMaxSize(),
            mapViewportState = viewportState,
            style = { MapStyle(style = selectedMapStyle.styleUri) },
        ) {
            MapEffect(Unit) { mapView ->
                mapView.setPadding(0,0,0,0)
                mapView.location.updateSettings {
                    locationPuck = createDefault2DPuck(withBearing = false)
                    enabled = true
                }

                viewportState.transitionToFollowPuckState(
                    followPuckViewportStateOptions = FollowPuckViewportStateOptions.Builder()
                        .pitch(0.0)
                        .padding(EdgeInsets(0.0, 0.0, 0.0, 0.0))
                        .build(),
                    defaultTransitionOptions = DefaultViewportTransitionOptions.Builder().build())

                val annotationApi = mapView.annotations
                val pointAnnotationManager = annotationApi.createPointAnnotationManager()
                pointAnnotationManager.iconAllowOverlap = true
                pointAnnotationManager.iconIgnorePlacement = true
            }

            val pinIcon = rememberIconImage(
                key = "sitePin",
                painter = painterResource(R.drawable.mapicon_poi_green)
            )

            val sites = when (val state = navState) {
                is SitesNavState.OrganizationView -> state.sitesWithAssets
                else -> emptyList()
            }

            sites.forEach { siteAsset ->
                if (siteAsset.site.hasLocation) {
                    PointAnnotation(
                            point = Point.fromLngLat(siteAsset.site.longitude, siteAsset.site.latitude),
                            init = {
                            iconImage = pinIcon
                            interactionsState = PointAnnotationInteractionsState().onClicked {
                                selectedSite = siteAsset
                                true
                            }
                        }
                    )
                }
            }
        }

        ControlsOverlay(
            sitesManager = sitesManager,
            navState = navState,
            selectedMapStyle = selectedMapStyle,
            onStyleChange = { selectedMapStyle = it  },
            onLogout = {
                authManager.logout()
                navHostController.popBackStack()
            },
            onHelp = { showHelpPopup = true }
        )

        StateOverlay(navState = navState)

        if (showHelpPopup) {
            AlertDialog(
                onDismissRequest = { showHelpPopup = false },
                confirmButton = {
                    TextButton(onClick = { showHelpPopup = false }) {
                        Text("OK")
                    }
                },
                title = {
                    Text("Help")
                },
                text = {
                    Text("Select an Organization from the dropdown, which will display a list of all valid Sites for that Organization.\n\nSelect a Site to localize in AR.")
                }
            )
        }

        Box(modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(16.dp)) {
            AnimatedVisibility(
                visible = selectedSite != null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                selectedSite?.let { site ->
                    SiteInfoPanel(
                        site = site,
                        onNavigate = { navHostController.navigate(VPS2Route(site.asset.vpsData?.anchorPayload)) },
                        onClose = { selectedSite = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlsOverlay(
    sitesManager: SitesManager,
    navState: SitesNavState,
    selectedMapStyle: MapStyleOption,
    onStyleChange: (MapStyleOption) -> Unit,
    onLogout: () -> Unit,
    onHelp: () -> Unit
) {
    Box(modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .padding(16.dp)) {
        if (navState is SitesNavState.UserView || navState is SitesNavState.OrganizationView) {
            OrganizationMenu(
                sitesManager = sitesManager,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MapStyleMenu(selectedMapStyle, onStyleChange)
            InfoMenu(onHelp = onHelp, onLogout = onLogout)
        }
    }
}

@Composable
private fun OrganizationMenu(sitesManager: SitesManager, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val navState by sitesManager::navState

    val currentOrgName = (navState as? SitesNavState.OrganizationView)?.org?.name ?: "Select Organization"

    Box(modifier = modifier) {
        Surface(
            tonalElevation = 4.dp,
            shape = CapsuleShape,
            modifier = Modifier.clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Business, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(currentOrgName, fontSize = 14.sp)
            }
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            sitesManager.currentOrganizations.forEach { org ->
                DropdownMenuItem(
                    text = { Text(org.name) },
                    onClick = {
                        sitesManager.onOrganizationClick(org, null)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun SiteInfoPanel(
    site: SiteWithVpsAsset,
    onNavigate: () -> Unit,
    onClose: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(site.site.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("VPS Status: Ready", color = Color.Gray, fontSize = 12.sp)
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onNavigate,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
            ) {
                Spacer(Modifier.width(8.dp))
                Text("Localize in AR")
            }
        }
    }
}

@Composable
private fun MapStyleMenu(current: MapStyleOption, onStyleChange: (MapStyleOption) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        MapControlButton(Icons.Default.Layers, onClick = { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MapStyleOption.values().forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.title) },
                    trailingIcon = { if(current == option) Icon(Icons.Default.Check, null) },
                    onClick = { onStyleChange(option); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun InfoMenu(onHelp: () -> Unit, onLogout: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        MapControlButton(
            icon = Icons.Default.MoreVert,
            onClick = { expanded = true }
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("Help") },
                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                onClick = {
                    onHelp()
                    expanded = false
                }
            )
            DropdownMenuItem(
                text = { Text("Log Out") },
                leadingIcon = {
                    Icon(
                        Icons.AutoMirrored.Filled.ExitToApp,
                        contentDescription = null,
                        tint = Color.Red
                    )
                },
                onClick = {
                    onLogout()
                    expanded = false
                }
            )
        }
    }
}

@Composable
private fun MapControlButton(icon: ImageVector, onClick: () -> Unit, tint: Color = Color.Unspecified) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        tonalElevation = 4.dp,
        modifier = Modifier.size(44.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint)
        }
    }
}

@Composable
private fun StateOverlay(navState: SitesNavState) {
    if (navState is SitesNavState.Loading) {
        Box(modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.opacity(0.3f)), contentAlignment = Alignment.Center) {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Loading Sites...", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun fetchLocation(context: Context, onResult: (android.location.Location?) -> Unit) {
    val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)

    if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        != PackageManager.PERMISSION_GRANTED) {
        onResult(null)
        return
    }

    fusedLocationClient.lastLocation.addOnSuccessListener { onResult(it) }
}

private enum class MapStyleOption(val title: String, val styleUri: String) {
    Standard("Standard", Style.MAPBOX_STREETS),
    Satellite("Satellite", Style.SATELLITE),
    Hybrid("Hybrid", Style.SATELLITE_STREETS)
}

private val CapsuleShape = RoundedCornerShape(50)
private fun Color.opacity(amount: Float) = this.copy(alpha = amount)
