package com.charliepup.charlieev

import com.charliepup.charlieev.core.Kind
import com.charliepup.charlieev.core.Sample
import com.charliepup.charlieev.core.SessionStats
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import kotlin.math.sin

/** Each drive or charge is two small files on the phone: a summary and a spreadsheet-friendly list of samples. */
class History(private val dir: File) {
    val sessions = MutableStateFlow<List<SessionStats>>(emptyList())

    init { dir.mkdirs(); reload() }

    fun csv(s: SessionStats) = File(dir, "${s.start}.csv")
    private fun meta(s: SessionStats) = File(dir, "${s.start}.json")

    @Synchronized fun sample(s: SessionStats, x: Sample) {
        val f = csv(s)
        if (!f.exists()) f.writeText("time_ms,charge_pct,power_kw,speed_kmh,battery_min_c,battery_max_c,outside_c\n")
        f.appendText(listOf(x.t, x.soc, "%.2f".format(java.util.Locale.US, x.kw), x.kmh, x.tMin, x.tMax, x.outC).joinToString(",") { it?.toString() ?: "" } + "\n")
        // The summary is kept up to date, so nothing is lost if the phone stops the app mid-drive.
        write(s)
    }

    @Synchronized fun end(s: SessionStats) { if (s.trivial) { csv(s).delete(); meta(s).delete() } else write(s); reload() }
    @Synchronized fun delete(s: SessionStats) { csv(s).delete(); meta(s).delete(); reload() }

    private fun write(s: SessionStats) {
        val j = JSONObject().put("kind", s.kind.name).put("start", s.start).put("end", s.end).put("socStart", s.socStart).put("socEnd", s.socEnd)
            .put("out", s.kwhOut).put("in", s.kwhIn).put("km", s.km).put("peakOut", s.peakOutKw).put("peakIn", s.peakInKw).put("dc", s.dc)
            .put("tempStart", s.tempStart).put("tempEnd", s.tempEnd)
        val tmp = File(dir, "${s.start}.tmp"); tmp.writeText(j.toString()); tmp.renameTo(meta(s))
    }

    private fun reload() {
        sessions.value = (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
            try {
                val j = JSONObject(f.readText())
                fun d(k: String) = if (j.isNull(k)) null else j.getDouble(k)
                SessionStats(Kind.valueOf(j.getString("kind")), j.getLong("start"), j.getLong("end"), d("socStart"), d("socEnd"), d("out") ?: 0.0, d("in") ?: 0.0,
                    d("km") ?: 0.0, d("peakOut") ?: 0.0, d("peakIn") ?: 0.0, j.optBoolean("dc"), d("tempStart"), d("tempEnd"))
            } catch (_: Exception) { null }
        }.filter { !it.trivial }.sortedByDescending { it.start }
    }

    fun samples(s: SessionStats): List<Sample> = try {
        csv(s).readLines().drop(1).mapNotNull { l ->
            val p = l.split(','); if (p.size < 7) null else Sample(p[0].toLong(), p[1].toDoubleOrNull(), p[2].toDouble(), p[3].toDoubleOrNull(), p[4].toDoubleOrNull(), p[5].toDoubleOrNull(), p[6].toDoubleOrNull())
        }
    } catch (_: Exception) { emptyList() }

    /** From the last drives; the fallback is 3.3 mi/kWh. */
    fun usualKmPerKwh(): Double {
        val d = sessions.value.filter { it.kind == Kind.DRIVE && it.km > 3 }.take(15)
        val kwh = d.sumOf { it.netKwh }
        return if (kwh > 1) (d.sumOf { it.km } / kwh).coerceIn(2.0, 10.0) else 5.3
    }

    /** Made-up sessions for the demo car. */
    @Synchronized fun fillDemo(now: Long) {
        dir.listFiles()?.forEach { it.delete() }
        fun make(k: Kind, hoursAgo: Double, minutes: Int, soc: Double, dc: Boolean) {
            val start = now - (hoursAgo * 3_600_000).toLong()
            var s = SessionStats(k, start, start, soc, soc, dc = dc, tempStart = 14.0)
            val step = 15_000L
            for (i in 0..minutes * 4) {
                val x = i / (minutes * 4.0)
                val kw = if (k == Kind.DRIVE) 15 + 22 * sin(i / 5.0) + 9 * sin(i / 1.7) else if (dc) -(205 - 120 * x * x + 6 * sin(i / 3.0)) else -10.6
                val kmh = if (k == Kind.DRIVE) (70 + 34 * sin(i / 17.0)).coerceAtLeast(0.0) else 0.0
                val h = step / 3_600_000.0
                val socNow = s.socEnd!! - kw * h / 84 * 100
                val temp = 14.0 + x * if (dc) 22 else 7
                s = s.copy(end = start + i * step, kwhOut = s.kwhOut + maxOf(kw, 0.0) * h, kwhIn = s.kwhIn + maxOf(-kw, 0.0) * h, km = s.km + kmh * h,
                    socEnd = socNow, peakOutKw = maxOf(s.peakOutKw, kw), peakInKw = maxOf(s.peakInKw, -kw), tempEnd = temp)
                csv(s).let { f -> if (i == 0) f.writeText("time_ms,charge_pct,power_kw,speed_kmh,battery_min_c,battery_max_c,outside_c\n")
                    f.appendText("${s.end},${"%.1f".format(java.util.Locale.US, socNow)},${"%.2f".format(java.util.Locale.US, kw)},$kmh,$temp,${temp + 3},4.0\n") }
            }
            write(s)
        }
        make(Kind.DRIVE, 3.0, 34, 78.0, false); make(Kind.CHARGE, 21.0, 19, 18.0, true); make(Kind.DRIVE, 23.5, 71, 62.0, false); make(Kind.CHARGE, 40.0, 190, 41.0, false)
        reload()
    }
}
