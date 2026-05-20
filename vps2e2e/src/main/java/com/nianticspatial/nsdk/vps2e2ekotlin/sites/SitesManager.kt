// Copyright 2026 Niantic.
package com.nianticspatial.nsdk.vps2e2e.sites

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import com.nianticspatial.nsdk.LatLng
import com.nianticspatial.nsdk.NSDKSession
import com.nianticspatial.nsdk.vps2e2e.FeatureManager
import com.nianticspatial.nsdk.vps2e2e.auth.AuthRetryHelper
import com.nianticspatial.nsdk.sites.AssetDeploymentType
import com.nianticspatial.nsdk.sites.AssetType
import com.nianticspatial.nsdk.sites.OrganizationInfo
import com.nianticspatial.nsdk.sites.SitesException
import com.nianticspatial.nsdk.sites.SitesSession
import com.nianticspatial.nsdk.sites.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class SitesManager(
    private val nsdkSession: NSDKSession,
    private val coroutineScope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob()),
) : FeatureManager() {

    companion object {
        private const val TAG = "SitesManager"
    }

    private val sitesSession: SitesSession = nsdkSession.sites.acquire()
    private val retryHelper = AuthRetryHelper(nsdkSession)

    internal var navState by mutableStateOf<SitesNavState>(SitesNavState.Uninitialized)
        private set

    // Retained for back navigation and site sorting
    private var currentUser: UserInfo? = null
    var currentOrganizations: List<OrganizationInfo> = emptyList()
    var currentLocation: LatLng? = null
        private set

    fun loadInitialData() {
        if( navState != SitesNavState.Uninitialized) {
            return
        }

        coroutineScope.launch {
            try {
                navState = SitesNavState.Loading

                val orgsResult = retryHelper.withRetry {
                    sitesSession.requestSelfOrganizationInfo()
                }
                val organizations = orgsResult.organizations
                currentOrganizations = organizations

                val warning = if (organizations.isEmpty()) "No organizations found" else null
                navState = SitesNavState.UserView(null, organizations, warning)

                // If we have organizations, select the first one by default
                if (!organizations.isEmpty())
                    onOrganizationClick(organizations[0], currentLocation)

            } catch (e: CancellationException) {
                throw e
            } catch (e: SitesException) {
                Log.e(TAG, "Sites error: ${e.error}", e)
                navState = SitesNavState.Error("Error: ${e.error}")
            } catch (e: Exception) {
                Log.e(TAG, "Error loading data", e)
                navState = SitesNavState.Error("Error: ${e.message}")
            }
        }
    }

    fun onOrganizationClick(org: OrganizationInfo, location: LatLng?) {
        currentLocation = location
        coroutineScope.launch {
            loadSitesForOrganization(org)
        }
    }

    private suspend fun loadSitesForOrganization(org: OrganizationInfo) {
        Log.e(TAG, "loadSitesForOrganization: ${org.name}")
        try {
            navState = SitesNavState.Loading

            val result = retryHelper.withRetry {
                sitesSession.requestSitesForOrganization(org.id)
            }
            val allSites = result.sites

            if (allSites.isEmpty()) {
                navState = SitesNavState.OrganizationView(org, emptyList(), "No sites found for ${org.name}")
                return
            }

            val sitesWithAssets = coroutineScope {
                allSites.map { site ->
                    async {
                        try {
                            val assetsResult = retryHelper.withRetry {
                                sitesSession.requestAssetsForSite(site.id)
                            }
                            val vpsAsset = assetsResult.assets.firstOrNull { asset ->
                                val vps = asset.vpsData
                                vps != null &&
                                    vps.anchorPayload.isNotBlank() &&
                                    asset.deployment == AssetDeploymentType.PRODUCTION
                            }
                            if (vpsAsset != null) SiteWithVpsAsset(site, vpsAsset) else null
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to load assets for site ${site.name}: ${e.message}")
                            null
                        }
                    }
                }.mapNotNull { it.await() }
            }

            val warning = if (sitesWithAssets.isEmpty())
                "No sites with Production VPS asset found for ${org.name}"
            else null
            navState = SitesNavState.OrganizationView(org, sitesWithAssets, warning)

        } catch (e: CancellationException) {
            throw e
        } catch (e: SitesException) {
            Log.e(TAG, "Sites error: ${e.error}", e)
            val user = currentUser
            navState = if (user != null)
                SitesNavState.UserView(user, currentOrganizations, "Error loading sites: ${e.error}")
            else
                SitesNavState.Error("Error loading sites: ${e.error}")
        } catch (e: Exception) {
            Log.e(TAG, "Error loading sites", e)
            val user = currentUser
            navState = if (user != null)
                SitesNavState.UserView(user, currentOrganizations, "Error: ${e.message}")
            else
                SitesNavState.Error("Error: ${e.message}")
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        coroutineScope.cancel()
        runCatching { sitesSession.close() }
    }
}
