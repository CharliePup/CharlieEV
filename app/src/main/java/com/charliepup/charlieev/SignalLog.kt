package com.charliepup.charlieev

import com.charliepup.charlieev.core.Signal
import com.charliepup.charlieev.core.Snapshot
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every reading worth looking back at, one line each ten seconds, one file a day, kept for 60 days. */
class SignalLog(private val dir: File) {
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private var last = 0L
    init { dir.mkdirs() }

    @Synchronized fun add(s: Snapshot, now: Long) {
        if (now - last < 10_000) return
        last = now; write(now, Signal.entries.map { it.read(s, now) })
    }

    private fun write(now: Long, v: List<Double?>) {
        val f = File(dir, day.format(Date(now)) + ".csv")
        if (!f.exists()) {
            f.writeText("time_ms," + Signal.entries.joinToString(",") { it.name } + "\n")
            val old = day.format(Date(now - 60L * 86_400_000)); dir.listFiles()?.filter { it.name < "$old.csv" }?.forEach { it.delete() }
        }
        f.appendText("$now," + v.joinToString(",") { if (it == null) "" else "%.3f".format(Locale.US, it).trimEnd('0').trimEnd('.') } + "\n")
    }

    /** Averaged into at most [buckets] points, so a month draws as quickly as an hour. */
    @Synchronized fun read(x: Signal, from: Long, to: Long, buckets: Int = 300): List<Pair<Long, Double>> {
        val sum = DoubleArray(buckets); val n = IntArray(buckets); val w = ((to - from) / buckets).coerceAtLeast(1)
        val first = day.format(Date(from)) + ".csv"
        for (f in dir.listFiles().orEmpty().filter { it.name >= first }.sortedBy { it.name }) f.bufferedReader().use { r ->
            val col = r.readLine()?.split(',')?.indexOf(x.name) ?: -1
            if (col > 0) r.forEachLine { l ->
                val p = l.split(','); val t = p[0].toLongOrNull() ?: return@forEachLine; val v = p.getOrNull(col)?.toDoubleOrNull() ?: return@forEachLine
                if (t in from until to) { val i = ((t - from) / w).toInt().coerceAtMost(buckets - 1); sum[i] += v; n[i]++ }
            }
        }
        return (0 until buckets).filter { n[it] > 0 }.map { from + it * w + w / 2 to sum[it] / n[it] }
    }

    /** Made-up days for the demo car. */
    @Synchronized fun fillDemo(now: Long) {
        dir.listFiles()?.forEach { it.delete() }
        var t = now - 26 * 3_600_000L; var soc = 58.0
        while (t < now) {
            val hour = ((now - t) / 3_600_000.0); val driving = hour in 24.0..25.0 || hour in 8.0..8.7 || hour < 0.6; val charging = hour in 20.0..20.3
            if (driving || charging) {
                val k = t / 60_000.0; val kw = if (charging) -165 + 20 * Math.sin(k / 4) else 16 + 24 * Math.sin(k) + 9 * Math.sin(k * 3.1); val kmh = if (charging) 0.0 else 72 + 34 * Math.sin(k / 3)
                soc = (soc - kw / 84 * 100 / 60).coerceIn(8.0, 82.0); val c = 17 + 9 * Math.sin(hour / 4) * Math.sin(hour / 4) + if (charging) 9 else 0; val v = 640 + soc * 1.2
                write(t, Signal.entries.map { when (it) {
                    Signal.CHARGE -> soc; Signal.TRUE_CHARGE -> soc * .96; Signal.ENERGY -> soc * .84; Signal.POWER -> kw; Signal.VOLTAGE -> v; Signal.CURRENT -> kw * 1000 / v
                    Signal.CELL_HIGH -> v / 192 + .02; Signal.CELL_LOW -> v / 192 - .02; Signal.CELL_SPREAD -> 40.0; Signal.ISOLATION -> 1000.0
                    Signal.TEMP_LOW -> c; Signal.TEMP_HIGH -> c + 3; Signal.HEATER -> c + 7; Signal.AUX_V -> 14.4 + .2 * Math.sin(k); Signal.AUX_SOC -> 88 + 3 * Math.sin(k / 9)
                    Signal.SPEED -> kmh; Signal.PEDAL -> kw.coerceAtLeast(0.0); Signal.REAR_RPM -> kmh * 87; Signal.FRONT_RPM -> if (kw > 25) kmh * 86 else 0.0
                    Signal.REGEN -> 198.0; Signal.DRAW -> 239.0; Signal.TIRE_FL, Signal.TIRE_FR -> 36.2; Signal.TIRE_RL -> 35.2; Signal.TIRE_RR -> 31.4 - hour / 40; Signal.OUTSIDE -> 4.0; Signal.CABIN -> 21.0
                } })
            }
            t += 60_000
        }
    }
}
