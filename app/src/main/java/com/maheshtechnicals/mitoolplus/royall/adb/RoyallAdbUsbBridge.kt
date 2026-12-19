package com.maheshtechnicals.mitoolplus.royall.adb

import android.content.Context
import com.maheshtechnicals.mitoolplus.universal.fastboot.AdbUsbDevice
import com.maheshtechnicals.mitoolplus.usb.UsbHub
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Royall adapter over the app's existing, process-wide USB ADB owner.
 *
 * UsbHub remains responsible for USB discovery, permission prompts, ADB authentication,
 * endpoint ownership and disconnect handling. This class deliberately does not open USB
 * devices or implement the ADB wire protocol a second time.
 */
object RoyallAdbUsbBridge {
    private val commandCancelled = AtomicBoolean(false)

    fun cancelCurrentCommand() {
        commandCancelled.set(true)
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

    suspend fun pullFile(remotePath: String, sink: java.io.OutputStream): Long {
        commandCancelled.set(false)
        val device = deviceFlow.value
            ?: throw IOException("No ADB device is connected over USB OTG.")
        if (!device.isConnected) throw IOException("The USB ADB device has disconnected.")
        try {
            return UsbHub.runExclusive("Royall ADB USB file download") {
                device.pullFile(remotePath, sink, isCancelled = { commandCancelled.get() })
            }.getOrElse { throw IOException(it.message ?: "USB ADB file download failed.", it) }
        } finally {
            commandCancelled.set(false)
        }
    }

    suspend fun pushFile(source: java.io.InputStream, remotePath: String): Long {
        commandCancelled.set(false)
        val device = deviceFlow.value
            ?: throw IOException("No ADB device is connected over USB OTG.")
        if (!device.isConnected) throw IOException("The USB ADB device has disconnected.")
        try {
            return UsbHub.runExclusive("Royall ADB USB file upload") {
                device.pushFile(source, remotePath, isCancelled = { commandCancelled.get() })
            }.getOrElse { throw IOException(it.message ?: "USB ADB file upload failed.", it) }
        } finally {
            commandCancelled.set(false)
        }
    }

    suspend fun executeShell(command: String, timeoutMs: Long = 120000L): String {
        commandCancelled.set(false)
        val device = UsbHub.adbDeviceFlow.value
            ?: throw IOException("No ADB device is connected over USB OTG.")
        if (!device.isConnected) throw IOException("The USB ADB device has disconnected.")

        try {
            val result = UsbHub.runExclusive("Royall ADB over USB") {
                if (!device.isConnected) throw IOException("The USB ADB device has disconnected.")
                device.executeCommand(command, timeoutMs) { commandCancelled.get() }
            }.getOrElse { throw IOException(it.message ?: "USB ADB command failed.", it) }

            if (!result.first) throw IOException(result.second.ifBlank { "USB ADB command failed." })
            return result.second
        } finally {
            commandCancelled.set(false)
        }
    }
}
