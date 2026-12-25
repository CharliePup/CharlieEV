package com.charliepup.charlieev

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import com.charliepup.charlieev.core.ElmLink
import com.charliepup.charlieev.core.LinkLost
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** A Bluetooth LE ELM327 adapter (made for the Veepeak OBDCheck BLE; other common ones are recognised too). */
@SuppressLint("MissingPermission") // The app checks the Bluetooth permission before it gets here.
class BleElm private constructor() : BluetoothGattCallback(), ElmLink {
    private var gatt: BluetoothGatt? = null
    private var tx: BluetoothGattCharacteristic? = null
    private val ready = CompletableDeferred<Unit>()
    private val incoming = Channel<String>(Channel.UNLIMITED)
    @Volatile private var written: CompletableDeferred<Boolean>? = null
    @Volatile private var lost: String? = null
    private val one = Mutex()
    private var timeouts = 0

    override suspend fun send(command: String, timeoutMs: Long): String = one.withLock {
        lost?.let { throw LinkLost(it) }
        while (incoming.tryReceive().isSuccess) { /* leftovers of an answer that came too late */ }
        write((command + "\r").toByteArray(Charsets.US_ASCII))
        val sb = StringBuilder()
        val ok = withTimeoutOrNull(timeoutMs) {
            while (!sb.contains('>')) sb.append(incoming.receiveCatching().getOrNull() ?: throw LinkLost(lost ?: "Disconnected"))
            true
        }
        if (ok == null) {
            if (++timeouts >= 4) { close(); throw LinkLost("The adapter stopped answering") }
            delay(200)
        } else timeouts = 0
        sb.toString()
    }

    private suspend fun write(bytes: ByteArray) {
        val g = gatt ?: throw LinkLost("Disconnected"); val ch = tx ?: throw LinkLost("Disconnected")
        val type = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        for (part in bytes.toList().chunked(20).map { it.toByteArray() }) {
            val done = CompletableDeferred<Boolean>(); written = done
            var started = false
            for (attempt in 0 until 5) {
                started = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(ch, part, type) == BluetoothStatusCodes.SUCCESS
                else @Suppress("DEPRECATION") { ch.writeType = type; ch.value = part; g.writeCharacteristic(ch) }
                if (started) break
                delay(40)
            }
            if (!started || withTimeoutOrNull(2000) { done.await() } != true) { close(); throw LinkLost("Couldn't send to the adapter") }
        }
    }

    fun close() { fail("Disconnected"); gatt?.let { try { it.disconnect(); it.close() } catch (_: Exception) {} }; gatt = null }

    private fun fail(why: String) {
        if (lost == null) lost = why
        ready.completeExceptionally(LinkLost(why)); written?.complete(false); incoming.close()
    }

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
            if (!g.discoverServices()) fail("The adapter didn't open")
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) fail("Disconnected ($status)")
    }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
        val pair = pick(g) ?: return fail("This Bluetooth device isn't an OBD adapter")
        tx = pair.second
        val rx = pair.first
        g.setCharacteristicNotification(rx, true)
        val d = rx.getDescriptor(CCCD) ?: run { ready.complete(Unit); return }
        val v = if (rx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        val ok = if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, v) == BluetoothStatusCodes.SUCCESS
            else @Suppress("DEPRECATION") { d.value = v; g.writeDescriptor(d) }
        if (!ok) fail("The adapter didn't open")
    }

    override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) ready.complete(Unit) else fail("The adapter refused the connection ($status)")
    }

    override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { written?.complete(status == BluetoothGatt.GATT_SUCCESS) }
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) { incoming.trySend(String(value, Charsets.US_ASCII)) }
    @Deprecated("Android 12 and older") @Suppress("DEPRECATION")
    override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        if (Build.VERSION.SDK_INT < 33) incoming.trySend(String(c.value ?: return, Charsets.US_ASCII))
    }

    /** The receive and send channels: known adapters first, then any service that has both. */
    private fun pick(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        for ((s, r, w) in KNOWN) {
            val sv = g.getService(short(s)) ?: continue
            val a = sv.getCharacteristic(short(r)) ?: continue; val b = sv.getCharacteristic(short(w)) ?: continue
            if (canNotify(a) && canWrite(b)) return a to b
        }
        for (sv in g.services) {
            if (sv.uuid == short("1800") || sv.uuid == short("1801") || sv.uuid == short("180A")) continue
            val a = sv.characteristics.firstOrNull(::canNotify) ?: continue
            val b = sv.characteristics.firstOrNull { it != a && canWrite(it) } ?: a.takeIf(::canWrite) ?: continue
            return a to b
        }
        return null
    }

    companion object {
        private fun short(s: String) = UUID.fromString("0000$s-0000-1000-8000-00805f9b34fb".lowercase())
        private val CCCD = short("2902")
        private val KNOWN = listOf(Triple("FFF0", "FFF1", "FFF2"), Triple("18F0", "2AF0", "2AF1"), Triple("FFE0", "FFE1", "FFE1"))
        private fun canNotify(c: BluetoothGattCharacteristic) = c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        private fun canWrite(c: BluetoothGattCharacteristic) = c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0

        /** [patient]: wait in the background until the adapter comes into range, instead of trying right now. */
        suspend fun connect(c: Context, address: String, patient: Boolean): BleElm {
            val bt = c.getSystemService(BluetoothManager::class.java)?.adapter ?: throw LinkLost("No Bluetooth on this phone")
            if (!bt.isEnabled) throw LinkLost("Bluetooth is off")
            val e = BleElm()
            e.gatt = bt.getRemoteDevice(address).connectGatt(c, patient, e, BluetoothDevice.TRANSPORT_LE) ?: throw LinkLost("Couldn't open Bluetooth")
            try {
                withTimeoutOrNull(if (patient) 120_000 else 15_000) { e.ready.await() } ?: throw LinkLost("Adapter not in range")
            } catch (t: Throwable) { e.close(); throw t }
            return e
        }
    }
}
