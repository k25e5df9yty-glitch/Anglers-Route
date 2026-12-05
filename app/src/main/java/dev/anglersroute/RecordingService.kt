package dev.anglersroute

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper

class RecordingService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private lateinit var store: JournalStore
    private var trip: Trip? = null
    private var lastPointAt: Long? = null
    private var resumedAfterInterruption = false
    private var tracking = false
    private var receiverRegistered = false
    private var selectedAddress: String? = null
    private var carState = CarState.UNKNOWN
    private var receivedCarSignal = false
    private var destroyed = false
    private val profileConnections = mutableMapOf<Int, Boolean>()

    private val carReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val address = selectedAddress ?: return
            val deviceAddress = runCatching { bluetoothDevice(intent)?.address }.getOrNull()
            if (!address.equals(deviceAddress, ignoreCase = true)) return
            val connected = when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> true
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
                else -> return
            }
            receivedCarSignal = true
            carState = if (connected) CarState.CONNECTED else CarState.DISCONNECTED
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (tracking) return START_STICKY
        store = JournalStore.get(this)
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            store.setRecordingError("正確な位置情報の許可が必要です")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification())
        } catch (error: RuntimeException) {
            if (error !is SecurityException && error !is IllegalStateException) throw error
            store.setRecordingError("経路のバックグラウンド記録を開始できませんでした")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val active = store.activeTrip()
        if (active == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!registerLocationUpdates()) {
            store.setRecordingError("GPSの記録を開始できませんでした")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        trip = active
        lastPointAt = store.lastPoint(active.id)?.at
        resumedAfterInterruption = lastPointAt != null
        store.setRecordingError(null)
        watchCar(store.tripVehicle(active.id))
        store.setRecordingRunning(true)
        return START_STICKY
    }

    override fun onLocationChanged(location: Location) {
        val active = trip ?: return
        val previousAt = lastPointAt ?: active.startedAt
        if (location.time <= previousAt || !location.hasAccuracy() ||
            location.accuracy !in 0f..MAX_LOCATION_ERROR_M ||
            location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0
        ) return
        val point = TrackPoint(
            at = location.time,
            coordinate = Coordinate(location.latitude, location.longitude),
            accuracyM = location.accuracy,
            speedMps = location.speed.takeIf { location.hasSpeed() && it.isFinite() && it >= 0f },
            car = carState,
            breakBefore = resumedAfterInterruption || hasRouteGap(previousAt, location.time),
        )
        val stored = try {
            store.appendPoint(active.id, point)
        } catch (_: android.database.sqlite.SQLiteException) {
            store.setRecordingError("経路を保存できません。端末の空き容量を確認して再試行してください。")
            stopSelf()
            false
        }
        if (stored) {
            lastPointAt = point.at
            resumedAfterInterruption = false
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationUpdates(): Boolean {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) return false
        locationManager = getSystemService(LocationManager::class.java)
        return runCatching {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                GPS_INTERVAL_MILLIS,
                0f,
                this,
                Looper.getMainLooper(),
            )
            tracking = true
        }.isSuccess
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "釣行の記録", NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("釣行の経路を記録しています")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .build()
    }

    @SuppressLint("MissingPermission")
    private fun watchCar(address: String?) {
        selectedAddress = address
        if (address == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        ) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(carReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(carReceiver, filter)
            }
            receiverRegistered = true
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
            if (adapter.isEnabled) {
                queryProfile(adapter, BluetoothProfile.A2DP, address)
                queryProfile(adapter, BluetoothProfile.HEADSET, address)
            } else {
                carState = CarState.DISCONNECTED
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun queryProfile(adapter: BluetoothAdapter, profile: Int, address: String) {
        runCatching {
            adapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        if (!destroyed && !receivedCarSignal) {
                            profileConnections[profile] = proxy.connectedDevices.any {
                                address.equals(it.address, ignoreCase = true)
                            }
                            carState = when {
                                profileConnections.containsValue(true) -> CarState.CONNECTED
                                profileConnections.size == 2 -> CarState.DISCONNECTED
                                else -> CarState.UNKNOWN
                            }
                        }
                    } catch (_: SecurityException) {
                    } finally {
                        runCatching { adapter.closeProfileProxy(profile, proxy) }
                    }
                }

                override fun onServiceDisconnected(profile: Int) = Unit
            }, profile)
        }
    }

    private fun hasPermission(permission: String): Boolean =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun bluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    override fun onProviderEnabled(provider: String) = store.setRecordingError(null)

    override fun onProviderDisabled(provider: String) {
        store.setRecordingError("端末の位置情報が無効です。設定で有効にすると記録を再開できます。")
    }

    @Deprecated("Legacy LocationListener callback")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onDestroy() {
        destroyed = true
        if (::store.isInitialized) store.setRecordingRunning(false)
        if (tracking) locationManager.removeUpdates(this)
        if (receiverRegistered) unregisterReceiver(carReceiver)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "fishing-route"
        private const val NOTIFICATION_ID = 1
        private const val GPS_INTERVAL_MILLIS = 5_000L
        private const val MAX_LOCATION_ERROR_M = 100f

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RecordingService::class.java))
        }
    }
}
