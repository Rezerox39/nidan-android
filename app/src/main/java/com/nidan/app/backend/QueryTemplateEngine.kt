package com.nidan.app.backend

import com.nidan.app.clinical.ClinicalEngine
import com.nidan.app.clinical.OutboundScrubber
import java.net.URLEncoder

data class BuiltAiQuery(
    val stage: NidanStage,
    val scrubbedQuery: String,
    val url: String,
    val removedTokens: List<String>,
    val weightKg: Double
)

object QueryTemplateEngine {
    fun resolveWeightKgOrNull(patient: PatientInput): Double? {
        if (!patient.weightIsEstimated) {
            return patient.weightKgManual.toDoubleOrNull()?.coerceIn(1.0, 250.0)
        }
        val age = patient.ageIntOrNull() ?: return patient.weightKgManual.toDoubleOrNull()?.coerceIn(1.0, 250.0)
        return ClinicalEngine.estimateWeightKg(age, patient.ageIsMonths)
    }

    fun resolveWeightKg(patient: PatientInput): Double = resolveWeightKgOrNull(patient) ?: 0.0

    fun buildQuery(
        stage: NidanStage,
        patient: PatientInput,
        templates: SearchTemplates = SearchTemplates(),
        engineMode: SearchEngineMode = SearchEngineMode.GOOGLE_AI_MODE,
        intakeResult: ParsedIntakeTriage? = null,
        workupResult: ParsedWorkup? = null,
        diagnosisResult: ParsedDiagnosis? = null,
        followUpQuestion: String = ""
    ): BuiltAiQuery {
        val flags = patient.abnormalFlags()
        val weightKg = resolveWeightKg(patient)
        val scrubResult = OutboundScrubber.scrub(
            raw = patient.transcript,
            ageGroup = patient.ageGroupDescription(),
            sex = patient.sex,
            pregnant = patient.pregnant,
            abnormalFlags = flags
        )
        // Extract only the scrubbed summary line content (keeps query tight for Google AI Mode)
        val scrubbedSummary = scrubResult.scrubbed
            .substringAfter("Summary:\n", scrubResult.scrubbed)
            .replace(Regex("\\s+"), " ")
            .trim()

        val patientSummary = buildString {
            append(patient.ageGroupDescription())
            append(", ")
            append(patient.sex)
            if (patient.pregnant) append(", pregnant")
        }

        val flagsText = if (flags.isEmpty()) "None" else flags.joinToString(", ")

        val contextText = when (stage) {
            NidanStage.INTAKE_TRIAGE -> ""
            NidanStage.WORKUP -> {
                if (intakeResult != null && intakeResult.chiefComplaintSummary.isNotBlank()) {
                    "Prior triage: ${intakeResult.chiefComplaintSummary}. Red flags noted: ${
                        intakeResult.immediateRedFlags.take(3).joinToString("; ")
                    }."
                } else ""
            }
            NidanStage.DIAGNOSIS -> {
                val answeredQuestions = workupResult?.questions
                    ?.filter { it.asked || it.answerNote.isNotBlank() }
                    ?.joinToString("; ") { q ->
                        if (q.answerNote.isNotBlank()) "${q.en} => ${q.answerNote}" else "${q.en} (checked)"
                    }.orEmpty()
                val parts = mutableListOf<String>()
                if (answeredQuestions.isNotBlank()) parts.add("Workup findings: $answeredQuestions")
                if (intakeResult?.chiefComplaintSummary?.isNotBlank() == true) {
                    parts.add("Triage: ${intakeResult.chiefComplaintSummary}")
                }
                parts.joinToString(". ")
            }
            NidanStage.TREATMENT_RX -> {
                val parts = mutableListOf<String>()
                parts.add("Note: allergies verified locally offline, provide standard options")
                if (!diagnosisResult?.differentiators.isNullOrEmpty()) {
                    parts.add("Key differentiators: ${diagnosisResult!!.differentiators.take(3).joinToString("; ")}")
                }
                parts.joinToString(". ")
            }
            NidanStage.FOLLOWUP_QA -> ""
        }

        val primaryDx = diagnosisResult?.primaryName?.ifBlank { "Undifferentiated febrile illness" }
            ?: "Undifferentiated febrile illness"
        val icd10 = diagnosisResult?.icd10Code?.ifBlank { "R69" } ?: "R69"

        val template = templates.forStage(stage)
        val rawFilled = template
            .replace("{patient}", patientSummary)
            .replace("{vitals}", patient.vitalsSummary())
            .replace("{flags}", flagsText)
            .replace("{transcript}", scrubbedSummary)
            .replace("{context}", contextText)
            .replace("{primary_dx}", primaryDx)
            .replace("{icd10}", icd10)
            .replace("{weight_kg}", "%.1f".format(weightKg))
            .replace("{question}", followUpQuestion.trim().ifBlank { "What warning signs require urgent referral?" })
            .replace(Regex("\\s+\\.\\s*"), ". ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

        // Extra defense: strip any accidental allergy value leak from user-edited templates or transcript
        var safeQuery = rawFilled
        val allergyTokens = patient.allergiesLocalOnly
            .split(',', ';', '/')
            .map { it.trim() }
            .filter { it.length >= 4 }
        allergyTokens.forEach { token ->
            safeQuery = safeQuery.replace(Regex("(?i)\\b${Regex.escape(token)}\\b"), "[LOCAL_ALLERGY]")
        }

        val url = buildGoogleUrl(safeQuery, engineMode)
        return BuiltAiQuery(
            stage = stage,
            scrubbedQuery = safeQuery,
            url = url,
            removedTokens = scrubResult.removedTokens,
            weightKg = weightKg
        )
    }

    fun buildGoogleUrl(query: String, mode: SearchEngineMode = SearchEngineMode.GOOGLE_AI_MODE): String {
        val encoded = try {
            URLEncoder.encode(query, "UTF-8")
        } catch (_: Exception) {
            query.replace(" ", "+")
        }
        return if (mode.udmParam != null) {
            "https://www.google.com/search?udm=${mode.udmParam}&hl=en&q=$encoded"
        } else {
            "https://www.google.com/search?hl=en&q=$encoded"
        }
    }
}
