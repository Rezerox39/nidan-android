package com.nidan.app.backend

import com.nidan.app.clinical.MedicationSpec

enum class NidanStage(val label: String, val stepNumber: Int, val tag: String) {
    INTAKE_TRIAGE("Intake Triage", 1, "INTAKE"),
    WORKUP("Workup", 2, "WORKUP"),
    DIAGNOSIS("Diagnosis", 3, "DIAGNOSIS"),
    TREATMENT_RX("Treatment & Rx", 4, "RX"),
    FOLLOWUP_QA("Follow-Up Q&A", 0, "FOLLOWUP")
}

enum class SearchStatus {
    IDLE,
    QUEUED,
    LOADING,
    EXTRACTING,
    NEEDS_USER_ACTION,
    PARSED,
    ERROR
}

enum class SearchEngineMode(val label: String, val udmParam: String?) {
    GOOGLE_AI_MODE("Google AI Mode (udm=50)", "50"),
    GOOGLE_STANDARD("Google Search (AI Overview)", null)
}

enum class AppAccent(val label: String, val colorHex: Long) {
    SOLAR("Solar", 0xFFFFD60A),
    MINT("Mint", 0xFF30D158),
    ICE("Ice", 0xFF64D2FF),
    MONO("Mono", 0xFFE5E5E5)
}

data class PatientInput(
    val caseNumber: Int = 105,
    val ageValue: String = "",
    val ageIsMonths: Boolean = false,
    val sex: String = "",
    val pregnant: Boolean = false,
    val weightKgManual: String = "",
    val weightIsEstimated: Boolean = true,
    val tempF: String = "",
    val spo2: String = "",
    val hr: String = "",
    val bp: String = "",
    val allergiesLocalOnly: String = "",
    val language: String = "EN",
    val transcript: String = ""
) {
    fun ageIntOrNull(): Int? = ageValue.toIntOrNull()?.takeIf { it >= 0 }
    fun ageInt(): Int = ageIntOrNull() ?: 0
    fun ageMonths(): Int = if (ageIsMonths) ageInt() else ageInt() * 12
    fun ageLabel(): String = ageIntOrNull()?.let { if (ageIsMonths) "${it}m" else "${it}y" } ?: "—"
    fun ageSexChip(): String {
        val a = ageLabel()
        val s = sex.ifBlank { "—" }
        return if (a == "—" && s == "—") "#$caseNumber" else "#$caseNumber · $a $s"
    }
    fun ageGroupDescription(): String {
        val a = ageIntOrNull() ?: return "patient (age unspecified)"
        val months = if (ageIsMonths) a else a * 12
        return when {
            months < 1 -> "neonate ($a mo)"
            months < 12 -> "infant ($months months old)"
            months < 144 -> "$a-year-old child"
            months < 216 -> "$a-year-old adolescent"
            else -> "$a-year-old adult"
        }
    }

    fun abnormalFlags(): List<String> {
        val flags = mutableListOf<String>()
        tempF.toDoubleOrNull()?.let {
            if (it >= 100.4) flags.add("Fever (${it}°F)")
            if (it >= 103.0) flags.add("High Fever")
        }
        spo2.toIntOrNull()?.let {
            if (it in 1..93) flags.add("Low SpO2 ($it%)")
        }
        hr.toIntOrNull()?.let {
            val months = ageMonths()
            val highHr = if (months < 60) 140 else if (months < 144) 120 else 100
            if (it >= highHr) flags.add("Tachycardia ($it bpm)")
        }
        if (bp.isNotBlank() && bp.contains("/")) {
            val parts = bp.split("/")
            val sys = parts.getOrNull(0)?.trim()?.toIntOrNull()
            if (sys != null && (sys >= 140 || sys < 90)) flags.add("Abnormal BP ($bp)")
        }
        if (pregnant) flags.add("Pregnant")
        return flags
    }

    fun vitalsSummary(): String {
        val parts = mutableListOf<String>()
        if (tempF.isNotBlank()) parts.add("Temp ${tempF}F")
        if (spo2.isNotBlank()) parts.add("SpO2 ${spo2}%")
        if (hr.isNotBlank()) parts.add("HR ${hr}bpm")
        if (bp.isNotBlank()) parts.add("BP $bp")
        return if (parts.isEmpty()) "Not recorded" else parts.joinToString(", ")
    }
}

data class QuestionItem(
    val id: String,
    val en: String,
    val mr: String = "",
    val asked: Boolean = false,
    val answerNote: String = "",
    val triState: String = "UNKNOWN" // YES, NO, UNKNOWN
)

data class DifferentialItem(
    val name: String,
    val icd10: String = "",
    val probabilityPct: Int = 20,
    val rationale: String = ""
)

data class ParsedIntakeTriage(
    val chiefComplaintSummary: String = "",
    val abnormalFindings: List<String> = emptyList(),
    val immediateRedFlags: List<String> = emptyList(),
    val historyFocus: List<String> = emptyList(),
    val rawAnswer: String = ""
)

data class ParsedWorkup(
    val captured: List<String> = emptyList(),
    val missing: List<String> = emptyList(),
    val questions: List<QuestionItem> = emptyList(),
    val examRequired: List<String> = emptyList(),
    val bedsidePoctTests: List<String> = emptyList(),
    val labTests: List<String> = emptyList(),
    val rawAnswer: String = ""
)

data class ParsedDiagnosis(
    val primaryName: String = "",
    val icd10Code: String = "",
    val probabilityPct: Int = 0,
    val differentiators: List<String> = emptyList(),
    val differentials: List<DifferentialItem> = emptyList(),
    val followUpInsights: List<String> = emptyList(),
    val rawAnswer: String = ""
)

data class ParsedMedicationDraft(
    val spec: MedicationSpec,
    val frequencyText: String,
    val durationText: String,
    val substituteOption: String = "",
    val useSubstitute: Boolean = false
)

data class ParsedRx(
    val redFlags: List<String> = emptyList(),
    val severityPct: Int = 30,
    val severityLabel: String = "Mild",
    val medications: List<ParsedMedicationDraft> = emptyList(),
    val procedures: List<String> = emptyList(),
    val followUpTimeline: List<String> = emptyList(),
    val foodDos: List<String> = emptyList(),
    val foodDonts: List<String> = emptyList(),
    val rawAnswer: String = ""
)

data class SearchTemplates(
    val intakeTemplate: String = DEFAULT_INTAKE_TEMPLATE,
    val workupTemplate: String = DEFAULT_WORKUP_TEMPLATE,
    val diagnosisTemplate: String = DEFAULT_DIAGNOSIS_TEMPLATE,
    val rxTemplate: String = DEFAULT_RX_TEMPLATE,
    val followUpTemplate: String = DEFAULT_FOLLOWUP_TEMPLATE
) {
    fun forStage(stage: NidanStage): String = when (stage) {
        NidanStage.INTAKE_TRIAGE -> intakeTemplate
        NidanStage.WORKUP -> workupTemplate
        NidanStage.DIAGNOSIS -> diagnosisTemplate
        NidanStage.TREATMENT_RX -> rxTemplate
        NidanStage.FOLLOWUP_QA -> followUpTemplate
    }

    companion object {
        const val DEFAULT_INTAKE_TEMPLATE =
            "Clinical intake triage for {patient}. Vitals: {vitals}. Abnormal flags: {flags}. Presentation: {transcript}. " +
            "Respond concisely under these exact headings:\n" +
            "SUMMARY:\nABNORMAL_FINDINGS:\nRED_FLAGS:\nHISTORY_FOCUS:"

        const val DEFAULT_WORKUP_TEMPLATE =
            "Clinical workup checklist for {patient}. Vitals: {vitals}. Presentation: {transcript}. {context}. " +
            "Respond concisely under these exact headings:\n" +
            "CAPTURED:\nMISSING:\nQUESTIONS_EN:\nQUESTIONS_MR:\nEXAM:\nPOCT_TESTS:\nLAB_TESTS:"

        const val DEFAULT_DIAGNOSIS_TEMPLATE =
            "Differential diagnosis for {patient}. Vitals: {vitals}. Presentation: {transcript}. {context}. " +
            "Respond concisely under these exact headings:\n" +
            "PRIMARY_DX:\nICD10:\nPROBABILITY_PCT:\nDIFFERENTIATORS:\nDIFFERENTIALS:"

        const val DEFAULT_RX_TEMPLATE =
            "Outpatient treatment plan for {primary_dx} ({icd10}) in {patient}, weight {weight_kg} kg. Vitals: {vitals}. {context}. " +
            "Respond concisely under these exact headings:\n" +
            "RED_FLAGS:\nSEVERITY_PCT:\nSEVERITY_LABEL:\nMEDICATIONS:\nPROCEDURES:\nFOLLOW_UP:\nFOOD_DOS:\nFOOD_DONTS:"

        const val DEFAULT_FOLLOWUP_TEMPLATE =
            "Clinical follow-up question regarding {primary_dx} ({icd10}) in {patient}: {question}. Provide concise practical guidance."
    }
}

data class AiDebugEntry(
    val id: String,
    val timestampMs: Long,
    val stage: NidanStage,
    val scrubbedQuery: String,
    val url: String,
    val status: SearchStatus,
    val responseChars: Int,
    val snippet: String,
    val durationMs: Long = 0L
)

data class ClinicalCaseRecord(
    val id: String,
    val caseNumber: Int,
    val timestampMs: Long,
    val patientSummary: String,
    val primaryDiagnosis: String,
    val icd10: String,
    val severityLabel: String,
    val transcript: String
)
