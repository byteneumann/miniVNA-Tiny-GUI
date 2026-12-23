package com.minivna.tiny.transport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface UsbOtgEvent {
    data class PermissionResult(val device: UsbDevice?, val granted: Boolean) : UsbOtgEvent
    data class DeviceAttached(val device: UsbDevice) : UsbOtgEvent
    data class DeviceDetached(val device: UsbDevice) : UsbOtgEvent
}

/**
 * Monitors USB Host attach/detach/permission broadcasts for FTDI-based miniVNA Tiny devices.
 */
class UsbOtgMonitor(
    context: Context,
) {
    private val appContext = context.applicationContext
    val usbManager: UsbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val permissionAction = "${appContext.packageName}.ACTION_USB_PERMISSION"

    private val _attachedDevices = MutableStateFlow<List<UsbDevice>>(emptyList())
    val attachedDevices: StateFlow<List<UsbDevice>> = _attachedDevices.asStateFlow()

    private val _events = MutableSharedFlow<UsbOtgEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<UsbOtgEvent> = _events.asSharedFlow()

    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val device = runCatching {
                IntentCompat.getParcelableExtra(
                    intent,
                    UsbManager.EXTRA_DEVICE,
                    UsbDevice::class.java,
                )
            }.getOrNull()
            when (intent.action) {
                permissionAction -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    refreshDevices()
                    _events.tryEmit(UsbOtgEvent.PermissionResult(device, granted))
                }

                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices()
                    if (device != null && UsbOtgFtdiTransport.isTinyCompatibleDevice(device)) {
                        _events.tryEmit(UsbOtgEvent.DeviceAttached(device))
                    }
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    refreshDevices()
                    if (device != null) {
                        _events.tryEmit(UsbOtgEvent.DeviceDetached(device))
                    }
                }
            }
        }
    }

    init {
        register()
        refreshDevices()
    }

    private fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        registered = true
    }

    fun refreshDevices(): List<UsbDevice> {
        val prober = UsbOtgFtdiTransport.createTinyProber()
        val matching = usbManager.deviceList.values
            .filter { dev ->
                UsbOtgFtdiTransport.isTinyCompatibleDevice(dev) || prober.probeDevice(dev) != null
            }
            .sortedBy { it.deviceId }
        _attachedDevices.value = matching
        return matching
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    fun requestPermission(device: UsbDevice) {
        val explicitIntent = Intent(permissionAction).apply {
            setPackage(appContext.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(appContext, 0, explicitIntent, flags)
        usbManager.requestPermission(device, pendingIntent)
    }

    fun unregister() {
        if (registered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            registered = false
        }
    }
}
