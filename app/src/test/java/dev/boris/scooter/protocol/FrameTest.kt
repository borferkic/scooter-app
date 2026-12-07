package dev.boris.scooter.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTest {
    @Test fun lockFrameMatchesOriginalApp() {
        // A5 05 02 01 + suma (A5+05+02+01 = AD)
        assertEquals("A5 05 02 01 AD", Frame.command(0x02, 0x01).toHex())
    }

    @Test fun pinFrameEncodesEachDigitAsByte() {
        // A5 0A 01 01 02 03 04 05 06 + suma (0xC5)
        assertEquals("A5 0A 01 01 02 03 04 05 06 C5", Commands.pin("123456").toHex())
    }

    @Test fun invalidPinsAreRejected() {
        assertFalse(Commands.isValidPin(""))
        assertFalse(Commands.isValidPin("1234567"))
        assertFalse(Commands.isValidPin("12a456"))
        assertTrue(Commands.isValidPin("000000"))
    }

    @Test fun shortPinIsPaddedWithZerosLikeOriginalApp() {
        // "1234" -> 01 02 03 04 00 00, suma A5+0A+01+0A = 0xBA
        assertEquals("A5 0A 01 01 02 03 04 00 00 BA", Commands.pin("1234").toHex())
    }

    @Test fun pinResponseIsDecoded() {
        val ok = byteArrayOf(0x5A, 0x05, 0x01, 0x01, 0x61)
        val bad = byteArrayOf(0x5A, 0x05, 0x01, 0x00, 0x60)
        assertEquals(ScooterResponse.PinResult(true), ScooterResponse.decode(ok))
        assertEquals(ScooterResponse.PinResult(false), ScooterResponse.decode(bad))
    }
}

class StatusTest {
    /** Respuesta real de tu scooter (6/12/2026). */
    private val real = "5A 13 03 64 00 00 01 C4 00 00 00 00 02 00 00 00 A1 41"
        .split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test fun decodesRealStatusFrame() {
        val s = (ScooterResponse.decode(real) as ScooterResponse.Status).status
        assertEquals(100, s.batteryPercent)
        assertEquals(0f, s.speedKmh)
        assertEquals(45.2f, s.totalKm)
        assertFalse(s.locked)
        assertEquals(2, s.gear)
        assertFalse(s.lightOn)
        assertEquals(false, s.hasWalkMode)
        assertTrue(s.checksumOk)
        assertEquals(0, s.unknownByte)
    }

    @Test fun decodesControlAck() {
        val ack = "5A 05 04 01 64".split(" ").map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(ScooterResponse.Ack(Commands.CODE_LIGHT, 1), ScooterResponse.decode(ack))
    }

    @Test fun lockFrames() {
        assertEquals("A5 05 02 01 AD", Commands.lock(true).toHex())
        assertEquals("A5 05 02 00 AC", Commands.lock(false).toHex())
        assertEquals("A5 04 03 AC", Commands.requestStatus().toHex())
    }
}

class ControlsTest {
    @Test fun controlFrames() {
        assertEquals("A5 05 04 01 AF", Commands.light(1).toHex())
        assertEquals("A5 05 04 00 AE", Commands.light(0).toHex())
        assertEquals("A5 05 05 03 B2", Commands.gear(3).toHex())
        assertEquals("A5 05 08 01 B3", Commands.cruise(true).toHex())
        assertEquals("A5 05 07 00 B1", Commands.assist(false).toHex())
    }
}
