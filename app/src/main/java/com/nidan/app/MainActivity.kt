package com.nidan.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nidan.app.backend.*
import com.nidan.app.clinical.ClinicalEngine
import com.nidan.app.clinical.MedicationSpec
import com.nidan.app.clinical.SafetyStatus
import com.nidan.app.ui.designsystem.*
import com.nidan.app.ui.screens.DebugConsoleScreen
import com.nidan.app.ui.screens.OutboundPreviewDialog
import com.nidan.app.ui.screens.SettingsScreen
import com.nidan.app.ui.screens.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Clinical screen protection per security spec
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            NidanApp()
        }
    }
}

@Composable
fun NidanApp() {
    val context = LocalContext.current
    val repository = remember { CaseRepository(context) }

    var accent by remember { mutableStateOf(repository.loadAccent()) }
    LaunchedEffect(accent) {
        NidanTokens.Accent = Color(accent.colorHex)
    }

    var engineMode by remember { mutableStateOf(repository.loadEngineMode()) }
    var autoGrab by remember { mutableStateOf(repository.loadAutoGrab()) }
    var templates by remember { mutableStateOf(repository.loadTemplates()) }
    var caseLog by remember { mutableStateOf(repository.loadCases()) }

    val tabs = remember {
        listOf(
            NidanTabItem("intake", "Intake", Icons.Rounded.Mic),
            NidanTabItem("workup", "Workup", Icons.Rounded.FactCheck),
            NidanTabItem("dx", "Diagnosis", Icons.Rounded.MonitorHeart),
            NidanTabItem("rx", "Rx", Icons.Rounded.Medication),
            NidanTabItem("log", "Log", Icons.Rounded.History)
        )
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showBrowserOverlay by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showDebugConsole by remember { mutableStateOf(false) }
    var pendingPreviewQuery by remember { mutableStateOf<BuiltAiQuery?>(null) }
    var selectedCaseDetail by remember { mutableStateOf<ClinicalCaseRecord?>(null) }

    var patient by remember {
        mutableStateOf(
            PatientInput(caseNumber = repository.nextCaseNumber(caseLog))
        )
    }

    // Per-stage AI Mode results
    var intakeResult by remember { mutableStateOf<ParsedIntakeTriage?>(null) }
    var workupResult by remember { mutableStateOf<ParsedWorkup?>(null) }
    var diagnosisResult by remember { mutableStateOf<ParsedDiagnosis?>(null) }
    var rxResult by remember { mutableStateOf<ParsedRx?>(null) }
    var followUpInput by remember { mutableStateOf("") }

    // Per-stage statuses & debug log
    val stageStatuses = remember {
        mutableStateMapOf(
            NidanStage.INTAKE_TRIAGE to SearchStatus.IDLE,
            NidanStage.WORKUP to SearchStatus.IDLE,
            NidanStage.DIAGNOSIS to SearchStatus.IDLE,
            NidanStage.TREATMENT_RX to SearchStatus.IDLE,
            NidanStage.FOLLOWUP_QA to SearchStatus.IDLE
        )
    }
    var statusBannerText by remember { mutableStateOf("Google AI Mode backend ready") }
    var activeStatusStage by remember { mutableStateOf(NidanStage.INTAKE_TRIAGE) }
    var debugEntries by remember { mutableStateOf(listOf<AiDebugEntry>()) }
    var lastSubmittedQueryByStage by remember { mutableStateOf(mapOf<NidanStage, BuiltAiQuery>()) }

    // Log filters
    var logSearch by remember { mutableStateOf("") }
    var logFilterDays by remember { mutableIntStateOf(0) } // 0 = All, 1 = Today, 7 = 7d

    val webViewHolder = remember {
        GoogleAiModeWebViewHolder(
            onStatusChange = { stage, status, detail ->
                stageStatuses[stage] = status
                activeStatusStage = stage
                statusBannerText = detail
                if (status == SearchStatus.NEEDS_USER_ACTION) {
                    showBrowserOverlay = true
                }
            },
            onResultExtracted = { stage, url, rawText, durationMs ->
                when (stage) {
                    NidanStage.INTAKE_TRIAGE -> {
                        intakeResult = AiModeResponseParser.parseIntakeTriage(rawText)
                    }
                    NidanStage.WORKUP -> {
                        workupResult = AiModeResponseParser.parseWorkup(rawText)
                    }
                    NidanStage.DIAGNOSIS -> {
                        diagnosisResult = AiModeResponseParser.parseDiagnosis(rawText)
                    }
                    NidanStage.TREATMENT_RX -> {
                        rxResult = AiModeResponseParser.parseRx(rawText)
                    }
                    NidanStage.FOLLOWUP_QA -> {
                        val existing = diagnosisResult ?: ParsedDiagnosis(
                            primaryName = "Active Case",
                            icd10Code = "R69",
                            probabilityPct = 65
                        )
                        val concise = rawText.trim().take(700)
                        diagnosisResult = existing.copy(
                            followUpInsights = (listOf(concise) + existing.followUpInsights).take(5)
                        )
                    }
                }
                val q = lastSubmittedQueryByStage[stage]
                val entry = AiDebugEntry(
                    id = UUID.randomUUID().toString(),
                    timestampMs = System.currentTimeMillis(),
                    stage = stage,
                    scrubbedQuery = q?.scrubbedQuery ?: "(manual browser grab)",
                    url = url,
                    status = SearchStatus.PARSED,
                    responseChars = rawText.length,
                    snippet = rawText.take(360),
                    durationMs = durationMs
                )
                debugEntries = (listOf(entry) + debugEntries).take(40)
                Toast.makeText(context, "${stage.label} updated from AI Mode", Toast.LENGTH_SHORT).show()
            }
        )
    }

    LaunchedEffect(autoGrab) {
        webViewHolder.autoGrabEnabled = autoGrab
    }

    DisposableEffect(Unit) {
        onDispose { webViewHolder.stopPolling() }
    }

    fun launchQueryForStage(stage: NidanStage, customFollowUp: String = "", openBrowserImmediately: Boolean = false) {
        val built = QueryTemplateEngine.buildQuery(
            stage = stage,
            patient = patient,
            templates = templates,
            engineMode = engineMode,
            intakeResult = intakeResult,
            workupResult = workupResult,
            diagnosisResult = diagnosisResult,
            followUpQuestion = customFollowUp
        )
        lastSubmittedQueryByStage = lastSubmittedQueryByStage + (stage to built)
        debugEntries = (listOf(
            AiDebugEntry(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                stage = stage,
                scrubbedQuery = built.scrubbedQuery,
                url = built.url,
                status = SearchStatus.QUEUED,
                responseChars = 0,
                snippet = "Dispatched to ${engineMode.label}…"
            )
        ) + debugEntries).take(40)

        webViewHolder.startSearch(stage, built.url)
        if (openBrowserImmediately) showBrowserOverlay = true
    }

    fun previewStageSearch(stage: NidanStage, customFollowUp: String = "") {
        pendingPreviewQuery = QueryTemplateEngine.buildQuery(
            stage = stage,
            patient = patient,
            templates = templates,
            engineMode = engineMode,
            intakeResult = intakeResult,
            workupResult = workupResult,
            diagnosisResult = diagnosisResult,
            followUpQuestion = customFollowUp
        )
    }

    // Speech recognition launcher for Tab 1 Hero Mic
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val combined = if (patient.transcript.isBlank()) spoken else "${patient.transcript.trim()} $spoken"
                patient = patient.copy(transcript = combined)
            }
        }
    }

    val resolvedWeightKg = QueryTemplateEngine.resolveWeightKg(patient)
    val abnormalFlags = patient.abnormalFlags()
    val currentStageStatus = stageStatuses[activeStatusStage] ?: SearchStatus.IDLE
    val providerDotColor = when (currentStageStatus) {
        SearchStatus.PARSED, SearchStatus.IDLE -> NidanTokens.Success
        SearchStatus.QUEUED, SearchStatus.LOADING, SearchStatus.EXTRACTING -> NidanTokens.Accent
        SearchStatus.NEEDS_USER_ACTION -> NidanTokens.Warning
        SearchStatus.ERROR -> NidanTokens.Danger
    }

    val saveCurrentCase = {
        val dx = diagnosisResult
        val rx = rxResult
        val record = ClinicalCaseRecord(
            id = UUID.randomUUID().toString(),
            caseNumber = patient.caseNumber,
            timestampMs = System.currentTimeMillis(),
            patientSummary = "${patient.ageLabel()} ${patient.sex}" + if (patient.pregnant) " P" else "",
            primaryDiagnosis = dx?.primaryName?.ifBlank { "Pending AI Dx" } ?: "Pending AI Dx",
            icd10 = dx?.icd10Code?.ifBlank { "R69" } ?: "R69",
            severityLabel = rx?.severityLabel ?: "Pending",
            transcript = patient.transcript
        )
        val updated = listOf(record) + caseLog.filterNot { it.caseNumber == record.caseNumber }
        caseLog = updated
        repository.saveCases(updated)
        Toast.makeText(context, "Case #${record.caseNumber} saved locally", Toast.LENGTH_SHORT).show()
    }

    val startNewCase = {
        val nextNum = repository.nextCaseNumber(caseLog)
        patient = PatientInput(caseNumber = nextNum, transcript = "")
        intakeResult = null
        workupResult = null
        diagnosisResult = null
        rxResult = null
        NidanStage.entries.forEach { stageStatuses[it] = SearchStatus.IDLE }
        statusBannerText = "New case #$nextNum ready"
        selectedTab = 0
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(NidanTokens.Accent.copy(alpha = 0.20f), Color.Black),
                    radius = 950f
                )
            )
    ) {
        // Main 5-tab workspace
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            // Global Glass Top Bar (GL-01..GL-05)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(NidanTokens.Accent))
                    Spacer(Modifier.width(8.dp))
                    Text("NIDAN", color = Color.White, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "#${patient.caseNumber} · ${patient.ageLabel()} ${patient.sex}",
                        color = NidanTokens.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, providerDotColor.copy(alpha = 0.5f), CircleShape)
                            .clickable { showBrowserOverlay = true }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(providerDotColor))
                        Spacer(Modifier.width(5.dp))
                        Text("AI Mode", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                    IconButton(
                        onClick = { showSettings = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Compact live status strip when backend is active or needs attention
            if (currentStageStatus != SearchStatus.IDLE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { showBrowserOverlay = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${activeStatusStage.label}: $statusBannerText",
                        color = NidanTokens.TextPrimary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(currentStageStatus)
                }
                Spacer(Modifier.height(6.dp))
            }

            // Tab Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = NidanTokens.ScreenGutter),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> IntakeTabContent(
                        patient = patient,
                        resolvedWeightKg = resolvedWeightKg,
                        abnormalFlags = abnormalFlags,
                        intakeResult = intakeResult,
                        intakeStatus = stageStatuses[NidanStage.INTAKE_TRIAGE] ?: SearchStatus.IDLE,
                        onUpdatePatient = { patient = it },
                        onMicTap = {
                            val langTag = when (patient.language) {
                                "MR" -> "mr-IN"
                                "HI" -> "hi-IN"
                                else -> "en-IN"
                            }
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak clinical findings…")
                            }
                            try {
                                speechLauncher.launch(intent)
                            } catch (_: Exception) {
                                Toast.makeText(context, "Speech recognizer not available on device", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenBrowser = { showBrowserOverlay = true }
                    )

                    1 -> WorkupTabContent(
                        workupResult = workupResult,
                        status = stageStatuses[NidanStage.WORKUP] ?: SearchStatus.IDLE,
                        onRunWorkupSearch = { previewStageSearch(NidanStage.WORKUP) },
                        onToggleQuestion = { qId ->
                            val current = workupResult ?: return@WorkupTabContent
                            workupResult = current.copy(
                                questions = current.questions.map { q ->
                                    if (q.id == qId) q.copy(asked = !q.asked) else q
                                }
                            )
                        },
                        onUpdateQuestionAnswer = { qId, ans ->
                            val current = workupResult ?: return@WorkupTabContent
                            workupResult = current.copy(
                                questions = current.questions.map { q ->
                                    if (q.id == qId) q.copy(answerNote = ans, asked = true) else q
                                }
                            )
                        },
                        onOpenBrowser = { showBrowserOverlay = true }
                    )

                    2 -> DiagnosisTabContent(
                        diagnosisResult = diagnosisResult,
                        status = stageStatuses[NidanStage.DIAGNOSIS] ?: SearchStatus.IDLE,
                        followUpInput = followUpInput,
                        onFollowUpChange = { followUpInput = it },
                        onRunDiagnosisSearch = { previewStageSearch(NidanStage.DIAGNOSIS) },
                        onRunFollowUpSearch = {
                            if (followUpInput.isNotBlank()) {
                                launchQueryForStage(NidanStage.FOLLOWUP_QA, customFollowUp = followUpInput)
                                followUpInput = ""
                            }
                        },
                        onOpenBrowser = { showBrowserOverlay = true }
                    )

                    3 -> RxTabContent(
                        patient = patient,
                        resolvedWeightKg = resolvedWeightKg,
                        rxResult = rxResult,
                        status = stageStatuses[NidanStage.TREATMENT_RX] ?: SearchStatus.IDLE,
                        onRunRxSearch = { previewStageSearch(NidanStage.TREATMENT_RX) },
                        onToggleSubstitute = { medId ->
                            val current = rxResult ?: return@RxTabContent
                            rxResult = current.copy(
                                medications = current.medications.map { m ->
                                    if (m.spec.id == medId) m.copy(useSubstitute = !m.useSubstitute) else m
                                }
                            )
                        },
                        onOpenBrowser = { showBrowserOverlay = true },
                        onCopyRx = { text ->
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("NIDAN Rx", text))
                            Toast.makeText(context, "Prescription copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        onShareRx = { text ->
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(share, "Share NIDAN Rx"))
                        }
                    )

                    4 -> LogTabContent(
                        cases = caseLog,
                        searchQuery = logSearch,
                        filterDays = logFilterDays,
                        onSearchChange = { logSearch = it },
                        onFilterDaysChange = { logFilterDays = it },
                        onSaveCurrent = saveCurrentCase,
                        onSelectCase = { selectedCaseDetail = it }
                    )
                }
                Spacer(Modifier.height(155.dp))
            }
        }

        // Bottom Action Dock + Floating Liquid Glass Nav Pill
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        when (selectedTab) {
                            0 -> previewStageSearch(NidanStage.INTAKE_TRIAGE)
                            1 -> {
                                previewStageSearch(NidanStage.WORKUP)
                            }
                            2 -> {
                                previewStageSearch(NidanStage.DIAGNOSIS)
                            }
                            3 -> {
                                previewStageSearch(NidanStage.TREATMENT_RX)
                            }
                            else -> startNewCase()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                    shape = CircleShape
                ) {
                    Icon(
                        when (selectedTab) {
                            4 -> Icons.Rounded.Add
                            else -> Icons.Rounded.AutoAwesome
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when (selectedTab) {
                            0 -> "1st Search · Triage"
                            1 -> "2nd Search · Workup"
                            2 -> "3rd Search · Diagnosis"
                            3 -> "4th Search · Rx Plan"
                            else -> "New Case"
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                if (selectedTab in 0..2) {
                    FilledTonalIconButton(
                        onClick = { selectedTab = (selectedTab + 1).coerceAtMost(4) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Rounded.ArrowForward, contentDescription = "Next tab", modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            FloatingNavPill(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it }
            )
        }

        // Persistent In-App Google AI Mode WebView (1dp hidden when minimized, full-screen when open)
        val browserModifier = if (showBrowserOverlay) {
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding()
        } else {
            Modifier
                .size(1.dp)
                .alpha(0.01f)
                .align(Alignment.TopStart)
        }

        Column(modifier = browserModifier) {
            if (showBrowserOverlay) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F0F12))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { showBrowserOverlay = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close browser", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            "Google AI Mode Browser",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            statusBannerText,
                            color = NidanTokens.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = {
                            val targetStage = when (selectedTab) {
                                0 -> NidanStage.INTAKE_TRIAGE
                                1 -> NidanStage.WORKUP
                                2 -> NidanStage.DIAGNOSIS
                                3 -> NidanStage.TREATMENT_RX
                                else -> activeStatusStage
                            }
                            webViewHolder.extractNow(targetStage)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Grab Result", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF17171C))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { webViewHolder.goBack() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { webViewHolder.goForward() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ArrowForward, contentDescription = "Forward", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { webViewHolder.reload() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    TextButton(onClick = { webViewHolder.openSignIn() }) {
                        Text("Google Sign-In", color = NidanTokens.Info, fontSize = 11.sp)
                    }
                }
            }

            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        webViewHolder.configure(this)
                    }
                },
                update = { view -> webViewHolder.configure(view) }
            )
        }

        // Settings Screen overlay
        if (showSettings) {
            SettingsScreen(
                accent = accent,
                engineMode = engineMode,
                autoGrab = autoGrab,
                templates = templates,
                onSelectAccent = {
                    accent = it
                    repository.saveAccent(it)
                },
                onSelectEngineMode = {
                    engineMode = it
                    repository.saveEngineMode(it)
                },
                onToggleAutoGrab = {
                    autoGrab = it
                    repository.saveAutoGrab(it)
                },
                onSaveTemplates = {
                    templates = it
                    repository.saveTemplates(it)
                },
                onOpenSignIn = {
                    showSettings = false
                    webViewHolder.openSignIn()
                    showBrowserOverlay = true
                },
                onOpenDebugConsole = {
                    showSettings = false
                    showDebugConsole = true
                },
                onClearCaseLog = {
                    caseLog = emptyList()
                    repository.saveCases(emptyList())
                    Toast.makeText(context, "Case log cleared", Toast.LENGTH_SHORT).show()
                },
                onClose = { showSettings = false }
            )
        }

        // AI Debug Console overlay
        if (showDebugConsole) {
            DebugConsoleScreen(
                entries = debugEntries,
                onClear = { debugEntries = emptyList() },
                onClose = { showDebugConsole = false }
            )
        }

        // Outbound Privacy Preview Dialog
        pendingPreviewQuery?.let { preview ->
            OutboundPreviewDialog(
                builtQuery = preview,
                engineMode = engineMode,
                onDismiss = { pendingPreviewQuery = null },
                onConfirmSend = {
                    pendingPreviewQuery = null
                    launchQueryForStage(preview.stage, openBrowserImmediately = false)
                },
                onOpenInBrowser = {
                    pendingPreviewQuery = null
                    launchQueryForStage(preview.stage, openBrowserImmediately = true)
                }
            )
        }

        // Case Detail Read-Only Dialog
        selectedCaseDetail?.let { rec ->
            AlertDialog(
                onDismissRequest = { selectedCaseDetail = null },
                containerColor = Color(0xFF141416),
                titleContentColor = Color.White,
                textContentColor = NidanTokens.TextPrimary,
                title = { Text("#${rec.caseNumber} · ${rec.patientSummary}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${rec.primaryDiagnosis} (${rec.icd10})", color = NidanTokens.Accent, fontWeight = FontWeight.SemiBold)
                        Text("Severity: ${rec.severityLabel}", color = NidanTokens.TextSecondary, fontSize = 12.sp)
                        Text(rec.transcript, color = Color.White, fontSize = 13.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { selectedCaseDetail = null }) {
                        Text("Close", color = NidanTokens.Accent)
                    }
                }
            )
        }
    }
}

@Composable
private fun IntakeTabContent(
    patient: PatientInput,
    resolvedWeightKg: Double,
    abnormalFlags: List<String>,
    intakeResult: ParsedIntakeTriage?,
    intakeStatus: SearchStatus,
    onUpdatePatient: (PatientInput) -> Unit,
    onMicTap: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = NidanTokens.Accent,
        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
    )

    // Hero Talk Button + Language Chips
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Voice Intake", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("EN", "MR", "HI").forEach { lang ->
                    val active = patient.language == lang
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) NidanTokens.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                            .border(1.dp, if (active) NidanTokens.Accent else Color.Transparent, CircleShape)
                            .clickable { onUpdatePatient(patient.copy(language = lang)) }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(lang, color = if (active) NidanTokens.Accent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(NidanTokens.Accent.copy(alpha = 0.16f))
                .border(1.dp, NidanTokens.Accent.copy(alpha = 0.4f), CircleShape)
                .clickable(onClick = onMicTap),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Mic, contentDescription = "Voice Input", tint = NidanTokens.Accent, modifier = Modifier.size(30.dp))
        }
    }

    GlassCard {
        Text("Clinical Transcript (1st Search Input)", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = patient.transcript,
            onValueChange = { onUpdatePatient(patient.copy(transcript = it)) },
            placeholder = { Text("Enter symptoms, onset, duration…", color = NidanTokens.TextTertiary) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
            colors = fieldColors
        )
    }

    GlassCard {
        Text("Patient Identity", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = patient.ageValue,
                onValueChange = { onUpdatePatient(patient.copy(ageValue = it.filter { ch -> ch.isDigit() }.take(3))) },
                label = { Text("Age", fontSize = 11.sp) },
                modifier = Modifier.width(84.dp),
                singleLine = true,
                colors = fieldColors
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(false to "yr", true to "mo").forEach { (isMo, lbl) ->
                        val active = patient.ageIsMonths == isMo
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) NidanTokens.Accent else Color.White.copy(alpha = 0.08f))
                                .clickable { onUpdatePatient(patient.copy(ageIsMonths = isMo)) }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(lbl, color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("M", "F", "O").forEach { sex ->
                        val active = patient.sex == sex
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) NidanTokens.Accent else Color.White.copy(alpha = 0.08f))
                                .clickable { onUpdatePatient(patient.copy(sex = sex, pregnant = if (sex != "F") false else patient.pregnant)) }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(sex, color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Weight", color = Color.White, fontWeight = FontWeight.Medium)
                Text(
                    "${"%.1f".format(resolvedWeightKg)} kg" + if (patient.weightIsEstimated) " (EST)" else " (Manual)",
                    color = NidanTokens.Accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("EST", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                GlassSwitch(
                    checked = patient.weightIsEstimated,
                    onCheckedChange = { onUpdatePatient(patient.copy(weightIsEstimated = it)) }
                )
            }
        }
        if (!patient.weightIsEstimated) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = patient.weightKgManual,
                onValueChange = { onUpdatePatient(patient.copy(weightKgManual = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5))) },
                label = { Text("Manual Weight (kg)", fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = fieldColors
            )
        }
        if (patient.sex == "F") {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Pregnancy Status", color = Color.White, fontWeight = FontWeight.Medium)
                GlassSwitch(
                    checked = patient.pregnant,
                    onCheckedChange = { onUpdatePatient(patient.copy(pregnant = it)) }
                )
            }
        }
    }

    GlassCard {
        Text("Vitals", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = patient.tempF,
                onValueChange = { onUpdatePatient(patient.copy(tempF = it)) },
                label = { Text("Temp °F", fontSize = 10.sp) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = fieldColors
            )
            OutlinedTextField(
                value = patient.spo2,
                onValueChange = { onUpdatePatient(patient.copy(spo2 = it)) },
                label = { Text("SpO2 %", fontSize = 10.sp) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = fieldColors
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = patient.hr,
                onValueChange = { onUpdatePatient(patient.copy(hr = it)) },
                label = { Text("HR bpm", fontSize = 10.sp) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = fieldColors
            )
            OutlinedTextField(
                value = patient.bp,
                onValueChange = { onUpdatePatient(patient.copy(bp = it)) },
                label = { Text("BP mmHg", fontSize = 10.sp) },
                placeholder = { Text("120/80", fontSize = 10.sp) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = fieldColors
            )
        }
        if (abnormalFlags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Flags: ${abnormalFlags.joinToString(" · ")}",
                color = NidanTokens.Warning,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }

    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = NidanTokens.Success, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Drug Allergies (Local Only)", color = NidanTokens.Success, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = patient.allergiesLocalOnly,
            onValueChange = { onUpdatePatient(patient.copy(allergiesLocalOnly = it)) },
            placeholder = { Text("Never sent to Google AI Mode", color = NidanTokens.TextTertiary) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            colors = fieldColors
        )
    }

    // 1st Search Result Card
    if (intakeResult != null || intakeStatus != SearchStatus.IDLE) {
        GlassCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("1st Search · Intake Triage", color = Color.White, fontWeight = FontWeight.SemiBold)
                StatusPill(intakeStatus)
            }
            Spacer(Modifier.height(8.dp))
            if (intakeResult != null) {
                Text(intakeResult.chiefComplaintSummary, color = NidanTokens.TextPrimary, fontSize = 13.sp)
                if (intakeResult.immediateRedFlags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Red Flags:", color = NidanTokens.Danger, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    intakeResult.immediateRedFlags.forEach { rf ->
                        Text("• $rf", color = NidanTokens.Danger.copy(alpha = 0.9f), fontSize = 12.sp)
                    }
                }
                if (intakeResult.historyFocus.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Suggested History Focus:", color = NidanTokens.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    intakeResult.historyFocus.forEach { hf ->
                        Text("• $hf", color = NidanTokens.TextSecondary, fontSize = 12.sp)
                    }
                }
            } else {
                Text("Tap Browser to watch live Google AI Mode output.", color = NidanTokens.TextSecondary, fontSize = 12.sp)
                TextButton(onClick = onOpenBrowser) { Text("Open In-App Browser", color = NidanTokens.Info) }
            }
        }
    }
}

@Composable
private fun WorkupTabContent(
    workupResult: ParsedWorkup?,
    status: SearchStatus,
    onRunWorkupSearch: () -> Unit,
    onToggleQuestion: (String) -> Unit,
    onUpdateQuestionAnswer: (String, String) -> Unit,
    onOpenBrowser: () -> Unit
) {
    GlassCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Search 2 of 4 · Workup", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("Chained with Intake + Workup Template", color = NidanTokens.TextSecondary, fontSize = 11.sp)
            }
            StatusPill(status)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRunWorkupSearch,
                colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                shape = CircleShape
            ) {
                Text("Run Workup Search", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = onOpenBrowser, shape = CircleShape) {
                Text("Browser", color = Color.White, fontSize = 12.sp)
            }
        }
    }

    if (workupResult == null) {
        GlassCard {
            Text("No Workup grabbed yet.", color = Color.White, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text("Run '2nd Search · Workup' to search Google AI Mode with patient data + Workup template, then auto-arrange findings here.", color = NidanTokens.TextSecondary, fontSize = 12.sp)
        }
    } else {
        GlassCard {
            Text("Captured vs Missing", color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            workupResult.captured.forEach { Text("✓ $it", color = NidanTokens.Success, fontSize = 12.sp) }
            workupResult.missing.forEach { Text("○ $it", color = NidanTokens.Warning, fontSize = 12.sp) }
        }
        GlassCard {
            Text("Questions to Ask (EN + MR)", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("Tap to check — checked items feed into Search 3 (Diagnosis).", color = NidanTokens.TextTertiary, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            workupResult.questions.forEach { q ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (q.asked) NidanTokens.Accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f))
                        .clickable { onToggleQuestion(q.id) }
                        .padding(10.dp)
                ) {
                    Text(
                        (if (q.asked) "☑ " else "☐ ") + q.en,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (q.mr.isNotBlank()) {
                        Text(q.mr, color = NidanTokens.TextSecondary, fontSize = 11.sp)
                    }
                    if (q.asked) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = q.answerNote,
                            onValueChange = { onUpdateQuestionAnswer(q.id, it) },
                            placeholder = { Text("Optional answer note…", fontSize = 10.sp) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(fontSize = 11.sp),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                        )
                    }
                }
            }
        }
        if (workupResult.examRequired.isNotEmpty()) {
            GlassCard {
                Text("Examination Required", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                workupResult.examRequired.forEach { Text("• $it", color = NidanTokens.TextPrimary, fontSize = 12.sp) }
            }
        }
        if (workupResult.bedsidePoctTests.isNotEmpty() || workupResult.labTests.isNotEmpty()) {
            GlassCard {
                Text("Tests · Bedside / POCT & Lab", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                workupResult.bedsidePoctTests.forEach { Text("POCT: $it", color = NidanTokens.Info, fontSize = 12.sp) }
                workupResult.labTests.forEach { Text("LAB: $it", color = NidanTokens.TextSecondary, fontSize = 12.sp) }
            }
        }
    }
    Text("AI-assisted suggestion. Verify clinically.", color = NidanTokens.TextTertiary, fontSize = 11.sp)
}

@Composable
private fun DiagnosisTabContent(
    diagnosisResult: ParsedDiagnosis?,
    status: SearchStatus,
    followUpInput: String,
    onFollowUpChange: (String) -> Unit,
    onRunDiagnosisSearch: () -> Unit,
    onRunFollowUpSearch: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    GlassCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Search 3 of 4 · Diagnosis", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("Patient + Workup Answers + Dx Template", color = NidanTokens.TextSecondary, fontSize = 11.sp)
            }
            StatusPill(status)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRunDiagnosisSearch,
                colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                shape = CircleShape
            ) {
                Text("Run Diagnosis Search", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = onOpenBrowser, shape = CircleShape) {
                Text("Browser", color = Color.White, fontSize = 12.sp)
            }
        }
    }

    val dx = diagnosisResult ?: ParsedDiagnosis(
        primaryName = "Awaiting Diagnosis Search",
        icd10Code = "—",
        probabilityPct = 0,
        differentiators = listOf("Run '3rd Search · Diagnosis' to populate ranked differentials from Google AI Mode.")
    )

    GlassCard(radius = NidanTokens.HeroRadius) {
        Text("Most Probable Diagnosis", color = NidanTokens.TextSecondary, fontSize = 12.sp)
        Text(dx.primaryName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(dx.icd10Code, color = NidanTokens.Accent, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(6.dp))
        Text("${dx.probabilityPct}%", color = Color.White, fontSize = 52.sp, fontWeight = FontWeight.Light, fontFamily = FontFamily.Monospace)
        MeasurementScaleStrip(value = dx.probabilityPct.toFloat(), min = 0f, max = 100f)
    }

    if (dx.differentiators.isNotEmpty()) {
        GlassCard {
            Text("Key Differentiators", color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            dx.differentiators.forEach { Text("• $it", color = NidanTokens.TextPrimary, fontSize = 12.sp) }
        }
    }

    if (dx.differentials.isNotEmpty()) {
        GlassCard {
            Text("Ranked Differentials", color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            dx.differentials.forEach { item ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${item.probabilityPct}%", color = NidanTokens.Accent, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                    if (item.icd10.isNotBlank() || item.rationale.isNotBlank()) {
                        Text(
                            listOf(item.icd10, item.rationale).filter { it.isNotBlank() }.joinToString(" · "),
                            color = NidanTokens.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    GlassCard {
        Text("Follow-Up Question (Google AI Mode)", color = Color.White, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = followUpInput,
                onValueChange = onFollowUpChange,
                placeholder = { Text("Ask a follow-up clinical question…", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
            )
            IconButton(
                onClick = onRunFollowUpSearch,
                modifier = Modifier.clip(CircleShape).background(NidanTokens.Accent)
            ) {
                Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.Black, modifier = Modifier.size(18.dp))
            }
        }
        dx.followUpInsights.forEach { insight ->
            Spacer(Modifier.height(8.dp))
            Text(insight, color = NidanTokens.TextPrimary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RxTabContent(
    patient: PatientInput,
    resolvedWeightKg: Double,
    rxResult: ParsedRx?,
    status: SearchStatus,
    onRunRxSearch: () -> Unit,
    onToggleSubstitute: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    onCopyRx: (String) -> Unit,
    onShareRx: (String) -> Unit
) {
    val activeRx = rxResult ?: ParsedRx(
        severityPct = 30,
        severityLabel = "Pending",
        medications = listOf(
            ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "default_pcm",
                    generic = "Paracetamol Syrup",
                    form = "250 mg / 5 mL",
                    mgPerKg = 15.0,
                    concentrationMgPerMl = 50.0,
                    perDoseMaxMg = 500.0,
                    dailyMaxMg = 2000.0,
                    dosesPerDay = 4,
                    allergyClass = "paracetamol acetaminophen"
                ),
                frequencyText = "Q6H / PRN fever",
                durationText = "3 days",
                substituteOption = "Paracetamol 120 mg / 5 mL (adjust mL)"
            )
        )
    )

    val doseChecks = activeRx.medications.map { draft ->
        draft to ClinicalEngine.calculateLocalDose(
            med = draft.spec,
            weightKg = resolvedWeightKg,
            allergies = patient.allergiesLocalOnly,
            ageMonths = patient.ageMonths(),
            pregnant = patient.pregnant
        )
    }
    val hasBlock = doseChecks.any { it.second.status == SafetyStatus.BLOCK }

    GlassCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Search 4 of 4 · Treatment & Rx", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text("Doses checked locally against allergies & caps", color = NidanTokens.Success, fontSize = 11.sp)
            }
            StatusPill(status)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRunRxSearch,
                colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                shape = CircleShape
            ) {
                Text("Run Rx Search", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = onOpenBrowser, shape = CircleShape) {
                Text("Browser", color = Color.White, fontSize = 12.sp)
            }
        }
    }

    if (hasBlock || activeRx.redFlags.isNotEmpty()) {
        GlassCard(danger = true) {
            Text("Safety & Red-Flag Alert", color = NidanTokens.Danger, fontWeight = FontWeight.SemiBold)
            if (hasBlock) {
                Text("One or more medications were BLOCKED by your local allergy/age/pregnancy check.", color = Color.White, fontSize = 12.sp)
            }
            activeRx.redFlags.forEach { Text("• $it", color = Color.White, fontSize = 12.sp) }
        }
    }

    GlassCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Clinical Severity", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(activeRx.severityLabel, color = NidanTokens.Accent, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(4.dp))
        MeasurementScaleStrip(value = activeRx.severityPct.toFloat(), min = 0f, max = 100f, isSeverity = true)
    }

    doseChecks.forEach { (draft, check) ->
        GlassCard(danger = check.status == SafetyStatus.BLOCK) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (draft.useSubstitute && draft.substituteOption.isNotBlank()) draft.substituteOption else draft.spec.generic,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text("${draft.spec.form} · ${draft.frequencyText} · ${draft.durationText}", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                }
                Text("UNVERIFIED", color = NidanTokens.Warning, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (draft.spec.mgPerKg > 0) check.displayDose else "Verify dose manually",
                color = if (check.status == SafetyStatus.BLOCK) NidanTokens.Danger else Color.White,
                fontFamily = FontFamily.Monospace,
                fontSize = 20.sp
            )
            Text(check.reason, color = NidanTokens.TextSecondary, fontSize = 11.sp)
            if (draft.substituteOption.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Use In-Stock Substitute", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                    GlassSwitch(checked = draft.useSubstitute, onCheckedChange = { onToggleSubstitute(draft.spec.id) })
                }
            }
        }
    }

    if (activeRx.procedures.isNotEmpty() || activeRx.followUpTimeline.isNotEmpty()) {
        GlassCard {
            Text("Procedures & Follow-Up", color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            activeRx.procedures.forEach { Text("• $it", color = NidanTokens.TextPrimary, fontSize = 12.sp) }
            activeRx.followUpTimeline.forEach { Text("→ $it", color = NidanTokens.Info, fontSize = 12.sp) }
        }
    }

    if (activeRx.foodDos.isNotEmpty() || activeRx.foodDonts.isNotEmpty()) {
        GlassCard {
            Text("Food Do's & Don'ts", color = Color.White, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            activeRx.foodDos.forEach { Text("✓ $it", color = NidanTokens.Success, fontSize = 12.sp) }
            activeRx.foodDonts.forEach { Text("✕ $it", color = NidanTokens.Danger, fontSize = 12.sp) }
        }
    }

    val fullRxText = remember(activeRx, doseChecks, patient, resolvedWeightKg) {
        buildString {
            appendLine("NIDAN Rx · Case #${patient.caseNumber} (${patient.ageLabel()} ${patient.sex}, ${"%.1f".format(resolvedWeightKg)} kg)")
            appendLine("Severity: ${activeRx.severityLabel}")
            appendLine("--- Medications (verify clinically) ---")
            doseChecks.forEach { (draft, check) ->
                val name = if (draft.useSubstitute && draft.substituteOption.isNotBlank()) draft.substituteOption else draft.spec.generic
                appendLine("• $name — ${check.displayDose} · ${draft.frequencyText} · ${draft.durationText}")
            }
            if (activeRx.followUpTimeline.isNotEmpty()) {
                appendLine("--- Follow-Up ---")
                activeRx.followUpTimeline.forEach { appendLine("• $it") }
            }
            appendLine("AI-assisted suggestion. Verify clinically.")
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = { onCopyRx(fullRxText) },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White),
            shape = CircleShape,
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Copy Full Rx", fontSize = 12.sp)
        }
        Button(
            onClick = { onShareRx(fullRxText) },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White),
            shape = CircleShape,
            modifier = Modifier.weight(1f)
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Share / Print", fontSize = 12.sp)
        }
    }
}

@Composable
private fun LogTabContent(
    cases: List<ClinicalCaseRecord>,
    searchQuery: String,
    filterDays: Int,
    onSearchChange: (String) -> Unit,
    onFilterDaysChange: (Int) -> Unit,
    onSaveCurrent: () -> Unit,
    onSelectCase: (ClinicalCaseRecord) -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()) }
    val now = System.currentTimeMillis()
    val filtered = cases.filter { rec ->
        val matchesQuery = searchQuery.isBlank() ||
            rec.primaryDiagnosis.contains(searchQuery, ignoreCase = true) ||
            rec.icd10.contains(searchQuery, ignoreCase = true) ||
            rec.transcript.contains(searchQuery, ignoreCase = true) ||
            rec.caseNumber.toString().contains(searchQuery)
        val matchesTime = when (filterDays) {
            1 -> now - rec.timestampMs <= 86_400_000L
            7 -> now - rec.timestampMs <= 7 * 86_400_000L
            else -> true
        }
        matchesQuery && matchesTime
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Local Case Log", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        TextButton(onClick = onSaveCurrent) {
            Icon(Icons.Rounded.Save, contentDescription = null, tint = NidanTokens.Accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Save Active", color = NidanTokens.Accent, fontSize = 12.sp)
        }
    }

    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchChange,
        placeholder = { Text("Search diagnosis, ICD-10, #case…", fontSize = 12.sp) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = NidanTokens.TextSecondary) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "All", 1 to "Today", 7 to "7 Days").forEach { (days, lbl) ->
            FilterChip(
                selected = filterDays == days,
                onClick = { onFilterDaysChange(days) },
                label = { Text(lbl, fontSize = 11.sp) }
            )
        }
    }

    if (filtered.isEmpty()) {
        GlassCard {
            Text("No matching cases stored locally.", color = Color.White, fontWeight = FontWeight.Medium)
            Text("Tap 'Save Active' to archive the current consultation on this device.", color = NidanTokens.TextSecondary, fontSize = 12.sp)
        }
    } else {
        filtered.forEach { rec ->
            GlassCard(modifier = Modifier.fillMaxWidth().clickable { onSelectCase(rec) }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("#${rec.caseNumber} · ${rec.patientSummary}", color = NidanTokens.Accent, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    Text(dateFmt.format(Date(rec.timestampMs)), color = NidanTokens.TextTertiary, fontSize = 11.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text("${rec.primaryDiagnosis} (${rec.icd10})", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text("Severity: ${rec.severityLabel}", color = NidanTokens.TextSecondary, fontSize = 11.sp)
            }
        }
    }
}
