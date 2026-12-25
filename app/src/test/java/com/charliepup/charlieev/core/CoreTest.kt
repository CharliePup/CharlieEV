package com.charliepup.charlieev.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private var now = 1_000_000L
    private fun hex(s: String) = Frames.bytes(s.replace(" ", ""))

    @Test fun joinsLongAnswersAndIgnoresNoise() {
        val payload = ByteArray(62) { it.toByte() }.also { it[0] = 0x62 }
        val text = "SEARCHING...\r" + SimCar.frames(0x7EC, payload)
        val r = Frames.parse(text, 0x7EC) as Reply.Data
        assertArrayEquals(payload, r.bytes)
        assertEquals(9, Frames.frameCount(62))
        assertEquals(1, Frames.frameCount(7)); assertEquals(2, Frames.frameCount(8)); assertEquals(2, Frames.frameCount(13)); assertEquals(3, Frames.frameCount(14))
        // The number of lines printed is what frameCount says, for every length.
        for (n in 1..110) assertEquals(Frames.frameCount(n), SimCar.frames(0x7EC, ByteArray(n)).split('\r').count { it.startsWith("7EC") })
    }

    @Test fun neverAcceptsDamagedAnswers() {
        val good = SimCar.frames(0x7EC, ByteArray(62)).split('\r')
        assertTrue(Frames.parse((good.take(3) + good.drop(4)).joinToString("\r"), 0x7EC) is Reply.Silent) // a frame missing in the middle
        assertTrue(Frames.parse(good.take(5).joinToString("\r"), 0x7EC) is Reply.Silent) // cut short
        assertTrue(Frames.parse("NO DATA\r>", 0x7EC) is Reply.Silent)
        assertTrue(Frames.parse("?\r>", 0x7EC) is Reply.Silent)
        assertTrue(Frames.parse("7EC\r7EC1\r7EC10\r>", 0x7EC) is Reply.Silent)
        assertTrue(Frames.parse(SimCar.frames(0x7EA, ByteArray(20)), 0x7EC) is Reply.Silent) // someone else's answer
        assertEquals(Reply.Refused(0x31), Frames.parse("7EC037F2231AAAAAAAA\r>", 0x7EC))
        // "Wait" then the answer
        val r = Frames.parse("7EC037F2278AAAAAAAA\r7EC04620101FFAAAAAA\r>", 0x7EC) as Reply.Data
        assertEquals(4, r.bytes.size)
    }

    /** Hand-made bytes, not the simulator, so a mistake shared by both can't hide. */
    @Test fun decodesMainBatteryPage() {
        val d = ByteArray(59)
        d[4] = 150.toByte(); d[9] = 0xC1.toByte(); d[10] = 0xF8.toByte(); d[11] = 0x30 // -2000 -> -200.0 A
        d[12] = 0x1B; d[13] = 0x58 // 7000 -> 700.0 V
        d[14] = 25; d[15] = (-5).toByte(); d[23] = 200.toByte(); d[25] = 198.toByte(); d[29] = 144.toByte()
        d[53] = 0xFF.toByte(); d[54] = 0x9C.toByte()
        val s = Snapshot().plus(Ioniq5.decode(Ioniq5.MAIN, d), now)
        assertEquals(75.0, s[Sig.SOC_BMS]!!, 0.0); assertEquals(-200.0, s[Sig.PACK_A]!!, 0.0)
        assertEquals(-140.0, s.powerKw!!, 1e-9); assertTrue(s.flag(Sig.CHARGING)); assertTrue(s.flag(Sig.PLUG_DC)); assertFalse(s.flag(Sig.PLUG_AC))
        assertEquals(-5.0, s[Sig.TEMP_MIN]!!, 0.0); assertEquals(40.0, s.cellDeltaMv!!, 1e-6); assertEquals(14.4, s[Sig.AUX_V]!!, 1e-9); assertEquals(-100.0, s[Sig.RPM_A]!!, 0.0)
    }

    @Test fun cellsFollowTheCarsOwnMap() {
        val d = ByteArray(36) { 190.toByte() }; d[0] = 0xFF.toByte(); d[1] = 0xFF.toByte(); d[2] = 0xF0.toByte(); d[3] = 0
        val c = Ioniq5.decode(Ioniq5.CELLS[5], d).cells
        assertEquals((160..179).toList(), c.keys.toList()); assertEquals(3.8, c[160]!!, 1e-9)
    }

    @Test fun shortAnswersNeverCrash() { for (a in Ioniq5.all) for (n in 0..60) Ioniq5.decode(a, ByteArray(n) { 0x55 }) }

    @Test fun energyFigureOnlyBelievedWhenItFits() {
        val d = ByteArray(43); d[31] = 100 // 50 %
        fun set(kwh: Double) { val r = (kwh * 500).toInt(); d[28] = (r shr 8).toByte(); d[29] = r.toByte() }
        set(41.0); assertEquals(41.0, Ioniq5.decode(Ioniq5.PACK2, d).values[Sig.ENERGY_KWH]!!, 0.01)
        set(2.0); assertEquals(42.0, Ioniq5.decode(Ioniq5.PACK2, d).values[Sig.ENERGY_KWH]!!, 0.01)
    }

    @Test fun odometerInMilesOrKm() {
        assertEquals(1000 * 1.609344, Ioniq5.decode(Ioniq5.ODO, hex("000000000000 000000 0003E8")).values[Sig.ODO_KM]!!, 1e-6)
        assertEquals(1000.0, Ioniq5.decode(Ioniq5.ODO, hex("000000000000 0003E8 00026D")).values[Sig.ODO_KM]!!, 1e-6)
    }

    @Test fun faultCodes() {
        assertEquals("P1A90-96", Faults.code(0x1A, 0x90, 0x96)); assertEquals("C1234-00", Faults.code(0x52, 0x34, 0)); assertEquals("U0121-00", Faults.code(0xC1, 0x21, 0))
        val f = Faults.parse(hex("5902FF 1A9096 09 403511 50 C12100 08"))!!
        assertEquals(listOf("P1A90-96", "U0121-00"), f.map { it.code }); assertTrue(f[0].active); assertEquals("Stored", f[1].label)
        assertNull(Faults.parse(hex("7F1911"))); assertEquals(0, Faults.parse(hex("5902FF"))!!.size)
    }

    /** The whole chain against the pretend car, for ten minutes of driving. */
    @Test fun drivesWithTheSimulator() = runBlocking {
        val sim = SimCar({ now }, delay = { now += it })
        val elm = ElmClient(sim); elm.init()
        val plan = Schedule(); val guard = SleepGuard(); var s = Snapshot(); var done: SessionStats? = null; var samples = 0
        val rec = Recorder({ _, _ -> samples++ }) { done = it }
        var tx = -1; val end = now + 600_000; var worst = 0L; var lastMain = now
        while (now < end) {
            val a = plan.next(now, tx) ?: run { now += 50; null } ?: continue
            val r = elm.read(a.tx, a.did); tx = a.tx
            assertTrue("$a $r", r is Reply.Data); plan.done(a, now, true)
            s = s.plus(Ioniq5.decode(a, (r as Reply.Data).bytes), now)
            if (a == Ioniq5.MAIN) { worst = maxOf(worst, now - lastMain); lastMain = now; rec.update(s, now) }
            assertFalse(guard.shouldSleep(s, now, true))
        }
        assertEquals(192, s.cells.size); assertEquals(16, s.moduleTemps.size)
        for (t in Tile.entries) if (t != Tile.CHARGE) assertNotEquals("${t.name} has no value", "–", t.view(TileData(s, rec.current, Units(), now)).value)
        assertTrue("power refreshed at worst every $worst ms", worst < 4000)
        rec.finish(); val d = done!!
        assertEquals(Kind.DRIVE, d.kind); assertTrue(d.km in 8.0..12.5); assertTrue(d.netKwh in 1.0..5.0); assertTrue(d.kwhIn > 0); assertTrue(samples in 100..125)
        println("sim drive: %.1f km %.2f kWh, worst power refresh %d ms".format(d.km, d.netKwh, worst))
    }

    @Test fun onlyEverReads() = runBlocking {
        val sim = SimCar({ now }); val elm = ElmClient(sim); elm.init(); elm.volts()
        for (a in Ioniq5.all + Ioniq5.extraForLog) elm.read(a.tx, a.did)
        val got = ArrayList<ModuleResult>(); Faults.scan(elm) { _, r -> got += r }
        val unit = Inspect.chargingUnit(elm)!!; assertEquals(listOf("DEMO-PART-01", "DEMO 1.0", "2026-03-14"), unit.map { it.value })
        val q = Inspect.quick(elm); assertTrue(q.answered); assertEquals(listOf("DEMO-CAL"), q.calibration); assertEquals(0, q.stored.size + q.pending.size)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { elm.basic(0x7E2, "04") } } // 04 would clear codes
        assertEquals(1, got.sumOf { it.faults.size }) // the never-run test isn't shown as a fault
        assertTrue(sim.asked.all { it.startsWith("AT") || it.startsWith("22") || it in setOf("1902FF", "03", "07", "0904") })
    }

    private fun charging(kw: Double) = Snapshot(mapOf(Sig.PACK_V to 700.0, Sig.PACK_A to kw * 1000 / 700, Sig.CHARGING to if (kw < 0) 1.0 else 0.0, Sig.PLUG_DC to 1.0, Sig.SOC to 40.0, Sig.GEAR to 0.0, Sig.IGNITION to 0.0, Sig.SPEED_KMH to 0.0).mapValues { Reading(it.value, now) })

    @Test fun recordsAChargeAndForgivesAShortPause() {
        val ends = ArrayList<SessionStats>(); val r = Recorder(onEnd = { ends += it })
        fun run(kw: Double, sec: Int) = repeat(sec) { now += 1000; r.update(charging(kw), now) }
        run(-100.0, 360); run(0.0, 30); run(-100.0, 360); assertEquals(0, ends.size); run(0.0, 90)
        assertEquals(1, ends.size); assertEquals(20.0, ends[0].kwhIn, 0.3); assertTrue(ends[0].dc); assertEquals(Kind.CHARGE, ends[0].kind)
    }

    @Test fun aHoleInTheDataIsNotCountedAsEnergy() {
        val r = Recorder(); repeat(5) { now += 1000; r.update(charging(-100.0), now) }
        val before = r.current!!.kwhIn; now += 200_000; r.update(charging(-100.0), now)
        assertTrue(r.current!!.kwhIn - before < 0.3)
    }

    @Test fun sleepsWhenTheCarIsOff() {
        val g = SleepGuard(); fun off() = Snapshot(mapOf(Sig.IGNITION to Reading(0.0, now)))
        assertFalse(g.shouldSleep(off(), now, true)); now += 50_000; assertTrue(g.shouldSleep(off(), now, true))
        g.reset(); var n = 0; while (!g.shouldSleep(Snapshot(), now, false)) n++; assertEquals(11, n)
        g.reset(); assertFalse(g.shouldSleep(charging(-7.0), now, true)); now += 100_000; assertFalse(g.shouldSleep(charging(-7.0), now, true))
    }

    @Test fun staysAwakeInTrafficEvenIfIgnitionIsUnreadable() {
        fun at(vararg v: Pair<Sig, Double>) = Snapshot(v.associate { it.first to Reading(it.second, now) })
        for (s in listOf<() -> Snapshot>({ at(Sig.GEAR to 5.0, Sig.IGNITION to 0.0) }, { at(Sig.RELAY to 1.0, Sig.GEAR to 0.0) })) {
            val g = SleepGuard(); repeat(400) { now += 1000; assertFalse(g.shouldSleep(s(), now, true)) }
        }
    }

    @Test fun onlyTheLowTireIsFlagged() {
        val s = Snapshot(mapOf(Sig.PSI_FL to 36.0, Sig.PSI_FR to 36.0, Sig.PSI_RL to 35.0, Sig.PSI_RR to 27.0).mapValues { Reading(it.value, now) })
        assertEquals(listOf(Level.NORMAL, Level.NORMAL, Level.NORMAL, Level.ALERT), Tile.TIRES.view(TileData(s, null, Units(), now)).corners.map { it.second })
    }

    @Test fun versions() {
        assertTrue(Version.newer("v0.3.14", "0.3.9")); assertTrue(Version.newer("0.4", "0.3.99")); assertTrue(Version.newer("1.0.1", "1.0"))
        assertFalse(Version.newer("0.3.9", "0.3.9")); assertFalse(Version.newer("0.3.9", "0.3.10")); assertFalse(Version.newer("1.0", "1.0.0")); assertFalse(Version.newer("nightly", "0.3.9")); assertFalse(Version.newer("", "0.3.9"))
    }

    @Test fun basicCodes() {
        assertEquals(listOf("P0A80", "U0100"), Inspect.codes(hex("43 02 0A80 C100"), 0x43)); assertEquals(emptyList<String>(), Inspect.codes(hex("4300"), 0x43)); assertNull(Inspect.codes(hex("7F0311"), 0x43))
    }

    @Test fun timeToWarm() {
        fun p(min: Double, c: Double) = Point((min * 60_000).toLong(), 1.0, null, null, null, null, c, c, null, null)
        assertEquals(12, Trends.minutesToWarm((0..20).map { p(it * 0.5, 9.2 + it * 0.5 * 0.5454 ) })) // 14.65 at 10 min, 0.545 a minute
        assertNull(Trends.minutesToWarm((0..20).map { p(it * 0.5, 10.0) })); assertNull(Trends.minutesToWarm((0..20).map { p(it * 0.5, 22.0) })); assertNull(Trends.minutesToWarm(emptyList()))
        var l = emptyList<Point>(); repeat(2000) { now += 5000; l = Trends.add(l, charging(-7.0), now) }; assertEquals(Trends.KEEP, l.size); assertEquals(now, l.last().t)
    }

    @Test fun everySignalReadsFromTheSimulator() = runBlocking {
        val sim = SimCar({ now }, delay = { now += it }); val elm = ElmClient(sim); elm.init(); var s = Snapshot()
        for (a in Ioniq5.all) s = s.plus(Ioniq5.decode(a, (elm.read(a.tx, a.did) as Reply.Data).bytes), now)
        for (x in Signal.entries) assertNotNull(x.name, x.read(s, now))
        assertNull(Signal.POWER.read(s, now + 60_000)); assertEquals("On", Tile.LIGHTS.view(TileData(s, null, Units(), now)).value)
    }

    @Test fun staleReadingsAreMarked() {
        val s = charging(-7.0); assertFalse(Tile.POWER.view(TileData(s, null, Units(), now)).stale)
        assertTrue(Tile.POWER.view(TileData(s, null, Units(), now + 60_000)).stale)
    }

    @Test fun silentPagesAreAskedLessButNotForgotten() {
        val p = Schedule(); var tires = 0; var main = 0
        repeat(6000) { now += 200; val a = p.next(now, 0) ?: return@repeat; if (a == Ioniq5.TIRES) tires++; if (a == Ioniq5.MAIN) main++; p.done(a, now, a != Ioniq5.TIRES) }
        assertTrue("$tires", tires in 5..30); assertTrue("$main", main > 1000)
    }
}
