package com.nidan.app.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBackendTest {

    private val samplePatient = PatientInput(
        caseNumber = 105,
        ageValue = "4",
        ageIsMonths = false,
        sex = "M",
        pregnant = false,
        tempF = "102.0",
        spo2 = "96",
        hr = "128",
        allergiesLocalOnly = "amoxicillin, ibuprofen",
        transcript = "Name: Rohan Sharma, Phone 9876543210, fever 3 days with dry cough."
    )

    @Test
    fun queryEngineScrubsPiiAndWithholdsAllergies() {
        val built = QueryTemplateEngine.buildQuery(
            stage = NidanStage.INTAKE_TRIAGE,
            patient = samplePatient,
            engineMode = SearchEngineMode.GOOGLE_AI_MODE
        )
        assertFalse(built.scrubbedQuery.contains("9876543210"))
        assertFalse(built.scrubbedQuery.contains("amoxicillin", ignoreCase = true))
        assertFalse(built.scrubbedQuery.contains("ibuprofen", ignoreCase = true))
        assertTrue(built.url.startsWith("https://www.google.com/search?udm=50&hl=en&q="))
        assertEquals(16.0, built.weightKg, 0.01)
    }

    @Test
    fun queryEngineChainsPriorStageContext() {
        val workup = ParsedWorkup(
            questions = listOf(
                QuestionItem(id = "q1", en = "Fast breathing?", triState = "YES", asked = true),
                QuestionItem(id = "q2", en = "Chest indrawing?", triState = "NO", asked = true)
            )
        )
        val dxQuery = QueryTemplateEngine.buildQuery(
            stage = NidanStage.DIAGNOSIS,
            patient = samplePatient,
            workupResult = workup
        )
        assertTrue(dxQuery.scrubbedQuery.contains("Fast breathing? = YES"))
        assertTrue(dxQuery.scrubbedQuery.contains("Chest indrawing? = NO"))
        assertTrue(dxQuery.scrubbedQuery.contains("PRIMARY_DX:"))
    }

    @Test
    fun parserExtractsStructuredWorkupWithMarathi() {
        val raw = """
            CAPTURED:
            - Fever for 3 days (102F)
            MISSING:
            - Hydration status
            QUESTIONS_EN:
            - Is the child breathing fast?
            - Is the child drinking fluids?
            QUESTIONS_MR:
            - मूल श्वास जलद घेत आहे का?
            - मूल पाणी पीत आहे का?
            EXAM:
            - Auscultate lungs for wheeze
            POCT_TESTS:
            - Rapid flu/RSV if indicated
            LAB_TESTS:
            - CBC only if persistent >5 days
        """.trimIndent()
        val parsed = AiModeResponseParser.parseWorkup(raw)
        assertEquals(2, parsed.questions.size)
        assertEquals("मूल श्वास जलद घेत आहे का?", parsed.questions[0].mr)
        assertEquals(1, parsed.examRequired.size)
        assertEquals(1, parsed.bedsidePoctTests.size)
        assertEquals(1, parsed.labTests.size)
    }

    @Test
    fun parserExtractsStructuredDiagnosis() {
        val raw = """
            PRIMARY_DX: Acute Viral Bronchitis
            ICD10: J20.9
            PROBABILITY_PCT: 76%
            DIFFERENTIATORS:
            - Dry cough without focal crackles
            - Normal SpO2 (96%)
            DIFFERENTIALS:
            - Community-acquired pneumonia (J18.9) - 18% - monitor RR
            - Allergic rhinitis (J30.9) - 6%
        """.trimIndent()
        val dx = AiModeResponseParser.parseDiagnosis(raw)
        assertEquals("Acute Viral Bronchitis", dx.primaryName)
        assertEquals("J20.9", dx.icd10Code)
        assertEquals(76, dx.probabilityPct)
        assertEquals(2, dx.differentials.size)
        assertEquals("J18.9", dx.differentials[0].icd10)
    }

    @Test
    fun parserExtractsStructuredRxMedications() {
        val raw = """
            RED_FLAGS:
            - Persistent vomiting or SpO2 < 94%
            SEVERITY_PCT: 35%
            SEVERITY_LABEL: Mild
            MEDICATIONS:
            - Paracetamol syrup 15 mg/kg Q6H for 3 days
            - Amoxicillin 250mg/5mL TID for 5 days
            PROCEDURES:
            - Warm saline nasal drops
            FOLLOW_UP:
            - Re-evaluate in 48 hours
            FOOD_DOS:
            - Plenty of warm fluids
            FOOD_DONTS:
            - Avoid cold sugary drinks
        """.trimIndent()
        val rx = AiModeResponseParser.parseRx(raw)
        assertEquals("Mild", rx.severityLabel)
        assertEquals(35, rx.severityPct)
        assertEquals(2, rx.medications.size)
        assertTrue(rx.medications[0].spec.generic.contains("Paracetamol"))
        assertTrue(rx.medications[1].spec.allergyClass.contains("penicillin"))
    }

    @Test
    fun parseRxNeverInventsParacetamolWhenNoneReturned() {
        val raw = "Monitor hydration closely and return immediately if vomiting persists."
        val rx = AiModeResponseParser.parseRx(raw)
        assertTrue(rx.medications.isEmpty())
    }

    @Test
    fun parseRxHandlesNaturalHeadingsAndProseDrugs() {
        val raw = """
            OPD Treatment:
            - Cefixime 200 mg twice daily for 5 days
            - Salbutamol inhaler 2 puffs Q6H PRN wheeze
            IPD Procedure Suggestions:
            - Nebulization with salbutamol if SpO2 drops
            Do's:
            - Oral fluids
            Don'ts:
            - Cold beverages
        """.trimIndent()
        val rx = AiModeResponseParser.parseRx(raw)
        assertEquals(2, rx.medications.size)
        assertTrue(rx.medications[0].spec.generic.contains("Cefixime"))
        assertEquals(1, rx.procedures.size)
        assertEquals(1, rx.foodDos.size)
        assertEquals(1, rx.foodDonts.size)
    }
}
