package com.nidan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nidan.app.backend.*
import com.nidan.app.ui.designsystem.GlassCard
import com.nidan.app.ui.designsystem.GlassSwitch
import com.nidan.app.ui.designsystem.GlassTier
import com.nidan.app.ui.designsystem.NidanTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StatusPill(status: SearchStatus, modifier: Modifier = Modifier) {
    val (color, label) = when (status) {
        SearchStatus.IDLE -> NidanTokens.TextSecondary to "Ready"
        SearchStatus.QUEUED -> NidanTokens.Info to "Queued"
        SearchStatus.LOADING -> NidanTokens.Accent to "Analyzing"
        SearchStatus.EXTRACTING -> NidanTokens.Accent to "Refining"
        SearchStatus.NEEDS_USER_ACTION -> NidanTokens.Warning to "Sign-in"
        SearchStatus.PARSED -> NidanTokens.Success to "Complete"
        SearchStatus.ERROR -> NidanTokens.Danger to "Offline"
    }
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.42f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutboundPreviewSheet(
    builtQuery: BuiltAiQuery,
    engineMode: SearchEngineMode,
    onDismiss: () -> Unit,
    onConfirmSend: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141418),
        shape = RoundedCornerShape(topStart = NidanTokens.SheetTopRadius, topEnd = NidanTokens.SheetTopRadius)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Outbound Privacy Preview", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                    Text("${builtQuery.stage.label} · ${engineMode.label}", color = NidanTokens.Accent, fontSize = 11.sp)
                }
                StatusPill(SearchStatus.PARSED)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(NidanTokens.Success.copy(alpha = 0.12f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = NidanTokens.Success, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (builtQuery.removedTokens.isEmpty()) "Allergies withheld locally · Clean payload"
                    else "Redacted ${builtQuery.removedTokens.size}: ${builtQuery.removedTokens.joinToString(", ")}",
                    color = NidanTokens.Success,
                    fontSize = 11.sp
                )
            }
            Text(
                builtQuery.scrubbedQuery,
                style = NidanTokens.monoStyle(11.sp, FontWeight.Normal, NidanTokens.TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(12.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onOpenInBrowser, shape = CircleShape, modifier = Modifier.weight(1f)) {
                    Text("View Browser", color = NidanTokens.Info, fontSize = 12.sp)
                }
                Button(
                    onClick = onConfirmSend,
                    colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Auto-Grab", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    accent: AppAccent,
    engineMode: SearchEngineMode,
    autoGrab: Boolean,
    outboundPreviewEnabled: Boolean,
    reduceMotion: Boolean,
    reduceTransparency: Boolean,
    showMarathi: Boolean,
    clinicHeader: String,
    doctorHeader: String,
    templates: SearchTemplates,
    onSelectAccent: (AppAccent) -> Unit,
    onSelectEngineMode: (SearchEngineMode) -> Unit,
    onToggleAutoGrab: (Boolean) -> Unit,
    onToggleOutboundPreview: (Boolean) -> Unit,
    onToggleReduceMotion: (Boolean) -> Unit,
    onToggleReduceTransparency: (Boolean) -> Unit,
    onToggleMarathi: (Boolean) -> Unit,
    onSavePrintHeaders: (String, String) -> Unit,
    onSaveTemplates: (SearchTemplates) -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenDebugConsole: () -> Unit,
    onPreviewLock: () -> Unit,
    onPreviewOnboarding: () -> Unit,
    onClearCaseLog: () -> Unit,
    onClose: () -> Unit
) {
    var draftTemplates by remember(templates) { mutableStateOf(templates) }
    var editingStage by remember { mutableStateOf(NidanStage.INTAKE_TRIAGE) }
    var clinicDraft by remember(clinicHeader) { mutableStateOf(clinicHeader) }
    var doctorDraft by remember(doctorHeader) { mutableStateOf(doctorHeader) }
    var aboutTaps by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text("Settings", color = NidanTokens.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = {
                draftTemplates = SearchTemplates()
                onSaveTemplates(draftTemplates)
            }) {
                Text("Reset", color = NidanTokens.Warning, fontSize = 12.sp)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassCard(tier = GlassTier.STATIC) {
                Text("AI Engine", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchEngineMode.entries.forEach { mode ->
                        val active = mode == engineMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) NidanTokens.Accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                                .border(1.dp, if (active) NidanTokens.Accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                .clickable { onSelectEngineMode(mode) }
                                .padding(10.dp)
                        ) {
                            Text(mode.label, color = if (active) NidanTokens.Accent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                SettingToggleRow("Background Auto-Grab", autoGrab, onToggleAutoGrab)
                SettingToggleRow("Outbound Preview Sheet", outboundPreviewEnabled, onToggleOutboundPreview)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenSignIn,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) { Text("Google Sign-In", fontSize = 11.sp) }
                    Button(
                        onClick = onOpenDebugConsole,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.12f), contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) { Text("Debug Console", fontSize = 11.sp) }
                }
            }

            GlassCard(tier = GlassTier.STATIC) {
                Text("Appearance & Accessibility", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppAccent.entries.forEach { option ->
                        val active = option == accent
                        val swatchColor = Color(option.colorHex)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(if (active) swatchColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                                .border(1.dp, if (active) swatchColor else Color.White.copy(alpha = 0.15f), CircleShape)
                                .clickable { onSelectAccent(option) }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(swatchColor))
                            Spacer(Modifier.width(4.dp))
                            Text(option.label, color = Color.White, fontSize = 11.sp)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                SettingToggleRow("Reduce Motion", reduceMotion, onToggleReduceMotion)
                SettingToggleRow("Reduce Transparency", reduceTransparency, onToggleReduceTransparency)
                SettingToggleRow("Marathi Bilingual Labels", showMarathi, onToggleMarathi)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPreviewLock, shape = CircleShape, modifier = Modifier.weight(1f)) {
                        Text("Preview Lock", color = Color.White, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onPreviewOnboarding, shape = CircleShape, modifier = Modifier.weight(1f)) {
                        Text("Onboarding", color = Color.White, fontSize = 11.sp)
                    }
                }
            }

            GlassCard(tier = GlassTier.STATIC) {
                Text("Print Header (Optional)", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = clinicDraft,
                    onValueChange = { clinicDraft = it; onSavePrintHeaders(it, doctorDraft) },
                    label = { Text("Practice Name (blank by default)", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = doctorDraft,
                    onValueChange = { doctorDraft = it; onSavePrintHeaders(clinicDraft, it) },
                    label = { Text("Clinician Name (blank by default)", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
            }

            GlassCard(tier = GlassTier.STATIC) {
                Text("Search Templates", color = NidanTokens.TextPrimary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NidanStage.entries.forEach { st ->
                        FilterChip(selected = st == editingStage, onClick = { editingStage = st }, label = { Text(st.label, fontSize = 11.sp) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = draftTemplates.forStage(editingStage),
                    onValueChange = { updated ->
                        draftTemplates = when (editingStage) {
                            NidanStage.INTAKE_TRIAGE -> draftTemplates.copy(intakeTemplate = updated)
                            NidanStage.WORKUP -> draftTemplates.copy(workupTemplate = updated)
                            NidanStage.DIAGNOSIS -> draftTemplates.copy(diagnosisTemplate = updated)
                            NidanStage.TREATMENT_RX -> draftTemplates.copy(rxTemplate = updated)
                            NidanStage.FOLLOWUP_QA -> draftTemplates.copy(followUpTemplate = updated)
                        }
                        onSaveTemplates(draftTemplates)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                    textStyle = NidanTokens.monoStyle(10.sp),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
            }

            GlassCard(tier = GlassTier.DANGER) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Clear Local Case Log", color = Color.White, fontWeight = FontWeight.Medium)
                    TextButton(onClick = onClearCaseLog) { Text("Clear", color = NidanTokens.Danger) }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        aboutTaps++
                        if (aboutTaps >= 7) {
                            aboutTaps = 0
                            onOpenDebugConsole()
                        }
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("NIDAN v0.3.0 · Local-First Clinical Aid", color = NidanTokens.TextTertiary, fontSize = 11.sp)
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = NidanTokens.TextPrimary, fontSize = 13.sp)
        GlassSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun DebugConsoleScreen(
    entries: List<AiDebugEntry>,
    onClear: () -> Unit,
    onClose: () -> Unit
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text("AI Debug Console", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = onClear) { Text("Clear", color = NidanTokens.Warning) }
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (entries.isEmpty()) {
                GlassCard(tier = GlassTier.STATIC) {
                    Text("No requests yet.", color = NidanTokens.TextSecondary)
                }
            } else {
                entries.forEach { entry ->
                    GlassCard(tier = GlassTier.STATIC) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${entry.stage.label} · ${timeFormat.format(Date(entry.timestampMs))}", color = NidanTokens.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            StatusPill(entry.status)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(entry.scrubbedQuery, style = NidanTokens.monoStyle(10.sp, color = NidanTokens.TextSecondary), maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text("${entry.responseChars} chars · ${entry.durationMs} ms", style = NidanTokens.monoStyle(10.sp, color = NidanTokens.TextTertiary))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun BiometricLockOverlay(onUnlock: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.94f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(tier = GlassTier.THICK, modifier = Modifier.padding(horizontal = 32.dp).fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = NidanTokens.Accent, modifier = Modifier.size(56.dp))
                Text("NIDAN Locked", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Screen protection active", color = NidanTokens.TextSecondary, fontSize = 12.sp)
                Button(
                    onClick = onUnlock,
                    colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                    shape = CircleShape
                ) {
                    Text("Unlock", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun OnboardingOverlay(onFinish: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val steps = listOf(
        Triple(Icons.Rounded.Mic, "Speak or Type", "Patient age, sex, weight & vitals auto-fill instantly. Unmentioned fields stay blank."),
        Triple(Icons.Rounded.AutoAwesome, "Auto-Grab AI Mode", "Runs 4-stage Google AI Mode silently in the background and arranges each page automatically."),
        Triple(Icons.Rounded.Lock, "Local-Only Safety", "Allergies never leave this device. Dose math, caps & blocks run offline.")
    )
    val (icon, title, desc) = steps[step]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(tier = GlassTier.THICK, modifier = Modifier.padding(horizontal = 28.dp).fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(icon, contentDescription = null, tint = NidanTokens.Accent, modifier = Modifier.size(44.dp))
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(desc, color = NidanTokens.TextSecondary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) { idx ->
                        Box(
                            Modifier
                                .height(6.dp)
                                .width(if (idx == step) 22.dp else 6.dp)
                                .clip(CircleShape)
                                .background(if (idx == step) NidanTokens.Accent else Color.White.copy(alpha = 0.25f))
                        )
                    }
                }
                Button(
                    onClick = { if (step < 2) step++ else onFinish() },
                    colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (step < 2) "Next" else "Start NIDAN", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
