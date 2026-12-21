package com.nidan.app.backend

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class CaseRepository(context: Context) {
    private val prefs = context.getSharedPreferences("nidan_local_store", Context.MODE_PRIVATE)

    fun loadCases(): List<ClinicalCaseRecord> {
        val raw = prefs.getString(KEY_CASES, null) ?: return defaultSeedCases()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ClinicalCaseRecord(
                            id = o.optString("id", "case_$i"),
                            caseNumber = o.optInt("caseNumber", 100 + i),
                            timestampMs = o.optLong("timestampMs", System.currentTimeMillis()),
                            patientSummary = o.optString("patientSummary", ""),
                            primaryDiagnosis = o.optString("primaryDiagnosis", "Pending"),
                            icd10 = o.optString("icd10", "R69"),
                            severityLabel = o.optString("severityLabel", "Mild"),
                            transcript = o.optString("transcript", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            defaultSeedCases()
        }
    }

    fun saveCases(cases: List<ClinicalCaseRecord>) {
        val arr = JSONArray()
        cases.take(200).forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("caseNumber", c.caseNumber)
                    put("timestampMs", c.timestampMs)
                    put("patientSummary", c.patientSummary)
                    put("primaryDiagnosis", c.primaryDiagnosis)
                    put("icd10", c.icd10)
                    put("severityLabel", c.severityLabel)
                    put("transcript", c.transcript)
                }
            )
        }
        prefs.edit().putString(KEY_CASES, arr.toString()).apply()
    }

    fun loadTemplates(): SearchTemplates {
        return SearchTemplates(
            intakeTemplate = prefs.getString(KEY_TPL_INTAKE, SearchTemplates.DEFAULT_INTAKE_TEMPLATE)
                ?: SearchTemplates.DEFAULT_INTAKE_TEMPLATE,
            workupTemplate = prefs.getString(KEY_TPL_WORKUP, SearchTemplates.DEFAULT_WORKUP_TEMPLATE)
                ?: SearchTemplates.DEFAULT_WORKUP_TEMPLATE,
            diagnosisTemplate = prefs.getString(KEY_TPL_DX, SearchTemplates.DEFAULT_DIAGNOSIS_TEMPLATE)
                ?: SearchTemplates.DEFAULT_DIAGNOSIS_TEMPLATE,
            rxTemplate = prefs.getString(KEY_TPL_RX, SearchTemplates.DEFAULT_RX_TEMPLATE)
                ?: SearchTemplates.DEFAULT_RX_TEMPLATE,
            followUpTemplate = prefs.getString(KEY_TPL_FU, SearchTemplates.DEFAULT_FOLLOWUP_TEMPLATE)
                ?: SearchTemplates.DEFAULT_FOLLOWUP_TEMPLATE
        )
    }

    fun saveTemplates(templates: SearchTemplates) {
        prefs.edit()
            .putString(KEY_TPL_INTAKE, templates.intakeTemplate)
            .putString(KEY_TPL_WORKUP, templates.workupTemplate)
            .putString(KEY_TPL_DX, templates.diagnosisTemplate)
            .putString(KEY_TPL_RX, templates.rxTemplate)
            .putString(KEY_TPL_FU, templates.followUpTemplate)
            .apply()
    }

    fun loadAccent(): AppAccent {
        val name = prefs.getString(KEY_ACCENT, AppAccent.SOLAR.name)
        return AppAccent.entries.firstOrNull { it.name == name } ?: AppAccent.SOLAR
    }

    fun saveAccent(accent: AppAccent) {
        prefs.edit().putString(KEY_ACCENT, accent.name).apply()
    }

    fun loadEngineMode(): SearchEngineMode {
        val name = prefs.getString(KEY_ENGINE_MODE, SearchEngineMode.GOOGLE_AI_MODE.name)
        return SearchEngineMode.entries.firstOrNull { it.name == name } ?: SearchEngineMode.GOOGLE_AI_MODE
    }

    fun saveEngineMode(mode: SearchEngineMode) {
        prefs.edit().putString(KEY_ENGINE_MODE, mode.name).apply()
    }

    fun loadAutoGrab(): Boolean = prefs.getBoolean(KEY_AUTO_GRAB, true)
    fun saveAutoGrab(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_GRAB, enabled).apply()
    }

    fun loadOutboundPreview(): Boolean = prefs.getBoolean(KEY_OUTBOUND_PREVIEW, false)
    fun saveOutboundPreview(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_OUTBOUND_PREVIEW, enabled).apply()
    }

    fun loadReduceMotion(): Boolean = prefs.getBoolean(KEY_REDUCE_MOTION, false)
    fun saveReduceMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCE_MOTION, enabled).apply()
    }

    fun loadReduceTransparency(): Boolean = prefs.getBoolean(KEY_REDUCE_TRANSPARENCY, false)
    fun saveReduceTransparency(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCE_TRANSPARENCY, enabled).apply()
    }

    fun loadShowMarathi(): Boolean = prefs.getBoolean(KEY_SHOW_MARATHI, true)
    fun saveShowMarathi(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_MARATHI, enabled).apply()
    }

    fun loadOnboardingDone(): Boolean = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
    fun saveOnboardingDone(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    fun loadClinicHeader(): String = prefs.getString(KEY_CLINIC_HEADER, "") ?: ""
    fun saveClinicHeader(value: String) {
        prefs.edit().putString(KEY_CLINIC_HEADER, value).apply()
    }

    fun loadDoctorHeader(): String = prefs.getString(KEY_DOCTOR_HEADER, "") ?: ""
    fun saveDoctorHeader(value: String) {
        prefs.edit().putString(KEY_DOCTOR_HEADER, value).apply()
    }

    fun nextCaseNumber(existing: List<ClinicalCaseRecord>): Int =
        (existing.maxOfOrNull { it.caseNumber } ?: 104) + 1

    private fun defaultSeedCases(): List<ClinicalCaseRecord> {
        val now = System.currentTimeMillis()
        return listOf(
            ClinicalCaseRecord(
                id = "seed_104",
                caseNumber = 104,
                timestampMs = now - 3600_000L,
                patientSummary = "4y M",
                primaryDiagnosis = "Acute Viral Bronchitis",
                icd10 = "J20.9",
                severityLabel = "Mild",
                transcript = "Fever for 3 days with dry cough and reduced oral intake."
            )
        )
    }

    companion object {
        private const val KEY_CASES = "cases_json"
        private const val KEY_TPL_INTAKE = "tpl_intake"
        private const val KEY_TPL_WORKUP = "tpl_workup"
        private const val KEY_TPL_DX = "tpl_dx"
        private const val KEY_TPL_RX = "tpl_rx"
        private const val KEY_TPL_FU = "tpl_fu"
        private const val KEY_ACCENT = "accent"
        private const val KEY_ENGINE_MODE = "engine_mode"
        private const val KEY_AUTO_GRAB = "auto_grab"
        private const val KEY_OUTBOUND_PREVIEW = "outbound_preview"
        private const val KEY_REDUCE_MOTION = "reduce_motion"
        private const val KEY_REDUCE_TRANSPARENCY = "reduce_transparency"
        private const val KEY_SHOW_MARATHI = "show_marathi"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_CLINIC_HEADER = "clinic_header"
        private const val KEY_DOCTOR_HEADER = "doctor_header"
    }
}
