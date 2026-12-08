package app.aether.output

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * What Android says is listening right now: AirPods by their own name (so a pair that says it is
 * AirPods, real or not, is shown as one), another wireless output, or a cable. The battery is the
 * AirPods' own, read from Apple's BLE status broadcast: Android has no public API for it, and the
 * advertisement is the only place a pair on Android says how much is left. Absent means Android (or
 * a pair that doesn't broadcast) didn't say; nothing is guessed.
 */
data class ListeningDevice(
    val kind: Kind,
    val name: String,
    val battery: Int? = null,
    val caseBattery: Int? = null,
) {
    enum class Kind { AirPods, Bluetooth, Wired }

    val isAirPods: Boolean get() = kind == Kind.AirPods
}

/** The AirPods' own reading, in whole percent (Apple's advertisement gives it in tenths). */
data class PodsBattery(val buds: Int?, val case: Int?)

object ListeningDevices {

    private const val APPLE = 0x004C
    private const val PROXIMITY_PAIRING = 0x07
    private const val PAIRING_PREFIX = 0x01
    private const val READING_MS = 5_000L

    /*
     * The model codes Apple's proximity pairing messages use for AirPods. A frame carrying one of
     * these is AirPods even when its advertised name is missing; a clone that copies a pair's name
     * is matched by the name instead, whatever code it puts in the frame.
     */
    private val AirPodsModels = setOf(
        0x0220, // AirPods (1st)
        0x0F20, // AirPods (2nd)
        0x1320, // AirPods (3rd)
        0x1920, // AirPods (4th)
        0x1B20, // AirPods (4th, ANC)
        0x3620, // AirPods (5th)
        0x3020, // AirPods (5th, wireless case)
        0x0E20, // AirPods Pro
        0x1420, // AirPods Pro (2nd)
        0x2420, // AirPods Pro (2nd, USB-C)
        0x2720, // AirPods Pro (3rd)
        0x0A20, // AirPods Max
        0x2D20, // AirPods Max (2nd)
        0x1F20, // AirPods Max (USB-C)
    )

    /** Models that report one charge, for the pair, rather than one for each pod. */
    private val SingleBatteryModels = setOf(
        0x0A20, // AirPods Max
        0x2D20, // AirPods Max (2nd)
        0x1F20, // AirPods Max (USB-C)
    )

    /**
     * The pair Android is sending the music to, if it is a pair at all. A Bluetooth output wins over
     * a cable when both are plugged in, and AirPods over another wireless pair; a speaker or a TV
     * isn't a pair of earphones and is left alone.
     */
    fun attached(context: Context): ListeningDevice? {
        val manager = context.getSystemService(AudioManager::class.java) ?: return null
        val found = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { info ->
            if (!info.isSink) return@mapNotNull null
            val kind = when (info.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                -> ListeningDevice.Kind.Bluetooth

                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                -> ListeningDevice.Kind.Wired

                else -> return@mapNotNull null
            }
            // Android's audio stack fills in the phone's own model when it has no name for a port;
            // that isn't the earphones' name, so it's treated as none.
            val product = info.productName?.toString()?.trim().orEmpty().takeIf { it != Build.MODEL }.orEmpty()
            // A port can arrive without the pair's name (or with a generic one) when AETHER hasn't
            // been allowed Nearby devices; the bonded device still has it, and its address matches.
            val name = if (kind == ListeningDevice.Kind.Bluetooth && (product.isBlank() || generic(product))) {
                bondedName(context, info).ifBlank { product }
            } else {
                product
            }
            val airPods = kind == ListeningDevice.Kind.Bluetooth && isAirPods(name)
            ListeningDevice(
                kind = if (airPods) ListeningDevice.Kind.AirPods else kind,
                name = nameFor(if (airPods) ListeningDevice.Kind.AirPods else kind, name),
            )
        }
        val device = found.firstOrNull { it.isAirPods }
            ?: found.firstOrNull { it.kind == ListeningDevice.Kind.Bluetooth }
            ?: found.firstOrNull()
            ?: return null
        if (!device.isAirPods) return device
        return device.copy(battery = knownBattery(context, device.name))
    }

    /** Whether Apple's own advertisement may be read: Android asks Nearby devices for it 12 and later. */
    fun canReadBattery(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasScanPermission(context)

    /**
     * Listens for [READING_MS] for the pair's own status broadcast and returns what it left. A
     * scan starts only with the listener's leave (the card offers it), and stops the moment a
     * reading arrives or the time is up.
     */
    @SuppressLint("MissingPermission")
    suspend fun readBattery(context: Context, name: String, timeoutMs: Long = READING_MS): PodsBattery? =
        withContext(Dispatchers.Default) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !hasScanPermission(context)) return@withContext null
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@withContext null
            if (runCatching { adapter.isEnabled }.getOrDefault(false).not()) return@withContext null
            val scanner = runCatching { adapter.bluetoothLeScanner }.getOrNull() ?: return@withContext null
            var callback: ScanCallback? = null
            try {
                withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<PodsBattery?> { answer ->
                        val scan = object : ScanCallback() {
                            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                                val reading = result?.let { batteryFrom(it, name) } ?: return
                                if (answer.isActive) answer.resume(reading)
                            }

                            override fun onScanFailed(errorCode: Int) {
                                if (answer.isActive) answer.resume(null)
                            }
                        }
                        callback = scan
                        runCatching { scanner.startScan(scan) }.onFailure {
                            if (answer.isActive) answer.resume(null)
                        }
                        answer.invokeOnCancellation { runCatching { scanner.stopScan(scan) } }
                    }
                }
            } finally {
                callback?.let { runCatching { scanner.stopScan(it) } }
            }
        }

    private fun hasScanPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

    private fun hasConnectPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun isAirPods(name: String): Boolean {
        val letters = name.lowercase(Locale.ROOT).filter(Char::isLetter)
        return letters.contains("airpods")
    }

    private fun nameFor(kind: ListeningDevice.Kind, product: String): String = when (kind) {
        ListeningDevice.Kind.AirPods -> product.takeIf { it.isNotBlank() } ?: "AirPods"
        ListeningDevice.Kind.Wired -> "Wired earphones"
        ListeningDevice.Kind.Bluetooth -> product.takeIf { it.isNotBlank() && !generic(product) } ?: "Bluetooth earphones"
    }

    private fun generic(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT).filter(Char::isLetter)
        return n == "bluetoothdevice" || n == "bluetooth" || n == "headset" || n == "headphones" ||
            n == "wirelessheadset" || n == "wirelessearphones" || n == "audio"
    }

    /**
     * The name of the bonded device at the output port's address, when Android lets it be read. The
     * audio port can lose the pair's name on 12 and later; the bonded device keeps it.
     */
    @SuppressLint("MissingPermission")
    private fun bondedName(context: Context, info: AudioDeviceInfo): String {
        if (!hasConnectPermission(context)) return ""
        val address = runCatching { info.address }.getOrNull()?.takeIf { it.length == 17 } ?: return ""
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return ""
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return ""
        return device.nameOrAlias().orEmpty()
    }

    /**
     * Android's own answer, where a phone's stack keeps one: the battery a headset reported over
     * HFP. It is best-effort and often absent for AirPods, which is why the BLE reading exists.
     */
    @SuppressLint("MissingPermission")
    private fun knownBattery(context: Context, name: String): Int? {
        if (!hasConnectPermission(context)) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        val paired = runCatching { adapter.bondedDevices }.getOrNull() ?: return null
        val device = paired.firstOrNull { same(it.nameOrAlias(), name) } ?: return null
        return runCatching {
            val level = BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as? Int
            level?.takeIf { it in 0..100 }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.nameOrAlias(): String? =
        runCatching { name }.getOrNull() ?: runCatching { alias }.getOrNull()

    private fun same(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val one = a.lowercase(Locale.ROOT).trim()
        val two = b.lowercase(Locale.ROOT).trim()
        return one == two || (one.length >= 4 && two.length >= 4 && (one.contains(two) || two.contains(one)))
    }

    /**
     * Apple's proximity pairing message: type 7, a 25-byte payload beginning with 1, then the model
     * and the two nibbles that are each pod's charge in tenths (15 says it isn't known), with the
     * case's in the lower nibble of the next byte. A pair broadcasts this while it is playing.
     */
    @SuppressLint("MissingPermission")
    private fun batteryFrom(result: ScanResult, expectedName: String): PodsBattery? {
        val data = result.scanRecord?.manufacturerSpecificData?.get(APPLE) ?: return null
        var at = 0
        while (at + 2 <= data.size) {
            val type = data[at].toInt() and 0xFF
            val length = data[at + 1].toInt() and 0xFF
            val start = at + 2
            val end = (start + length).coerceAtMost(data.size)
            if (end - start >= 9 && type == PROXIMITY_PAIRING && (data[start].toInt() and 0xFF) == PAIRING_PREFIX) {
                val model = ((data[start + 1].toInt() and 0xFF) shl 8) or (data[start + 2].toInt() and 0xFF)
                val status = data[start + 3].toInt() and 0xFF
                val pods = data[start + 4].toInt() and 0xFF
                val flags = data[start + 5].toInt() and 0xFF
                val single = model in SingleBatteryModels
                val advertised = result.scanRecord?.deviceName
                    ?: runCatching { result.device.name }.getOrNull()
                val ours = advertised != null && same(advertised, expectedName)
                if (ours || model in AirPodsModels) {
                    val buds = if (single) {
                        tenths(pods and 0x0F)
                    } else {
                        val left = if (status and 0x20 != 0) pods and 0x0F else pods shr 4
                        val right = if (status and 0x20 != 0) pods shr 4 else pods and 0x0F
                        listOfNotNull(tenths(left), tenths(right)).minOrNull()
                    }
                    // A pair of Max has no case: the lower nibble isn't one on a single-charge frame.
                    val case = if (single) null else tenths(flags and 0x0F)
                    if (buds != null || case != null) return PodsBattery(buds, case)
                }
            }
            at = end
        }
        return null
    }

    /** Apple's tenths to percent: 0..10, where 15 means "not known". */
    private fun tenths(value: Int): Int? = when {
        value == 15 -> null
        value > 10 -> 100
        value >= 0 -> value * 10
        else -> null
    }
}
