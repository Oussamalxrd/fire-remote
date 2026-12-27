// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID

enum class DeviceKind { FireTv, FireSystem, Emulator, Android, Unknown }

/** A saved device. [id] is ours; [serial] identifies it again when its IP changes. */
data class Device(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val serial: String = "",
    val model: String = "",
    val kind: DeviceKind = DeviceKind.Unknown,
    val renamed: Boolean = false,
) {
    val target get() = "$host:$port"
    val address get() = Address.format(host, port)
}

/** What a device says about itself once it accepts this phone's key. */
data class Identity(val serial: String, val manufacturer: String, val model: String, val deviceName: String, val emulator: Boolean) {
    fun kind(port: Int) = when {
        emulator && port == Devices.FIRE_SYSTEM_PORT -> DeviceKind.FireSystem
        emulator -> DeviceKind.Emulator
        manufacturer.contains("Amazon", ignoreCase = true) -> DeviceKind.FireTv
        else -> DeviceKind.Android
    }

    /** The name set on the device (Fire TV: Settings > My Fire TV > About), else a plain one. */
    fun name(c: Context, port: Int): String {
        val k = kind(port)
        if (k == DeviceKind.FireSystem) return c.getString(R.string.dev_fire_system)
        deviceName.trim().takeIf { it.isNotEmpty() && it != "null" }?.let { return it }
        return when (k) {
            DeviceKind.FireTv -> c.getString(R.string.dev_fire_tv)
            DeviceKind.Emulator -> c.getString(R.string.dev_emulator)
            else -> model.ifBlank { c.getString(R.string.dev_android) }
        }
    }

    companion object {
        const val COMMAND = "getprop ro.serialno; getprop ro.product.manufacturer; getprop ro.product.model; " +
            "settings get global device_name; getprop ro.kernel.qemu; getprop ro.boot.qemu"

        fun parse(out: String): Identity {
            val l = out.replace("\r", "").split('\n').map { it.trim() } + List(6) { "" }
            return Identity(l[0], l[1], l[2], l[3], l[4] == "1" || l[5] == "1")
        }
    }
}

/** The saved devices and which one the remote controls. Kept in the app's private storage. */
object Devices {
    /** Fire System on a laptop exposes its emulator's ADB on this port. */
    const val FIRE_SYSTEM_PORT = 5560
    const val ADB_PORT = 5555

    private val _list = MutableStateFlow<List<Device>>(emptyList())
    val list: StateFlow<List<Device>> = _list.asStateFlow()
    private val _currentId = MutableStateFlow("")
    val currentId: StateFlow<String> = _currentId.asStateFlow()

    @Volatile private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("fireremote", Context.MODE_PRIVATE)

    fun current(): Device? = _list.value.firstOrNull { it.id == _currentId.value }

    @Synchronized
    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(c)
        _list.value = decode(p.getString("devices", null))
        _currentId.value = p.getString("device", "") ?: ""
        // Before 1.7 there was one address. It becomes the first saved device.
        if (_list.value.isEmpty() && p.contains("host")) {
            val d = Device(newId(), c.getString(R.string.dev_fire_tv), Store.host(c), Store.port(c))
            _list.value = listOf(d)
            _currentId.value = d.id
            save(c)
        }
        if (current() == null) _currentId.value = _list.value.firstOrNull()?.id ?: ""
    }

    /** Makes [d] the device the remote controls (the connection follows [Store]'s target). */
    fun select(c: Context, d: Device) {
        _currentId.value = d.id
        Store.setTarget(c, d.host, d.port)
        save(c)
    }

    /** Saves a device found by Search or typed by hand. The same serial or address updates the saved one. */
    fun add(c: Context, host: String, port: Int, ident: Identity?): Device {
        val old = _list.value.firstOrNull { (ident != null && it.serial.isNotEmpty() && it.serial == ident.serial) || it.target == "$host:$port" }
        val d = if (old != null) {
            old.copy(
                host = host, port = port,
                serial = ident?.serial?.ifEmpty { null } ?: old.serial,
                model = ident?.model ?: old.model,
                kind = ident?.kind(port) ?: old.kind,
                name = if (old.renamed || ident == null) old.name else ident.name(c, port),
            )
        } else {
            Device(
                newId(), ident?.name(c, port) ?: c.getString(R.string.dev_new, Address.format(host, port)), host, port,
                ident?.serial ?: "", ident?.model ?: "", ident?.kind(port) ?: DeviceKind.Unknown,
            )
        }
        _list.value = if (old != null) _list.value.map { if (it.id == old.id) d else it } else _list.value + d
        save(c)
        return d
    }

    /** Called after each successful connection: fills in what the device said about itself. */
    fun learned(c: Context, host: String, port: Int, ident: Identity) {
        val cur = _list.value.firstOrNull { it.target == "$host:$port" } ?: return
        val updated = cur.copy(
            serial = ident.serial.ifEmpty { cur.serial }, model = ident.model, kind = ident.kind(port),
            name = if (cur.renamed) cur.name else ident.name(c, port),
        )
        // The same device saved twice (for example once by hand, once found): keep this one.
        val dupes = _list.value.filter { it.id != cur.id && updated.serial.isNotEmpty() && it.serial == updated.serial }
        if (updated == cur && dupes.isEmpty()) return
        _list.value = _list.value.filter { it !in dupes }.map { if (it.id == cur.id) updated else it }
        save(c)
    }

    /** The device answered on a new IP (found again by its serial). */
    fun moved(c: Context, id: String, host: String) {
        _list.value = _list.value.map { if (it.id == id) it.copy(host = host) else it }
        if (_currentId.value == id) current()?.let { Store.setTarget(c, it.host, it.port) }
        save(c)
    }

    fun rename(c: Context, id: String, name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty()) return
        _list.value = _list.value.map { if (it.id == id) it.copy(name = n, renamed = true) else it }
        save(c)
    }

    fun remove(c: Context, id: String) {
        _list.value = _list.value.filterNot { it.id == id }
        if (_currentId.value == id) {
            _currentId.value = ""
            _list.value.firstOrNull()?.let { select(c, it) }
        }
        save(c)
    }

    private fun save(c: Context) {
        prefs(c).edit().putString("devices", encode(_list.value)).putString("device", _currentId.value).apply()
    }

    private fun newId() = UUID.randomUUID().toString().take(8)

    fun encode(list: List<Device>): String = JSONArray().apply {
        list.forEach { d ->
            put(
                JSONObject().put("id", d.id).put("name", d.name).put("host", d.host).put("port", d.port)
                    .put("serial", d.serial).put("model", d.model).put("kind", d.kind.name).put("renamed", d.renamed),
            )
        }
    }.toString()

    fun decode(text: String?): List<Device> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Device(
                o.getString("id"), o.getString("name"), o.getString("host"), o.getInt("port"),
                o.optString("serial"), o.optString("model"),
                runCatching { DeviceKind.valueOf(o.optString("kind")) }.getOrDefault(DeviceKind.Unknown),
                o.optBoolean("renamed"),
            )
        }
    }.getOrDefault(emptyList())
}

/**
 * Finds devices on the phone's own network(s): open ADB ports (5555, and 5560 for Fire System), then an ADB
 * handshake with this phone's key. A device that doesn't know the key yet is listed as "not allowed yet" and
 * the handshake stops before the key is offered, so searching never pops "Allow USB debugging?" on other
 * people's TVs. The prompt only appears when you choose to connect.
 */
object Scanner {
    data class Found(val host: String, val port: Int, val allowed: Boolean, val ident: Identity?)

    private val PORTS = listOf(Devices.ADB_PORT, Devices.FIRE_SYSTEM_PORT)

    /** The /24 ranges of the phone's Wi-Fi and Ethernet networks (never wider, so campus networks stay small). */
    fun subnets(c: Context, near: String? = null): List<String> {
        val out = LinkedHashSet<String>()
        near?.let { prefix24(it) }?.let { out.add(it) }
        runCatching {
            val cm = c.getSystemService(ConnectivityManager::class.java)
            @Suppress("DEPRECATION")
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
                cm.getLinkProperties(n)?.linkAddresses?.forEach { la ->
                    val a = la.address
                    if (a is Inet4Address && a.isSiteLocalAddress) prefix24(a.hostAddress ?: "")?.let { out.add(it) }
                }
            }
        }
        return out.toList()
    }

    private fun prefix24(ip: String) = ip.substringBeforeLast('.', "").takeIf { it.count { c -> c == '.' } == 2 }

    /** Search: every ADB device on the phone's networks, the ones that accept this phone first. */
    suspend fun search(c: Context): List<Found> = coroutineScope {
        val open = openPorts(subnets(c), PORTS)
        val keys = withContext(Dispatchers.IO) { Store.keys(c) }
        val gate = Semaphore(8)
        open.map { (h, p) ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    when (probe(c, h, p)) {
                        Probe.Allowed -> Found(h, p, true, runCatching { identify(h, p, keys) }.getOrNull())
                        Probe.NotAllowed -> Found(h, p, false, null)
                        Probe.NotAdb -> null
                    }
                }
            }
        }.awaitAll().filterNotNull().sortedWith(compareBy<Found> { !it.allowed }.thenBy { it.host })
    }

    /** Looks for a saved device that got a new IP: same serial (or, for old entries, an Amazon device). */
    suspend fun findAgain(c: Context, d: Device): String? = coroutineScope {
        val keys = withContext(Dispatchers.IO) { Store.keys(c) }
        for ((h, p) in openPorts(subnets(c, d.host), listOf(d.port))) {
            if (h == d.host) continue
            if (withContext(Dispatchers.IO) { probe(c, h, p) } != Probe.Allowed) continue
            val id = withContext(Dispatchers.IO) { runCatching { identify(h, p, keys) }.getOrNull() } ?: continue
            val same = if (d.serial.isNotEmpty()) id.serial == d.serial else id.kind(p) == DeviceKind.FireTv
            if (same) return@coroutineScope h
        }
        null
    }

    private suspend fun openPorts(subnets: List<String>, ports: List<Int>): List<Pair<String, Int>> = coroutineScope {
        val gate = Semaphore(128)
        subnets.flatMap { sn -> (1..254).flatMap { i -> ports.map { p -> "$sn.$i" to p } } }
            .map { t -> async(Dispatchers.IO) { gate.withPermit { if (portOpen(t.first, t.second)) t else null } } }
            .awaitAll().filterNotNull()
    }

    private fun portOpen(host: String, port: Int) = try {
        Socket().use { it.connect(InetSocketAddress(host, port), 350) }
        true
    } catch (e: Exception) {
        false
    }

    fun identify(host: String, port: Int, keys: dadb.AdbKeyPair): Identity =
        Dadb.create(host, port, keys, 2_000, 5_000, false).use { Identity.parse(it.shell(Identity.COMMAND).output) }

    // ------------------------------------------------------------------ handshake probe

    enum class Probe { Allowed, NotAllowed, NotAdb }

    private const val CNXN = 0x4e584e43
    private const val AUTH = 0x48545541
    private const val AUTH_TOKEN = 1
    private const val AUTH_SIGNATURE = 2

    /** ADB handshake up to the signature step only: never sends the public key, so no prompt on the TV. */
    fun probe(c: Context, host: String, port: Int): Probe = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 1_000)
            s.soTimeout = 2_500
            val out = s.getOutputStream()
            val inp = DataInputStream(s.getInputStream())
            out.write(packet(CNXN, 0x01000001, 256 * 1024, "host::\u0000".toByteArray()))
            out.flush()
            var msg = read(inp) ?: return Probe.NotAdb
            if (msg.first == CNXN) return Probe.Allowed
            if (msg.first != AUTH || msg.second != AUTH_TOKEN) return Probe.NotAdb
            out.write(packet(AUTH, AUTH_SIGNATURE, 0, sign(c, msg.third)))
            out.flush()
            msg = read(inp) ?: return Probe.NotAllowed
            if (msg.first == CNXN) Probe.Allowed else Probe.NotAllowed
        }
    } catch (e: Exception) {
        Probe.NotAdb
    }

    private fun packet(cmd: Int, a0: Int, a1: Int, data: ByteArray): ByteArray =
        ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(cmd); putInt(a0); putInt(a1); putInt(data.size)
            putInt(data.sumOf { it.toInt() and 0xFF }); putInt(cmd.inv())
            put(data)
        }.array()

    /** One message: command, arg0, payload. Null if it isn't ADB. */
    private fun read(inp: DataInputStream): Triple<Int, Int, ByteArray>? {
        val h = ByteArray(24)
        inp.readFully(h)
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = b.getInt(0)
        val len = b.getInt(12)
        if (b.getInt(20) != cmd.inv() || len !in 0..(1 shl 20)) return null
        val data = ByteArray(len)
        inp.readFully(data)
        return Triple(cmd, b.getInt(4), data)
    }

    // The ADB token is signed as a SHA-1 digest (PKCS#1 v1.5), as adb itself does.
    private val SHA1_PREFIX = byteArrayOf(
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
    )

    private fun sign(c: Context, token: ByteArray): ByteArray = signToken(privateKey(c), token)

    fun signToken(key: PrivateKey, token: ByteArray): ByteArray =
        Signature.getInstance("NONEwithRSA").run {
            initSign(key)
            update(SHA1_PREFIX + token)
            sign()
        }

    /** dadb writes the private key as PKCS#8 PEM. */
    fun readPrivateKey(file: File): PrivateKey {
        val body = file.readText().lines().filterNot { it.startsWith("-----") }.joinToString("") { it.trim() }
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(java.util.Base64.getDecoder().decode(body)))
    }

    @Volatile private var cachedKey: PrivateKey? = null

    private fun privateKey(c: Context): PrivateKey = cachedKey ?: run {
        Store.keys(c)  // makes the key the first time
        readPrivateKey(File(c.filesDir, "adbkey")).also { cachedKey = it }
    }

    /** Called when the phone's key is reset. */
    fun forgetKey() {
        cachedKey = null
    }
}
