package com.nidan.app.backend

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Automatically extracts structured patient details (age, sex, pregnancy, weight, vitals)
 * from free-text or dictated clinical intake. Fields NOT mentioned remain untouched / blank.
 */
object IntakeAutoExtractor {

    private val ageSlashSexRegex = Regex("""(?i)\b(\d{1,3})\s*(?:y|yr|yrs|year|years|yo)?\s*/\s*(m|f|male|female)\b""")
    private val ageMonthsRegex = Regex("""(?i)\b(\d{1,3})\s*(?:mo|mos|month|months|m/o)\b""")
    private val ageYearsRegex = Regex("""(?i)\b(\d{1,3})\s*(?:y|yr|yrs|year|years|yo|y/o)(?:\s*old)?\b""")
    private val sexWordRegex = Regex("""(?i)\b(male|female|boy|girl|man|woman|lady)\b""")
    private val pregnantRegex = Regex("""(?i)\b(pregnant|pregnancy|gravida|anc|trimester|gestation)\b""")
    private val notPregnantRegex = Regex("""(?i)\b(not pregnant|non[- ]?pregnant|no pregnancy)\b""")

    private val weightRegex = Regex("""(?i)\b(?:wt|weight|w)?\s*[:=]?\s*(\d{1,3}(?:\.\d{1,2})?)\s*kg\b""")
    private val tempFRegex = Regex("""(?i)\b(?:temp|t|fever|febrile)?\s*[:=]?\s*(9[5-9](?:\.\d)?|10[0-8](?:\.\d)?)\s*(?:°?\s*f|deg\s*f)?\b""")
    private val tempCRegex = Regex("""(?i)\b(?:temp|t)?\s*[:=]?\s*(3[5-9](?:\.\d)?|4[0-2](?:\.\d)?)\s*°?\s*c\b""")
    private val spo2Regex = Regex("""(?i)\b(?:spo2|sp02|sats?|o2\s*sat|oxygen)\s*[:=]?\s*(\d{2,3})\s*%?\b""")
    private val hrRegex = Regex("""(?i)\b(?:hr|pr|pulse|heart\s*rate)\s*[:=]?\s*(\d{2,3})(?:\s*bpm)?\b""")
    private val bpRegex = Regex("""(?i)\b(?:bp|blood\s*pressure)?\s*[:=]?\s*(\d{2,3}\s*/\s*\d{2,3})\b""")

    fun extractInto(current: PatientInput, text: String): PatientInput {
        if (text.isBlank()) return current.copy(transcript = text)
        var updated = current.copy(transcript = text)

        // 1. Combined shorthand like "4/M" or "28y/F"
        val slashMatch = ageSlashSexRegex.find(text)
        if (slashMatch != null) {
            val ageNum = slashMatch.groupValues[1]
            val sx = if (slashMatch.groupValues[2].lowercase(Locale.ROOT).startsWith("f")) "F" else "M"
            updated = updated.copy(ageValue = ageNum, ageIsMonths = false, sex = sx)
        } else {
            // 2. Age (months checked first so "6 months" doesn't mis-match)
            val moMatch = ageMonthsRegex.find(text)
            if (moMatch != null) {
                updated = updated.copy(ageValue = moMatch.groupValues[1], ageIsMonths = true)
            } else {
                val yrMatch = ageYearsRegex.find(text)
                if (yrMatch != null) {
                    updated = updated.copy(ageValue = yrMatch.groupValues[1], ageIsMonths = false)
                }
            }

            // 3. Sex
            val sexMatch = sexWordRegex.find(text)
            if (sexMatch != null) {
                val w = sexMatch.groupValues[1].lowercase(Locale.ROOT)
                val sx = if (w in setOf("female", "girl", "woman", "lady")) "F" else "M"
                updated = updated.copy(sex = sx, pregnant = if (sx != "F") false else updated.pregnant)
            }
        }

        // 4. Pregnancy
        if (notPregnantRegex.containsMatchIn(text)) {
            updated = updated.copy(pregnant = false)
        } else if (pregnantRegex.containsMatchIn(text) && updated.sex == "F") {
            updated = updated.copy(pregnant = true)
        }

        // 5. Weight (manual overrides EST switch)
        weightRegex.find(text)?.let { m ->
            val wt = m.groupValues[1]
            updated = updated.copy(weightKgManual = wt, weightIsEstimated = false)
        }

        // 6. Temp (°C auto-converted to °F)
        val cMatch = tempCRegex.find(text)
        if (cMatch != null) {
            val cVal = cMatch.groupValues[1].toDoubleOrNull()
            if (cVal != null) {
                val fVal = ((cVal * 9.0 / 5.0) + 32.0)
                updated = updated.copy(tempF = "%.1f".format(Locale.US, fVal))
            }
        } else {
            tempFRegex.find(text)?.let { m ->
                updated = updated.copy(tempF = m.groupValues[1])
            }
        }

        // 7. SpO2
        spo2Regex.find(text)?.let { m ->
            val v = m.groupValues[1].toIntOrNull()
            if (v != null && v in 40..100) {
                updated = updated.copy(spo2 = v.toString())
            }
        }

        // 8. HR / Pulse
        hrRegex.find(text)?.let { m ->
            val v = m.groupValues[1].toIntOrNull()
            if (v != null && v in 30..250) {
                updated = updated.copy(hr = v.toString())
            }
        }

        // 9. BP
        bpRegex.find(text)?.let { m ->
            val cleanBp = m.groupValues[1].replace(" ", "")
            val parts = cleanBp.split("/")
            val sys = parts.getOrNull(0)?.toIntOrNull()
            val dia = parts.getOrNull(1)?.toIntOrNull()
            if (sys != null && dia != null && sys in 50..260 && dia in 30..160 && sys > dia) {
                updated = updated.copy(bp = "$sys/$dia")
            }
        }

        return updated
    }

    fun countDetectedFields(patient: PatientInput): Int {
        var n = 0
        if (patient.ageValue.isNotBlank()) n++
        if (patient.sex.isNotBlank()) n++
        if (patient.weightKgManual.isNotBlank()) n++
        if (patient.tempF.isNotBlank()) n++
        if (patient.spo2.isNotBlank()) n++
        if (patient.hr.isNotBlank()) n++
        if (patient.bp.isNotBlank()) n++
        return n
    }

    fun formatTimerSeconds(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return "%02d:%02d".format(m, s)
    }

    fun safeRoundOneDecimal(v: Double): Double = (v * 10.0).roundToInt() / 10.0
}
