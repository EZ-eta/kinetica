package com.kinetica.keyboard.engine

import kotlinx.serialization.Serializable

/** Counters for one traversal of the active dictionary, before merging languages. */
@Serializable
internal data class SearchReport(
    val streaming: Boolean,
    val rescue: Boolean,
    val fuzzy: Boolean,
    val attempts: Int,
    val offered: Int,
    val cap: Int,
    val budgetStops: Int,
    val firstStopPrefix: String?,
    val scoreBound: Int,
    val noIdealPath: Int,
    val overDtwBudget: Int,
    val start: Int,
    val pass: Int,
    val bandHigh: Int,
    val bandLow: Int,
    val tooFew: Int,
    val tooMany: Int,
    val close: Int,
    val handbacks: Int,
    val refusedHandover: Int,
)

/** Applied factors, before the language merge, in the order the composer returned. */
@Serializable
internal data class CandidateReport(
    val word: String,
    val language: String,
    val source: String,
    val tail: Boolean,
    val score: Float,
    val distance: Float,
    val frequency: Float,
    val geometry: Float,
    val bigram: Float,
    val personal: Float,
    val personalPair: Float,
    val contact: Float,
    val languageWeight: Float,
    val joinAt: Int,
)

@Serializable
internal data class DecodeReport(
    val generation: Int,
    val segmentIds: List<Long>,
    val activeLanguage: String,
    val mergeReason: String,
    val tentative: String?,
    val pageFixed: Boolean,
    val early: Boolean,
    val tailJoined: Boolean,
    val orders: Int,
    val durationsNs: Map<String, Long>,
    val activePassNs: Map<String, Long>,
    val searches: List<SearchReport>,
    val candidates: List<CandidateReport>,
) {
    companion object {
        fun from(
            ids: List<Long>, language: String, merged: WordComposer.Merged, t: DecodeTiming,
            weights: Map<String, Float>?, tailJoined: Boolean,
        ): DecodeReport {
            // An early delivery can race the worker awaiting the rare-word tier.
            // Read that tier's counters only once the worker has joined it.
            val times = linkedMapOf(
                "queue" to t.startNs - t.requestNs, "active" to t.decNs,
                "list" to t.listNs, "alternate" to t.altNs, "extra" to t.extraNs,
                "await" to t.awaitNs, "merge" to t.mergeNs,
                "delivery" to t.mainStartNs - t.postNs,
            )
            if (!t.early || tailJoined) {
                times["tail"] = t.tailNs
                times["tailWait"] = t.tailWaitNs
            }
            val passes = PassClock.NAMES.indices.filter(t::ranAt).associate { PassClock.NAMES[it] to t.passNs[it] }
            return DecodeReport(
                t.generation, ids, language, merged.reason, merged.tentative?.word,
                merged.pageFixed, t.early, tailJoined, t.orders, times.filterValues { it >= 0 },
                passes, t.searches, merged.candidates.map { c ->
                    CandidateReport(
                        c.word, c.language, c.source.name, c.tail, c.score, c.dtwDistance,
                        c.frequencyWeight, c.geometricWeight, c.bigramMultiplier, c.personalBoost,
                        c.personalBigram, c.contactKeep, weights?.get(c.language) ?: 1f, c.joinAt,
                    )
                },
            )
        }
    }
}
