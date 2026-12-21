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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nidan.app.backend.*
import com.nidan.app.clinical.ClinicalEngine
import com.nidan.app.clinical.MedicationSpec
import com.nidan.app.clinical.OutboundScrubber
import com.nidan.app.clinical.SafetyStatus
import com.nidan.app.ui.designsystem.*
import com.nidan.app.ui.screens.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    var reduceMotion by remember { mutableStateOf(repository.loadReduceMotion()) }
    var reduceTransparency by remember { mutableStateOf(repository.loadReduceTransparency()) }
    var showMarathi by remember { mutableStateOf(repository.loadShowMarathi()) }
    var outboundPreviewEnabled by remember { mutableStateOf(repository.loadOutboundPreview()) }
    var engineMode by remember { mutableStateOf(repository.loadEngineMode()) }
    var autoGrab by remember { mutableStateOf(repository.loadAutoGrab()) }
    var templates by remember { mutableStateOf(repository.loadTemplates()) }
    var clinicHeader by remember { mutableStateOf(repository.loadClinicHeader()) }
    var doctorHeader by remember { mutableStateOf(repository.loadDoctorHeader()) }
    var caseLog by remember { mutableStateOf(repository.loadCases()) }

    LaunchedEffect(accent, reduceMotion, reduceTransparency, showMarathi) {
        NidanTokens.Accent = Color(accent.colorHex)
        NidanTokens.WarmAccent = if (accent == AppAccent.SOLAR) NidanTokens.AccentSolarWarm else Color(accent.colorHex).copy(alpha = 0.72f)
        NidanTokens.ReduceMotion = reduceMotion
        NidanTokens.ReduceTransparency = reduceTransparency
        NidanTokens.ShowMarathi = showMarathi
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showBrowserOverlay by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showDebugConsole by remember { mutableStateOf(false) }
    var showLockOverlay by remember { mutableStateOf(false) }
    var showOnboarding by remember { mutableStateOf(!repository.loadOnboardingDone()) }
    var pendingPreviewQuery by remember { mutableStateOf<BuiltAiQuery?>(null) }
    var selectedCaseDetail by remember { mutableStateOf<ClinicalCaseRecord?>(null) }

    // Monotonic case sequence to cancel/drop stale in-flight streams on New Case / Analyze
    var caseSeq by remember { mutableLongStateOf(1L) }
    var patient by remember { mutableStateOf(PatientInput(caseNumber = repository.nextCaseNumber(caseLog))) }

    // Voice recording visual timer (active when launching speech recognizer)
    var isRecording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingSeconds = 0
            while (isRecording) {
                delay(1000L)
                recordingSeconds++
            }
        }
    }

    // Active stage timer
    var stageElapsedSec by remember { mutableIntStateOf(0) }
    var activeStatusStage by remember { mutableStateOf(NidanStage.INTAKE_TRIAGE) }
    var statusBannerText by remember { mutableStateOf("Ready") }

    // Per-stage AI Mode results
    var intakeResult by remember { mutableStateOf<ParsedIntakeTriage?>(null) }
    var workupResult by remember { mutableStateOf<ParsedWorkup?>(null) }
    var diagnosisResult by remember { mutableStateOf<ParsedDiagnosis?>(null) }
    var rxResult by remember { mutableStateOf<ParsedRx?>(null) }
    var followUpInput by remember { mutableStateOf("") }

    // Workup checklist state
    val checkedExams = remember { mutableStateMapOf<String, Boolean>() }
    val checkedTests = remember { mutableStateMapOf<String, Boolean>() }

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
    var debugEntries by remember { mutableStateOf(listOf<AiDebugEntry>()) }
    var lastSubmittedQueryByStage by remember { mutableStateOf(mapOf<NidanStage, BuiltAiQuery>()) }

    // Log filters
    var logSearch by remember { mutableStateOf("") }
    var logFilterMode by remember { mutableIntStateOf(2) } // 0=Today, 1=This shift (12h), 2=All
    var confirmNewCase by remember { mutableStateOf(false) }

    val anyStageLoading = stageStatuses.values.any {
        it == SearchStatus.QUEUED || it == SearchStatus.LOADING || it == SearchStatus.EXTRACTING
    }
    LaunchedEffect(anyStageLoading) {
        if (anyStageLoading) {
            stageElapsedSec = 0
            while (anyStageLoading) {
                delay(1000L)
                stageElapsedSec++
            }
        }
    }

    val webViewHolder = remember {
        GoogleAiModeWebViewHolder(
            onStatusChange = { stage, status, detail, seq ->
                if (seq != caseSeq) return@GoogleAiModeWebViewHolder
                stageStatuses[stage] = status
                activeStatusStage = stage
                statusBannerText = detail
                if (status == SearchStatus.NEEDS_USER_ACTION) {
                    showBrowserOverlay = true
                }
            },
            onResultExtracted = { stage, url, rawText, durationMs, seq ->
                if (seq != caseSeq) return@GoogleAiModeWebViewHolder
                when (stage) {
                    NidanStage.INTAKE_TRIAGE -> intakeResult = AiModeResponseParser.parseIntakeTriage(rawText)
                    NidanStage.WORKUP -> workupResult = AiModeResponseParser.parseWorkup(rawText)
                    NidanStage.DIAGNOSIS -> diagnosisResult = AiModeResponseParser.parseDiagnosis(rawText)
                    NidanStage.TREATMENT_RX -> rxResult = AiModeResponseParser.parseRx(rawText)
                    NidanStage.FOLLOWUP_QA -> {
                        val existing = diagnosisResult ?: ParsedDiagnosis("Active Case", "R69", 65)
                        diagnosisResult = existing.copy(followUpInsights = (listOf(rawText.trim().take(700)) + existing.followUpInsights).take(5))
                    }
                }
                val q = lastSubmittedQueryByStage[stage]
                debugEntries = (listOf(
                    AiDebugEntry(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        stage = stage,
                        scrubbedQuery = q?.scrubbedQuery ?: "(browser grab)",
                        url = url,
                        status = SearchStatus.PARSED,
                        responseChars = rawText.length,
                        snippet = rawText.take(280),
                        durationMs = durationMs
                    )
                ) + debugEntries).take(40)
            }
        )
    }

    LaunchedEffect(autoGrab) { webViewHolder.autoGrabEnabled = autoGrab }
    LaunchedEffect(showBrowserOverlay) { webViewHolder.setVisibleBrowserMode(showBrowserOverlay) }
    DisposableEffect(Unit) { onDispose { webViewHolder.stopPolling() } }

    fun launchQueryForStage(stage: NidanStage, customFollowUp: String = "", openBrowser: Boolean = false) {
        val nextSeq = caseSeq + 1L
        caseSeq = nextSeq
        // Clear old result on the target page immediately so stale text is never shown
        when (stage) {
            NidanStage.WORKUP -> workupResult = null
            NidanStage.DIAGNOSIS -> diagnosisResult = null
            NidanStage.TREATMENT_RX -> rxResult = null
            else -> {}
        }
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
                snippet = "Processing request…"
            )
        ) + debugEntries).take(40)
        webViewHolder.startSearch(stage, built.url, nextSeq)
        if (openBrowser) showBrowserOverlay = true
    }

    fun triggerStage(stage: NidanStage) {
        if (outboundPreviewEnabled) {
            pendingPreviewQuery = QueryTemplateEngine.buildQuery(
                stage = stage,
                patient = patient,
                templates = templates,
                engineMode = engineMode,
                intakeResult = intakeResult,
                workupResult = workupResult,
                diagnosisResult = diagnosisResult
            )
        } else {
            launchQueryForStage(stage, openBrowser = false)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        isRecording = false
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val combined = if (patient.transcript.isBlank()) spoken else "${patient.transcript.trim()} $spoken"
                patient = IntakeAutoExtractor.extractInto(patient, combined)
            }
        }
    }

    val scrollState = rememberScrollState()
    val compactPill = scrollState.value > 90
    val resolvedWeightKg = QueryTemplateEngine.resolveWeightKgOrNull(patient)
    val abnormalFlags = patient.abnormalFlags()
    val currentStageStatus = stageStatuses[activeStatusStage] ?: SearchStatus.IDLE
    val providerDotColor = when (currentStageStatus) {
        SearchStatus.PARSED, SearchStatus.IDLE -> NidanTokens.Success
        SearchStatus.QUEUED, SearchStatus.LOADING, SearchStatus.EXTRACTING -> NidanTokens.Accent
        SearchStatus.NEEDS_USER_ACTION -> NidanTokens.Warning
        SearchStatus.ERROR -> NidanTokens.Danger
    }

    val tabs = listOf(
        NidanTabItem("intake", "Intake", Icons.Rounded.Mic, intakeResult != null, NidanTokens.Success),
        NidanTabItem("workup", "Workup", Icons.Rounded.FactCheck, workupResult != null, NidanTokens.Success),
        NidanTabItem("dx", "Diagnosis", Icons.Rounded.MonitorHeart, diagnosisResult != null, NidanTokens.Success),
        NidanTabItem("rx", "Rx", Icons.Rounded.Medication, rxResult != null, NidanTokens.Success),
        NidanTabItem("log", "Log", Icons.Rounded.History, caseLog.isNotEmpty(), NidanTokens.Info)
    )

    val startNewCase = {
        webViewHolder.cancelInFlight()
        caseSeq++
        val nextNum = repository.nextCaseNumber(caseLog)
        patient = PatientInput(caseNumber = nextNum)
        intakeResult = null
        workupResult = null
        diagnosisResult = null
        rxResult = null
        checkedExams.clear()
        checkedTests.clear()
        NidanStage.entries.forEach { stageStatuses[it] = SearchStatus.IDLE }
        statusBannerText = "Ready"
        confirmNewCase = false
        selectedTab = 0
    }

    val saveCurrentCase = {
        val rec = ClinicalCaseRecord(
            id = UUID.randomUUID().toString(),
            caseNumber = patient.caseNumber,
            timestampMs = System.currentTimeMillis(),
            patientSummary = "${patient.ageLabel()} ${patient.sex.ifBlank { "—" }}",
            primaryDiagnosis = diagnosisResult?.primaryName?.ifBlank { "Pending" } ?: "Pending",
            icd10 = diagnosisResult?.icd10Code?.ifBlank { "—" } ?: "—",
            severityLabel = rxResult?.severityLabel ?: "—",
            transcript = patient.transcript
        )
        val updated = listOf(rec) + caseLog.filterNot { it.caseNumber == rec.caseNumber }
        caseLog = updated
        repository.saveCases(updated)
        Toast.makeText(context, "Saved #${rec.caseNumber}", Toast.LENGTH_SHORT).show()
    }

    val copyText = { label: String, text: String ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    val shareText = { text: String ->
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                },
                "Print / Share Rx"
            )
        )
    }

    val buildRxText: () -> String = {
        val rx = rxResult
        buildString {
            if (clinicHeader.isNotBlank()) appendLine(clinicHeader)
            if (doctorHeader.isNotBlank()) appendLine(doctorHeader)
            appendLine("NIDAN Rx · ${patient.ageSexChip()}" + (resolvedWeightKg?.let { " · ${"%.1f".format(it)} kg" } ?: ""))
            if (diagnosisResult?.primaryName?.isNotBlank() == true) {
                appendLine("Dx: ${diagnosisResult!!.primaryName} (${diagnosisResult!!.icd10Code})")
            }
            (rx?.medications ?: emptyList()).forEach { draft ->
                val check = ClinicalEngine.calculateLocalDose(
                    draft.spec, resolvedWeightKg ?: 0.0, patient.allergiesLocalOnly, patient.ageMonths(), patient.pregnant
                )
                val name = if (draft.useSubstitute && draft.substituteOption.isNotBlank()) draft.substituteOption else draft.spec.generic
                appendLine("• $name — ${if (resolvedWeightKg != null && draft.spec.mgPerKg > 0) check.displayDose else "Verify dose"} · ${draft.frequencyText} · ${draft.durationText}")
            }
            appendLine("AI-assisted suggestion. Verify clinically.")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 3 drifting blurred radial orbs + film grain on pure black
        AmbientOrbBackground(selectedTab = selectedTab)

        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            // Glass Top Bar (50dp capsule, Thin Glass)
            GlassCard(
                tier = GlassTier.THIN,
                radius = 50.dp,
                padding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(NidanTokens.TopBarHeight)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(NidanTokens.Accent))
                        Spacer(Modifier.width(7.dp))
                        Text("NIDAN", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            patient.ageSexChip(),
                            style = NidanTokens.monoStyle(11.sp, FontWeight.Medium, NidanTokens.TextSecondary),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    selectedCaseDetail = ClinicalCaseRecord(
                                        "active", patient.caseNumber, System.currentTimeMillis(),
                                        "${patient.ageLabel()} ${patient.sex.ifBlank { "—" }}",
                                        diagnosisResult?.primaryName ?: "Active Case",
                                        diagnosisResult?.icd10Code ?: "—",
                                        rxResult?.severityLabel ?: "—",
                                        patient.transcript
                                    )
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable { showDebugConsole = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .shadow(8.dp, CircleShape, spotColor = providerDotColor)
                                    .clip(CircleShape)
                                    .background(providerDotColor)
                            )
                        }
                        IconButton(onClick = { showSettings = true }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = NidanTokens.TextPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Tab Workspace
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState)
                    .padding(horizontal = NidanTokens.ScreenGutter),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> IntakeTab(
                        patient = patient,
                        resolvedWeightKg = resolvedWeightKg,
                        abnormalFlags = abnormalFlags,
                        intakeResult = intakeResult,
                        intakeStatus = stageStatuses[NidanStage.INTAKE_TRIAGE] ?: SearchStatus.IDLE,
                        isRecording = isRecording,
                        recordingSeconds = recordingSeconds,
                        confirmNewCase = confirmNewCase,
                        onUpdatePatient = { patient = it },
                        onTranscriptChange = { text ->
                            patient = IntakeAutoExtractor.extractInto(patient, text)
                        },
                        onClearText = { patient = patient.copy(transcript = "") },
                        onNewCaseTap = {
                            if (confirmNewCase) startNewCase() else confirmNewCase = true
                        },
                        onMicTap = {
                            val langTag = when (patient.language) {
                                "MR" -> "mr-IN"
                                "HI" -> "hi-IN"
                                else -> "en-IN"
                            }
                            try {
                                isRecording = true
                                speechLauncher.launch(
                                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                                    }
                                )
                            } catch (_: Exception) {
                                isRecording = false
                                Toast.makeText(context, "Voice input unavailable", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    1 -> WorkupTab(
                        workupResult = workupResult,
                        status = stageStatuses[NidanStage.WORKUP] ?: SearchStatus.IDLE,
                        elapsedSec = stageElapsedSec,
                        checkedExams = checkedExams,
                        checkedTests = checkedTests,
                        onToggleQuestionTri = { qId, tri ->
                            val cur = workupResult ?: return@WorkupTab
                            workupResult = cur.copy(
                                questions = cur.questions.map {
                                    if (it.id == qId) it.copy(triState = tri.name, asked = tri != TriState.UNKNOWN) else it
                                }
                            )
                        },
                        onUpdateQuestionAnswer = { qId, answer ->
                            val cur = workupResult ?: return@WorkupTab
                            workupResult = cur.copy(
                                questions = cur.questions.map {
                                    if (it.id == qId) it.copy(answerNote = answer, asked = answer.isNotBlank() || it.triState != "UNKNOWN") else it
                                }
                            )
                        },
                        onCopyTests = {
                            val tests = (workupResult?.bedsidePoctTests.orEmpty() + workupResult?.labTests.orEmpty()).joinToString("\n• ")
                            if (tests.isNotBlank()) copyText("Tests", "• $tests")
                        },
                        onOpenBrowser = { showBrowserOverlay = true }
                    )

                    2 -> DiagnosisTab(
                        diagnosisResult = diagnosisResult,
                        status = stageStatuses[NidanStage.DIAGNOSIS] ?: SearchStatus.IDLE,
                        followUpInput = followUpInput,
                        onFollowUpChange = { followUpInput = it },
                        onPromoteDifferential = { diff ->
                            val cur = diagnosisResult ?: return@DiagnosisTab
                            diagnosisResult = cur.copy(
                                primaryName = diff.name,
                                icd10Code = diff.icd10.ifBlank { cur.icd10Code },
                                probabilityPct = diff.probabilityPct
                            )
                        },
                        onSendFollowUp = {
                            if (followUpInput.isNotBlank()) {
                                launchQueryForStage(NidanStage.FOLLOWUP_QA, customFollowUp = followUpInput)
                                followUpInput = ""
                            }
                        }
                    )

                    3 -> RxTab(
                        patient = patient,
                        resolvedWeightKg = resolvedWeightKg,
                        rxResult = rxResult,
                        onToggleSubstitute = { medId ->
                            val cur = rxResult ?: return@RxTab
                            rxResult = cur.copy(medications = cur.medications.map { if (it.spec.id == medId) it.copy(useSubstitute = !it.useSubstitute) else it })
                        },
                        onCopyNextGen = { copyText("NextGen Rx", buildRxText().replace("• ", "- ")) },
                        onCopyFullRx = { copyText("Full Rx", buildRxText()) },
                        onPrintSlip = { shareText(buildRxText()) }
                    )

                    4 -> LogTab(
                        cases = caseLog,
                        searchQuery = logSearch,
                        filterMode = logFilterMode,
                        onSearchChange = { logSearch = it },
                        onFilterModeChange = { logFilterMode = it },
                        onSaveActive = saveCurrentCase,
                        onDeleteCase = { id ->
                            val updated = caseLog.filterNot { it.id == id }
                            caseLog = updated
                            repository.saveCases(updated)
                        },
                        onSelectCase = { selectedCaseDetail = it }
                    )
                }
                Spacer(Modifier.height(145.dp))
            }
        }

        // Bottom Liquid Glass Action Panel + Floating Nav Pill (SwiftUI GlassEffectContainer style)
        LiquidGlassContainer(
            spacing = 10.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(bottom = 12.dp)
        ) {
            val dockLabel = when (selectedTab) {
                0 -> "Analyze & Workup"
                1 -> "Generate Diagnosis"
                2 -> "Plan Treatment"
                3 -> "Copy Full Rx"
                else -> "New Case"
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                // Secondary `.buttonStyle(.glass)` button
                when (selectedTab) {
                    0 -> LiquidGlassButton(
                        text = "Clear",
                        onClick = { patient = patient.copy(transcript = "") },
                        height = 42.dp
                    )
                    1, 2, 3 -> LiquidGlassButton(
                        text = "Re-run",
                        icon = Icons.Rounded.Refresh,
                        onClick = {
                            when (selectedTab) {
                                1 -> triggerStage(NidanStage.WORKUP)
                                2 -> triggerStage(NidanStage.DIAGNOSIS)
                                else -> triggerStage(NidanStage.TREATMENT_RX)
                            }
                        },
                        height = 42.dp
                    )
                    else -> {}
                }

                // Primary `.buttonStyle(.glassProminent)` button
                LiquidGlassProminentButton(
                    text = dockLabel,
                    icon = if (selectedTab == 4) Icons.Rounded.Add else Icons.Rounded.AutoAwesome,
                    height = 44.dp,
                    onClick = {
                        when (selectedTab) {
                            0 -> {
                                // Step 1: modify 1st input → search vitals/missing & smart follow-up questions
                                triggerStage(NidanStage.WORKUP)
                                selectedTab = 1
                            }
                            1 -> {
                                // Step 2: modify prev input + answered questions → probable Dx & differentials
                                triggerStage(NidanStage.DIAGNOSIS)
                                selectedTab = 2
                            }
                            2 -> {
                                // Step 3: modify prev input + Dx → OPD treatment + IPD procedures + Do's/Don'ts
                                triggerStage(NidanStage.TREATMENT_RX)
                                selectedTab = 3
                            }
                            3 -> copyText("Full Rx", buildRxText())
                            else -> startNewCase()
                        }
                    },
                    trailingContent = if (anyStageLoading) {
                        {
                            Text(
                                IntakeAutoExtractor.formatTimerSeconds(stageElapsedSec),
                                style = NidanTokens.monoStyle(11.sp, FontWeight.Bold, Color.Black.copy(alpha = 0.78f))
                            )
                        }
                    } else null
                )
            }

            FloatingNavPill(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                compact = compactPill
            )
        }

        // Hidden persistent Google AI Mode WebView (1dp unless user/sign-in opens it)
        val browserMod = if (showBrowserOverlay) Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()
        else Modifier.size(1.dp).alpha(0.01f).align(Alignment.TopStart)

        Column(modifier = browserMod) {
            if (showBrowserOverlay) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF0F0F12)).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { showBrowserOverlay = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Clinical Browser", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(statusBannerText, color = NidanTokens.TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { webViewHolder.extractNow(activeStatusStage) },
                        colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text("Capture", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        webViewHolder.configure(this)
                    }
                },
                update = { view -> webViewHolder.configure(view) }
            )
        }

        // Overlays & Pushed Screens
        if (showSettings) {
            SettingsScreen(
                accent = accent,
                engineMode = engineMode,
                autoGrab = autoGrab,
                outboundPreviewEnabled = outboundPreviewEnabled,
                reduceMotion = reduceMotion,
                reduceTransparency = reduceTransparency,
                showMarathi = showMarathi,
                clinicHeader = clinicHeader,
                doctorHeader = doctorHeader,
                templates = templates,
                onSelectAccent = { accent = it; repository.saveAccent(it) },
                onSelectEngineMode = { engineMode = it; repository.saveEngineMode(it) },
                onToggleAutoGrab = { autoGrab = it; repository.saveAutoGrab(it) },
                onToggleOutboundPreview = { outboundPreviewEnabled = it; repository.saveOutboundPreview(it) },
                onToggleReduceMotion = { reduceMotion = it; repository.saveReduceMotion(it) },
                onToggleReduceTransparency = { reduceTransparency = it; repository.saveReduceTransparency(it) },
                onToggleMarathi = { showMarathi = it; repository.saveShowMarathi(it) },
                onSavePrintHeaders = { c, d -> clinicHeader = c; doctorHeader = d; repository.saveClinicHeader(c); repository.saveDoctorHeader(d) },
                onSaveTemplates = { templates = it; repository.saveTemplates(it) },
                onOpenSignIn = { showSettings = false; webViewHolder.openSignIn(); showBrowserOverlay = true },
                onOpenDebugConsole = { showSettings = false; showDebugConsole = true },
                onPreviewLock = { showSettings = false; showLockOverlay = true },
                onPreviewOnboarding = { showSettings = false; showOnboarding = true },
                onClearCaseLog = { caseLog = emptyList(); repository.saveCases(emptyList()) },
                onClose = { showSettings = false }
            )
        }

        if (showDebugConsole) {
            DebugConsoleScreen(entries = debugEntries, onClear = { debugEntries = emptyList() }, onClose = { showDebugConsole = false })
        }

        if (showLockOverlay) {
            BiometricLockOverlay(onUnlock = { showLockOverlay = false })
        }

        if (showOnboarding) {
            OnboardingOverlay(onFinish = { showOnboarding = false; repository.saveOnboardingDone(true) })
        }

        pendingPreviewQuery?.let { q ->
            OutboundPreviewSheet(
                builtQuery = q,
                engineMode = engineMode,
                onDismiss = { pendingPreviewQuery = null },
                onConfirmSend = { pendingPreviewQuery = null; launchQueryForStage(q.stage, openBrowser = false) },
                onOpenInBrowser = { pendingPreviewQuery = null; launchQueryForStage(q.stage, openBrowser = true) }
            )
        }

        selectedCaseDetail?.let { rec ->
            AlertDialog(
                onDismissRequest = { selectedCaseDetail = null },
                containerColor = Color(0xFF141418),
                titleContentColor = Color.White,
                textContentColor = NidanTokens.TextPrimary,
                title = { Text("#${rec.caseNumber} · ${rec.patientSummary}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${rec.primaryDiagnosis} (${rec.icd10})", color = NidanTokens.Accent, fontWeight = FontWeight.SemiBold)
                        Text(rec.transcript.ifBlank { "—" }, fontSize = 12.sp)
                    }
                },
                confirmButton = { TextButton(onClick = { selectedCaseDetail = null }) { Text("Close", color = NidanTokens.Accent) } }
            )
        }
    }
}

@Composable
private fun IntakeTab(
    patient: PatientInput,
    resolvedWeightKg: Double?,
    abnormalFlags: List<String>,
    intakeResult: ParsedIntakeTriage?,
    intakeStatus: SearchStatus,
    isRecording: Boolean,
    recordingSeconds: Int,
    confirmNewCase: Boolean,
    onUpdatePatient: (PatientInput) -> Unit,
    onTranscriptChange: (String) -> Unit,
    onClearText: () -> Unit,
    onNewCaseTap: () -> Unit,
    onMicTap: () -> Unit
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = NidanTokens.Accent,
        unfocusedBorderColor = Color.White.copy(alpha = 0.16f)
    )
    val autoCount = IntakeAutoExtractor.countDetectedFields(patient)
    val scrubPreview = remember(patient) {
        OutboundScrubber.scrub(patient.transcript, patient.ageGroupDescription(), patient.sex.ifBlank { "—" }, patient.pregnant, abnormalFlags)
    }

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HeroTalkButton(isRecording = isRecording, elapsedSeconds = recordingSeconds, onClick = onMicTap)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("MR" to "मराठी · mr", "HI" to "हिंदी · hi", "EN" to "English · en").forEach { (code, lbl) ->
                val active = patient.language == code
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) NidanTokens.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                        .border(1.dp, if (active) NidanTokens.Accent else Color.White.copy(alpha = 0.12f), CircleShape)
                        .clickable { onUpdatePatient(patient.copy(language = code)) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(lbl, color = if (active) NidanTokens.Accent else NidanTokens.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    GlassCard(tier = GlassTier.STATIC) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Transcript", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (autoCount > 0) {
                    Text(
                        "$autoCount auto-filled",
                        style = NidanTokens.monoStyle(10.sp, FontWeight.SemiBold, NidanTokens.Success),
                        modifier = Modifier.clip(CircleShape).background(NidanTokens.Success.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onClearText, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("Clear", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                }
                TextButton(onClick = onNewCaseTap, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(if (confirmNewCase) "Confirm?" else "New Case", color = if (confirmNewCase) NidanTokens.Danger else NidanTokens.Accent, fontSize = 11.sp)
                }
            }
        }
        OutlinedTextField(
            value = patient.transcript,
            onValueChange = onTranscriptChange,
            placeholder = { Text("Speak or type — e.g. 4y M 15kg temp 101.8 spo2 96 fever 3d", color = NidanTokens.TextTertiary, fontSize = 12.sp) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 82.dp),
            shape = RoundedCornerShape(NidanTokens.InputRadius),
            colors = fieldColors
        )
    }

    // 2-col Bento: Age+Sex | Weight+EST
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
            Text("Age & Sex", color = NidanTokens.TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = patient.ageValue,
                    onValueChange = { onUpdatePatient(patient.copy(ageValue = it.filter(Char::isDigit).take(3))) },
                    placeholder = { Text("—", color = NidanTokens.TextTertiary) },
                    singleLine = true,
                    textStyle = NidanTokens.monoStyle(14.sp),
                    modifier = Modifier.width(62.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(false to "yr", true to "mo").forEach { (isMo, lbl) ->
                            val act = patient.ageIsMonths == isMo && patient.ageValue.isNotBlank()
                            Box(
                                Modifier.clip(CircleShape).background(if (act) NidanTokens.Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { onUpdatePatient(patient.copy(ageIsMonths = isMo)) }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text(lbl, color = if (act) Color.Black else Color.White, fontSize = 10.sp) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf("M", "F", "O").forEach { s ->
                            val act = patient.sex == s
                            Box(
                                Modifier.clip(CircleShape).background(if (act) NidanTokens.Accent else Color.White.copy(alpha = 0.08f))
                                    .clickable { onUpdatePatient(patient.copy(sex = s, pregnant = if (s != "F") false else patient.pregnant)) }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) { Text(s, color = if (act) Color.Black else Color.White, fontSize = 10.sp) }
                        }
                    }
                }
            }
        }

        GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Weight", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                Text("EST", color = if (patient.weightIsEstimated) NidanTokens.Accent else NidanTokens.TextTertiary, fontSize = 10.sp)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    resolvedWeightKg?.let { "${"%.1f".format(it)} kg" } ?: "—",
                    style = NidanTokens.monoStyle(16.sp, FontWeight.SemiBold, if (resolvedWeightKg != null) NidanTokens.Accent else NidanTokens.TextTertiary)
                )
                GlassSwitch(checked = patient.weightIsEstimated, onCheckedChange = { onUpdatePatient(patient.copy(weightIsEstimated = it)) })
            }
            if (!patient.weightIsEstimated) {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = patient.weightKgManual,
                    onValueChange = { onUpdatePatient(patient.copy(weightKgManual = it.filter { c -> c.isDigit() || c == '.' }.take(5))) },
                    placeholder = { Text("kg", fontSize = 10.sp) },
                    singleLine = true,
                    textStyle = NidanTokens.monoStyle(12.sp),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors
                )
            }
        }
    }

    if (patient.sex == "F") {
        GlassCard(tier = GlassTier.STATIC) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Pregnancy", color = NidanTokens.TextPrimary, fontWeight = FontWeight.Medium)
                GlassSwitch(checked = patient.pregnant, onCheckedChange = { onUpdatePatient(patient.copy(pregnant = it)) })
            }
        }
    }

    // 2-col Vitals: Temp | SpO2
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        VitalTile("Temp °F", patient.tempF, 95f, 106f, { onUpdatePatient(patient.copy(tempF = it)) }, fieldColors, Modifier.weight(1f))
        VitalTile("SpO2 %", patient.spo2, 85f, 100f, { onUpdatePatient(patient.copy(spo2 = it)) }, fieldColors, Modifier.weight(1f))
    }

    // 2-col Vitals: HR | BP
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        VitalTile("HR bpm", patient.hr, 40f, 180f, { onUpdatePatient(patient.copy(hr = it)) }, fieldColors, Modifier.weight(1f))
        GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
            Text("BP mmHg", color = NidanTokens.TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = patient.bp,
                onValueChange = { onUpdatePatient(patient.copy(bp = it.take(7))) },
                placeholder = { Text("—", color = NidanTokens.TextTertiary) },
                singleLine = true,
                textStyle = NidanTokens.monoStyle(14.sp),
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors
            )
            val sys = patient.bp.substringBefore("/").toFloatOrNull()
            if (sys != null) {
                Spacer(Modifier.height(4.dp))
                MeasurementScaleStrip(value = sys, min = 70f, max = 180f, mode = ScaleMode.VITAL, compact = true)
            }
        }
    }

    // Local-only Allergies
    GlassCard(tier = GlassTier.STATIC) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = NidanTokens.Success, modifier = Modifier.size(15.dp))
            Text("Allergies · Local Only", color = NidanTokens.Success, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = patient.allergiesLocalOnly,
            onValueChange = { onUpdatePatient(patient.copy(allergiesLocalOnly = it)) },
            placeholder = { Text("Never leaves device", color = NidanTokens.TextTertiary, fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = fieldColors
        )
    }

    // Scrub hint banner
    if (scrubPreview.removedTokens.isNotEmpty() || abnormalFlags.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                if (abnormalFlags.isNotEmpty()) "Flags: ${abnormalFlags.joinToString(" · ")}" else "Ready to scrub",
                color = NidanTokens.Warning, fontSize = 11.sp
            )
            if (scrubPreview.removedTokens.isNotEmpty()) {
                Text("${scrubPreview.removedTokens.size} PII stripped", color = NidanTokens.Success, fontSize = 11.sp)
            }
        }
    }

    if (intakeResult != null || intakeStatus != SearchStatus.IDLE) {
        GlassCard(tier = GlassTier.THIN) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Initial Assessment", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                StatusPill(intakeStatus)
            }
            if (intakeResult != null) {
                Spacer(Modifier.height(6.dp))
                Text(intakeResult.chiefComplaintSummary, color = NidanTokens.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun VitalTile(
    label: String,
    value: String,
    min: Float,
    max: Float,
    onChange: (String) -> Unit,
    colors: TextFieldColors,
    modifier: Modifier = Modifier
) {
    GlassCard(tier = GlassTier.STATIC, modifier = modifier) {
        Text(label, color = NidanTokens.TextSecondary, fontSize = 11.sp)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it.filter { c -> c.isDigit() || c == '.' }.take(5)) },
            placeholder = { Text("—", color = NidanTokens.TextTertiary) },
            singleLine = true,
            textStyle = NidanTokens.monoStyle(14.sp),
            shape = RoundedCornerShape(12.dp),
            colors = colors
        )
        value.toFloatOrNull()?.let { num ->
            Spacer(Modifier.height(4.dp))
            MeasurementScaleStrip(value = num, min = min, max = max, mode = ScaleMode.VITAL, compact = true)
        }
    }
}

@Composable
private fun WorkupTab(
    workupResult: ParsedWorkup?,
    status: SearchStatus,
    elapsedSec: Int,
    checkedExams: MutableMap<String, Boolean>,
    checkedTests: MutableMap<String, Boolean>,
    onToggleQuestionTri: (String, TriState) -> Unit,
    onUpdateQuestionAnswer: (String, String) -> Unit,
    onCopyTests: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = NidanTokens.Accent,
        unfocusedBorderColor = Color.White.copy(alpha = 0.14f)
    )

    GlassCard(tier = GlassTier.THIN) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Clinical Workup", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(IntakeAutoExtractor.formatTimerSeconds(elapsedSec), style = NidanTokens.monoStyle(11.sp, color = NidanTokens.Accent))
                StatusPill(status, Modifier.clickable(onClick = onOpenBrowser))
            }
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { if (workupResult != null) 0.5f else 0.25f },
            color = NidanTokens.Accent,
            trackColor = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
        )
    }

    if (workupResult == null) {
        GlassCard(tier = GlassTier.STATIC) {
            Text(
                if (status == SearchStatus.LOADING || status == SearchStatus.EXTRACTING || status == SearchStatus.QUEUED)
                    "Preparing clinical workup…"
                else "Tap Analyze & Workup to generate targeted questions and exams.",
                color = NidanTokens.TextSecondary,
                fontSize = 13.sp
            )
        }
    } else {
        // Captured vs Missing 2-col cards
        if (workupResult.captured.isNotEmpty() || workupResult.missing.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
                    Text("Captured", color = NidanTokens.Success, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    if (workupResult.captured.isEmpty()) Text("—", color = NidanTokens.TextTertiary, fontSize = 11.sp)
                    workupResult.captured.forEach { Text("• $it", color = NidanTokens.TextPrimary, fontSize = 11.sp) }
                }
                GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
                    Text("Needed / Missing", color = NidanTokens.Warning, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    if (workupResult.missing.isEmpty()) Text("—", color = NidanTokens.TextTertiary, fontSize = 11.sp)
                    workupResult.missing.forEach { Text("○ $it", color = NidanTokens.TextSecondary, fontSize = 11.sp) }
                }
            }
        }

        // Smart Follow-Up Questions — Each question in its OWN neat card with inline Answer space!
        Text(
            "FOLLOW-UP QUESTIONS (${workupResult.questions.size})",
            color = NidanTokens.TextTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
        )
        workupResult.questions.forEachIndexed { idx, q ->
            val tri = TriState.entries.firstOrNull { it.name == q.triState } ?: TriState.UNKNOWN
            GlassCard(tier = GlassTier.STATIC, padding = PaddingValues(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(modifier = Modifier.weight(1f).padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Q${idx + 1}",
                            style = NidanTokens.monoStyle(10.sp, FontWeight.Bold, NidanTokens.Accent),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NidanTokens.Accent.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                        Column {
                            Text(q.en, color = NidanTokens.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            if (NidanTokens.ShowMarathi && q.mr.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(q.mr, color = NidanTokens.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                    TriStateGlassSwitch(state = tri, onStateChange = { onToggleQuestionTri(q.id, it) })
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = q.answerNote,
                    onValueChange = { onUpdateQuestionAnswer(q.id, it) },
                    placeholder = { Text("Answer / note (optional)…", color = NidanTokens.TextTertiary, fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                    colors = fieldColors
                )
            }
        }

        if (workupResult.examRequired.isNotEmpty()) {
            GlassCard(tier = GlassTier.STATIC) {
                Text("Physical Examination", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                workupResult.examRequired.forEach { item ->
                    val ch = checkedExams[item] == true
                    Row(
                        Modifier.fillMaxWidth().clickable { checkedExams[item] = !ch }.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = ch, onCheckedChange = { checkedExams[item] = it })
                        Text(item, color = NidanTokens.TextPrimary, fontSize = 12.sp)
                    }
                }
            }
        }

        if (workupResult.bedsidePoctTests.isNotEmpty() || workupResult.labTests.isNotEmpty()) {
            GlassCard(tier = GlassTier.STATIC) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Suggested Investigations", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    TextButton(onClick = onCopyTests) { Text("Copy Tests", color = NidanTokens.Accent, fontSize = 11.sp) }
                }
                if (workupResult.bedsidePoctTests.isNotEmpty()) {
                    Text("BEDSIDE / POCT", color = NidanTokens.Info, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                    workupResult.bedsidePoctTests.forEach { t ->
                        val ch = checkedTests[t] == true
                        Row(Modifier.fillMaxWidth().clickable { checkedTests[t] = !ch }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = ch, onCheckedChange = { checkedTests[t] = it })
                            Text(t, color = NidanTokens.TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
                if (workupResult.labTests.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("LAB / IMAGING", color = NidanTokens.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                    workupResult.labTests.forEach { t ->
                        val ch = checkedTests[t] == true
                        Row(Modifier.fillMaxWidth().clickable { checkedTests[t] = !ch }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = ch, onCheckedChange = { checkedTests[t] = it })
                            Text(t, color = NidanTokens.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    Text("AI-assisted suggestion. Verify clinically.", color = NidanTokens.TextTertiary, fontSize = 11.sp)
}

@Composable
private fun DiagnosisTab(
    diagnosisResult: ParsedDiagnosis?,
    status: SearchStatus,
    followUpInput: String,
    onFollowUpChange: (String) -> Unit,
    onPromoteDifferential: (DifferentialItem) -> Unit,
    onSendFollowUp: () -> Unit
) {
    val dx = diagnosisResult ?: ParsedDiagnosis("Pending", "—", 0)
    GlassCard(tier = GlassTier.THICK) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(dx.icd10Code, style = NidanTokens.monoStyle(12.sp, FontWeight.SemiBold, NidanTokens.Accent))
            StatusPill(status)
        }
        Spacer(Modifier.height(4.dp))
        Text(dx.primaryName, color = NidanTokens.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("${dx.probabilityPct}%", style = NidanTokens.monoStyle(58.sp, FontWeight.Light, NidanTokens.TextPrimary))
        MeasurementScaleStrip(value = dx.probabilityPct.toFloat(), min = 0f, max = 100f, mode = ScaleMode.PROBABILITY)
    }

    if (dx.differentiators.isNotEmpty()) {
        GlassCard(tier = GlassTier.STATIC) {
            Text("Key Differentiators", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            dx.differentiators.forEach { Text("• $it", color = NidanTokens.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }

    if (dx.differentials.isNotEmpty()) {
        Text(
            "DIFFERENTIAL DIAGNOSES",
            color = NidanTokens.TextTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
        )
        dx.differentials.forEachIndexed { idx, item ->
            GlassCard(tier = GlassTier.STATIC, padding = PaddingValues(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        Text(
                            "#${idx + 2}",
                            style = NidanTokens.monoStyle(10.sp, FontWeight.Bold, NidanTokens.TextSecondary),
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                        Column {
                            Text(item.name, color = NidanTokens.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                listOf(item.icd10, "${item.probabilityPct}%").filter { it.isNotBlank() }.joinToString(" · "),
                                style = NidanTokens.monoStyle(11.sp, color = NidanTokens.Accent)
                            )
                        }
                    }
                    TextButton(onClick = { onPromoteDifferential(item) }) {
                        Text("Promote", color = NidanTokens.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (item.rationale.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(item.rationale, color = NidanTokens.TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }

    GlassCard(tier = GlassTier.REGULAR) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = followUpInput,
                onValueChange = onFollowUpChange,
                placeholder = { Text("Ask a follow-up question…", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
            )
            IconButton(
                onClick = onSendFollowUp,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(NidanTokens.Accent)
            ) {
                Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color.Black, modifier = Modifier.size(18.dp))
            }
        }
        dx.followUpInsights.forEach { insight ->
            Spacer(Modifier.height(8.dp))
            Text(
                insight,
                color = NidanTokens.TextPrimary,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.05f)).padding(10.dp)
            )
        }
    }
}

@Composable
private fun RxTab(
    patient: PatientInput,
    resolvedWeightKg: Double?,
    rxResult: ParsedRx?,
    onToggleSubstitute: (String) -> Unit,
    onCopyNextGen: () -> Unit,
    onCopyFullRx: () -> Unit,
    onPrintSlip: () -> Unit
) {
    val rx = rxResult ?: ParsedRx(
        severityPct = 0,
        severityLabel = "—",
        medications = emptyList()
    )
    val doseChecks = rx.medications.map { draft ->
        draft to ClinicalEngine.calculateLocalDose(draft.spec, resolvedWeightKg ?: 0.0, patient.allergiesLocalOnly, patient.ageMonths(), patient.pregnant)
    }
    val hasBlock = doseChecks.any { it.second.status == SafetyStatus.BLOCK }

    GlassCard(tier = if (hasBlock || rx.redFlags.isNotEmpty()) GlassTier.DANGER else GlassTier.STATIC) {
        Text(
            if (hasBlock) "Safety Alert · Medication Blocked" else if (rx.redFlags.isNotEmpty()) "Warning & Red Flags" else "Local Safety Verification Active",
            color = if (hasBlock || rx.redFlags.isNotEmpty()) NidanTokens.Danger else NidanTokens.Success,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp
        )
        rx.redFlags.forEach { Text("• $it", color = NidanTokens.TextPrimary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)) }
    }

    GlassCard(tier = GlassTier.THICK) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Clinical Severity", color = NidanTokens.TextSecondary, fontSize = 12.sp)
            Text(rx.severityLabel, style = NidanTokens.monoStyle(13.sp, FontWeight.SemiBold, NidanTokens.Accent))
        }
        MeasurementScaleStrip(value = rx.severityPct.toFloat(), min = 0f, max = 100f, mode = ScaleMode.SEVERITY)
    }

    if (rxResult != null && doseChecks.isEmpty()) {
        GlassCard(tier = GlassTier.STATIC) {
            Text("No structured medications extracted", color = NidanTokens.Warning, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                rxResult.rawAnswer.take(700).ifBlank { "Open Clinical Browser to inspect the full treatment plan." },
                color = NidanTokens.TextSecondary,
                fontSize = 12.sp
            )
        }
    } else if (doseChecks.isNotEmpty()) {
        Text(
            "OPD MEDICATIONS (${doseChecks.size})",
            color = NidanTokens.TextTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
        )
        doseChecks.forEach { (draft, check) ->
            GlassCard(tier = if (check.status == SafetyStatus.BLOCK) GlassTier.DANGER else GlassTier.STATIC) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (draft.useSubstitute && draft.substituteOption.isNotBlank()) draft.substituteOption else draft.spec.generic,
                            color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(draft.spec.form, color = NidanTokens.TextSecondary, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "UNVERIFIED",
                            color = NidanTokens.Warning,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(NidanTokens.Warning.copy(alpha = 0.14f)).padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                        if (patient.weightIsEstimated && resolvedWeightKg != null && draft.spec.mgPerKg > 0) {
                            Text(
                                "EST WT",
                                color = NidanTokens.Info,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(NidanTokens.Info.copy(alpha = 0.14f)).padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (resolvedWeightKg != null && draft.spec.mgPerKg > 0) check.displayDose else "Verify dose clinically",
                    style = NidanTokens.monoStyle(17.sp, FontWeight.SemiBold, if (check.status == SafetyStatus.BLOCK) NidanTokens.Danger else NidanTokens.Accent)
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        draft.frequencyText,
                        color = NidanTokens.TextPrimary, fontSize = 10.sp,
                        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Text(
                        draft.durationText,
                        color = NidanTokens.TextPrimary, fontSize = 10.sp,
                        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (draft.spec.mgPerKg > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(check.reason, color = NidanTokens.TextTertiary, fontSize = 10.sp)
                }
                if (draft.substituteOption.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Use local substitute", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                        GlassSwitch(checked = draft.useSubstitute, onCheckedChange = { onToggleSubstitute(draft.spec.id) })
                    }
                }
            }
        }
    }

    if (rx.procedures.isNotEmpty() || rx.followUpTimeline.isNotEmpty()) {
        GlassCard(tier = GlassTier.STATIC) {
            if (rx.procedures.isNotEmpty()) {
                Text("IPD Procedure Suggestions", color = NidanTokens.Info, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                rx.procedures.forEach { Text("• $it", color = NidanTokens.TextPrimary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
            }
            if (rx.followUpTimeline.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Follow-Up & Monitoring", color = NidanTokens.Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                rx.followUpTimeline.forEachIndexed { idx, step ->
                    Text("${idx + 1}. $step", color = NidanTokens.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
    }

    if (rx.foodDos.isNotEmpty() || rx.foodDonts.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
                Text("Do's", color = NidanTokens.Success, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                if (rx.foodDos.isEmpty()) Text("—", color = NidanTokens.TextTertiary, fontSize = 11.sp)
                rx.foodDos.forEach { Text("✓ $it", color = NidanTokens.TextPrimary, fontSize = 11.sp, modifier = Modifier.padding(vertical = 1.dp)) }
            }
            GlassCard(tier = GlassTier.STATIC, modifier = Modifier.weight(1f)) {
                Text("Don'ts", color = NidanTokens.Danger, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                if (rx.foodDonts.isEmpty()) Text("—", color = NidanTokens.TextTertiary, fontSize = 11.sp)
                rx.foodDonts.forEach { Text("✕ $it", color = NidanTokens.TextPrimary, fontSize = 11.sp, modifier = Modifier.padding(vertical = 1.dp)) }
            }
        }
    }

    // Segmented Copy NextGen | Copy Full Rx | Print Slip bar
    GlassCard(tier = GlassTier.REGULAR, radius = 50.dp, padding = PaddingValues(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = onCopyNextGen, modifier = Modifier.weight(1f)) { Text("NextGen", color = Color.White, fontSize = 11.sp) }
            TextButton(onClick = onCopyFullRx, modifier = Modifier.weight(1f)) { Text("Full Rx", color = NidanTokens.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
            TextButton(onClick = onPrintSlip, modifier = Modifier.weight(1f)) { Text("Print Slip", color = Color.White, fontSize = 11.sp) }
        }
    }
}

@Composable
private fun LogTab(
    cases: List<ClinicalCaseRecord>,
    searchQuery: String,
    filterMode: Int,
    onSearchChange: (String) -> Unit,
    onFilterModeChange: (Int) -> Unit,
    onSaveActive: () -> Unit,
    onDeleteCase: (String) -> Unit,
    onSelectCase: (ClinicalCaseRecord) -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()) }
    val now = System.currentTimeMillis()
    val filtered = cases.filter { rec ->
        val qOk = searchQuery.isBlank() ||
            rec.primaryDiagnosis.contains(searchQuery, true) ||
            rec.icd10.contains(searchQuery, true) ||
            rec.caseNumber.toString().contains(searchQuery)
        val tOk = when (filterMode) {
            0 -> now - rec.timestampMs <= 86_400_000L
            1 -> now - rec.timestampMs <= 43_200_000L
            else -> true
        }
        qOk && tOk
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Log", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        TextButton(onClick = onSaveActive) { Text("Save Active", color = NidanTokens.Accent, fontSize = 12.sp) }
    }

    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchChange,
        placeholder = { Text("Search #case, Dx, ICD-10…", fontSize = 12.sp) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = NidanTokens.TextSecondary) },
        singleLine = true,
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "Today", 1 to "This shift", 2 to "All").forEach { (m, lbl) ->
            FilterChip(selected = filterMode == m, onClick = { onFilterModeChange(m) }, label = { Text(lbl, fontSize = 11.sp) })
        }
    }

    if (filtered.isEmpty()) {
        GlassCard(tier = GlassTier.STATIC) {
            Text("No cases yet.", color = NidanTokens.TextSecondary, fontSize = 13.sp)
        }
    } else {
        filtered.forEach { rec ->
            GlassCard(tier = GlassTier.STATIC, modifier = Modifier.fillMaxWidth().clickable { onSelectCase(rec) }) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("#${rec.caseNumber} · ${rec.patientSummary} · ${dateFmt.format(Date(rec.timestampMs))}", style = NidanTokens.monoStyle(10.sp, color = NidanTokens.Accent))
                        Text("${rec.primaryDiagnosis} (${rec.icd10})", color = NidanTokens.TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    }
                    IconButton(onClick = { onDeleteCase(rec.id) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = NidanTokens.TextTertiary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
