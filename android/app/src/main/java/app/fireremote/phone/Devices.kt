// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.IOException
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

/**
 * The saved devices and the id of the chosen one. Which saved device an answer from the network belongs to is
 * decided here, without Android, so the tests cover it. A known serial counts, the address alone doesn't:
 * routers give a TV's old address to other devices.
 */
data class Saved(val list: List<Device> = emptyList(), val currentId: String = "") {
    /** The saved device that answers at [host]:[port] with [serial] ("" if it didn't say). */
    fun at(host: String, port: Int, serial: String): Device? {
        val here = list.filter { it.host == host && it.port == port }.sortedByDescending { it.id == currentId }
        if (serial.isEmpty()) return here.firstOrNull()
        return here.firstOrNull { it.serial == serial } ?: here.firstOrNull { it.serial.isEmpty() }
    }

    /** The saved device with this [serial], if it is saved with another address than [host]:[port]. */
    fun elsewhere(host: String, port: Int, serial: String): Device? {
        val same = list.filter { serial.isNotEmpty() && it.serial == serial }.sortedByDescending { it.id == currentId }
        return if (same.any { it.host == host && it.port == port }) null else same.firstOrNull()
    }

    fun knows(host: String, port: Int, serial: String) = at(host, port, serial) != null || elsewhere(host, port, serial) != null

    /** Is this answer the device [d] again? Entries without a serial take a Fire TV that isn't one of the others. */
    fun isAgain(d: Device, ident: Identity, port: Int): Boolean =
        if (d.serial.isNotEmpty()) ident.serial == d.serial
        else ident.kind(port) == DeviceKind.FireTv && list.none { it.id != d.id && it.serial.isNotEmpty() && it.serial == ident.serial }

    /** Fills in what a connected device said about itself. If it isn't the one saved here, nothing changes. */
    fun learned(host: String, port: Int, ident: Identity, name: String): Saved {
        val cur = at(host, port, ident.serial) ?: return this
        if (ident.serial.isEmpty() && cur.serial.isNotEmpty()) return this
        val updated = cur.copy(
            serial = ident.serial, model = ident.model, kind = ident.kind(port), name = if (cur.renamed) cur.name else name,
        )
        // The same device saved twice (for example once by hand, once found): keep this one.
        val dupes = list.filter {
            it.id != cur.id && ident.serial.isNotEmpty() &&
                (it.serial == ident.serial || (it.serial.isEmpty() && it.target == cur.target))
        }
        return Saved(
            list.filter { it !in dupes }.map { if (it.id == cur.id) updated else it },
            if (dupes.any { it.id == currentId }) cur.id else currentId,
        )
    }

    fun moved(id: String, host: String, port: Int) =
        copy(list = list.map { if (it.id == id) it.copy(host = host, port = port) else it })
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

    val saved: Saved get() = Saved(_list.value, _currentId.value)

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
    @Synchronized
    fun select(c: Context, d: Device) {
        _currentId.value = d.id
        Store.setTarget(c, d.host, d.port)
        save(c)
    }

    /** Saves a device found by Search or typed by hand. The same serial or address updates the saved one. */
    @Synchronized
    fun add(c: Context, host: String, port: Int, ident: Identity?): Device {
        val serial = ident?.serial.orEmpty()
        val old = saved.elsewhere(host, port, serial) ?: saved.at(host, port, serial)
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
    @Synchronized
    fun learned(c: Context, host: String, port: Int, ident: Identity) {
        val before = saved
        val after = before.learned(host, port, ident, ident.name(c, port))
        if (after == before) return
        _list.value = after.list
        _currentId.value = after.currentId
        save(c)
    }

    /** The device answered at a new address (found again by its serial). Null if it was removed meanwhile. */
    @Synchronized
    fun moved(c: Context, id: String, host: String, port: Int): Device? {
        val old = _list.value.firstOrNull { it.id == id } ?: return null
        _list.value = saved.moved(id, host, port).list
        // It accepted this phone's key there. Whoever gets the old address hasn't.
        Store.setAuthorized(c, old.target, false)
        Store.setAuthorized(c, "$host:$port", true)
        if (_currentId.value == id) Store.setTarget(c, host, port)
        save(c)
        return _list.value.firstOrNull { it.id == id }
    }

    @Synchronized
    fun rename(c: Context, id: String, name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty()) return
        _list.value = _list.value.map { if (it.id == id) it.copy(name = n, renamed = true) else it }
        save(c)
    }

    @Synchronized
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
    /** [moved]: the saved device this is, if it isn't at its saved address any more. */
    data class Found(val host: String, val port: Int, val allowed: Boolean, val ident: Identity?, val moved: Device? = null)

    /** The ones that accept this phone first. */
    val ORDER = compareBy<Found> { !it.allowed }.thenBy { it.host }.thenBy { it.port }

    class Key(val pair: AdbKeyPair, val private: PrivateKey)

    private suspend fun key(c: Context) = withContext(Dispatchers.IO) { Key(Store.keys(c), privateKey(c)) }

    private val PORTS = listOf(Devices.ADB_PORT, Devices.FIRE_SYSTEM_PORT)

    @Suppress("DEPRECATION")
    private fun lans(cm: ConnectivityManager): List<Network> = cm.allNetworks.filter { n ->
        val caps = cm.getNetworkCapabilities(n)
        caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

    /** Is the phone on Wi-Fi or Ethernet? */
    fun onLan(c: Context): Boolean = runCatching { lans(c.getSystemService(ConnectivityManager::class.java)).isNotEmpty() }.getOrDefault(false)

    /** The /24 ranges of the phone's Wi-Fi and Ethernet networks (never wider, so campus networks stay small). */
    fun subnets(c: Context, near: String? = null): List<String> {
        val out = LinkedHashSet<String>()
        near?.let { prefix24(it) }?.let { out.add(it) }
        runCatching {
            val cm = c.getSystemService(ConnectivityManager::class.java)
            for (n in lans(cm)) {
                cm.getLinkProperties(n)?.linkAddresses?.forEach { la ->
                    val a = la.address
                    if (a is Inet4Address && a.isSiteLocalAddress) prefix24(a.hostAddress ?: "")?.let { out.add(it) }
                }
            }
        }
        return out.toList()
    }

    private fun prefix24(ip: String) = ip.substringBeforeLast('.', "").takeIf { it.count { c -> c == '.' } == 2 }

    /** Search: every ADB device on the phone's networks, given to [onFound] as they answer. */
    suspend fun search(c: Context, onFound: (Found) -> Unit) {
        val key = key(c)
        Finder.find(subnets(c), PORTS, look = { (h, p) -> look(h, p, key, Devices.saved) }) { onFound(it); false }
    }

    /**
     * Looks for the saved device [d] and returns the address it answers at. That can be the saved one, if the
     * device only needed longer.
     */
    suspend fun findAgain(c: Context, d: Device): String? {
        val key = key(c)
        return findAgain(subnets(c, d.host), d, key) { Devices.saved }
    }

    internal suspend fun findAgain(subnets: List<String>, d: Device, key: Key, saved: () -> Saved): String? {
        var at: String? = null
        Finder.find(subnets, listOf(d.port), look = { (h, p) ->
            if (probe(h, p, key.private) != Probe.Allowed) null
            else h.takeIf { saved().isAgain(d, identify(h, p, key.pair), p) }
        }) { at = it; true }
        return at
    }

    /** What is at this open port? Null if it isn't ADB. */
    internal fun look(host: String, port: Int, key: Key, saved: Saved): Found? = when (probe(host, port, key.private)) {
        Probe.Allowed -> {
            val ident = runCatching { identify(host, port, key.pair) }.getOrNull()
            val old = ident?.let { saved.elsewhere(host, port, it.serial) }
            // A TV can have two addresses at once (Wi-Fi and Ethernet): it only moved if the old one is dead.
            Found(host, port, true, ident, old?.takeIf { !answersAs(it, key) })
        }
        Probe.NotAllowed -> Found(host, port, false, null)
        Probe.NotAdb, Probe.NoAnswer -> null
    }

    private fun answersAs(d: Device, key: Key) = probe(d.host, d.port, key.private) == Probe.Allowed &&
        runCatching { identify(d.host, d.port, key.pair).serial == d.serial }.getOrDefault(false)

    fun probe(c: Context, host: String, port: Int): Probe = probe(host, port, privateKey(c))

    fun identify(host: String, port: Int, keys: AdbKeyPair): Identity =
        Dadb.create(host, port, keys, 2_000, 5_000, false).use { Identity.parse(it.shell(Identity.COMMAND).output) }

    // ------------------------------------------------------------------ handshake probe

    /** [NoAnswer]: nothing takes a connection there. [NotAdb]: something does, but it doesn't speak ADB, or not yet. */
    enum class Probe { Allowed, NotAllowed, NotAdb, NoAnswer }

    private const val CNXN = 0x4e584e43
    private const val AUTH = 0x48545541
    private const val AUTH_TOKEN = 1
    private const val AUTH_SIGNATURE = 2

    /** ADB handshake up to the signature step only: never sends the public key, so no prompt on the TV. */
    fun probe(host: String, port: Int, key: PrivateKey): Probe = try {
        Socket().use { s ->
            try {
                s.connect(InetSocketAddress(host, port), 1_000)
            } catch (e: IOException) {
                return Probe.NoAnswer
            }
            s.soTimeout = 2_500
            val out = s.getOutputStream()
            val inp = DataInputStream(s.getInputStream())
            out.write(packet(CNXN, 0x01000001, 256 * 1024, "host::\u0000".toByteArray()))
            out.flush()
            var msg = read(inp) ?: return Probe.NotAdb
            if (msg.first == CNXN) return Probe.Allowed
            if (msg.first != AUTH || msg.second != AUTH_TOKEN) return Probe.NotAdb
            out.write(packet(AUTH, AUTH_SIGNATURE, 0, signToken(key, msg.third)))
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
