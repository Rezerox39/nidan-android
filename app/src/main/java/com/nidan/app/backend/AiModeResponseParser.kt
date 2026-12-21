package com.nidan.app.backend

import com.nidan.app.clinical.MedicationSpec
import java.util.Locale

object AiModeResponseParser {

    private val sectionHeaderRegex = Regex("""(?m)^\s*(?:\*\*|#+)?\s*([A-Z][A-Z0-9_ ]{2,26})\s*:\s*(?:\*\*)?\s*(.*)$""")
    private val bulletPrefixRegex = Regex("""^\s*(?:[-*•]+|\d+[.)])\s*""")
    private val icd10Regex = Regex("""\b([A-Z]\d{2}(?:\.\d{1,2})?)\b""")
    private val pctRegex = Regex("""(\d{1,3})\s*%""")

    private val googleNoiseLines = setOf(
        "all", "images", "videos", "news", "shopping", "maps", "books", "flights", "finance",
        "ai mode", "ai overview", "skip to main content", "accessibility help", "feedback",
        "sign in", "settings", "tools", "search results", "more", "show more", "show less",
        "dive deeper in ai mode", "ask anything", "people also ask"
    )

    private fun sanitizeRawText(rawText: String): String {
        return rawText
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .map { it.trim() }
            .filter { line ->
                if (line.isBlank()) return@filter false
                val lower = line.lowercase(Locale.ROOT)
                if (lower in googleNoiseLines) return@filter false
                if (lower.startsWith("ai responses may include mistakes")) return@filter false
                if (lower.startsWith("searching for") || lower.startsWith("search instead for")) return@filter false
                if (lower.startsWith("about ") && lower.contains(" results")) return@filter false
                true
            }
            .joinToString("\n")
    }

    fun splitSections(rawText: String): Map<String, List<String>> {
        val sections = linkedMapOf<String, MutableList<String>>()
        var currentKey: String? = null
        val cleaned = sanitizeRawText(rawText)

        for (rawLine in cleaned.lines()) {
            val line = rawLine.trim()
            if (line.isBlank()) continue
            val match = sectionHeaderRegex.find(line)
            if (match != null) {
                val candidateKey = match.groupValues[1].trim().uppercase(Locale.ROOT).replace(" ", "_")
                if (isKnownHeading(candidateKey)) {
                    currentKey = candidateKey
                    val trailing = match.groupValues[2].trim()
                    val list = sections.getOrPut(currentKey) { mutableListOf() }
                    if (trailing.isNotBlank()) list.add(stripBullet(trailing))
                    continue
                }
            }
            if (currentKey != null) {
                sections.getOrPut(currentKey) { mutableListOf() }.add(stripBullet(line))
            }
        }
        return sections
    }

    private fun isKnownHeading(key: String): Boolean {
        val known = setOf(
            "SUMMARY", "ABNORMAL_FINDINGS", "RED_FLAGS", "HISTORY_FOCUS",
            "CAPTURED", "MISSING", "QUESTIONS_EN", "QUESTIONS_MR", "EXAM", "POCT_TESTS", "LAB_TESTS",
            "PRIMARY_DX", "ICD10", "PROBABILITY_PCT", "PROBABILITY", "DIFFERENTIATORS", "DIFFERENTIALS",
            "SEVERITY_PCT", "SEVERITY_LABEL", "SEVERITY", "MEDICATIONS", "PROCEDURES",
            "FOLLOW_UP", "FOLLOWUP", "FOOD_DOS", "FOOD_DONTS"
        )
        return key in known
    }

    private fun stripBullet(text: String): String =
        text.replace(bulletPrefixRegex, "").replace("**", "").trim()

    private fun fallbackBullets(rawText: String, maxItems: Int = 6): List<String> {
        return rawText.lines()
            .map { stripBullet(it) }
            .filter { it.length in 10..220 }
            .distinct()
            .take(maxItems)
    }

    fun parseIntakeTriage(rawText: String): ParsedIntakeTriage {
        val sections = splitSections(rawText)
        val summary = sections["SUMMARY"]?.joinToString(" ").orEmpty()
            .ifBlank {
                rawText.lines().map { stripBullet(it) }.firstOrNull { it.length > 20 }?.take(260)
                    ?: "Initial intake search completed."
            }
        val abnormal = sections["ABNORMAL_FINDINGS"].orEmpty().filter { it.isNotBlank() }
        val redFlags = sections["RED_FLAGS"].orEmpty().filter { it.isNotBlank() }
        val focus = sections["HISTORY_FOCUS"].orEmpty().filter { it.isNotBlank() }
            .ifEmpty { fallbackBullets(rawText, 4) }

        return ParsedIntakeTriage(
            chiefComplaintSummary = summary,
            abnormalFindings = abnormal,
            immediateRedFlags = redFlags,
            historyFocus = focus,
            rawAnswer = rawText.trim()
        )
    }

    fun parseWorkup(rawText: String): ParsedWorkup {
        val sections = splitSections(rawText)
        val captured = sections["CAPTURED"].orEmpty().filter { it.isNotBlank() }
        val missing = sections["MISSING"].orEmpty().filter { it.isNotBlank() }
        val qEn = sections["QUESTIONS_EN"].orEmpty().filter { it.isNotBlank() }
        val qMr = sections["QUESTIONS_MR"].orEmpty().filter { it.isNotBlank() }

        val questions = if (qEn.isNotEmpty()) {
            qEn.mapIndexed { idx, en ->
                QuestionItem(
                    id = "q_${idx + 1}",
                    en = en,
                    mr = qMr.getOrNull(idx).orEmpty()
                )
            }
        } else {
            val extractedQuestions = rawText.lines()
                .map { stripBullet(it) }
                .filter { it.contains("?") && it.length in 10..200 }
                .distinct()
                .take(6)
            val marathiLines = rawText.lines()
                .map { stripBullet(it) }
                .filter { containsDevanagari(it) && it.length in 6..200 }
            extractedQuestions.mapIndexed { idx, q ->
                QuestionItem("q_${idx + 1}", q, marathiLines.getOrNull(idx).orEmpty())
            }
        }

        val exam = sections["EXAM"].orEmpty().filter { it.isNotBlank() }
        val poct = sections["POCT_TESTS"].orEmpty().filter { it.isNotBlank() }
        val labs = sections["LAB_TESTS"].orEmpty().filter { it.isNotBlank() }

        return ParsedWorkup(
            captured = captured.ifEmpty { listOf("Presentation received from Intake") },
            missing = missing,
            questions = questions.ifEmpty {
                fallbackBullets(rawText, 4).mapIndexed { idx, line ->
                    QuestionItem("q_${idx + 1}", line, "")
                }
            },
            examRequired = exam,
            bedsidePoctTests = poct,
            labTests = labs,
            rawAnswer = rawText.trim()
        )
    }

    fun parseDiagnosis(rawText: String): ParsedDiagnosis {
        val cleanText = sanitizeRawText(rawText)
        val sections = splitSections(cleanText)
        val primaryLine = sections["PRIMARY_DX"]?.firstOrNull().orEmpty()
        val icdLine = sections["ICD10"]?.firstOrNull().orEmpty()
        val probLine = (sections["PROBABILITY_PCT"] ?: sections["PROBABILITY"])?.firstOrNull().orEmpty()

        val icdCode = icd10Regex.find(icdLine)?.groupValues?.get(1)
            ?: icd10Regex.find(primaryLine)?.groupValues?.get(1)
            ?: icd10Regex.find(cleanText)?.groupValues?.get(1)
            ?: "R69"

        val primaryName = primaryLine
            .replace(icd10Regex, "")
            .replace("()", "")
            .trim()
            .ifBlank {
                cleanText.lines().map { stripBullet(it) }.firstOrNull { it.length in 6..90 }
                    ?: "Pending refinement"
            }

        val probPct = (pctRegex.find(probLine)?.groupValues?.get(1)
            ?: probLine.filter { it.isDigit() }.take(3).ifBlank { null }
            ?: pctRegex.find(cleanText)?.groupValues?.get(1))
            ?.toIntOrNull()
            ?.coerceIn(5, 99)
            ?: 65

        val differentiators = sections["DIFFERENTIATORS"].orEmpty().filter { it.isNotBlank() }
            .ifEmpty { fallbackBullets(cleanText, 4) }

        val diffLines = sections["DIFFERENTIALS"].orEmpty().filter { it.isNotBlank() }
        val differentials = diffLines.map { line ->
            val dIcd = icd10Regex.find(line)?.groupValues?.get(1).orEmpty()
            val dPct = pctRegex.find(line)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 95) ?: 25
            val cleanName = line
                .substringBefore("—")
                .substringBefore(" - ")
                .replace(icd10Regex, "")
                .replace(pctRegex, "")
                .replace("()", "")
                .trim()
                .ifBlank { line.take(50) }
            val rationale = if (line.contains("—")) line.substringAfter("—").trim()
            else if (line.contains(" - ")) line.substringAfter(" - ").trim()
            else ""
            DifferentialItem(name = cleanName, icd10 = dIcd, probabilityPct = dPct, rationale = rationale)
        }

        return ParsedDiagnosis(
            primaryName = primaryName,
            icd10Code = icdCode,
            probabilityPct = probPct,
            differentiators = differentiators,
            differentials = differentials,
            rawAnswer = rawText.trim()
        )
    }

    fun parseRx(rawText: String): ParsedRx {
        val cleanText = sanitizeRawText(rawText)
        val sections = splitSections(cleanText)
        val redFlags = sections["RED_FLAGS"].orEmpty().filter { it.isNotBlank() }
        val sevPctLine = (sections["SEVERITY_PCT"] ?: sections["SEVERITY"])?.firstOrNull().orEmpty()
        val severityPct = (pctRegex.find(sevPctLine)?.groupValues?.get(1)
            ?: sevPctLine.filter { it.isDigit() }.take(3).ifBlank { null })
            ?.toIntOrNull()
            ?.coerceIn(5, 100)
            ?: when {
                cleanText.contains("severe", ignoreCase = true) -> 78
                cleanText.contains("moderate", ignoreCase = true) -> 52
                else -> 30
            }
        val severityLabel = sections["SEVERITY_LABEL"]?.firstOrNull()?.take(24)
            ?: when {
                severityPct >= 70 -> "Severe"
                severityPct >= 45 -> "Moderate"
                else -> "Mild"
            }

        val medLines = sections["MEDICATIONS"].orEmpty().filter { it.isNotBlank() }
        val medications = medLines.mapIndexed { idx, line ->
            buildMedicationDraft(idx, line)
        }.ifEmpty {
            listOf(defaultParacetamolDraft(0))
        }

        val procedures = sections["PROCEDURES"].orEmpty().filter { it.isNotBlank() }
        val followUp = (sections["FOLLOW_UP"] ?: sections["FOLLOWUP"]).orEmpty().filter { it.isNotBlank() }
        val foodDos = sections["FOOD_DOS"].orEmpty().filter { it.isNotBlank() }
        val foodDonts = sections["FOOD_DONTS"].orEmpty().filter { it.isNotBlank() }

        return ParsedRx(
            redFlags = redFlags,
            severityPct = severityPct,
            severityLabel = severityLabel,
            medications = medications,
            procedures = procedures,
            followUpTimeline = followUp,
            foodDos = foodDos,
            foodDonts = foodDonts,
            rawAnswer = rawText.trim()
        )
    }

    private fun buildMedicationDraft(index: Int, rawLine: String): ParsedMedicationDraft {
        val lower = rawLine.lowercase(Locale.ROOT)
        val freq = when {
            lower.contains("q6h") || lower.contains("4 times") || lower.contains("qid") -> "Q6H / QID"
            lower.contains("tds") || lower.contains("tid") || lower.contains("3 times") || lower.contains("q8h") -> "TID / Q8H"
            lower.contains("bd") || lower.contains("bid") || lower.contains("twice") || lower.contains("q12h") -> "BID / Q12H"
            lower.contains("od") || lower.contains("once") || lower.contains("daily") -> "Once daily (OD)"
            lower.contains("sos") || lower.contains("prn") -> "PRN / SOS"
            else -> "As clinically verified"
        }
        val duration = Regex("""(?i)(\d+\s*(?:days?|hrs?|hours?|weeks?))""").find(rawLine)?.groupValues?.get(1) ?: "3–5 days"

        return when {
            lower.contains("paracetamol") || lower.contains("acetaminophen") -> defaultParacetamolDraft(index, freq, duration)
            lower.contains("ibuprofen") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index",
                    generic = "Ibuprofen Suspension",
                    form = "100 mg / 5 mL",
                    mgPerKg = 10.0,
                    concentrationMgPerMl = 20.0,
                    perDoseMaxMg = 400.0,
                    dailyMaxMg = 1200.0,
                    dosesPerDay = 3,
                    allergyClass = "nsaid ibuprofen aspirin",
                    blockedAgeMonths = 6,
                    pregnancyBlock = true
                ),
                frequencyText = freq,
                durationText = duration,
                substituteOption = "Paracetamol 250 mg / 5 mL"
            )
            lower.contains("amoxicillin") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index",
                    generic = "Amoxicillin",
                    form = "250 mg / 5 mL",
                    mgPerKg = 15.0,
                    concentrationMgPerMl = 50.0,
                    perDoseMaxMg = 500.0,
                    dailyMaxMg = 1500.0,
                    dosesPerDay = 3,
                    allergyClass = "penicillin amoxicillin beta-lactam"
                ),
                frequencyText = freq,
                durationText = duration,
                substituteOption = "Azithromycin (if beta-lactam allergic)"
            )
            lower.contains("azithromycin") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index",
                    generic = "Azithromycin",
                    form = "200 mg / 5 mL",
                    mgPerKg = 10.0,
                    concentrationMgPerMl = 40.0,
                    perDoseMaxMg = 500.0,
                    dailyMaxMg = 500.0,
                    dosesPerDay = 1,
                    allergyClass = "macrolide azithromycin"
                ),
                frequencyText = "Once daily (OD)",
                durationText = "3 days",
                substituteOption = "Clarithromycin (local stock)"
            )
            lower.contains("cetirizine") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index",
                    generic = "Cetirizine",
                    form = "5 mg / 5 mL",
                    mgPerKg = 0.25,
                    concentrationMgPerMl = 1.0,
                    perDoseMaxMg = 10.0,
                    dailyMaxMg = 10.0,
                    dosesPerDay = 1,
                    allergyClass = "cetirizine antihistamine",
                    blockedAgeMonths = 6
                ),
                frequencyText = "Once daily (HS)",
                durationText = duration,
                substituteOption = "Levocetirizine 2.5 mg / 5 mL"
            )
            lower.contains("ondansetron") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index",
                    generic = "Ondansetron",
                    form = "2 mg / 5 mL",
                    mgPerKg = 0.15,
                    concentrationMgPerMl = 0.4,
                    perDoseMaxMg = 4.0,
                    dailyMaxMg = 12.0,
                    dosesPerDay = 3,
                    allergyClass = "ondansetron setron"
                ),
                frequencyText = freq,
                durationText = duration,
                substituteOption = "Oral Rehydration Solution (ORS)"
            )
            else -> {
                val cleanName = rawLine.substringBefore(",").substringBefore("—").take(42).trim()
                    .ifBlank { "Suggested Medication ${index + 1}" }
                ParsedMedicationDraft(
                    spec = MedicationSpec(
                        id = "m_$index",
                        generic = cleanName,
                        form = "Verify strength & form",
                        mgPerKg = 0.0,
                        concentrationMgPerMl = 0.0,
                        perDoseMaxMg = 0.0,
                        dailyMaxMg = 0.0,
                        dosesPerDay = 1,
                        allergyClass = cleanName.lowercase(Locale.ROOT),
                        unverified = true
                    ),
                    frequencyText = freq,
                    durationText = duration,
                    substituteOption = "Verify generic stock locally"
                )
            }
        }
    }

    private fun defaultParacetamolDraft(
        index: Int,
        freq: String = "Q6H / PRN fever",
        duration: String = "3 days"
    ) = ParsedMedicationDraft(
        spec = MedicationSpec(
            id = "m_$index",
            generic = "Paracetamol Syrup",
            form = "250 mg / 5 mL",
            mgPerKg = 15.0,
            concentrationMgPerMl = 50.0,
            perDoseMaxMg = 500.0,
            dailyMaxMg = 2000.0,
            dosesPerDay = 4,
            allergyClass = "paracetamol acetaminophen"
        ),
        frequencyText = freq,
        durationText = duration,
        substituteOption = "Paracetamol 120 mg / 5 mL (adjust mL)"
    )

    private fun containsDevanagari(text: String): Boolean =
        text.any { it in '\u0900'..'\u097F' }
}
