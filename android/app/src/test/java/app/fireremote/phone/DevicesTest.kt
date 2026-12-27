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
}
