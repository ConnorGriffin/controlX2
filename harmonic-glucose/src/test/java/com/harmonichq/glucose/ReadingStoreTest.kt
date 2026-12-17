package com.harmonichq.glucose

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Every reading here is made up.
@RunWith(RobolectricTestRunner::class)
class ReadingStoreTest {
    private val store = ReadingStore(ApplicationProvider.getApplicationContext(), name = null)
    private val min = 60_000L
    private val t0 = 1_700_000_000_000L

    private fun reading(minutes: Double, mgdl: Int, bound: Bound = Bound.NONE) =
        GlucoseReading((t0 + minutes * min).toLong(), mgdl, trend = null, bound = bound)

    @Test fun `the same reading posted again is stored once`() {
        store.add(reading(0.0, 120))
        assertNull(store.add(reading(1.0, 120)))
        assertNull(store.add(reading(3.9, 120)))
        assertEquals(1, store.since(0).size)
    }

    @Test fun `equal values five minutes apart are two readings`() {
        store.add(reading(0.0, 120))
        store.add(reading(5.0, 120))
        assertEquals(2, store.since(0).size)
    }

    @Test fun `a changed value soon after replaces the stored one`() {
        store.add(reading(0.0, 120))
        store.add(reading(4.5, 120))
        store.add(reading(5.0, 126))
        assertEquals(listOf(120, 126), store.since(0).map { it.mgdl })
        assertEquals(t0 + 5 * min, store.latest()!!.timeMs)
    }

    @Test fun `an older reading is dropped`() {
        store.add(reading(10.0, 120))
        assertNull(store.add(reading(5.0, 110)))
    }

    @Test fun `trend comes from the reading five minutes before`() {
        store.add(reading(0.0, 100))
        assertNull(store.latest()!!.trend)
        assertEquals(Trend.FLAT, store.add(reading(5.0, 104))!!.trend)
        assertEquals(Trend.FORTY_FIVE_UP, store.add(reading(10.0, 112))!!.trend)
        assertEquals(Trend.SINGLE_UP, store.add(reading(15.0, 124))!!.trend)
        assertEquals(Trend.DOUBLE_UP, store.add(reading(20.0, 140))!!.trend)
        assertEquals(Trend.DOUBLE_DOWN, store.add(reading(25.0, 120))!!.trend)
    }

    @Test fun `trend is unknown after a gap or at the sensor's limits`() {
        store.add(reading(0.0, 100))
        assertNull(store.add(reading(20.0, 104))!!.trend)
        assertNull(store.add(reading(25.0, 40, Bound.BELOW))!!.trend)
        assertNull(store.add(reading(30.0, 60))!!.trend)
    }

    @Test fun `readings and the latest survive a new store on the same file`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val a = ReadingStore(context, "survive.db")
        a.add(reading(0.0, 99))
        val b = ReadingStore(context, "survive.db")
        assertEquals(99, b.latest()!!.mgdl)
        assertEquals(t0, b.firstTimeMs())
    }
}
