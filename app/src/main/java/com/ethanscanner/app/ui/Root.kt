package com.ethanscanner.app.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ethanscanner.app.AppModel
import com.ethanscanner.app.ScanTarget
import com.ethanscanner.app.Screen
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.delay
import java.io.File
import java.util.UUID

/** Starts a scan for a given place in the vault. */
typealias StartScan = (ScanTarget) -> Unit

@Composable
fun Root(model: AppModel, unlock: (() -> Unit) -> Unit, canLock: () -> Boolean) {
    val state by model.state.collectAsStateWithLifecycle()
    val broken by model.broken.collectAsStateWithLifecycle()
    val unlocked by model.unlocked.collectAsStateWithLifecycle()
    val stack by model.stack.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(Unit) { model.messages.collect { snack.showSnackbar(it, duration = SnackbarDuration.Short) } }
    LaunchedEffect(Unit) { model.shares.collect { i -> runCatching { context.startActivity(i) }.onFailure { model.say("That app could not be opened.") } } }

    // ---- ways of getting a paper in ----
    val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) model.addFiles(GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pages.orEmpty().map { it.imageUri })
    }
    var shot by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) shot?.let { model.addFiles(listOf(it)) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { model.addFiles(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.addFiles(it) }
    val plainCamera = {
        val f = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("${UUID.randomUUID()}.jpg")
        shot = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        runCatching { camera.launch(shot!!) }.onFailure { model.say("No camera app was found.") }
        Unit
    }
    val autoScan = {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(context as Activity)
            .addOnSuccessListener { scanner.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { model.say("Automatic scanning is not available on this phone. Using the camera."); plainCamera() }
        Unit
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val startScan: StartScan = { model.target = it; choosing = true }

    // Everything, including the bottom key, moves up when the keyboard opens.
    Box(Modifier.fillMaxSize().background(Crt.Blue).imePadding()) {
        val s = state
        when {
            broken != null -> Middle("Vault error", broken + " Nothing has been deleted.")
            s == null -> Unit
            s.settings.lock && !unlocked -> {
                LaunchedEffect(Unit) { unlock { model.unlocked.value = true } }
                Middle("Locked", "Use your fingerprint, face or phone PIN to open the vault.", "Unlock") { unlock { model.unlocked.value = true } }
            }
            else -> {
                BackHandler(stack.size > 1 && busy == null) { model.back() }
                when (val at = stack.last()) {
                    Screen.Papers, Screen.Claims, Screen.Expenses -> Column {
                        val tabs = listOf(Screen.Papers, Screen.Claims, Screen.Expenses)
                        Box(Modifier.weight(1f)) { when (at) { Screen.Papers -> PapersScreen(model, s, startScan); Screen.Claims -> ClaimsScreen(model, s); else -> ExpensesScreen(model, s) } }
                        Tabs(listOf("Papers", "Claims", "Expenses"), tabs.indexOf(at)) { model.tab(tabs[it]) }
                    }
                    is Screen.Paper -> s.docs.find { it.id == at.id }?.let { key(it.id) { PaperScreen(model, s, it, startScan) } }
                    is Screen.InFolder -> s.folders.find { it.id == at.id }?.let { key(it.id) { FolderScreen(model, s, it, startScan) } }
                    is Screen.Corners -> CornersScreen(model, at)
                    is Screen.Claim -> s.cases.find { it.id == at.id }?.let { key(it.id) { ClaimScreen(model, s, it, startScan) } }
                    is Screen.EditClaim -> EditClaimScreen(model, s.cases.find { it.id == at.id })
                    Screen.Settings -> SettingsScreen(model, s, unlock, canLock)
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp, 0.dp, 12.dp, 72.dp)) {
            Say(it.visuals.message, Modifier.fillMaxWidth().background(Crt.Black).border(2.dp, Crt.Yellow).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }, Crt.Yellow)
        }
    }

    busy?.let { text ->
        Pop("Working", {}) {
            var step by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) { while (true) { delay(140); step = (step + 1) % 13 } }
            Say(text, Modifier.padding(bottom = 10.dp).semantics { liveRegion = LiveRegionMode.Polite })
            Blocks(step, 12, height = 20.dp, color = Crt.Yellow)
        }
    }

    if (choosing) Pop("Add a paper", { choosing = false }) {
        @Composable fun way(title: String, sub: String, go: () -> Unit) = Column(Modifier.fillMaxWidth().ruleBelow(Crt.Black).press { choosing = false; go() }.padding(vertical = 11.dp)) { Say(title.uppercase()); Note(sub) }
        way("Scan with camera", "Finds the edges, many pages at once") { autoScan() }
        way("Choose photos", "Bills already in your gallery") { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        way("Add a PDF or file", "E-bills and reports from the hospital") { files.launch(arrayOf("application/pdf", "image/*")) }
        way("Take a plain photo", "If automatic scanning does not work") { plainCamera() }
        Key("Cancel", Modifier.fillMaxWidth().padding(top = 14.dp), main = false) { choosing = false }
    }
}

/** One box in the middle of an otherwise empty screen. */
@Composable
fun Middle(title: String, body: String, action: String? = null, go: () -> Unit = {}) = Box(Modifier.fillMaxSize().padding(20.dp), Alignment.Center) {
    Panel(title) { Say(body); if (action != null) Key(action, Modifier.fillMaxWidth().padding(top = 18.dp), onClick = go) }
}
