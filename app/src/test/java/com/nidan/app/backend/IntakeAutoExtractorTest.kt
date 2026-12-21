package com.nidan.app.backend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntakeAutoExtractorTest {

    @Test
    fun extractsFullPatientDetailsAndVitals() {
        val blank = PatientInput(caseNumber = 110)
        val result = IntakeAutoExtractor.extractInto(
            blank,
            "4 year old male, weight 15.5 kg, temp 101.8F, spo2 96%, hr 118, bp 100/68, fever 3 days"
        )
        assertEquals("4", result.ageValue)
        assertFalse(result.ageIsMonths)
        assertEquals("M", result.sex)
        assertEquals("15.5", result.weightKgManual)
        assertFalse(result.weightIsEstimated)
        assertEquals("101.8", result.tempF)
        assertEquals("96", result.spo2)
        assertEquals("118", result.hr)
        assertEquals("100/68", result.bp)
    }

    @Test
    fun leavesUnmentionedFieldsBlank() {
        val blank = PatientInput(caseNumber = 111)
        val result = IntakeAutoExtractor.extractInto(blank, "Dry cough for 2 days")
        assertEquals("", result.ageValue)
        assertEquals("", result.sex)
        assertEquals("", result.weightKgManual)
        assertEquals("", result.tempF)
        assertEquals("", result.spo2)
        assertEquals("", result.hr)
        assertEquals("", result.bp)
    }

    @Test
    fun parsesMonthsAndConvertsCelsius() {
        val blank = PatientInput(caseNumber = 112)
        val result = IntakeAutoExtractor.extractInto(blank, "6 months girl, temp 38.5C")
        assertEquals("6", result.ageValue)
        assertTrue(result.ageIsMonths)
        assertEquals("F", result.sex)
        assertEquals("101.3", result.tempF)
    }
}
