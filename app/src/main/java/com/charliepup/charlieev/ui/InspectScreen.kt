package com.charliepup.charlieev.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.*
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.*
import kotlinx.coroutines.launch

@Composable fun InspectScreen(st: EngineState) {
    val c = colors; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val scan by Engine.scan.collectAsState(); val unit by Engine.unit.collectAsState(); val quick by Engine.quick.collectAsState()
    val moving = !st.demo && st.snapshot.fresh(Sig.SPEED_KMH, System.currentTimeMillis()) && (st.snapshot[Sig.SPEED_KMH] ?: 0.0) > 0
    val can = (st.link == Link.LIVE || st.link == Link.ASLEEP) && !moving
    var capture by remember { mutableStateOf<String?>(null) }
    val busy = scan.running || unit.running || quick.running || capture?.startsWith("Reading") == true
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("Inspect", Modifier.padding(bottom = 0.dp))
        Text(if (moving) "Park first, then run a check." else if (!can) "Connect to the car first, with the car switched on." else "These checks only read. Nothing in the car is changed or cleared.", color = if (can) c.muted else c.draw, fontSize = 15.sp)

        Check("Fault scan", "Asks 16 of the car's computers for the faults they have stored.", R.drawable.ic_stethoscope, c.steel) {
            PillButton(if (scan.running) "Scanning ${scan.results.size} of ${Faults.modules.size}" else if (scan.results.isEmpty()) "Scan for fault codes" else "Scan again", can && !busy) { Engine.startScan(Engine.uiScope) }
            scan.problem?.let { Text(it, color = c.alert, modifier = Modifier.padding(top = 10.dp)) }
            if (scan.results.isNotEmpty() && !scan.running) ScanResult(scan.results) { code -> try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode("Hyundai Ioniq 5 ${code.replace("-", "")} fault code")))) } catch (_: Exception) {} }
        }
        Check("Quick check", "The basic check any code reader does, using the common OBD2 standard. Electric cars share little this way, so the fault scan tells you more.", R.drawable.ic_troubleshoot, c.cool) {
            PillButton(if (quick.running) "Checking" else "Run the quick check", can && !busy) { Engine.readQuick() }
            quick.problem?.let { Text(it, color = c.alert, modifier = Modifier.padding(top = 10.dp)) }
            quick.result?.let { q -> Spacer(Modifier.height(10.dp)); Fact("Stored codes", q.stored.joinToString().ifEmpty { "None" }); Fact("Pending codes", q.pending.joinToString().ifEmpty { "None" }); if (q.calibration.isNotEmpty()) Fact("Calibration", q.calibration.joinToString("\n")) }
        }
        Check("Charging unit details", "Part and software numbers of the ICCU, the unit that charges both batteries. Handy when a recall or update lists them.", R.drawable.ic_ev_station, c.regen) {
            PillButton(if (unit.running) "Reading" else "Read the details", can && !busy) { Engine.readUnit() }
            unit.problem?.let { Text(it, color = c.alert, modifier = Modifier.padding(top = 10.dp)) }
            unit.result?.let { l -> Spacer(Modifier.height(10.dp)); if (l.isEmpty()) Text("It answered, but doesn't share these numbers.", color = c.muted) else l.forEach { Fact(it.label, it.value) } }
        }
        Check("Fix wrong readings", "Make a full capture with the car on and parked, then share the log with whoever maintains the app. It has the car's raw answers, not your VIN or location.", R.drawable.ic_memory, c.draw) {
            PillButton(capture ?: "Make a full capture", can && !busy) { scope.launch { capture = "Reading"; capture = if (Engine.captureAll { i, n -> capture = "Reading $i of $n" }) "Captured. Make another" else "Interrupted. Try again" } }
            TextButton({ shareFile(ctx, Engine.writeLog(), "text/plain", "Share the car log") }) { Text("Share the car log") }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable private fun Check(title: String, about: String, icon: Int, tint: Color, content: @Composable ColumnScope.() -> Unit) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically) { Badge(icon, tint); Text(title, color = colors.ink, style = figure(20), modifier = Modifier.padding(start = 12.dp)) }
    Text(about, color = colors.muted, fontSize = 15.sp, modifier = Modifier.padding(vertical = 12.dp)); content()
}

@Composable private fun ScanResult(all: List<ModuleResult>, look: (String) -> Unit) { val c = colors
    val answered = all.count { it.problem == null }; val found = all.sumOf { it.faults.size }
    Text(if (answered == 0) "No computer answered. Switch the car on and scan again." else if (found == 0) "No faults in the $answered computers that answered." else "$found fault ${if (found == 1) "code" else "codes"} in the $answered computers that answered.", color = if (found > 0 || answered == 0) c.draw else c.regen, style = figure(17), modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
    for (r in all.sortedWith(compareByDescending<ModuleResult> { it.faults.size }.thenBy { it.problem != null })) {
        Fact(r.module.name, r.problem ?: if (r.faults.isEmpty()) "No faults" else "${r.faults.size}")
        for (f in r.faults) Row(Modifier.fillMaxWidth().clickable { look(f.code) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Text(f.code, style = figure(20), color = if (f.active) c.alert else c.draw); Text(f.label, color = c.muted, modifier = Modifier.padding(start = 12.dp).weight(1f)); Text("Look it up", color = c.steel) }
    }
    Text("Some computers don't answer on every model, and old stored codes are common on healthy cars.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
}
