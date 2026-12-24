package com.example.network

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.example.core.AppConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

data class HotspotInfo(
    val isActive: Boolean = false,
    val ssid: String = "",
    val password: String = "",
    val localIp: String = "0.0.0.0",
    val port: Int = AppConstants.DEFAULT_SERVER_PORT,
    val statusMessage: String = "",
    val requiresManualSetup: Boolean = false,
)

data class DiscoveredHub(
    val name: String,
    val host: String,
    val port: Int,
)

class LocalNetworkManager(private val context: Context) {

    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var hotspotReservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val _hotspotInfo = MutableStateFlow(
        HotspotInfo(
            localIp = resolveLocalIpAddress(),
            statusMessage = "جاهز لإنشاء نقطة اتصال محلية",
        ),
    )
    val hotspotInfo: StateFlow<HotspotInfo> = _hotspotInfo.asStateFlow()

    private val _discoveredHubs = MutableStateFlow<List<DiscoveredHub>>(emptyList())
    val discoveredHubs: StateFlow<List<DiscoveredHub>> = _discoveredHubs.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startLocalHotspot(serverPort: Int) {
        refreshLocalIp(serverPort)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            _hotspotInfo.value = _hotspotInfo.value.copy(
                isActive = false,
                port = serverPort,
                requiresManualSetup = true,
                statusMessage = "يتطلب هذا الإصدار تشغيل نقطة الاتصال يدوياً أو استخدام نفس شبكة الواي فاي",
            )
            return
        }

        val wm = wifiManager
        if (wm == null) {
            _hotspotInfo.value = _hotspotInfo.value.copy(
                isActive = false,
                port = serverPort,
                requiresManualSetup = true,
                statusMessage = "خدمة الواي فاي غير متاحة على هذا الجهاز",
            )
            return
        }

        // If already active, just refresh IP & return
        if (hotspotReservation != null) {
            refreshLocalIp(serverPort)
            return
        }

        try {
            wm.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                        super.onStarted(reservation)
                        hotspotReservation = reservation
                        val (ssid, pass) = extractCredentials(reservation)
                        val ip = resolveLocalIpAddress()
                        _hotspotInfo.value = HotspotInfo(
                            isActive = true,
                            ssid = ssid,
                            password = pass,
                            localIp = ip,
                            port = serverPort,
                            statusMessage = "نقطة الاتصال المحلية نشطة وجاهزة لاستقبال الكاميرات",
                            requiresManualSetup = false,
                        )
                        // Re-check IP briefly after interface settles
                        mainHandler.postDelayed({ refreshLocalIp(serverPort) }, 1200L)
                    }

                    override fun onStopped() {
                        super.onStopped()
                        hotspotReservation = null
                        _hotspotInfo.value = _hotspotInfo.value.copy(
                            isActive = false,
                            statusMessage = "تم إيقاف نقطة الاتصال المحلية",
                            requiresManualSetup = true,
                        )
                    }

                    override fun onFailed(reason: Int) {
                        super.onFailed(reason)
                        val reasonText = when (reason) {
                            ERROR_NO_CHANNEL -> "لا توجد قناة واي فاي متاحة حالياً"
                            ERROR_GENERIC -> "تعذر تشغيل نقطة الاتصال تلقائياً"
                            ERROR_INCOMPATIBLE_MODE -> "يرجى إيقاف الواي فاي أو نقطة الاتصال الحالية ثم المحاولة"
                            ERROR_TETHERING_DISALLOWED -> "النظام يقيد تشغيل نقطة الاتصال التلقائية"
                            else -> "تعذر التفعيل التلقائي لنقطة الاتصال"
                        }
                        val ip = resolveLocalIpAddress()
                        _hotspotInfo.value = HotspotInfo(
                            isActive = false,
                            ssid = currentWifiSsidSafe(),
                            password = "",
                            localIp = ip,
                            port = serverPort,
                            statusMessage = "$reasonText — يمكنك الاتصال بنفس شبكة الواي فاي",
                            requiresManualSetup = true,
                        )
                    }
                },
                mainHandler,
            )
        } catch (se: SecurityException) {
            Log.w(TAG, "Missing permission for startLocalOnlyHotspot", se)
            _hotspotInfo.value = HotspotInfo(
                isActive = false,
                ssid = currentWifiSsidSafe(),
                password = "",
                localIp = resolveLocalIpAddress(),
                port = serverPort,
                statusMessage = "يرجى منح صلاحية الأجهزة القريبة/الموقع لتفعيل نقطة الاتصال تلقائياً",
                requiresManualSetup = true,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start local-only hotspot", e)
            _hotspotInfo.value = HotspotInfo(
                isActive = false,
                ssid = currentWifiSsidSafe(),
                password = "",
                localIp = resolveLocalIpAddress(),
                port = serverPort,
                statusMessage = "يمكنك استخدام شبكة الواي فاي المحلية أو تشغيل نقطة الاتصال يدوياً",
                requiresManualSetup = true,
            )
        }
    }

    fun stopLocalHotspot() {
        runCatching {
            hotspotReservation?.close()
        }
        hotspotReservation = null
        _hotspotInfo.value = _hotspotInfo.value.copy(
            isActive = false,
            statusMessage = "نقطة الاتصال متوقفة",
        )
    }

    fun refreshLocalIp(port: Int = _hotspotInfo.value.port) {
        val ip = resolveLocalIpAddress()
        val current = _hotspotInfo.value
        val fallbackSsid = if (current.ssid.isBlank()) currentWifiSsidSafe() else current.ssid
        _hotspotInfo.value = current.copy(
            localIp = ip,
            port = port,
            ssid = fallbackSsid,
        )
    }

    @Suppress("DEPRECATION")
    private fun extractCredentials(reservation: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cfg = reservation.softApConfiguration
                val ssid = cfg.ssid ?: "LocalMonitor"
                val pass = cfg.passphrase ?: ""
                ssid to pass
            } else {
                val cfg = reservation.wifiConfiguration
                val ssid = cfg?.SSID ?: "LocalMonitor"
                val pass = cfg?.preSharedKey ?: ""
                ssid to pass
            }
        } catch (e: Exception) {
            "LocalMonitor" to ""
        }
    }

    @Suppress("DEPRECATION")
    private fun currentWifiSsidSafe(): String {
        return runCatching {
            val info = wifiManager?.connectionInfo
            val raw = info?.ssid?.trim('"').orEmpty()
            if (raw.equals("<unknown ssid>", ignoreCase = true)) "" else raw
        }.getOrDefault("")
    }

    fun resolveLocalIpAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val priority = when {
                    name.startsWith("ap") || name.startsWith("softap") || name.startsWith("swlan") -> 1
                    name.startsWith("wlan") -> 2
                    name.startsWith("eth") -> 3
                    name.startsWith("p2p") -> 4
                    else -> 5
                }
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        candidates.add(priority to host)
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second ?: "192.168.43.1"
        }.getOrDefault("192.168.43.1")
    }

    fun registerNsdService(port: Int) {
        unregisterNsdService()
        val mgr = nsdManager ?: return
        runCatching {
            val serviceInfo = NsdServiceInfo().apply {
                serviceName = AppConstants.NSD_SERVICE_NAME
                serviceType = AppConstants.NSD_SERVICE_TYPE
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {
                    Log.d(TAG, "NSD registered: ${info.serviceName}")
                }
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "NSD register failed: $errorCode")
                }
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            }
            registrationListener = listener
            mgr.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { Log.w(TAG, "NSD registration skipped", it) }
    }

    fun unregisterNsdService() {
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { nsdManager?.unregisterService(listener) }
    }

    fun startNsdDiscovery() {
        stopNsdDiscovery()
        val mgr = nsdManager ?: return
        _discoveredHubs.value = emptyList()
        runCatching {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {
                    _isDiscovering.value = true
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (serviceInfo.serviceType?.contains("_localcam") == true) {
                        resolveDiscoveredService(serviceInfo)
                    }
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    _discoveredHubs.value = _discoveredHubs.value.filterNot { it.name == serviceInfo.serviceName }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    _isDiscovering.value = false
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    _isDiscovering.value = false
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    _isDiscovering.value = false
                }
            }
            discoveryListener = listener
            mgr.discoverServices(AppConstants.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isDiscovering.value = false
            Log.w(TAG, "NSD discovery failed", it)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveDiscoveredService(serviceInfo: NsdServiceInfo) {
        val mgr = nsdManager ?: return
        runCatching {
            mgr.resolveService(
                serviceInfo,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        val port = info.port
                        val hub = DiscoveredHub(info.serviceName ?: "شاشة مراقبة", host, port)
                        val existing = _discoveredHubs.value
                        if (existing.none { it.host == hub.host && it.port == hub.port }) {
                            _discoveredHubs.value = existing + hub
                        }
                    }
                },
            )
        }
    }

    fun stopNsdDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        _isDiscovering.value = false
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
    }

    fun openWifiSettingsIntent(): Intent {
        return Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun openHotspotSettingsIntent(): Intent {
        return Intent("android.settings.TETHER_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }.let { intent ->
            if (intent.resolveActivity(context.packageManager) != null) {
                intent
            } else {
                Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    companion object {
        private const val TAG = "LocalNetworkManager"
    }
}
