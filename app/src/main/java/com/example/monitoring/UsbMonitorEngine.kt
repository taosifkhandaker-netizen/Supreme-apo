package com.example.monitoring

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.example.data.db.MonitoringEventLogEntity
import com.example.data.db.MonitoringLogDao
import com.example.data.db.UsbAndPowerDao
import com.example.data.db.UsbConnectionHistoryEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.prefs.SettingsRepository
import com.example.domain.MeasurementQuality
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UsbMonitorEngine(
    private val context: Context,
    private val usbAndPowerDao: UsbAndPowerDao,
    private val logDao: MonitoringLogDao,
    private val settingsRepository: SettingsRepository
) {
    private val mutex = Mutex()
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    suspend fun onUsbAttached(device: UsbDevice, timestampMs: Long = System.currentTimeMillis()) = mutex.withLock {
        val settings = settingsRepository.current()
        if (!settings.usbMonitoringEnabled) return@withLock

        val identity = resolveIdentity(device)
        val category = classifyDevice(device)
        val existing = usbAndPowerDao.getDevice(identity.key)

        usbAndPowerDao.upsertDevice(
            UsbDeviceEntity(
                deviceKey = identity.key,
                deviceName = identity.displayName,
                vendorId = device.vendorId,
                productId = device.productId,
                deviceClass = device.deviceClass,
                deviceSubclass = device.deviceSubclass,
                deviceProtocol = device.deviceProtocol,
                categoryName = category,
                hasStableSerial = identity.hasStableSerial,
                identityNote = identity.note,
                totalInsertions = (existing?.totalInsertions ?: 0) + 1,
                totalConnectedMs = existing?.totalConnectedMs ?: 0L,
                lastConnectedAtMs = timestampMs,
                lastDisconnectedAtMs = existing?.lastDisconnectedAtMs,
                isCurrentlyConnected = true
            )
        )

        val open = usbAndPowerDao.getOpenConnectionForDevice(identity.key)
        if (open == null) {
            usbAndPowerDao.insertHistory(
                UsbConnectionHistoryEntity(
                    deviceKey = identity.key,
                    deviceName = identity.displayName,
                    vendorId = device.vendorId,
                    productId = device.productId,
                    categoryName = category,
                    hasStableSerial = identity.hasStableSerial,
                    attachedAtMs = timestampMs,
                    isEstimatedDisconnect = false,
                    measurementQuality = MeasurementQuality.MEASURED.name
                )
            )
        }
    }

    suspend fun onUsbDetached(device: UsbDevice, timestampMs: Long = System.currentTimeMillis()) = mutex.withLock {
        val identity = resolveIdentity(device)
        val open = usbAndPowerDao.getOpenConnectionForDevice(identity.key)
            ?: usbAndPowerDao.getOpenConnections().firstOrNull {
                it.vendorId == device.vendorId && it.productId == device.productId
            }

        if (open != null) {
            val dur = (timestampMs - open.attachedAtMs).coerceAtLeast(0L)
            usbAndPowerDao.updateHistory(
                open.copy(
                    detachedAtMs = timestampMs,
                    durationMs = dur,
                    isEstimatedDisconnect = false,
                    measurementQuality = MeasurementQuality.MEASURED.name
                )
            )
            val dev = usbAndPowerDao.getDevice(open.deviceKey)
            if (dev != null) {
                usbAndPowerDao.upsertDevice(
                    dev.copy(
                        totalConnectedMs = dev.totalConnectedMs + dur,
                        lastDisconnectedAtMs = timestampMs,
                        isCurrentlyConnected = false
                    )
                )
            }
        }
    }

    suspend fun reconcileConnectedDevicesOnStartup() = mutex.withLock {
        val settings = settingsRepository.current()
        if (!settings.usbMonitoringEnabled) return@withLock

        val now = System.currentTimeMillis()
        val liveDevices = runCatching { usbManager?.deviceList?.values?.toList() }.getOrNull().orEmpty()
        val liveKeys = liveDevices.map { resolveIdentity(it).key }.toSet()

        // Mark any previously open connections that are no longer attached as estimated disconnects
        val openConnections = usbAndPowerDao.getOpenConnections()
        for (open in openConnections) {
            if (open.deviceKey !in liveKeys) {
                val dur = (now - open.attachedAtMs).coerceAtLeast(0L)
                usbAndPowerDao.updateHistory(
                    open.copy(
                        detachedAtMs = now,
                        durationMs = dur,
                        isEstimatedDisconnect = true,
                        measurementQuality = MeasurementQuality.RECOVERED.name
                    )
                )
                val dev = usbAndPowerDao.getDevice(open.deviceKey)
                if (dev != null) {
                    usbAndPowerDao.upsertDevice(
                        dev.copy(
                            totalConnectedMs = dev.totalConnectedMs + dur,
                            lastDisconnectedAtMs = now,
                            isCurrentlyConnected = false
                        )
                    )
                }
            }
        }

        // Register any already-connected live devices not yet marked open
        for (device in liveDevices) {
            val id = resolveIdentity(device)
            if (usbAndPowerDao.getOpenConnectionForDevice(id.key) == null) {
                val existing = usbAndPowerDao.getDevice(id.key)
                val category = classifyDevice(device)
                usbAndPowerDao.upsertDevice(
                    UsbDeviceEntity(
                        deviceKey = id.key,
                        deviceName = id.displayName,
                        vendorId = device.vendorId,
                        productId = device.productId,
                        deviceClass = device.deviceClass,
                        deviceSubclass = device.deviceSubclass,
                        deviceProtocol = device.deviceProtocol,
                        categoryName = category,
                        hasStableSerial = id.hasStableSerial,
                        identityNote = id.note,
                        totalInsertions = (existing?.totalInsertions ?: 0) + 1,
                        totalConnectedMs = existing?.totalConnectedMs ?: 0L,
                        lastConnectedAtMs = now,
                        lastDisconnectedAtMs = existing?.lastDisconnectedAtMs,
                        isCurrentlyConnected = true
                    )
                )
                usbAndPowerDao.insertHistory(
                    UsbConnectionHistoryEntity(
                        deviceKey = id.key,
                        deviceName = id.displayName,
                        vendorId = device.vendorId,
                        productId = device.productId,
                        categoryName = category,
                        hasStableSerial = id.hasStableSerial,
                        attachedAtMs = now,
                        measurementQuality = MeasurementQuality.MEASURED.name
                    )
                )
            }
        }
    }

    suspend fun markOrphanedConnectionsAsEstimatedDisconnect() = mutex.withLock {
        val now = System.currentTimeMillis()
        val openConnections = usbAndPowerDao.getOpenConnections()
        for (open in openConnections) {
            val dur = (now - open.attachedAtMs).coerceAtLeast(0L)
            usbAndPowerDao.updateHistory(
                open.copy(
                    detachedAtMs = now,
                    durationMs = dur,
                    isEstimatedDisconnect = true,
                    measurementQuality = MeasurementQuality.RECOVERED.name
                )
            )
            val dev = usbAndPowerDao.getDevice(open.deviceKey)
            if (dev != null) {
                usbAndPowerDao.upsertDevice(
                    dev.copy(
                        totalConnectedMs = dev.totalConnectedMs + dur,
                        lastDisconnectedAtMs = now,
                        isCurrentlyConnected = false
                    )
                )
            }
        }
        if (openConnections.isNotEmpty()) {
            logDao.insert(
                MonitoringEventLogEntity(
                    timestampMs = now,
                    subsystem = "USB",
                    eventType = "ESTIMATED_DISCONNECT",
                    details = "Marked ${openConnections.size} interrupted USB connection(s) as estimated disconnect",
                    status = "RECOVERED"
                )
            )
        }
    }

    suspend fun exportUsbAndChargingCsv(outputStream: OutputStream) {
        val usbHistory = usbAndPowerDao.getAllHistory()
        val powerEvents = usbAndPowerDao.getAllPowerEvents()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

        outputStream.bufferedWriter().use { writer ->
            writer.appendLine("RecordType,IdentifierOrSource,DeviceName,VendorID,ProductID,Category,StableSerial,StartTime,EndTime,DurationSeconds,InitialPct,FinalPct,EstimatedDisconnect,Quality")
            for (u in usbHistory) {
                val startStr = fmt.format(Date(u.attachedAtMs))
                val endStr = u.detachedAtMs?.let { fmt.format(Date(it)) } ?: "Connected"
                val durSec = (u.durationMs / 1000L)
                writer.appendLine(
                    listOf(
                        "USB_PERIPHERAL",
                        escapeCsv(u.deviceKey),
                        escapeCsv(u.deviceName),
                        "0x%04X".format(u.vendorId),
                        "0x%04X".format(u.productId),
                        escapeCsv(u.categoryName),
                        u.hasStableSerial.toString(),
                        startStr,
                        endStr,
                        durSec.toString(),
                        "",
                        "",
                        u.isEstimatedDisconnect.toString(),
                        u.measurementQuality
                    ).joinToString(",")
                )
            }
            for (p in powerEvents) {
                val startStr = fmt.format(Date(p.startTimeMs))
                val endStr = p.endTimeMs?.let { fmt.format(Date(it)) } ?: "Active"
                val durSec = (p.durationMs / 1000L)
                writer.appendLine(
                    listOf(
                        "EXTERNAL_POWER",
                        escapeCsv(p.powerSource),
                        escapeCsv("External Power (${p.powerSource})"),
                        "",
                        "",
                        "Power Source",
                        "",
                        startStr,
                        endStr,
                        durSec.toString(),
                        p.initialPct.toString(),
                        p.finalPct?.toString() ?: "",
                        "false",
                        "MEASURED"
                    ).joinToString(",")
                )
            }
        }
    }

    private fun escapeCsv(value: String): String {
        val clean = value.replace("\"", "\"\"")
        return "\"$clean\""
    }

    private data class UsbIdentity(
        val key: String,
        val displayName: String,
        val hasStableSerial: Boolean,
        val note: String
    )

    private fun resolveIdentity(device: UsbDevice): UsbIdentity {
        val productName = runCatching { device.productName }.getOrNull()?.takeIf { it.isNotBlank() }
        val mfgName = runCatching { device.manufacturerName }.getOrNull()?.takeIf { it.isNotBlank() }
        val display = listOfNotNull(mfgName, productName).joinToString(" ").ifBlank {
            "USB %04X:%04X".format(device.vendorId, device.productId)
        }

        val serial = runCatching {
            if (usbManager?.hasPermission(device) == true) device.serialNumber else null
        }.getOrNull()?.takeIf { it.isNotBlank() }

        return if (serial != null) {
            UsbIdentity(
                key = "SN:${device.vendorId}:${device.productId}:$serial",
                displayName = display,
                hasStableSerial = true,
                note = "Identified via USB serial fingerprint"
            )
        } else {
            UsbIdentity(
                key = "PATH:${device.vendorId}:${device.productId}:${device.deviceName}",
                displayName = display,
                hasStableSerial = false,
                note = "No accessible serial; identity relies on VID/PID & bus path and may change on re-enumeration"
            )
        }
    }

    fun classifyDevice(device: UsbDevice): String {
        val cls = if (device.deviceClass == UsbConstants.USB_CLASS_PER_INTERFACE && device.interfaceCount > 0) {
            device.getInterface(0).interfaceClass
        } else {
            device.deviceClass
        }
        return when (cls) {
            UsbConstants.USB_CLASS_AUDIO -> "USB Audio Device"
            UsbConstants.USB_CLASS_COMM -> "Communication / CDC Device"
            UsbConstants.USB_CLASS_HID -> {
                val sub = if (device.interfaceCount > 0) device.getInterface(0).interfaceSubclass else 0
                val proto = if (device.interfaceCount > 0) device.getInterface(0).interfaceProtocol else 0
                when {
                    sub == 1 && proto == 1 -> "Keyboard (HID)"
                    sub == 1 && proto == 2 -> "Mouse (HID)"
                    else -> "Human Interface Device (HID)"
                }
            }
            UsbConstants.USB_CLASS_STILL_IMAGE -> "Imaging / Camera Device"
            UsbConstants.USB_CLASS_PRINTER -> "Printer"
            UsbConstants.USB_CLASS_MASS_STORAGE -> "USB Mass Storage"
            UsbConstants.USB_CLASS_HUB -> "USB Hub"
            UsbConstants.USB_CLASS_CDC_DATA -> "CDC Data Device"
            UsbConstants.USB_CLASS_CSCID -> "Smart-Card Device"
            UsbConstants.USB_CLASS_VIDEO -> "USB Video Device"
            UsbConstants.USB_CLASS_VENDOR_SPEC -> "Vendor-Specific USB Device"
            else -> "Generic / Unclassified USB Device"
        }
    }
}
