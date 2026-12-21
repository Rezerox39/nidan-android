package com.nidan.app.backend

import com.nidan.app.clinical.MedicationSpec
import java.util.Locale

object AiModeResponseParser {

    private val sectionHeaderRegex = Regex("""(?m)^\s*(?:\*\*|#+|\d+[.)]\s*)?\s*([A-Za-z][A-Za-z0-9_ /&'-]{1,36})\s*:\s*(?:\*\*)?\s*(.*)$""")
    private val bulletPrefixRegex = Regex("""^\s*(?:[-*•▪▸]+|\d+[.)])\s*""")
    private val icd10Regex = Regex("""\b([A-Z]\d{2}(?:\.\d{1,2})?)\b""")
    private val pctRegex = Regex("""(\d{1,3})\s*%""")
    private val medLineRegex = Regex(
        """(?i)\b(\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu)|tablet|tab\.?|syrup|syp\.?|capsule|cap\.?|inhaler|drops|ointment|cream|gel|suspension|susp\.?|ors|zinc|salbutamol|paracetamol|acetaminophen|ibuprofen|amoxicillin|augmentin|cefixime|azithromycin|pantoprazole|omeprazole|ondansetron|cetirizine|levocetirizine|montelukast|doxycycline|metronidazole|ciprofloxacin|prednisolone|albendazole)\b"""
    )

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

    private fun canonicalHeading(raw: String): String? {
        val k = raw.trim().uppercase(Locale.ROOT)
            .replace("'", "")
            .replace("’", "")
            .replace(Regex("[^A-Z0-9_ ]"), " ")
            .replace(Regex("\\s+"), "_")
            .trim('_')

        return when {
            k in setOf("SUMMARY", "OVERVIEW", "ASSESSMENT", "TRIAGE") -> "SUMMARY"
            k in setOf("ABNORMAL_FINDINGS", "ABNORMAL", "KEY_FINDINGS") -> "ABNORMAL_FINDINGS"
            k in setOf("RED_FLAGS", "RED_FLAG", "WARNING_SIGNS", "DANGER_SIGNS", "ALARM_SIGNS", "URGENT_SIGNS") -> "RED_FLAGS"
            k in setOf("HISTORY_FOCUS", "FOCUS") -> "HISTORY_FOCUS"

            k in setOf("CAPTURED", "PRESENTING_FEATURES", "KNOWN", "GIVEN") -> "CAPTURED"
            k in setOf("MISSING", "MISSING_VITALS", "NEEDED_VITALS", "NEEDED", "MISSING_INFO", "GAPS") -> "MISSING"
            k in setOf("QUESTIONS_EN", "QUESTIONS", "FOLLOW_UP_QUESTIONS", "FOLLOWUP_QUESTIONS", "SMART_QUESTIONS", "HISTORY_QUESTIONS") -> "QUESTIONS_EN"
            k in setOf("QUESTIONS_MR", "MARATHI_QUESTIONS", "MARATHI") -> "QUESTIONS_MR"
            k in setOf("EXAM", "EXAMINATION", "PHYSICAL_EXAM", "CLINICAL_EXAM", "EXAM_REQUIRED") -> "EXAM"
            k in setOf("POCT_TESTS", "POCT", "BEDSIDE_TESTS", "BEDSIDE", "POINT_OF_CARE") -> "POCT_TESTS"
            k in setOf("LAB_TESTS", "LABS", "INVESTIGATIONS", "TESTS", "DIAGNOSTIC_TESTS", "IMAGING") -> "LAB_TESTS"

            k in setOf("PRIMARY_DX", "PRIMARY_DIAGNOSIS", "MOST_PROBABLE_DIAGNOSIS", "MOST_PROBABLE", "PROBABLE_DIAGNOSIS", "DIAGNOSIS", "TOP_DIAGNOSIS") -> "PRIMARY_DX"
            k in setOf("ICD10", "ICD_10", "ICD10_CODE", "ICD") -> "ICD10"
            k in setOf("PROBABILITY_PCT", "PROBABILITY", "CONFIDENCE", "LIKELIHOOD") -> "PROBABILITY_PCT"
            k in setOf("DIFFERENTIATORS", "KEY_DIFFERENTIATORS", "KEY_FEATURES", "SUPPORTING_FEATURES", "REASONING", "RATIONALE") -> "DIFFERENTIATORS"
            k in setOf("DIFFERENTIALS", "DIFFERENTIAL_DIAGNOSIS", "DIFFERENTIAL_DIAGNOSES", "DDX", "ALTERNATIVES", "OTHER_DIAGNOSES") -> "DIFFERENTIALS"

            k in setOf("SEVERITY_PCT", "SEVERITY_SCORE") -> "SEVERITY_PCT"
            k in setOf("SEVERITY_LABEL", "SEVERITY", "ACUITY") -> "SEVERITY_LABEL"
            k in setOf("MEDICATIONS", "MEDICATION", "DRUGS", "DRUG_THERAPY", "OPD_TREATMENT", "TREATMENT", "TREATMENT_PLAN", "PHARMACOTHERAPY", "PRESCRIPTION", "RX", "FIRST_LINE", "FIRST_LINE_TREATMENT") -> "MEDICATIONS"
            k in setOf("PROCEDURES", "PROCEDURE", "IPD_PROCEDURES", "IPD_PROCEDURE_SUGGESTIONS", "IPD", "INPATIENT", "INTERVENTIONS", "SUPPORTIVE_CARE") -> "PROCEDURES"
            k in setOf("FOLLOW_UP", "FOLLOWUP", "MONITORING", "REFERRAL", "NEXT_STEPS", "REVIEW") -> "FOLLOW_UP"
            k in setOf("FOOD_DOS", "DOS", "DO_S", "DIET_DOS", "RECOMMENDED", "HOME_CARE", "DO") -> "FOOD_DOS"
            k in setOf("FOOD_DONTS", "DONTS", "DONT_S", "AVOID", "PRECAUTIONS", "CONTRAINDICATED", "DONT") -> "FOOD_DONTS"
            else -> null
        }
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
                val canonical = canonicalHeading(match.groupValues[1])
                if (canonical != null) {
                    currentKey = canonical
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

    private fun stripBullet(text: String): String =
        text.replace(bulletPrefixRegex, "").replace("**", "").replace("*", "").trim()

    private fun fallbackBullets(rawText: String, maxItems: Int = 6): List<String> {
        return sanitizeRawText(rawText).lines()
            .map { stripBullet(it) }
            .filter { it.length in 10..220 }
            .distinct()
            .take(maxItems)
    }

    fun parseIntakeTriage(rawText: String): ParsedIntakeTriage {
        val clean = sanitizeRawText(rawText)
        val sections = splitSections(clean)
        val summary = sections["SUMMARY"]?.joinToString(" ").orEmpty()
            .ifBlank {
                clean.lines().map { stripBullet(it) }.firstOrNull { it.length > 18 }?.take(260)
                    ?: "Initial intake review complete."
            }
        return ParsedIntakeTriage(
            chiefComplaintSummary = summary,
            abnormalFindings = sections["ABNORMAL_FINDINGS"].orEmpty().filter { it.isNotBlank() },
            immediateRedFlags = sections["RED_FLAGS"].orEmpty().filter { it.isNotBlank() },
            historyFocus = sections["HISTORY_FOCUS"].orEmpty().filter { it.isNotBlank() }
                .ifEmpty { fallbackBullets(clean, 4) },
            rawAnswer = clean
        )
    }

    fun parseWorkup(rawText: String): ParsedWorkup {
        val clean = sanitizeRawText(rawText)
        val sections = splitSections(clean)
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
            val extractedQuestions = clean.lines()
                .map { stripBullet(it) }
                .filter { it.contains("?") && it.length in 10..220 }
                .distinct()
                .take(8)
            val marathiLines = clean.lines()
                .map { stripBullet(it) }
                .filter { containsDevanagari(it) && it.length in 6..200 }
            extractedQuestions.mapIndexed { idx, q ->
                QuestionItem("q_${idx + 1}", q, marathiLines.getOrNull(idx).orEmpty())
            }
        }

        return ParsedWorkup(
            captured = captured,
            missing = missing,
            questions = questions.ifEmpty {
                fallbackBullets(clean, 4).mapIndexed { idx, line -> QuestionItem("q_${idx + 1}", line, "") }
            },
            examRequired = sections["EXAM"].orEmpty().filter { it.isNotBlank() },
            bedsidePoctTests = sections["POCT_TESTS"].orEmpty().filter { it.isNotBlank() },
            labTests = sections["LAB_TESTS"].orEmpty().filter { it.isNotBlank() },
            rawAnswer = clean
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
                    ?: "Review response"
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
                .ifBlank { line.take(55) }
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
            rawAnswer = cleanText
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
                else -> 32
            }
        val severityLabel = sections["SEVERITY_LABEL"]?.firstOrNull()?.take(24)
            ?: when {
                severityPct >= 70 -> "Severe"
                severityPct >= 45 -> "Moderate"
                else -> "Mild"
            }

        // Pull explicit medication section first; otherwise scan real prose lines matching drug/dose keywords.
        // NEVER invent a default drug like Paracetamol if the response didn't mention one.
        val sectionMedLines = sections["MEDICATIONS"].orEmpty().filter { it.isNotBlank() }
        val extractedMedLines = if (sectionMedLines.isNotEmpty()) {
            sectionMedLines
        } else {
            cleanText.lines()
                .map { stripBullet(it) }
                .filter { line ->
                    line.length in 6..180 &&
                        !line.endsWith(":") &&
                        medLineRegex.containsMatchIn(line)
                }
                .distinct()
                .take(8)
        }

        val medications = extractedMedLines.mapIndexed { idx, line ->
            buildMedicationDraft(idx, line)
        }

        return ParsedRx(
            redFlags = redFlags,
            severityPct = severityPct,
            severityLabel = severityLabel,
            medications = medications,
            procedures = sections["PROCEDURES"].orEmpty().filter { it.isNotBlank() },
            followUpTimeline = (sections["FOLLOW_UP"] ?: sections["FOLLOWUP"]).orEmpty().filter { it.isNotBlank() },
            foodDos = sections["FOOD_DOS"].orEmpty().filter { it.isNotBlank() },
            foodDonts = sections["FOOD_DONTS"].orEmpty().filter { it.isNotBlank() },
            rawAnswer = cleanText
        )
    }

    private fun buildMedicationDraft(index: Int, rawLine: String): ParsedMedicationDraft {
        val lower = rawLine.lowercase(Locale.ROOT)
        val freq = when {
            lower.contains("q6h") || lower.contains("4 times") || lower.contains("qid") -> "Q6H / QID"
            lower.contains("tds") || lower.contains("tid") || lower.contains("3 times") || lower.contains("q8h") -> "TID / Q8H"
            lower.contains("bd") || lower.contains("bid") || lower.contains("twice") || lower.contains("q12h") -> "BID / Q12H"
            lower.contains("od") || lower.contains("once") || lower.contains("daily") -> "Once daily (OD)"
            lower.contains("hs") || lower.contains("night") || lower.contains("bedtime") -> "At bedtime (HS)"
            lower.contains("sos") || lower.contains("prn") -> "PRN / SOS"
            else -> "Verify frequency"
        }
        val duration = Regex("""(?i)(\d+\s*(?:days?|hrs?|hours?|weeks?|doses?))""").find(rawLine)?.groupValues?.get(1) ?: "As indicated"

        return when {
            lower.contains("paracetamol") || lower.contains("acetaminophen") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Paracetamol Syrup", form = "250 mg / 5 mL",
                    mgPerKg = 15.0, concentrationMgPerMl = 50.0, perDoseMaxMg = 500.0, dailyMaxMg = 2000.0,
                    dosesPerDay = 4, allergyClass = "paracetamol acetaminophen"
                ),
                frequencyText = freq, durationText = duration, substituteOption = "Paracetamol 120 mg / 5 mL"
            )
            lower.contains("ibuprofen") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Ibuprofen Suspension", form = "100 mg / 5 mL",
                    mgPerKg = 10.0, concentrationMgPerMl = 20.0, perDoseMaxMg = 400.0, dailyMaxMg = 1200.0,
                    dosesPerDay = 3, allergyClass = "nsaid ibuprofen aspirin", blockedAgeMonths = 6, pregnancyBlock = true
                ),
                frequencyText = freq, durationText = duration, substituteOption = "Paracetamol 250 mg / 5 mL"
            )
            lower.contains("amoxicillin-clavulanate") || lower.contains("co-amoxiclav") || lower.contains("augmentin") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Amoxicillin-Clavulanate", form = "228.5 mg / 5 mL (or 625 mg tab)",
                    mgPerKg = 15.0, concentrationMgPerMl = 45.7, perDoseMaxMg = 500.0, dailyMaxMg = 1500.0,
                    dosesPerDay = 2, allergyClass = "penicillin amoxicillin clavulanate beta-lactam"
                ),
                frequencyText = freq, durationText = duration, substituteOption = "Cefixime (if penicillin-allergic)"
            )
            lower.contains("amoxicillin") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Amoxicillin", form = "250 mg / 5 mL",
                    mgPerKg = 15.0, concentrationMgPerMl = 50.0, perDoseMaxMg = 500.0, dailyMaxMg = 1500.0,
                    dosesPerDay = 3, allergyClass = "penicillin amoxicillin beta-lactam"
                ),
                frequencyText = freq, durationText = duration, substituteOption = "Azithromycin (if beta-lactam allergic)"
            )
            lower.contains("cefixime") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Cefixime", form = "100 mg / 5 mL (or 200 mg tab)",
                    mgPerKg = 4.0, concentrationMgPerMl = 20.0, perDoseMaxMg = 200.0, dailyMaxMg = 400.0,
                    dosesPerDay = 2, allergyClass = "cephalosporin cefixime beta-lactam"
                ),
                frequencyText = freq, durationText = duration, substituteOption = "Azithromycin (check sensitivity)"
            )
            lower.contains("azithromycin") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Azithromycin", form = "200 mg / 5 mL (or 500 mg tab)",
                    mgPerKg = 10.0, concentrationMgPerMl = 40.0, perDoseMaxMg = 500.0, dailyMaxMg = 500.0,
                    dosesPerDay = 1, allergyClass = "macrolide azithromycin"
                ),
                frequencyText = "Once daily (OD)", durationText = duration, substituteOption = "Clarithromycin"
            )
            lower.contains("cetirizine") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Cetirizine", form = "5 mg / 5 mL (or 10 mg tab)",
                    mgPerKg = 0.25, concentrationMgPerMl = 1.0, perDoseMaxMg = 10.0, dailyMaxMg = 10.0,
                    dosesPerDay = 1, allergyClass = "cetirizine antihistamine", blockedAgeMonths = 6
                ),
                frequencyText = freq, durationText = duration, substituteOption = "Levocetirizine"
            )
            lower.contains("ondansetron") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Ondansetron", form = "2 mg / 5 mL (or 4 mg tab)",
                    mgPerKg = 0.15, concentrationMgPerMl = 0.4, perDoseMaxMg = 4.0, dailyMaxMg = 12.0,
                    dosesPerDay = 3, allergyClass = "ondansetron setron"
                ),
                frequencyText = freq, durationText = duration, substituteOption = "ORS (small frequent sips)"
            )
            lower.contains("metronidazole") -> ParsedMedicationDraft(
                spec = MedicationSpec(
                    id = "m_$index", generic = "Metronidazole", form = "200 mg / 5 mL (or 400 mg tab)",
                    mgPerKg = 7.5, concentrationMgPerMl = 40.0, perDoseMaxMg = 400.0, dailyMaxMg = 1200.0,
                    dosesPerDay = 3, allergyClass = "metronidazole nitroimidazole", pregnancyBlock = true
                ),
                frequencyText = freq, durationText = duration, substituteOption = ""
            )
            else -> {
                // Preserve exact real medication line from Google AI Mode verbatim!
                val title = rawLine.substringBefore("—").substringBefore(" - ").substringBefore(",").trim().take(48)
                ParsedMedicationDraft(
                    spec = MedicationSpec(
                        id = "m_$index",
                        generic = title.ifBlank { "Suggested Drug ${index + 1}" },
                        form = rawLine.take(140),
                        mgPerKg = 0.0,
                        concentrationMgPerMl = 0.0,
                        perDoseMaxMg = 0.0,
                        dailyMaxMg = 0.0,
                        dosesPerDay = 1,
                        allergyClass = title.lowercase(Locale.ROOT),
                        unverified = true
                    ),
                    frequencyText = freq,
                    durationText = duration,
                    substituteOption = ""
                )
            }
        }
    }

    private fun containsDevanagari(text: String): Boolean =
        text.any { it in '\u0900'..'\u097F' }
}
