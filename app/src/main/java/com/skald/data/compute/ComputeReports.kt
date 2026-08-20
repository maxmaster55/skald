/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.compute

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where engines publish what they measured, and the settings screen reads it.
 *
 * Deliberately in memory only. A stored result would outlive the thing it
 * describes — a driver update, a model swap, a different thermal state — and a
 * stale "runs on the NPU" is worse than no claim at all. Re-measuring costs a
 * few hundred milliseconds at model load.
 */
@Singleton
class ComputeReports @Inject constructor() {

    /**
     * Keyed by engine id rather than by job, so each model carries its own
     * result.
     *
     * Keying by job meant one entry per job, overwritten by whichever engine
     * loaded last — so a settings screen listing six models could only ever fill
     * in the badge for the one currently selected, and every other card sat on
     * "Not tested" no matter how many times the test was run. The job is still
     * on the report, so the per-job view is a filter over this rather than a
     * second map to keep in step.
     */
    private val _reports = MutableStateFlow<Map<String, ComputeReport>>(emptyMap())
    val reports: StateFlow<Map<String, ComputeReport>> = _reports.asStateFlow()

    fun publish(report: ComputeReport) {
        // One line per report, because the alternative is reading the answer off
        // a settings screen — which needs the phone in hand, and says nothing
        // about the run that happened while it was in a pocket.
        android.util.Log.i(
            "SkaldCompute",
            report.trials.joinToString(
                prefix = "${report.job}/${report.engineId} [${report.runtime}] -> ${report.chosen}: ",
                separator = ", "
            ) { trial ->
                val time = trial.msPerOp?.let { "%.1fms".format(it) } ?: "-"
                "${trial.backend}=${trial.status}($time)${trial.note.let { if (it.isBlank()) "" else " '$it'" }}"
            }
        )
        _reports.update { it + (report.engineId to report) }
    }

    fun clear(engineId: String) {
        _reports.update { it - engineId }
    }

    companion object {
        /**
         * Builds a report from raw timings, deciding the winner on time alone.
         *
         * A backend only wins if it is meaningfully faster, not merely faster:
         * inside the noise floor the CPU keeps the job, because switching to an
         * accelerator costs memory and power that a 3% gain does not repay.
         */
        fun from(
            job: ComputeJob,
            engineId: String,
            runtime: String,
            timings: Map<Backend, Result<Double>>,
            unavailable: Map<Backend, String> = emptyMap(),
            /**
             * Why a backend performed as it did, for the ones that did run.
             *
             * A GPU that loses by 3x is not a mystery to be shrugged at — it
             * usually lost for a nameable reason, and "340 ms" alone invites the
             * user to keep re-running the test hoping for a different answer.
             */
            notes: Map<Backend, String> = emptyMap()
        ): ComputeReport {
            val cpu = timings[Backend.CPU]?.getOrNull()
            val best = timings.entries
                .mapNotNull { (b, r) -> r.getOrNull()?.let { b to it } }
                .minByOrNull { it.second }
            val winner = when {
                best == null -> Backend.CPU
                cpu != null && best.second > cpu * MEANINGFUL_MARGIN -> Backend.CPU
                else -> best.first
            }

            val trials = Backend.entries.map { backend ->
                val note = unavailable[backend]
                val result = timings[backend]
                when {
                    // Checked first, on purpose. llama.cpp reports put Backend.CPU
                    // in [unavailable] with an explanatory note ("nothing to race
                    // it against") because there genuinely was no alternative to
                    // time — but CPU is still what runs, so it is [winner] by the
                    // fallback branch above. Checking `note != null` first used to
                    // win regardless of that, so the one backend actually in use
                    // rendered as UNAVAILABLE right alongside the two that truly
                    // were — every row on the card reading "Unavailable" made a
                    // working model look dead.
                    backend == winner ->
                        BackendTrial(
                            backend, result?.getOrNull(), TrialStatus.WON,
                            (note ?: notes[backend]).orEmpty()
                        )
                    note != null -> BackendTrial(backend, null, TrialStatus.UNAVAILABLE, note)
                    result == null -> BackendTrial(backend, null, TrialStatus.UNAVAILABLE, "Not offered by this runtime")
                    result.isFailure -> BackendTrial(
                        backend, null, TrialStatus.FAILED,
                        // Native error messages arrive as several lines with a
                        // stack-ish tail. Flattened here rather than at each call
                        // site, because a note with newlines in it breaks both the
                        // one-line log below and the two-line label in settings.
                        result.exceptionOrNull()?.message.orEmpty()
                            .replace(Regex("\\s+"), " ").trim().take(160)
                    )
                    else ->
                        BackendTrial(backend, result.getOrNull(), TrialStatus.SLOWER, notes[backend].orEmpty())
                }
            }
            return ComputeReport(job, engineId, runtime, trials, winner, System.currentTimeMillis())
        }

        /** A backend has to beat the CPU by this much to be worth switching to. */
        private const val MEANINGFUL_MARGIN = 0.95
    }
}
