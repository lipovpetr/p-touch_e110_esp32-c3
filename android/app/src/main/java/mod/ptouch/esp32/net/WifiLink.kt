package mod.ptouch.esp32.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Joins the label maker's access point and keeps the whole app bound to it.
 *
 * - First looks for an existing Wi-Fi network that already reaches the ESP32
 *   (the user may have joined it by hand) - no dialog needed then.
 * - Otherwise asks Android for the network with a WifiNetworkSpecifier. Android shows
 *   a one-tap "connect to device" dialog; mobile data stays available for other apps.
 * - The process is bound to that network, so every request goes to the ESP32 even
 *   though the access point has no internet.
 * - The request stays registered while the app runs, which keeps Android from
 *   dropping the connection; on loss it is requested again.
 */
class WifiLink(context: Context) {

    sealed interface State {
        data object Idle : State
        data object Searching : State
        data object WaitingForUser : State
        data class Connected(val network: Network) : State
        data class Failed(val reason: String) : State
    }

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    @Volatile var network: Network? = null
        private set
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** Wi-Fi networks Android currently has - used to find a manual connection. */
    @Suppress("DEPRECATION")
    fun wifiNetworks(): List<Network> = cm.allNetworks.filter {
        cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    /** Use a network that was found to reach the ESP32 without asking. */
    fun adopt(n: Network) {
        network = n
        cm.bindProcessToNetwork(n)
        _state.value = State.Connected(n)
    }

    fun request() {
        release()
        _state.value = State.WaitingForUser
        val spec = WifiNetworkSpecifier.Builder()
            .setSsid(Esp.SSID)
            .setWpa2Passphrase(Esp.PASS)
            .build()
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                network = n
                cm.bindProcessToNetwork(n)
                _state.value = State.Connected(n)
            }

            override fun onLost(n: Network) {
                if (n == network) {
                    network = null
                    cm.bindProcessToNetwork(null)
                    _state.value = State.Failed("connection lost")
                }
            }

            override fun onUnavailable() {
                network = null
                _state.value = State.Failed("label maker not found or not approved")
            }
        }
        callback = cb
        try {
            cm.requestNetwork(req, cb, 30_000)
        } catch (e: Exception) {
            callback = null
            _state.value = State.Failed(e.message ?: "request failed")
        }
    }

    fun searching() { _state.value = State.Searching }

    fun release() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        network = null
        cm.bindProcessToNetwork(null)
    }
}
