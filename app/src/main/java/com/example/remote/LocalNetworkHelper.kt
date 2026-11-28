package com.example.remote

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object LocalNetworkHelper {

    /**
     * Returns local non-loopback IPv4 addresses sorted so Mobile Hotspot / Wi-Fi
     * addresses (ap*, swlan*, wlan*) always appear first.
     */
    fun getLocalIpv4Addresses(): List<String> {
        val prioritized = mutableListOf<Pair<Int, String>>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val isUp = runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
                if (!isUp) continue
                val name = iface.name.orEmpty().lowercase()
                // Skip cellular data / VPN tunnels where local peer connections won't reach
                if (name.startsWith("rmnet") || name.startsWith("ccmni") ||
                    name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("dummy")
                ) {
                    continue
                }
                val priority = when {
                    name.startsWith("ap") || name.startsWith("swlan") || name.contains("softap") -> 0
                    name.startsWith("wlan") -> 1
                    name.startsWith("eth") || name.startsWith("rndis") || name.startsWith("usb") -> 2
                    else -> 3
                }
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank()) {
                            prioritized.add(priority to host)
                        }
                    }
                }
            }
        }
        return prioritized
            .sortedBy { it.first }
            .map { it.second }
            .distinct()
    }

    /**
     * Computes broadcast targets (subnet broadcasts + 255.255.255.255) for UDP discovery
     * so Admin beacons reach peers on both Wi-Fi routers and Android Mobile Hotspots.
     */
    fun getBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                val isUp = runCatching { iface.isUp && !iface.isLoopback }.getOrDefault(false)
                if (!isUp) continue
                for (ifaceAddr in iface.interfaceAddresses) {
                    val broadcast = ifaceAddr.broadcast
                    if (broadcast is Inet4Address && !broadcast.isLoopbackAddress) {
                        result.add(broadcast)
                    }
                }
            }
        }
        runCatching {
            result.add(InetAddress.getByName("255.255.255.255"))
        }
        return result.toList()
    }

    /**
     * Suggests the likely Admin Hotspot host IP (e.g. x.y.z.1) based on the Receiver's
     * current Wi-Fi/Hotspot IPv4 address.
     */
    fun suggestHotspotHostIp(): String {
        val ips = getLocalIpv4Addresses()
        for (ip in ips) {
            val parts = ip.split(".")
            if (parts.size == 4 && parts[3] != "1") {
                return "${parts[0]}.${parts[1]}.${parts[2]}.1"
            }
        }
        return "192.168.43.1"
    }

    fun getBluetoothAdapter(context: Context): BluetoothAdapter? {
        return runCatching {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            manager?.adapter
        }.getOrNull()
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            true
        }
    }

    fun isBluetoothEnabled(context: Context): Boolean {
        return runCatching {
            getBluetoothAdapter(context)?.isEnabled == true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun getPairedBluetoothDevices(context: Context): List<PairedBluetoothDevice> {
        if (!hasBluetoothConnectPermission(context)) return emptyList()
        val adapter = getBluetoothAdapter(context) ?: return emptyList()
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return emptyList()
        return runCatching {
            adapter.bondedDevices
                .orEmpty()
                .map { device ->
                    PairedBluetoothDevice(
                        name = device.name?.takeIf { it.isNotBlank() } ?: device.address ?: "Bluetooth Device",
                        address = device.address.orEmpty()
                    )
                }
                .filter { it.address.isNotBlank() }
                .sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    fun openBluetoothSettings(context: Context) {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun openWifiOrHotspotSettings(context: Context) {
        val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(intent) }.isSuccess
        if (!launched) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
}
