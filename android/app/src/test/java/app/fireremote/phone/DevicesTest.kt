// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import dadb.AdbKeyPair
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class DevicesTest {
    /** The search probe signs the TV's token exactly like dadb (and adb) do, so a TV that knows the key accepts it. */
    @Test fun probeSignatureMatchesDadb() {
        val dir = Files.createTempDirectory("keys").toFile()
        val priv = File(dir, "adbkey")
        val pub = File(dir, "adbkey.pub")
        AdbKeyPair.generate(priv, pub)
        val pair = AdbKeyPair.read(priv, pub)
        val token = Random(7).nextBytes(20)

        val msgClass = Class.forName("dadb.AdbMessage")
        val ctor = msgClass.declaredConstructors.first { it.parameterCount == 7 }
        ctor.isAccessible = true
        val msg = ctor.newInstance(0x48545541, 1, 0, token.size, 0, 0x48545541.inv(), token)
        val sign = AdbKeyPair::class.java.declaredMethods.first { it.name.startsWith("signPayload") }
        sign.isAccessible = true
        val expected = sign.invoke(pair, msg) as ByteArray

        assertArrayEquals(expected, Scanner.signToken(Scanner.readPrivateKey(priv), token))
    }

    @Test fun identityParsing() {
        val fire = Identity.parse("G070VM1234\nAmazon\nAFTMA08C15\nLiving room\n\n\n")
        assertEquals(DeviceKind.FireTv, fire.kind(5555))
        assertEquals("G070VM1234", fire.serial)
        assertEquals("Living room", fire.deviceName)

        val emu = Identity.parse("EMULATOR36X1\nGoogle\nAOSP TV on x86\nnull\n1\n")
        assertTrue(emu.emulator)
        assertEquals(DeviceKind.FireSystem, emu.kind(Devices.FIRE_SYSTEM_PORT))
        assertEquals(DeviceKind.Emulator, emu.kind(5585))

        val short = Identity.parse("abc")
        assertEquals("abc", short.serial)
        assertFalse(short.emulator)
        assertEquals(DeviceKind.Android, short.kind(5555))
    }

    @Test fun storageRoundTrip() {
        val list = listOf(
            Device("a1", "Living room", "192.168.1.20", 5555, "G070", "AFTMA08C15", DeviceKind.FireTv, renamed = true),
            Device("b2", "Fire System", "192.168.137.1", 5560, "EMU", "AOSP TV", DeviceKind.FireSystem),
        )
        assertEquals(list, Devices.decode(Devices.encode(list)))
        assertEquals(emptyList<Device>(), Devices.decode("not json"))
        assertEquals(emptyList<Device>(), Devices.decode(null))
    }

    private val tv = Device("a1", "Living room", "192.168.1.20", 5555, "G070", "AFTMA08C15", DeviceKind.FireTv)
    private fun ident(serial: String, name: String = "Bedroom") = Identity(serial, "Amazon", "AFTKA", name, false)

    /** Another device has the TV's old address now: the saved TV keeps its name and serial. */
    @Test fun aStrangerAtTheOldAddressChangesNothing() {
        val s = Saved(listOf(tv), "a1")
        assertEquals(s, s.learned("192.168.1.20", 5555, ident("OTHER"), "Bedroom"))
        assertEquals(s, s.learned("192.168.1.20", 5555, ident(""), "Bedroom"))
        // Search offers it as a new device instead of hiding or overwriting anything.
        assertFalse(s.knows("192.168.1.20", 5555, "OTHER"))
        assertTrue(s.knows("192.168.1.20", 5555, "G070"))
        assertTrue(s.knows("192.168.1.20", 5555, ""))
    }

    @Test fun aSavedTvIsKnownByItsSerial() {
        val s = Saved(listOf(tv), "a1")
        assertEquals(tv, s.elsewhere("192.168.1.99", 5555, "G070"))
        assertEquals(null, s.elsewhere("192.168.1.20", 5555, "G070"))
        assertEquals(null, s.elsewhere("192.168.1.99", 5555, ""))
        assertEquals("192.168.1.99:5555", s.moved("a1", "192.168.1.99", 5555).list.single().target)
        // An entry from before 1.7 has no serial: any Fire TV that isn't another saved one.
        val old = Device("b2", "Fire TV", "192.168.1.30", 5555)
        val both = Saved(listOf(tv, old), "b2")
        assertFalse(both.isAgain(old, ident("G070"), 5555))
        assertTrue(both.isAgain(old, ident("G999"), 5555))
        assertFalse(both.isAgain(tv, ident("G999"), 5555))
    }

    @Test fun learningFillsInAndMerges() {
        val byHand = Device("b2", "New device", "192.168.1.20", 5555)
        assertEquals(
            Saved(listOf(tv.copy(id = "b2", name = "Bedroom", model = "AFTKA")), "b2"),
            Saved(listOf(byHand), "b2").learned("192.168.1.20", 5555, ident("G070"), "Bedroom"),
        )
        // The chosen entry goes when it's the same TV as another one: the other one is chosen then.
        val s = Saved(listOf(tv.copy(renamed = true), byHand), "b2").learned("192.168.1.20", 5555, ident("G070"), "Bedroom")
        assertEquals(listOf("a1" to "Living room"), s.list.map { it.id to it.name })
        assertEquals("a1", s.currentId)
    }
}
