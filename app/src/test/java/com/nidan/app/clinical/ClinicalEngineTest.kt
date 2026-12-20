package com.nidan.app.clinical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClinicalEngineTest {
    private val paracetamol = MedicationSpec(
        id = "m1",
        generic = "Paracetamol Syrup",
        form = "250 mg / 5 mL",
        mgPerKg = 15.0,
        concentrationMgPerMl = 50.0,
        perDoseMaxMg = 500.0,
        dailyMaxMg = 2000.0,
        dosesPerDay = 4,
        allergyClass = "acetaminophen paracetamol"
    )

    @Test
    fun estimateWeightChild4Years() {
        assertEquals(16.0, ClinicalEngine.estimateWeightKg(4, isMonths = false), 0.01)
    }

    @Test
    fun doseCapsEnforced() {
        val result = ClinicalEngine.calculateLocalDose(paracetamol, 60.0, "", 300, false)
        assertEquals(500, result.safeMg)
        assertEquals(SafetyStatus.WARN, result.status)
    }

    @Test
    fun allergyBlocksDose() {
        val result = ClinicalEngine.calculateLocalDose(paracetamol, 16.0, "paracetamol", 48, false)
        assertEquals(SafetyStatus.BLOCK, result.status)
        assertEquals("BLOCKED", result.displayDose)
    }

    @Test
    fun scrubberRemovesIdentifiers() {
        val res = OutboundScrubber.scrub(
            "Name: John Doe, ID 123456789012, Phone 9876543210, fever 3 days 20/12/2026",
            "4-year-old child",
            "M",
            false,
            listOf("Fever")
        )
        assertFalse(res.scrubbed.contains("9876543210"))
        assertFalse(res.scrubbed.contains("123456789012"))
        assertTrue(res.removedTokens.size >= 3)
    }
}
