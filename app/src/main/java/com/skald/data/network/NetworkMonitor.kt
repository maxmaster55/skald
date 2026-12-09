/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.skald.domain.network.NetworkStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Connectivity as a cold flow of [NetworkStatus], driven by the default-network
 * callback rather than polling. Emits the current status first, then every change.
 */
@Singleton
class NetworkMonitor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val status: Flow<NetworkStatus> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager == null) {
            // No connectivity service (some test environments): assume online so
            // nothing is hidden behind an offline notice that can never clear.
            trySend(NetworkStatus.Online)
            awaitClose {}
            return@callbackFlow
        }

        fun NetworkCapabilities?.toStatus(): NetworkStatus =
            if (this != null &&
                hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            ) NetworkStatus.Online else NetworkStatus.Offline

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.toStatus())
            }

            override fun onLost(network: Network) {
                trySend(NetworkStatus.Offline)
            }

            override fun onUnavailable() {
                trySend(NetworkStatus.Offline)
            }
        }

        trySend(manager.getNetworkCapabilities(manager.activeNetwork).toStatus())
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()
}
