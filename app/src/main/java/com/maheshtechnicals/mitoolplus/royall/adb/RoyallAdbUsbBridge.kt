package com.maheshtechnicals.mitoolplus.royall.adb

import android.content.Context
import com.maheshtechnicals.mitoolplus.universal.fastboot.AdbUsbDevice
import com.maheshtechnicals.mitoolplus.usb.UsbHub
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Royall adapter over the app's existing, process-wide USB ADB owner.
 * UsbHub remains responsible for device discovery, permissions, authentication and USB lifetime.
 */
object RoyallAdbUsbBridge {
    private val activeCancellations = ConcurrentHashMap.newKeySet<AtomicBoolean>()

    fun cancelCurrentCommand() {
        activeCancellations.forEach { it.set(true) }
    }

    private fun beginOperation(): AtomicBoolean =
        AtomicBoolean(false).also(activeCancellations::add)

    private fun endOperation(cancellation: AtomicBoolean) {
        activeCancellations.remove(cancellation)
    }

    fun start(context: Context) {
        UsbHub.start(context.applicationContext)
    }

    val deviceFlow: StateFlow<AdbUsbDevice?>
        get() = UsbHub.adbDeviceFlow

    val awaitingAuthorizationFlow: StateFlow<Boolean>
        get() = UsbHub.adbAwaitingAuthFlow

    val modeFlow
        get() = UsbHub.modeFlow

    fun scan() {
        UsbHub.usbManager.scanForConnectedDevices(userTriggered = true)
    }

    suspend fun executeShell(command: String, timeoutMs: Long = 120000L): String {
        val cancellation = beginOperation()
        try {
            val device = requireConnectedDevice()
            val result = UsbHub.runExclusive("Royall ADB over USB") {
                if (!device.isConnected) throw IOException("The USB ADB device has disconnected.")
                device.executeCommand(command, timeoutMs) { cancellation.get() }
            }.getOrElse { throw IOException(it.message ?: "USB ADB command failed.", it) }

            if (!result.first) throw IOException(result.second.ifBlank { "USB ADB command failed." })
            return result.second
        } finally {
            endOperation(cancellation)
        }
    }

    suspend fun pullFile(remotePath: String, sink: OutputStream): Long {
        val cancellation = beginOperation()
        try {
            val device = requireConnectedDevice()
            return UsbHub.runExclusive("Royall ADB USB file download") {
                device.pullFile(remotePath, sink, isCancelled = { cancellation.get() })
            }.getOrElse { throw IOException(it.message ?: "USB ADB file download failed.", it) }
        } finally {
            endOperation(cancellation)
        }
    }

    suspend fun pushFile(source: InputStream, remotePath: String): Long {
        val cancellation = beginOperation()
        try {
            val device = requireConnectedDevice()
            return UsbHub.runExclusive("Royall ADB USB file upload") {
                device.pushFile(source, remotePath, isCancelled = { cancellation.get() })
            }.getOrElse { throw IOException(it.message ?: "USB ADB file upload failed.", it) }
        } finally {
            endOperation(cancellation)
        }
    }

    private fun requireConnectedDevice(): AdbUsbDevice {
        val device = deviceFlow.value
            ?: throw IOException("No ADB device is connected over USB OTG.")
        if (!device.isConnected) throw IOException("The USB ADB device has disconnected.")
        return device
    }
}
