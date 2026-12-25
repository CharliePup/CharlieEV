package com.charliepup.charlieev.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.BuildConfig
import com.charliepup.charlieev.R
import com.charliepup.charlieev.Updates
import com.charliepup.charlieev.core.Kind
import java.text.DateFormat
import java.util.Date

/** Read-only access to the contents of one repo, a year long. The page still asks which repo. */
private const val NEW_KEY = "https://github.com/settings/personal-access-tokens/new?name=CharlieEV+updates&description=Lets+the+CharlieEV+app+download+its+updates&expires_in=365&contents=read"

@Composable fun UpdateScreen(back: () -> Unit) {
    val s by Updates.state.collectAsState(); val c = colors; val act = LocalContext.current as Activity; val busy = s.busy != null
    var typing by remember { mutableStateOf("") }; var change by remember { mutableStateOf(false) }; var viaShizuku by remember { mutableStateOf(Updates.shizuku) }; var warn by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun careful(f: () -> Unit) { if (Updates.recording != null) warn = f else f() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackTo("Settings", back); Text("Updates", color = c.ink, style = figure(32))
        val r = s.ready
        if (s.hasKey) Panel {
            Row(verticalAlignment = Alignment.CenterVertically) { Badge(R.drawable.ic_download, if (r != null) c.regen else c.steel); Column(Modifier.padding(start = 12.dp)) {
                Text(if (r != null) "Version ${r.version} is ready" else if (s.checkedAt > 0) "You have the newest version" else "Version ${BuildConfig.VERSION_NAME}", color = c.ink, style = figure(18))
                Text(if (r != null) "You have ${BuildConfig.VERSION_NAME}" else if (s.checkedAt > 0) "${BuildConfig.VERSION_NAME}, checked ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.checkedAt))}" else "Not checked yet", color = c.muted, fontSize = 14.sp) } }
            if (r != null && r.notes.isNotEmpty()) Text(r.notes, color = c.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(14.dp))
            PillButton(s.busy ?: if (r != null) "Install ${r.version}" else "Check now", !busy) { if (r != null) careful { Updates.install(act) } else Updates.checkNow() }
        }
        s.problem?.let { Panel { Text(it, color = c.draw) } }
        if (!s.hasKey || change) Panel {
            Text(if (s.hasKey) "Replace the key" else "Connect to GitHub", color = c.ink, style = figure(18))
            Text("CharlieEV's repo is private, so the app needs a key that can only read it.\n\n1. Tap Make a key and sign in to GitHub.\n2. Under Repository access, choose Only select repositories and pick CharlieEV.\n3. Leave Contents on Read-only and tap Generate token.\n4. Copy the key and paste it here.", color = c.muted, fontSize = 15.sp, modifier = Modifier.padding(vertical = 10.dp))
            TextButton({ try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(NEW_KEY))) } catch (_: Exception) {} }, contentPadding = PaddingValues(0.dp)) { Text("Make a key") }
            OutlinedTextField(typing, { typing = it }, Modifier.fillMaxWidth(), label = { Text("Key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), shape = BoxShape)
            Spacer(Modifier.height(12.dp)); PillButton("Save the key", typing.isNotBlank() && !busy) { Updates.setKey(typing); typing = ""; change = false }
            Text("It stays on this phone, encrypted, and is only ever sent to GitHub.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Panel {
            val ok = remember(s) { Updates.fromPlay() }
            Row(verticalAlignment = Alignment.CenterVertically) { Badge(R.drawable.ic_electric_car, if (ok) c.regen else c.draw); Text(if (ok) "Android Auto can show CharlieEV" else "Android Auto may hide CharlieEV", color = c.ink, style = figure(18), modifier = Modifier.padding(start = 12.dp)) }
            Text(if (ok) "Android has this version down as coming from Google Play, which is what Android Auto looks for." else "Android Auto only shows apps that Android has down as coming from Google Play, and this copy isn't. Fix it reinstalls the same version. Your recordings stay.", color = c.muted, fontSize = 15.sp, modifier = Modifier.padding(vertical = 10.dp))
            if (!ok) { PillButton("Fix it", !busy) { careful { Updates.repair(act) } }; Spacer(Modifier.height(10.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f).padding(end = 12.dp)) { Text("Install with Shizuku", color = c.ink); Text("If CharlieEV disappears from Android Auto after an update, turn this on and tap Fix it. Needs the free Shizuku app.", color = c.muted, fontSize = 14.sp) }; Switch(viaShizuku, { viaShizuku = it; Updates.shizuku = it }) }
        }
        if (s.hasKey && !change) Row { TextButton({ change = true }) { Text("Replace the key") }; TextButton({ Updates.setKey(null) }) { Text("Remove the key", color = c.alert) } }
        Spacer(Modifier.height(12.dp))
    }
    warn?.let { go -> AlertDialog({ warn = null }, confirmButton = { TextButton({ warn = null; go() }) { Text("Install anyway") } }, dismissButton = { TextButton({ warn = null }) { Text("Wait") } }, title = { Text(if (Updates.recording == Kind.CHARGE) "A charge is being recorded" else "A drive is being recorded") }, text = { Text("Installing closes the app for a moment and leaves a gap in the recording.") }) }
}
