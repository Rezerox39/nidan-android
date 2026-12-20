package com.nidan.app.clinical

import kotlin.math.min
import kotlin.math.roundToInt

enum class SafetyStatus { OK, WARN, BLOCK }

data class MedicationSpec(
    val id: String,
    val generic: String,
    val form: String,
    val mgPerKg: Double,
    val concentrationMgPerMl: Double,
    val perDoseMaxMg: Double,
    val dailyMaxMg: Double,
    val dosesPerDay: Int,
    val allergyClass: String,
    val blockedAgeMonths: Int? = null,
    val pregnancyBlock: Boolean = false,
    val unverified: Boolean = true
)

data class DoseCheckResult(
    val safeMg: Int,
    val displayDose: String,
    val status: SafetyStatus,
    val reason: String
)

data class ScrubResult(
    val scrubbed: String,
    val removedTokens: List<String>
)

object OutboundScrubber {
    private val idPattern = Regex("""\b\d{4}[\s-]?\d{4}[\s-]?\d{4}\b""")
    private val phonePattern = Regex("""\b\d{10,}\b""")
    private val datePattern = Regex("""\b\d{1,2}[/-]\d{1,2}[/-]\d{2,4}\b""")
    private val labelPattern = Regex("""(?i)(patient\s*name|name|opd\s*id|uhid)\s*[:=-]\s*[A-Za-z0-9\s-]{2,28}""")

    fun scrub(
        raw: String,
        ageGroup: String,
        sex: String,
        pregnant: Boolean,
        abnormalFlags: List<String>
    ): ScrubResult {
        val removed = mutableListOf<String>()
        var text = raw

        text = idPattern.replace(text) { removed.add("[ID]"); "[REDACTED_ID]" }
        text = phonePattern.replace(text) { removed.add("[PHONE]"); "[REDACTED_PHONE]" }
        text = datePattern.replace(text) { removed.add("[DATE]"); "[REDACTED_DATE]" }
        text = labelPattern.replace(text) { removed.add("[FIELD]"); "[REDACTED_IDENTIFIER]" }

        val flags = if (abnormalFlags.isEmpty()) "None" else abnormalFlags.joinToString(", ")
        val payload = buildString {
            appendLine("@@STAGE WORKUP")
            appendLine("Patient: $ageGroup, $sex" + if (pregnant) ", Pregnant" else "")
            appendLine("Abnormal flags: $flags")
            appendLine("Allergies: [WITHHELD_LOCAL_ONLY]")
            appendLine("Summary:")
            append(text.trim())
        }
        return ScrubResult(payload, removed)
    }
}

object ClinicalEngine {
    fun estimateWeightKg(ageValue: Int, isMonths: Boolean): Double {
        return if (isMonths) {
            ((ageValue / 2.0) + 4.0)
        } else if (ageValue <= 10) {
            ((ageValue + 4) * 2).toDouble()
        } else {
            (ageValue * 2.1).coerceIn(40.0, 72.0)
        }
    }

    fun calculateLocalDose(
        med: MedicationSpec,
        weightKg: Double,
        allergies: String,
        ageMonths: Int,
        pregnant: Boolean
    ): DoseCheckResult {
        val tokens = allergies.lowercase().split(',', ';', '/').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.any { med.allergyClass.lowercase().contains(it) || med.generic.lowercase().contains(it) }) {
            return DoseCheckResult(0, "BLOCKED", SafetyStatus.BLOCK, "Allergy conflict matched ${med.allergyClass}")
        }
        if (med.blockedAgeMonths != null && ageMonths < med.blockedAgeMonths) {
            return DoseCheckResult(0, "BLOCKED", SafetyStatus.BLOCK, "Contraindicated under ${med.blockedAgeMonths} months")
        }
        if (med.pregnancyBlock && pregnant) {
            return DoseCheckResult(0, "BLOCKED", SafetyStatus.BLOCK, "Contraindicated in pregnancy")
        }

        val rawMg = (med.mgPerKg * weightKg).roundToInt()
        val perDoseCap = min(med.perDoseMaxMg, med.dailyMaxMg / med.dosesPerDay).roundToInt()
        val capped = rawMg > perDoseCap
        val safeMg = if (capped) perDoseCap else rawMg

        val display = if (med.concentrationMgPerMl > 0) {
            val ml = ((safeMg / med.concentrationMgPerMl) * 2.0).roundToInt() / 2.0
            "$safeMg mg (${"%.1f".format(ml)} mL)"
        } else {
            "$safeMg mg"
        }

        val status = if (capped) SafetyStatus.WARN else SafetyStatus.OK
        val reason = if (capped) "Clamped from $rawMg mg to max safe dose $perDoseCap mg" else "Within local caps"
        return DoseCheckResult(safeMg, display, status, reason)
    }
}
