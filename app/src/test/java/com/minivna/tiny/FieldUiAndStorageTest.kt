package com.minivna.tiny

import com.minivna.tiny.dsp.Complex
import com.minivna.tiny.dsp.S11Point
import com.minivna.tiny.dsp.TinyDsp
import com.minivna.tiny.format.RfFormatters
import com.minivna.tiny.storage.StorageMediaType
import com.minivna.tiny.storage.StorageSettings
import com.minivna.tiny.storage.VnaFileStorage
import com.minivna.tiny.viewmodel.DbScaleMode
import com.minivna.tiny.viewmodel.SwrScaleMode
import com.minivna.tiny.viewmodel.VnaBandPresets
import com.minivna.tiny.viewmodel.findBestNewMarkerIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.log10

class FieldUiAndStorageTest {

    @Test
    fun `standard band presets match field frequency requirements`() {
        assertEquals(4, VnaBandPresets.STANDARD_BANDS.size)

        assertEquals("1", VnaBandPresets.HF.startMhz)
        assertEquals("40", VnaBandPresets.HF.stopMhz)

        assertEquals("100", VnaBandPresets.VHF.startMhz)
        assertEquals("180", VnaBandPresets.VHF.stopMhz)

        assertEquals("350", VnaBandPresets.UHF.startMhz)
        assertEquals("530", VnaBandPresets.UHF.stopMhz)

        assertEquals("1", VnaBandPresets.FULL.startMhz)
        assertEquals("3000", VnaBandPresets.FULL.stopMhz)

        assertEquals("HF", VnaBandPresets.matchingShortLabel("1", "40"))
        assertEquals("VHF", VnaBandPresets.matchingShortLabel("100.0", "180.0"))
        assertEquals("UHF", VnaBandPresets.matchingShortLabel("350", "530"))
        assertEquals("1–3G", VnaBandPresets.matchingShortLabel("1", "3000"))
        assertNull(VnaBandPresets.matchingShortLabel("140", "150"))
    }

    @Test
    fun `file storage helpers sanitize filename components and handle legacy app-private paths`() {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(2026, Calendar.DECEMBER, 17, 9, 5, 3)
            set(Calendar.MILLISECOND, 0)
        }
        val fileName = VnaFileStorage.buildTimestampedFileName("miniVNA_S11", ".s1p", cal.timeInMillis)
        assertEquals("miniVNA_S11_20261217_090503.s1p", fileName)

        val sanitized = VnaFileStorage.buildTimestampedFileName("../evil..prefix", "..s1p", cal.timeInMillis)
        assertFalse("Must strip traversal sequences: $sanitized", sanitized.contains(".."))
        assertFalse("Must strip slash: $sanitized", sanitized.contains("/"))

        val defaults = StorageSettings()
        assertEquals(
            "App Storage / miniVNA-Tiny (Default — select custom folder for shared access)",
            defaults.pathFor(StorageMediaType.SCREENSHOTS, isScopedStorage = false),
        )
        assertEquals(
            "App Storage / miniVNA-Tiny (Default — select custom folder for shared access)",
            defaults.pathFor(StorageMediaType.SWEEP_EXPORTS, isScopedStorage = false),
        )
        assertEquals(
            "Pictures / miniVNA-Tiny (Default)",
            defaults.pathFor(StorageMediaType.SCREENSHOTS, isScopedStorage = true),
        )
    }

    @Test
    fun `tree uri helpers describe usb-visible paths`() {
        val picUri = "content://com.android.externalstorage.documents/tree/primary%3APictures%2FminiVNA"
        assertEquals("Internal Storage / Pictures / miniVNA", VnaFileStorage.describeTreeUri(picUri))

        val docUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FFieldLogs"
        assertEquals("Internal Storage / Documents / FieldLogs", VnaFileStorage.describeTreeUri(docUri))

        val sdUri = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AVNA"
        assertEquals("Storage (1A2B-3C4D) / VNA", VnaFileStorage.describeTreeUri(sdUri))
    }

    @Test
    fun `short frequency formatter renders compact ticks`() {
        assertEquals("500Hz", RfFormatters.formatFreqShort(500.0))
        assertEquals("50k", RfFormatters.formatFreqShort(50_000.0))
        assertEquals("145.5M", RfFormatters.formatFreqShort(145_500_000.0))
        assertEquals("100M", RfFormatters.formatFreqShort(100_000_000.0))
        assertEquals("2.45G", RfFormatters.formatFreqShort(2_450_000_000.0))
        assertEquals("3G", RfFormatters.formatFreqShort(3_000_000_000.0))
    }

    @Test
    fun `findBestNewMarkerIndex spawns maximally away from existing markers`() {
        // When M1 is at 0, new marker spawns far right (90% mark inside 10% edge margin)
        val idx1 = findBestNewMarkerIndex(listOf(0), 101)
        assertTrue("Expected far from 0, got $idx1", idx1 >= 85)

        // When M1 is at center (50), new marker spawns far from 50 (at 10 or 90)
        val idx2 = findBestNewMarkerIndex(listOf(50), 101)
        assertTrue("Expected distance >= 40 from 50, got $idx2", kotlin.math.abs(idx2 - 50) >= 40)

        // When M1=10 and M2=90, new marker spawns in the middle gap near 50
        val idx3 = findBestNewMarkerIndex(listOf(10, 90), 101)
        assertEquals(50, idx3)
    }

    @Test
    fun `detectS11Resonances identifies multi-band dips and ignores flat loads`() {
        val resonantSamples = List(161) { idx ->
            val freq = 1_000_000L + idx * 243_750L
            val mhz = freq / 1e6
            val dip1 = exp(-((mhz - 7.1) / 0.9).let { it * it })
            val dip2 = exp(-((mhz - 14.2) / 1.1).let { it * it })
            val mag = (0.85 - 0.72 * dip1 - 0.76 * dip2).coerceIn(0.03, 0.98)
            val swr = (1.0 + mag) / (1.0 - mag)
            val x = (mhz - 7.1) * (mhz - 14.2) * 2.0
            val r = 50.0
            S11Point(
                frequencyHz = freq,
                rawI = 0.0,
                rawQ = 0.0,
                rawMag = 0.0,
                rawPhaseDeg = 0.0,
                gamma = Complex(mag, 0.0),
                u = mag,
                v = 0.0,
                magRaw = mag,
                mag = mag,
                returnLossDb = 20.0 * log10(mag),
                phaseDeg = 0.0,
                swr = swr,
                r = r,
                x = x,
                zMag = hypot(r, x),
            )
        }
        val detected = TinyDsp.detectS11Resonances(resonantSamples)
        assertEquals(2, detected.size)
        assertEquals(7.1, detected[0].frequencyHz / 1e6, 0.5)
        assertEquals(14.2, detected[1].frequencyHz / 1e6, 0.5)

        val flatLoad = List(60) { idx ->
            S11Point(
                frequencyHz = 1_000_000L + idx * 500_000L,
                rawI = 0.0,
                rawQ = 0.0,
                rawMag = 0.0,
                rawPhaseDeg = 0.0,
                gamma = Complex(0.01, 0.0),
                u = 0.01,
                v = 0.0,
                magRaw = 0.01,
                mag = 0.01,
                returnLossDb = -40.0,
                phaseDeg = 0.0,
                swr = 1.02,
                r = 50.5,
                x = 0.4,
                zMag = 50.5,
            )
        }
        assertTrue(TinyDsp.detectS11Resonances(flatLoad).isEmpty())
    }

    @Test
    fun `y-scale cycle enums wrap cleanly`() {
        assertEquals(SwrScaleMode.MAX_3, SwrScaleMode.AUTO.next())
        assertEquals(SwrScaleMode.MAX_6, SwrScaleMode.MAX_3.next())
        assertEquals(SwrScaleMode.MAX_10, SwrScaleMode.MAX_6.next())
        assertEquals(SwrScaleMode.AUTO, SwrScaleMode.MAX_10.next())

        assertEquals(DbScaleMode.DB_30, DbScaleMode.AUTO.next())
        assertEquals(DbScaleMode.DB_60, DbScaleMode.DB_30.next())
        assertEquals(DbScaleMode.AUTO, DbScaleMode.DB_60.next())
    }
}
