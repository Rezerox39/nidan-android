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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nidan.app.backend.*
import com.nidan.app.ui.designsystem.GlassCard
import com.nidan.app.ui.designsystem.GlassSwitch
import com.nidan.app.ui.designsystem.NidanTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StatusPill(status: SearchStatus, modifier: Modifier = Modifier) {
    val (color, label) = when (status) {
        SearchStatus.IDLE -> NidanTokens.TextSecondary to "Idle"
        SearchStatus.QUEUED -> NidanTokens.Info to "Queued"
        SearchStatus.LOADING -> NidanTokens.Accent to "Loading…"
        SearchStatus.EXTRACTING -> NidanTokens.Accent to "Grabbing…"
        SearchStatus.NEEDS_USER_ACTION -> NidanTokens.Warning to "Action Needed"
        SearchStatus.PARSED -> NidanTokens.Success to "Synced"
        SearchStatus.ERROR -> NidanTokens.Danger to "Error"
    }
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun OutboundPreviewDialog(
    builtQuery: BuiltAiQuery,
    engineMode: SearchEngineMode,
    onDismiss: () -> Unit,
    onConfirmSend: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141416),
        titleContentColor = Color.White,
        textContentColor = NidanTokens.TextPrimary,
        title = {
            Column {
                Text(
                    "Outbound Preview · Search ${builtQuery.stage.stepNumber}",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp
                )
                Text(
                    "${builtQuery.stage.label} via ${engineMode.label}",
                    color = NidanTokens.Accent,
                    fontSize = 12.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                        if (builtQuery.removedTokens.isEmpty())
                            "Allergies withheld locally. No PII tokens detected."
                        else
                            "Redacted ${builtQuery.removedTokens.size} token(s): ${builtQuery.removedTokens.joinToString(", ")}. Allergies withheld locally.",
                        color = NidanTokens.Success,
                        fontSize = 11.sp
                    )
                }
                Text(
                    builtQuery.scrubbedQuery,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(10.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmSend,
                colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                shape = CircleShape
            ) {
                Text("Search & Grab", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenInBrowser) {
                    Text("Open Browser", color = NidanTokens.Info)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = NidanTokens.TextSecondary)
                }
            }
        }
    )
}

@Composable
fun SettingsScreen(
    accent: AppAccent,
    engineMode: SearchEngineMode,
    autoGrab: Boolean,
    templates: SearchTemplates,
    onSelectAccent: (AppAccent) -> Unit,
    onSelectEngineMode: (SearchEngineMode) -> Unit,
    onToggleAutoGrab: (Boolean) -> Unit,
    onSaveTemplates: (SearchTemplates) -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenDebugConsole: () -> Unit,
    onClearCaseLog: () -> Unit,
    onClose: () -> Unit
) {
    var draftTemplates by remember(templates) { mutableStateOf(templates) }
    var editingStage by remember { mutableStateOf(NidanStage.INTAKE_TRIAGE) }
    var savedBanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text("Settings", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = {
                draftTemplates = SearchTemplates()
                onSaveTemplates(draftTemplates)
                savedBanner = true
            }) {
                Text("Reset Templates", color = NidanTokens.Warning, fontSize = 12.sp)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GlassCard {
                Text("Google AI Mode Backend", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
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
                            Text(
                                mode.label,
                                color = if (active) NidanTokens.Accent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-Grab AI Mode Answer", color = Color.White, fontWeight = FontWeight.Medium)
                        Text("Automatically extracts DOM text once streaming stabilizes.", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                    }
                    GlassSwitch(checked = autoGrab, onCheckedChange = onToggleAutoGrab)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenSignIn,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Google Sign-In", fontSize = 12.sp)
                    }
                    Button(
                        onClick = onOpenDebugConsole,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Debug Log", fontSize = 12.sp)
                    }
                }
            }

            GlassCard {
                Text("Accent Theme", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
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
                            Spacer(Modifier.width(5.dp))
                            Text(option.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            GlassCard {
                Text("Per-Page Search Templates", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(
                    "Placeholders: {patient}, {vitals}, {flags}, {transcript}, {context}, {primary_dx}, {icd10}, {weight_kg}, {question}",
                    color = NidanTokens.TextTertiary,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NidanStage.entries.forEach { st ->
                        val active = st == editingStage
                        FilterChip(
                            selected = active,
                            onClick = { editingStage = st },
                            label = { Text(st.label, fontSize = 11.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                val currentValue = draftTemplates.forStage(editingStage)
                OutlinedTextField(
                    value = currentValue,
                    onValueChange = { updated ->
                        savedBanner = false
                        draftTemplates = when (editingStage) {
                            NidanStage.INTAKE_TRIAGE -> draftTemplates.copy(intakeTemplate = updated)
                            NidanStage.WORKUP -> draftTemplates.copy(workupTemplate = updated)
                            NidanStage.DIAGNOSIS -> draftTemplates.copy(diagnosisTemplate = updated)
                            NidanStage.TREATMENT_RX -> draftTemplates.copy(rxTemplate = updated)
                            NidanStage.FOLLOWUP_QA -> draftTemplates.copy(followUpTemplate = updated)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = NidanTokens.Accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                    )
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            onSaveTemplates(draftTemplates)
                            savedBanner = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NidanTokens.Accent, contentColor = Color.Black),
                        shape = CircleShape
                    ) {
                        Text("Save Templates", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    if (savedBanner) {
                        Text("Saved locally", color = NidanTokens.Success, fontSize = 12.sp)
                    }
                }
            }

            GlassCard(danger = true) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Clear Local Case Log", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Deletes saved case history from this device only.", color = NidanTokens.TextSecondary, fontSize = 11.sp)
                    }
                    TextButton(onClick = onClearCaseLog) {
                        Text("Clear", color = NidanTokens.Danger, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text("AI Debug Console", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = onClear) {
                Text("Clear", color = NidanTokens.Warning)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (entries.isEmpty()) {
                GlassCard {
                    Text("No Google AI Mode requests recorded yet.", color = NidanTokens.TextSecondary)
                }
            } else {
                entries.forEach { entry ->
                    GlassCard {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${entry.stage.label} · ${timeFormat.format(Date(entry.timestampMs))}",
                                color = NidanTokens.Accent,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                            StatusPill(entry.status)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Query sent:", color = NidanTokens.TextTertiary, fontSize = 10.sp)
                        Text(
                            entry.scrubbedQuery,
                            color = Color.White.copy(alpha = 0.85f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Response: ${entry.responseChars} chars · ${entry.durationMs} ms",
                            color = NidanTokens.TextSecondary,
                            fontSize = 10.sp
                        )
                        if (entry.snippet.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                entry.snippet,
                                color = NidanTokens.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}
