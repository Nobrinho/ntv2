package com.ntv2.app.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

data class NetworkState(
    /** Há uma rede ativa (Wi‑Fi, cabo, dados móveis). */
    val connected: Boolean = true,
    /** O Android confirmou que essa rede chega à internet (false: Wi‑Fi ligado, roteador sem internet). */
    val validated: Boolean = true,
    val mobileData: Boolean = false
)

/** Rede padrão do aparelho em tempo real. Sem acesso ao serviço, assume conectado (nenhum aviso falso). */
class NetworkMonitor(context: Context) {
    private val cm = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val _state = MutableStateFlow(NetworkState())
    val state: StateFlow<NetworkState> = _state.asStateFlow()

    init {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                // Android 6 escuta todas as redes: só a ativa interessa.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) _state.value = caps.toState() else refresh()
            }

            override fun onLost(network: Network) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) _state.value = OFFLINE else refresh()
            }
        }
        runCatching {
            refresh()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm?.registerDefaultNetworkCallback(callback)
            } else {
                cm?.registerNetworkCallback(
                    NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                    callback
                )
            }
        }.onFailure { Log.w("NtvNetwork", "sem monitor de rede", it) }
    }

    private fun refresh() {
        val manager = cm ?: return
        _state.value = manager.getNetworkCapabilities(manager.activeNetwork)?.toState() ?: OFFLINE
    }

    private fun NetworkCapabilities.toState() = NetworkState(
        connected = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        mobileData = hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    )

    private companion object {
        val OFFLINE = NetworkState(connected = false, validated = false)
    }
}

/** Aviso de dados móveis antes de baixar vídeo; o aceite vale até fechar o app. */
class MobileDataGate(private val network: StateFlow<NetworkState>) {
    private val accepted = MutableStateFlow(false)

    val shouldWarn: Boolean get() = network.value.mobileData && !accepted.value

    val warnings: Flow<Boolean> =
        combine(network, accepted) { net, ok -> net.mobileData && !ok }.distinctUntilChanged()

    fun accept() { accepted.value = true }
}

enum class ConnectionNotice { Offline, Restored }

/**
 * Faixa de conexão: "sem internet" só depois de [OFFLINE_DELAY_MS] (trocas rápidas de rede não piscam) e
 * "restabelecida" por [RESTORED_MS] só se a queda foi mostrada. Rede não validada pelo Android só conta como
 * queda se o Telegram também caiu: há redes que bloqueiam o teste do Google e funcionam.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun connectionNotices(network: Flow<NetworkState>, telegramReady: Flow<Boolean>): Flow<ConnectionNotice?> {
    var shown = false
    return combine(network, telegramReady) { net, telegram -> !net.connected || (!net.validated && !telegram) }
        .distinctUntilChanged()
        .transformLatest { offline ->
            if (offline) {
                delay(OFFLINE_DELAY_MS)
                shown = true
                emit(ConnectionNotice.Offline)
            } else {
                if (shown) {
                    shown = false
                    emit(ConnectionNotice.Restored)
                    delay(RESTORED_MS)
                }
                emit(null)
            }
        }
}

internal const val OFFLINE_DELAY_MS = 3_000L
internal const val RESTORED_MS = 3_000L
