package com.mochyy.mochymusic.crossmix

import android.content.Context
import com.mochyy.mochymusic.constants.CrossmixLength
import com.mochyy.mochymusic.lyrics.LyricsUtils
import com.mochyy.mochymusic.mixit.MixItPlanner
import com.mochyy.mochymusic.mixit.MixItSpec
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** one planned hand-over on a clock counted in the outgoing song's beats: beat 0 is outStartMs, the bass changes hands and the next song's landing (inCueMs) is heard at swapBeat, and the outgoing song is gone by lengthBeats */
data class CrossmixPlan(
    val style: CrossmixStyle,
    val variation: Int,
    val lengthBeats: Int,
    val swapBeat: Int,
    val outStartMs: Long,
    val outBeatMs: Double,
    /** where the next song lands, its drop or its first beat, heard at swapBeat */
    val inCueMs: Long,
    /** incoming media ms per outgoing beat: its own beat length when the tempos are matched */
    val inMediaPerBeat: Double,
    /** the incoming song's speed during the mix, against the listener's own (1 when it isn't the slower one) */
    val inSpeed: Float,
    /** the outgoing song's speed from just before the mix, against the listener's own: above 1 only when the next song is the faster one */
    val outSpeed: Float = 1f,
    val beatMatched: Boolean,
    /** the transition beat the incoming player starts on (silently, if before it's heard) */
    val inStartBeat: Float,
    /** 0..1 how much the two voices would overlap, and so how far they're given bands of their own */
    val yieldAmount: Float = 0f,
    /** non-null when this plan was built from a user's Mix It custom transition */
    val mixIt: MixItSpec? = null,
    /** fractional beat length for custom Mix It windows so exact millisecond lengths are preserved */
    val exactLengthBeats: Float? = null,
    /** fractional swap beat for custom Mix It transitions */
    val exactSwapBeat: Float? = null,
) {
    /** length in beats used by the audio renderer */
    val effectiveLengthBeats: Float get() = exactLengthBeats ?: lengthBeats.toFloat()

    /** swap beat used by the audio renderer */
    val effectiveSwapBeat: Float get() = exactSwapBeat ?: swapBeat.toFloat()

    /** beats of ringing tail after the hand-over */
    val effectiveTailBeats: Int get() = mixIt?.tailBeats ?: style.tailBeats

    /** display name for logs and status */
    fun displayLabel(context: Context): String = mixIt?.let {
        MixItPlanner.transitionName(context, it.presetName, it.outEffect, it.inEffect, it.bassSwap)
    } ?: style.label

    /** incoming media time heard at a transition beat */
    fun inMediaAt(beat: Float): Double = inCueMs + (beat - effectiveSwapBeat) * inMediaPerBeat

    /** where the incoming player starts */
    val inStartMs: Long get() = inMediaAt(inStartBeat).toLong().coerceAtLeast(0L)

    /** outgoing media time of a transition beat */
    fun outMediaAt(beat: Float): Double = outStartMs + beat * outBeatMs

    /** the outgoing player can be let go after this (tails included) */
    val outReleaseMs: Long get() = outMediaAt(effectiveLengthBeats + effectiveTailBeats + 1f).toLong()

    /** after this beat the incoming song is untouched */
    val inSettledBeat: Float get() = effectiveLengthBeats + 8f

    /** shrinks the silent pre-roll to fit tighter room before outStartMs without moving beat 0 or swap */
    fun withMaxPreRollBeats(maxPreRollBeats: Float): CrossmixPlan {
        val clamped = max(inStartBeat, -maxPreRollBeats.coerceAtLeast(0f))
        return if (clamped == inStartBeat) this else copy(inStartBeat = clamped)
    }
}

/** what the planner sees of each song; durationMs 0 when it isn't known yet */
data class CrossmixTrackInput(
    val mediaId: String,
    val durationMs: Long,
    val analysis: TrackAnalysis?,
    val lyrics: String?,
)

object CrossmixPlanner {
    /** the hand-over may start this long before the outgoing song's end, and no earlier */
    const val MaxLeadMs = 30_000L
    /** the next song may be entered this far in, and no further */
    const val MaxEntryMs = 120_000L

    /** score lost per beat of two voices clearly heard at once: enough to outweigh any style's fit for a few beats of it */
    private const val ClashPerBeat = 0.35f
    // giving the voices bands of their own changes how a blend sounds: a shorter blend or another spot should win first
    private const val YieldCost = 0.3f
    /** an overlap runs at most this long, two calm beat-matched songs a little longer, two that can't lock together shorter */
    private const val MaxOverlapMs = 16_000.0
    private const val MaxCalmOverlapMs = 24_000.0
    private const val MaxUnmatchedOverlapMs = 8_500.0
    // and at least this long, longer for a fast count: a slow song is often counted in double time, and eight of those beats are over in a blink
    private const val MinOverlapMs = 3_500.0
    private const val MinFastOverlapMs = 6_000.0
    /** seconds of real music the outgoing song may leave unplayed by handing over early */
    private const val MaxSkippedMusicS = 12f
    /** a change in energy at least this big between the two songs is what the stunt styles are kept for */
    private const val SharpEnergyChange = 0.3f
    private const val CalmEnergy = 0.45f
    // the nudge a pair's own move gets among the unmatched ones, so close calls differ from pair to pair but never between plays
    private const val GestureBonus = 0.3f
    // with always mix on, a blend is never over in a blink, so it's heard as two songs mixing and not as a quick fade
    private const val AlwaysMixMinOverlapMs = 6_000.0
    // just under the 0.3% the beat-lock delay line takes up by itself, so a phone that can't stretch is never asked to
    private const val NoStretchSpeedUp = 0.0029f

    /** the one transition that suits these two songs best, within the listener's settings; the same two songs always get the same mix */
    fun plan(
        outgoing: CrossmixTrackInput,
        incoming: CrossmixTrackInput,
        settings: CrossmixSettings = CrossmixSettings.Default,
        earliestStartMs: Long = 0L,
    ): CrossmixPlan {
        val out = outgoing.analysis
        val inc = incoming.analysis
        val naturalEnd = naturalEnd(outgoing)
        val relay = settings.style == CrossmixStyle.Relay
        val windowStart = if (relay) max(earliestStartMs, naturalEnd - 42_000L)
            else (outgoing.durationMs - MaxLeadMs).coerceAtLeast(0L)

        // nothing to plan around: a plain fade, or with always mix on, a real blend counted in seconds
        fun noPlan(): CrossmixPlan {
            val cap = min(naturalEnd.coerceAtLeast(1L).toDouble(), MaxUnmatchedOverlapMs * settings.length.scale)
            if (settings.style == CrossmixStyle.Relay) {
                val intro = inc?.leadingSilenceEndMs?.takeIf {
                    it in 0L..MaxEntryMs && (incoming.durationMs <= 0 || it < incoming.durationMs - 500L)
                } ?: 0L
                val available = if (incoming.durationMs > 0) (incoming.durationMs - intro).coerceAtLeast(2L) else 20000L
                val endVoice = Voice(parseLines(outgoing.lyrics), out?.vocal)
                val free = (naturalEnd - earliestStartMs).coerceAtLeast(1L)
                val leave = if (naturalEnd >= 45000 && free >= 14000 && available >= 20000 &&
                    endVoice.average(naturalEnd - 3000.0, naturalEnd.toDouble()) < .48f &&
                    endVoice.average(naturalEnd - 6000.0, naturalEnd.toDouble()) < .36f &&
                    endVoice.average(naturalEnd - 6000.0, naturalEnd - 3000.0) < .48f) {
                    if (out != null && out.energyAround(naturalEnd - 1800L, 3000L) < .25f) 4000L else 2000L
                } else 0L
                val finish = naturalEnd - leave
                val tailBudget = min(finish / 3, free - leave).coerceAtLeast(1L)
                val limit = minOf(tailBudget, available / 2, 10000L)
                // Check the words at the actual overlap, including the leading silence.
                val startVoice = Voice(parseLines(incoming.lyrics), inc?.vocal)
                fun overlap(ms: Long): Float {
                    var sum = 0f
                    var totalWeight = 0f
                    for (step in 1..31) {
                        val offset = ms * step / 32.0
                        val weight = 1f - abs(step - 16) / 20f
                        totalWeight += weight
                        sum += weight * endVoice.at(finish - ms + offset) * startVoice.at(intro + offset)
                    }
                    return sum / totalWeight
                }
                val bars = out?.takeIf { it.isBeatReliable }?.barStartsMs() ?: longArrayOf()
                val defaultMs = minOf(limit, 9000L)
                // A partial final bar can be absent from the analyser's full-bar list.
                val lastBar = bars.lastOrNull()
                val projected = lastBar?.let { at ->
                    out?.lockableGrid(at)?.let { grid -> at + (4 * grid.periodMs + .5).toLong() }
                }
                val options = (bars.asSequence() + listOfNotNull(projected)).filter { it in (finish - limit / 2)..finish }
                    .map { 2 * (finish - it) }.filter { it in 3000L..limit }.distinct().toList()
                val entries = inc?.takeIf { it.isBeatReliable }?.barStartsMs()
                    ?.filter { it in (intro + 1500L)..(intro + limit / 2) }.orEmpty()
                val onEntry = entries.map { (it - intro) * 2 }
                fun fallbackCost(ms: Long): Float {
                    val exitAt = finish - ms / 2
                    val entryAt = intro + ms / 2
                    val miss = entries.minOfOrNull { abs(it - entryAt) } ?: 0L
                    val a = out?.energyAround(exitAt, 1800L)
                    val b = inc?.energyAround(entryAt, 1800L)
                    val jump = if (a != null && b != null) abs(a - b) else 0f
                    val clash = overlap(ms)
                    return clash + minOf(miss, 500L) / 5000f + jump * .19f +
                        (if (clash > .5f) ms / 40000f else -ms / 50000f)
                }
                val ms = options.ifEmpty { onEntry }.ifEmpty {
                    listOf(defaultMs, minOf(limit, 6500L), minOf(limit, 4400L), minOf(limit, 3200L)).distinct()
                }.minBy(::fallbackCost)
                val clash = overlap(ms)
                return smoothFade(outgoing, incoming, finish, ms).copy(
                    style = CrossmixStyle.Relay, outStartMs = (finish - ms).coerceAtLeast(0L),
                    inCueMs = intro + (ms + 1L) / 2,
                    yieldAmount = ((clash - .28f) * 1.2f).coerceIn(0f, .65f))
            }
            if (settings.style == CrossmixStyle.WaveAuto) {
                // Never pretend to lock a drifting grid. Finish near the last audible
                // sample instead of cutting a whole verse after the last lyric.
                val ms = minOf(naturalEnd.coerceAtLeast(1L), 4800L)
                return smoothFade(outgoing, incoming, naturalEnd, ms).copy(
                    style = CrossmixStyle.WaveAuto, outStartMs = (naturalEnd - ms).coerceAtLeast(0L))
            }
            return if (settings.alwaysMix) forcedBlend(outgoing, incoming, naturalEnd, out, cap)
            else smoothFade(outgoing, incoming, naturalEnd, cap.toLong())
        }
        if (out == null || !out.isBeatReliable) return noPlan()
        val outGrid = endGrid(out, windowStart, naturalEnd) ?: return noPlan()

        val maxSpeedUp = if (settings.stretches) settings.tempoMatch.maxSpeedUp else NoStretchSpeedUp
        val tempo = tempoFactor(out, inc, maxSpeedUp)
        val keyDistance = Harmony.camelotDistance(out.key, inc?.key)?.takeIf {
            out.keyConfidence > 0.3f && (inc?.keyConfidence ?: 0f) > 0.3f
        }
        val keyClash = keyDistance != null && keyDistance >= 3
        val outLines = parseLines(outgoing.lyrics)
        val inLines = parseLines(incoming.lyrics)
        val bars = out.barStartsMs()
        val exits = exitPoints(out, bars, outGrid, windowStart, naturalEnd)
        val outVoice = Voice(outLines, out.vocal)
        val inVoice = Voice(inLines, inc?.vocal)
        // how much singing there is where these two would meet: the end of this one, the opening of the next
        val vocalPair = outVoice.average(windowStart.toDouble(), naturalEnd.toDouble()) *
            inVoice.average(0.0, 60_000.0)
        val calmMatch = tempo != null && max(out.vibe.energy, inc?.vibe?.energy ?: 0.5f) < CalmEnergy
        // the next song lands no deeper than two minutes in, nor past a quarter of it
        val latestLanding = if (incoming.durationMs > 0L) min(MaxEntryMs, incoming.durationMs / 4) else MaxEntryMs
        val gesture = pairGesture(out, inc)
        val scratchOut = FxParams()
        val scratchIn = FxParams()

        data class Candidate(val plan: CrossmixPlan, val score: Float)
        val candidates = ArrayList<Candidate>()
        // variants differ in how many beats a spin, stop or echo takes: quick tempos use the longer count so both last about as long in seconds
        val variation = if (60_000.0 / outGrid.periodMs >= 118.0) 1 else 0

        // every way this style could play between these two songs; a style the listener picked by hand is never scored out
        fun consider(style: CrossmixStyle, picked: Boolean) {
            if (style.needsBeatMatch && tempo == null) return
            // always mix keeps to the styles where both songs really play together; a style picked by hand still wins
            if (settings.alwaysMix && !picked && !style.blendsBoth) return
            var styleFit = styleFit(style, out, inc, tempo != null, keyDistance, outLines, naturalEnd, vocalPair)
            if (picked) styleFit = max(styleFit, 0f) else if (styleFit <= -5f) return
            val bonus = if (tempo == null && style == gesture) GestureBonus else 0f
            // overlapping styles lock the beat when tempos allow, hand-over styles only need the next downbeat on the outgoing one's
            val locked = tempo != null && (style.needsBeatMatch || !style.entersAtEnd)
            for (length in style.lengths) {
                // overlaps stay short: long ones only for two calm songs that lock together, or when the listener asked for long
                if (style == CrossmixStyle.Relay) {
                    if (length * outGrid.periodMs !in 5500.0..28000.0) continue
                } else if (style == CrossmixStyle.WaveAuto) {
                    if (!WaveMix.adaptiveFits(length, length * outGrid.periodMs, tempo != null)) continue
                 } else if (style == CrossmixStyle.WaveEight) {
                    if (!WaveMix.fits(length * outGrid.periodMs, tempo != null)) continue
                } else if (!style.entersAtEnd && !overlapFits(length, length * outGrid.periodMs, tempo != null, calmMatch, settings)) continue
                val swap = style.swapAt(length)
                for (exit in exits) {
                    // the hand-over sits on one of this song's bars, counted on the beats fitted around it, and the whole move fits in its last 30 s
                    val period = exit.grid.periodMs
                    val start = (exit.swapMs - swap * period).toLong()
                    val end = (start + length * period).toLong()
                    if (start < windowStart || end > naturalEnd - 150L) continue
                    val exitScore = exitScore(out, bars, exit.grid, exit.swapMs, end, naturalEnd, outLines, style) ?: continue
                    val landing = pickLanding(style, out, inc, exit.swapMs, swap, period, tempo, locked, outVoice, inVoice, latestLanding) ?: continue
                    val match = if (locked && exit.steady) beatMatch(inc!!, landing.timeMs, tempo!!, period, maxSpeedUp) else null
                    if (style.needsBeatMatch && match == null) continue
                    // The local beats can drift or fail to lock even when the global grids matched.
                    if (style == CrossmixStyle.Relay) {
                        if (naturalEnd - end > min(16 * period, 11000.0) || length * period !in 5500.0..28000.0) continue
                    } else if (style == CrossmixStyle.WaveAuto) {
                        if (!WaveMix.adaptiveFits(length, length * period, match != null)) continue
                     } else if (style == CrossmixStyle.WaveEight) {
                        if (!WaveMix.fits(length * period, match != null)) continue
                    } else if (!style.entersAtEnd && !overlapFits(length, length * period, match != null, calmMatch, settings)) continue
                    val inBeat = match?.inBeatMs ?: period
                    // heard from the start of a blend, or from the hand-over for a drop; up to a bar of silent run-up before that, so the beat is locked before anyone hears it
                    val heardFrom = if (style.entersAtEnd) length.toFloat() else 0f
                    val heardMs = landing.timeMs + (heardFrom - swap) * inBeat
                    if (heardMs < -1.0) continue
                    if (style == CrossmixStyle.Relay) {
                        if (start < naturalEnd / 2 || heardMs > (inc?.leadingSilenceEndMs ?: 0L) + 6050L) continue
                        if (incoming.durationMs > 0 && heardMs + (length + 4) * inBeat > naturalEnd(incoming)) continue
                        if (inc != null && length > 16) {
                            val local = inc.lockableGrid(heardMs.toLong())
                            val reference = inc.lockableGrid(landing.timeMs)
                            if (local != null && reference != null &&
                                abs(local.periodMs / reference.periodMs - 1.0) > .025) continue
                        }
                    }
                    val room = if (relay) ((start - earliestStartMs) / period).toFloat() else 4f
                    val preRoll = minOf(room, 4f, (heardMs / inBeat).toFloat()).coerceAtLeast(0f)
                    val plan = CrossmixPlan(
                        style = style,
                        variation = variation,
                        lengthBeats = length,
                        swapBeat = swap,
                        outStartMs = start,
                        outBeatMs = period,
                        inCueMs = landing.timeMs,
                        inMediaPerBeat = inBeat,
                        inSpeed = match?.inSpeed ?: 1f,
                        outSpeed = match?.outSpeed ?: 1f,
                        beatMatched = match != null,
                        inStartBeat = heardFrom - preRoll,
                    )
                    val lengthFit = if (style == CrossmixStyle.Relay) {
                        val jump = abs(out.vibe.energy - (inc?.vibe?.energy ?: out.vibe.energy))
                        val target = when {
                            keyClash || vocalPair > .2f || jump > .35f -> 16
                            jump > .16f || vocalPair > .10f || keyDistance == 2 -> 24
                            else -> 32
                        }
                        val impact = abs(out.energyAround(exit.swapMs, 2000L) -
                            (inc?.energyAround(landing.timeMs, 2000L) ?: out.vibe.energy))
                        val strain = max(plan.outSpeed, plan.inSpeed) - 1f
                        val lost = out.audibleSeconds(end, naturalEnd)
                        val tailVoice = if (naturalEnd > end) outVoice.average(end.toDouble(), naturalEnd.toDouble()) else 0f
                        val strength = out.beatClarity(exit.swapMs, 3)
                        // Put the handover before the fade-out, not inside the last silent beats.
                        val gap = ((naturalEnd - end) / period).toFloat()
                        val targetGap = when {
                            tailVoice > .52f -> 2f
                            out.energyAround(naturalEnd - 2500L, 4000L) < .28f -> 14f
                            else -> 8f
                        }
                        val presence = minOf(out.energyAround(exit.swapMs - 1000L, 2000L),
                            inc?.energyAround(landing.timeMs + 1000L, 2000L) ?: .5f)
                        3f - abs(length - target) / 8f - abs(gap - targetGap) * .39f + presence * 1.6f -
                            impact * .75f - strain * length * .45f - lost * .07f -
                            max(0f, tailVoice - .4f) * lost + .35f * strength
                    } else if (style == CrossmixStyle.WaveAuto) {
                        val desired = WaveMix.preferredBeats(abs(out.vibe.energy - (inc?.vibe?.energy ?: out.vibe.energy)),
                            keyDistance, vocalPair)
                        if (length > desired) continue
                        if (length == desired) 1.6f else 0f
                    } else lengthFit(style, length, out, inc, keyClash)
                    // two voices at once is the one thing a mix must never do: a clash scores a blend down so a shorter one or another spot wins, and failing that the voices get bands of their own
                    var chosen = plan
                    val found = vocalClash(plan, outVoice, inVoice, scratchOut, scratchIn)
                    var clash = found.beats * ClashPerBeat
                    if (clash > 0.08f && !style.entersAtEnd && style != CrossmixStyle.FarAway && style != CrossmixStyle.Dampen) {
                        val yielding = plan.copy(yieldAmount = (found.sharedShare / 0.5f).coerceIn(0.35f, 1f))
                        val yieldClash = vocalClash(yielding, outVoice, inVoice, scratchOut, scratchIn).beats * ClashPerBeat + YieldCost
                        if (yieldClash < clash) {
                            chosen = yielding
                            clash = yieldClash
                        }
                    }
                    candidates += Candidate(chosen, styleFit + bonus + exitScore + landing.score + lengthFit - clash)
                }
            }
        }

        // the listener's own style first; when it can't play here (it needs a beat match these two don't have), the planner picks as usual
        settings.style?.let { consider(it, picked = true) }
        if (candidates.isEmpty() && (settings.style == CrossmixStyle.WaveAuto || settings.style == CrossmixStyle.Relay)) return noPlan()
        if (candidates.isEmpty()) {
            for (style in CrossmixStyle.entries) {
                if (style == CrossmixStyle.Relay || style.use == StyleUse.Flavour) continue
                if (!settings.stunts && style.use != StyleUse.Everyday) continue
                consider(style, picked = false)
            }
        }

        if (candidates.isEmpty()) return noPlan()
        // best fit wins, a dead heat goes to the longer then earlier-listed style so the pick never depends on search order
        return candidates.maxWith(
            compareBy<Candidate> { it.score }
                .thenBy { it.plan.lengthBeats }
                .thenByDescending { it.plan.style.ordinal }
                .thenBy { it.plan.outStartMs }
        ).plan
    }

    /** where a song's voice is, 0..1: from synced lyrics if it has them, else the analyser's lead curve (a good guess), else a middling guess */
    private class Voice(private val lines: List<Line>, private val curve: FloatArray?) {
        fun at(ms: Double): Float {
            if (lines.isNotEmpty()) return if (lines.any { ms >= it.start - 200 && ms <= it.end }) 1f else 0f
            val values = curve?.takeIf { it.isNotEmpty() } ?: return 0.35f
            val second = (ms / 1_000.0).toInt()
            return if (second in values.indices) values[second].takeIf { it.isFinite() }?.coerceIn(0f, 1f)?.times(.85f) ?: .35f else .35f
        }

        fun average(fromMs: Double, toMs: Double): Float {
            if (toMs <= fromMs) return at(fromMs)
            var sum = 0f
            var count = 0
            var t = fromMs
            while (t <= toMs) { sum += at(t); count++; t += 500.0 }
            return sum / max(1, count)
        }
    }

    /** how clearly a voice comes through these settings: level, band and words */
    private fun clarity(p: FxParams): Float {
        // the consonants that make words live above ~2 khz; a low-pass under 400 hz leaves a hum
        val words = (ln(p.highCutHz / 400f) / ln(3_500f / 400f)).coerceIn(0f, 1f)
        // a high-pass leaves a voice alone until it starts cutting into its body
        val body = 1f - (ln(max(p.lowCutHz, 20f) / 900f) / ln(3_200f / 900f)).coerceIn(0f, 1f)
        return (p.gain * p.midBand.coerceIn(0f, 1.2f) * words * body * (1f - 0.5f * p.gateDepth)).coerceAtLeast(0f)
    }

    /** beats: two voices both clearly heard at once, through the transition as it would play. sharedShare: how much of the overlap both songs sing, whatever the style does */
    private class Clash(val beats: Float, val sharedShare: Float)

    private fun vocalClash(plan: CrossmixPlan, outVoice: Voice, inVoice: Voice, a: FxParams, b: FxParams): Clash {
        val style = plan.style
        val length = plan.lengthBeats.toFloat()
        val swap = plan.swapBeat.toFloat()
        val last = length + style.tailBeats
        var clash = 0f
        var shared = 0
        var beat = 0f
        while (beat <= last) {
            style.evaluate(CrossmixRole.Outgoing, beat, length, swap, plan.variation, a)
            style.evaluate(CrossmixRole.Incoming, beat, length, swap, plan.variation, b)
            if (plan.yieldAmount > 0f) {
                style.yieldVocals(CrossmixRole.Outgoing, beat, length, swap, plan.yieldAmount, a)
                style.yieldVocals(CrossmixRole.Incoming, beat, length, swap, plan.yieldAmount, b)
            }
            val outSings = outVoice.at(plan.outMediaAt(beat))
            val inSings = inVoice.at(plan.inMediaAt(beat))
            if (beat < length && outSings > 0.5f && inSings > 0.5f) shared++
            val both = clarity(a) * clarity(b)
            if (both > 0.02f) clash += both * outSings * inSings
            beat += 1f
        }
        return Clash(clash, shared / length.coerceAtLeast(1f))
    }

    /** how much two songs could pass for one piece (tempo, keys, energy, groove): 0 nothing alike, 1 seamless, a high score asks for a long beat-matched blend */
    internal fun continuity(out: TrackAnalysis, inc: TrackAnalysis?, beatMatchable: Boolean, keyDistance: Int?): Float {
        if (inc == null || !beatMatchable) return 0f
        val energy = 1f - (abs(inc.vibe.energy - out.vibe.energy) / 0.35f).coerceIn(0f, 1f)
        val groove = min(out.vibe.danceability, inc.vibe.danceability).coerceIn(0f, 1f)
        val key = when {
            keyDistance == null -> 0.6f
            keyDistance <= 1 -> 1f
            keyDistance == 2 -> 0.5f
            else -> 0f
        }
        val bass = 1f - abs(inc.vibe.bassWeight - out.vibe.bassWeight).coerceIn(0f, 1f)
        return (energy * 0.35f + groove * 0.3f + key * 0.25f + bass * 0.1f).coerceIn(0f, 1f)
    }

    /** how the next song's beats count against this one's: 1 same, 2 its beats are twice as fast */
    private class Tempo(val factor: Float, val inBeatMs: Double)

    private data class Match(val inBeatMs: Double, val inSpeed: Float, val outSpeed: Float)

    /** whether the tempos can be laid on each other: the same, or close enough that speeding the slower one up by maxSpeedUp or less meets them, allowing half and double time */
    private fun tempoFactor(out: TrackAnalysis, inc: TrackAnalysis?, maxSpeedUp: Float): Tempo? {
        if (inc == null || !inc.isBeatReliable) return null
        val outBpm = out.bpm ?: return null
        val inBpm = inc.bpm ?: return null
        for (factor in floatArrayOf(1f, 2f, 0.5f)) {
            val ratio = outBpm / (inBpm * factor)
            if (ratio in 1f / (1f + maxSpeedUp)..(1f + maxSpeedUp)) return Tempo(factor, 60_000.0 / (inBpm * factor))
        }
        return null
    }

    /** beat length at the landing from the locally fitted beats (the song-wide tempo drifts a long blend), and the speeds that lay it on the outgoing beat: the slower song is sped up, nothing is slowed */
    private fun beatMatch(inc: TrackAnalysis, landingMs: Long, tempo: Tempo, outBeatMs: Double, maxSpeedUp: Float): Match? {
        val local = inc.lockableGrid(landingMs)?.periodMs ?: return null
        // the grid counts the song's own beats; half or double time counts them in pairs or halves
        val inBeat = local / tempo.factor
        // incoming media per outgoing media: above 1 the next song is the slower one
        val ratio = (inBeat / outBeatMs).toFloat()
        // within 0.3% nothing is stretched, the delay line keeps the two locked and that sounds cleaner than a time-stretch
        if (abs(ratio - 1f) < 0.003f) return Match(inBeat, 1f, 1f)
        if (ratio > 1f) return if (ratio - 1f > maxSpeedUp) null else Match(inBeat, ratio, 1f)
        val outUp = 1f / ratio
        return if (outUp - 1f > maxSpeedUp) null else Match(inBeat, 1f, outUp)
    }

    /** the unmatched move this pair leans to, the same every time the two meet: picked from their tempos and keys, never their ids */
    private fun pairGesture(out: TrackAnalysis, inc: TrackAnalysis?): CrossmixStyle {
        var hash = 17
        hash = hash * 31 + ((out.bpm ?: 0f) * 10f).roundToInt()
        hash = hash * 31 + ((inc?.bpm ?: 0f) * 10f).roundToInt()
        hash = hash * 31 + (out.key?.hashCode() ?: 0)
        hash = hash * 31 + (inc?.key?.hashCode() ?: 0)
        return UnmatchedGestures[Math.floorMod(hash, UnmatchedGestures.size)]
    }

    private val UnmatchedGestures = listOf(CrossmixStyle.FilterSweep, CrossmixStyle.SilkBlend, CrossmixStyle.EchoOut)

    /** how well a style suits these two songs; mostly beat and energy, a little lyrics */
    private fun styleFit(
        style: CrossmixStyle,
        out: TrackAnalysis,
        inc: TrackAnalysis?,
        beatMatchable: Boolean,
        keyDistance: Int?,
        outLines: List<Line>,
        naturalEnd: Long,
        vocalPair: Float,
    ): Float {
        val outEnergy = out.energyAround(naturalEnd - 10_000L, 16_000L)
        val inEnergy = inc?.vibe?.energy ?: 0.5f
        val delta = inEnergy - out.vibe.energy
        // the stunts only ever mark a sharp change in energy, never an everyday hand-over
        if (style.use == StyleUse.Lift && delta < SharpEnergyChange) return -10f
        if (style.use == StyleUse.Fall && -delta < SharpEnergyChange) return -10f
        val dance = min(out.vibe.danceability, inc?.vibe?.danceability ?: 0.4f)
        val calm = 1f - max(out.vibe.energy, inEnergy)
        val clash = keyDistance != null && keyDistance >= 3
        val harmonic = keyDistance != null && keyDistance <= 1
        val vocalsNearEnd = outLines.any { it.end > naturalEnd - 8_000L }
        val outro = outEnergy < 0.45f
        val overlaps = !style.entersAtEnd
        val continuous = continuity(out, inc, beatMatchable, keyDistance)

        var score = when (style) {
            // the bass hand-off: the everyday move for two songs that don't lock together
            CrossmixStyle.SilkBlend -> 0.55f + dance * 0.3f + calm * 0.2f + (if (!beatMatchable) 0.25f else 0f)
            CrossmixStyle.BassSwap -> 0.4f + dance * 1.4f + out.vibe.bassWeight * 0.4f
            // the filter ride: also what clashing keys get, the filters keep them apart
            CrossmixStyle.FilterSweep -> 0.5f + dance * 0.2f + (if (!beatMatchable) 0.3f else 0f) + (if (clash) 0.3f else 0f)
            CrossmixStyle.EchoOut -> 0.38f + (if (!beatMatchable) 0.3f else 0f) + max(0f, -delta) * 0.4f + (if (vocalsNearEnd) 0.15f else 0f)
            CrossmixStyle.VocalHandoff -> 0.1f + (if (vocalsNearEnd) 0.9f else -0.6f) + (if (!beatMatchable) 0.3f else 0f)
            CrossmixStyle.DropCut -> 0.1f + dance * 0.9f + inEnergy * 0.5f + max(0f, delta) * 0.4f
            CrossmixStyle.HarmonicGlide -> 0.2f + (if (harmonic) 1.1f else -0.8f) + dance * 0.3f
            // the distance styles are for two voices that would really meet, the further the more dreamy and slow
            CrossmixStyle.FarAway -> 0.05f + vocalPair * 1.5f + calm * 0.5f + (1f - dance) * 0.2f
            CrossmixStyle.Dampen -> 0.05f + vocalPair * 1.4f + dance * 0.1f
            CrossmixStyle.HighPassLift -> 0.3f + delta * 1.4f + dance * 0.3f
            CrossmixStyle.Backspin -> 0.2f + out.vibe.energy * 0.5f + delta * 0.6f
            CrossmixStyle.LoopRoll -> 0.2f + dance * 0.9f + delta * 0.6f
            CrossmixStyle.RiserBuild -> 0.1f + delta * 1.6f + dance * 0.4f
            CrossmixStyle.ThunderDrop -> 0.1f + delta * 1.3f + out.vibe.bassWeight * 0.4f
            CrossmixStyle.TapeStop -> 0.2f - delta * 0.6f + out.vibe.energy * 0.3f
            CrossmixStyle.PowerDown -> 0.15f - delta * 0.9f + (if (out.vibe.minor) 0.2f else 0f)
            CrossmixStyle.Downlifter -> 0.15f - delta * 1.3f
            // flavour styles are never picked by the planner
            else -> -10f
        }
        // two songs in clashing keys shouldn't sit on top of each other for long
        if (overlaps && clash && style != CrossmixStyle.FilterSweep) score -= 0.6f
        // a quiet outro wants a gentle hand-over, not a stunt
        if (outro && style.entersAtEnd && style != CrossmixStyle.VocalHandoff && style != CrossmixStyle.EchoOut) score -= 0.3f
        // songs that belong together run into each other with the beat never stopping, the further apart they are the more a mix needs an effect
        score += when (style) {
            CrossmixStyle.BassSwap, CrossmixStyle.HarmonicGlide -> continuous * 1.6f
            CrossmixStyle.SilkBlend -> continuous * 1.0f
            CrossmixStyle.FilterSweep -> continuous * 0.5f
            CrossmixStyle.Backspin, CrossmixStyle.TapeStop, CrossmixStyle.PowerDown, CrossmixStyle.DropCut,
            CrossmixStyle.ThunderDrop, CrossmixStyle.LoopRoll, CrossmixStyle.RiserBuild, CrossmixStyle.HighPassLift,
            CrossmixStyle.Downlifter -> -continuous * 1.3f
            else -> -continuous * 0.4f
        }
        return score
    }

    /** whether a blend this long suits the pair: long only for calm songs that lock together, short for two that can't, never over in a blink; the listener's length setting stretches or shrinks the caps */
    private fun overlapFits(length: Int, lengthMs: Double, matched: Boolean, calmMatch: Boolean, settings: CrossmixSettings): Boolean {
        val setting = settings.length
        val longest = when {
            !matched -> MaxUnmatchedOverlapMs
            calmMatch -> MaxCalmOverlapMs
            else -> MaxOverlapMs
        } * setting.scale
        val counted = if (60_000.0 * length / lengthMs >= 140.0) MinFastOverlapMs else MinOverlapMs
        val shortest = if (settings.alwaysMix) max(counted, AlwaysMixMinOverlapMs) else counted
        // a short setting can cap below always mix's floor: it still gets a little room above it
        return lengthMs in shortest..max(shortest * 1.35, longest) && (length < 32 || calmMatch || setting == CrossmixLength.LONG)
    }

    /** a place the outgoing song can hand over, on the beats fitted around it; steady when another song's beat can be laid on it there */
    private class Exit(val swapMs: Long, val grid: LocalGrid, val steady: Boolean)

    // the beat near the end; an outro that fades to a held chord has none, so it looks further back until it finds one
    private fun endGrid(out: TrackAnalysis, fromMs: Long, toMs: Long): LocalGrid? {
        var at = toMs - 12_000L
        while (at >= fromMs) {
            out.lockableGrid(at)?.let { return it }
            at -= 4_000L
        }
        return out.localGrid((toMs - 12_000L).coerceAtLeast(0L))
    }

    /** where the outgoing song can hand over: its bars near the end, each snapped to the grid fitted around it (steadier than the one detected beat), or every bar of the end grid where the tracker lost the beat */
    private fun exitPoints(out: TrackAnalysis, bars: LongArray, grid: LocalGrid, fromMs: Long, toMs: Long): List<Exit> {
        val inWindow = bars.filter { it in fromMs..toMs }
        if (inWindow.isNotEmpty()) {
            return inWindow.map { bar ->
                val steady = out.lockableGrid(bar)
                val local = steady ?: out.localGrid(bar) ?: grid
                Exit(local.snap(bar), local, steady != null)
            }
        }
        val points = ArrayList<Exit>()
        var t = grid.snap(fromMs).toDouble()
        while (t <= toMs) {
            if (t >= fromMs) points += Exit(t.toLong(), grid, steady = false)
            t += 4 * grid.periodMs
        }
        return points
    }

    /** how good a hand-over this is: on a phrase, where this song's music lets go, not mid-line, and not cutting more than a short tail; null when it would cut the song short */
    private fun exitScore(
        out: TrackAnalysis,
        bars: LongArray,
        grid: LocalGrid,
        swapMs: Long,
        endMs: Long,
        naturalEnd: Long,
        lines: List<Line>,
        style: CrossmixStyle,
    ): Float? {
        // the music left unplayed after the outgoing song is gone: a short tail is natural, more is cutting the song short
        val skipped = out.audibleSeconds(endMs, naturalEnd)
        if (skipped > MaxSkippedMusicS) return null
        val lateness = -max(0f, skipped - 4f) * 0.06f
        val barIndex = bars.indexOfFirst { abs(it - swapMs) < grid.periodMs / 3 }
        val phrase = if (barIndex < 0) 0f else when (out.phraseLevel(barIndex)) {
            8 -> 1f
            4 -> 0.6f
            2 -> 0.25f
            else -> 0f
        }
        // the music dropping away right at the swap (an outro starting) is a natural seam
        val drop = (out.energyAround(swapMs - 3_000L, 4_000L) - out.energyAround(swapMs + 3_000L, 4_000L)).coerceIn(-0.3f, 0.5f)
        // lyrics weigh in lightly: don't hand over in the middle of a sung line
        val midLine = lines.any { swapMs > it.start + 300L && swapMs < it.end - 200L }
        val afterLine = lines.any { swapMs - it.end in 0L..2_500L }
        var lyric = (if (midLine) -0.35f else 0f) + (if (afterLine) 0.15f else 0f)
        if (style == CrossmixStyle.VocalHandoff || style == CrossmixStyle.Relay) lyric *= 2f
        return phrase * 0.9f + lateness + drop * 0.6f + lyric
    }

    private data class Landing(val timeMs: Long, val score: Float)

    /** where the next song lands, heard on the swap: a blend runs its intro under this one and lands on its drop, a drop enters straight on it; a locked landing sits on the beats fitted around it; null when nothing fits */
    private fun pickLanding(
        style: CrossmixStyle,
        out: TrackAnalysis,
        inc: TrackAnalysis?,
        swapMs: Long,
        swapBeat: Int,
        outBeatMs: Double,
        tempo: Tempo?,
        locked: Boolean,
        outVoice: Voice,
        inVoice: Voice,
        latestMs: Long,
    ): Landing? {
        val inBeat = tempo?.inBeatMs ?: outBeatMs
        // the stretch of the next song that plays under this one before it lands
        val runUpMs = if (style.entersAtEnd) 0.0 else swapBeat * inBeat
        // nothing known about it: it simply starts from the top
        if (inc == null) return Landing(runUpMs.toLong(), 0f)
        val start = inc.leadingSilenceEndMs
        val bars = inc.barStartsMs()
        val outEnergy = out.energyAround(swapMs - 4_000L)
        // a blend that rides on the next song's beat needs that beat at its landing
        val needsGrid = !style.entersAtEnd && tempo != null
        // how much the outgoing song sings while the two overlap
        val outSinging = if (style.entersAtEnd) 0f else outVoice.average(swapMs - swapBeat * outBeatMs, swapMs.toDouble())
        val fromTop = (start + runUpMs).toLong()
        val candidates = ArrayList<Long>()
        if (style.entersAtEnd) candidates += start
        // a blend can always start from the top and land wherever that falls, if nothing better lines up
        if (!style.entersAtEnd && fromTop <= latestMs) candidates += fromTop
        for (bar in bars) if (bar in start..latestMs && bar - runUpMs >= 0.0) candidates += bar
        var best: Landing? = null
        for (time in candidates.distinct()) {
            // Do not jump to a later chorus just because it scores higher.
            if (style == CrossmixStyle.Relay) {
                val first = time - runUpMs
                if (first > start + 6000L || first < start - 250L) continue
                if (first > start + 2000L && (inc.audibleSeconds(start, first.toLong()) > 2f ||
                        inVoice.average(start.toDouble(), first) > .5f)) continue
            }
            val barIndex = bars.indexOfFirst { abs(it - time) < 60L }
            val phrase = when {
                style.entersAtEnd && time == start -> 0.7f
                barIndex < 0 -> 0f
                else -> when (inc.phraseLevel(barIndex)) {
                    8 -> 1f
                    4 -> 0.5f
                    else -> 0.1f
                }
            }
            val section = if (barIndex >= 0 && barIndex in inc.sectionBars) 0.3f else 0f
            val before = inc.energyAround(time - 3_000L, 4_000L)
            val after = inc.energyAround(time + 3_000L, 4_000L)
            val energyFit = if (style.entersAtEnd) {
                // a drop: the next song should hit as it comes in, at least as hard as this one ends
                (after - before).coerceIn(-0.2f, 0.5f) + (1f - abs(after - max(outEnergy, 0.6f))) * 0.5f
            } else {
                // a blend lands on the drop: the next song's arrangement arriving, louder and with its bass, as this one lets go
                val bassRise = inc.bassAround(time + 3_000L, 4_000L) - inc.bassAround(time - 3_000L, 4_000L)
                ((after - before) + 0.5f * bassRise).coerceIn(-0.2f, 0.6f) * 1.2f + (1f - abs(after - max(outEnergy, 0.55f))) * 0.3f
            }
            val heardFrom = (time - runUpMs).coerceAtLeast(0.0)
            val skipPenalty = (heardFrom - start).coerceAtLeast(0.0).toFloat() / 60_000f * 0.45f
            // an instrumental run-up is what to bring in under one that sings
            val inSinging = if (style.entersAtEnd) 0f else inVoice.average(heardFrom, time.toDouble())
            val grid = inc.lockableGrid(time)
            val gridless = needsGrid && grid == null
            val relayFit = if (style == CrossmixStyle.Relay) {
                val clarity = inc.beatClarity(time, 3).coerceIn(0f, 1f)
                val bassGap = abs(out.bassAround(swapMs - 500L, 1000L) - inc.bassAround(time + 500L, 1000L))
                val quiet = if (inc.energyAround(time, 1200L) < .14f) .8f else 0f
                val lost = inc.audibleSeconds(start, heardFrom.toLong())
                val pickup = inc.energyAround(heardFrom.toLong() + 1250L, 2500L)
                clarity * .4f + pickup * 1.25f - bassGap * .35f - quiet - lost * .3f
            } else 0f
            val score = relayFit + phrase * 0.8f + section + energyFit - skipPenalty - inSinging * (0.25f + outSinging * 0.9f) - (if (gridless) 2f else 0f)
            // the one detected beat jitters by a few ms; a locked landing takes the time the beats around it agree on
            val landing = if (locked && grid != null) grid.snap(time) else time
            if (style == CrossmixStyle.Relay && (grid == null || landing - runUpMs < -1.0)) continue
            if (best == null || score > best.score) best = Landing(landing, score)
        }
        return best
    }

    private fun lengthFit(style: CrossmixStyle, length: Int, out: TrackAnalysis, inc: TrackAnalysis?, keyClash: Boolean): Float {
        val calm = 1f - max(out.vibe.energy, inc?.vibe?.energy ?: 0.5f)
        val longest = style.lengths.last().toFloat()
        // calm songs breathe in long blends, busy ones in short ones
        var fit = (length / longest - 0.5f) * (calm - 0.4f) * 0.6f
        // keys that clash shouldn't share more than a couple of bars
        if (keyClash && !style.entersAtEnd && length > 8) fit -= 0.3f
        return fit
    }

    /** no reliable beat: a smooth equal-power blend that finishes before the song runs out, starting after the last sung line where that fits */
    private fun smoothFade(
        outgoing: CrossmixTrackInput,
        incoming: CrossmixTrackInput,
        naturalEnd: Long,
        fadeMs: Long,
    ): CrossmixPlan {
        val lines = parseLines(outgoing.lyrics)
        val latestStart = (naturalEnd - fadeMs).coerceAtLeast(0L)
        val earliestStart = (outgoing.durationMs - MaxLeadMs).coerceAtLeast(0L)
        val afterLyrics = lines.lastOrNull { it.end in earliestStart..latestStart }?.end
        val start = (afterLyrics ?: latestStart).coerceIn(earliestStart, latestStart.coerceAtLeast(earliestStart))
        val beatMs = fadeMs / 16.0
        val style = CrossmixStyle.Dampen
        val swap = style.swapAt(16)
        val cue = incoming.analysis?.leadingSilenceEndMs?.coerceAtMost(MaxEntryMs) ?: 0L
        return CrossmixPlan(
            // nothing is known about either song, so the safest hand-over: the outgoing one dampened behind the next, not even two voices can fight
            style = style,
            variation = 0,
            lengthBeats = 16,
            swapBeat = swap,
            outStartMs = start,
            outBeatMs = beatMs,
            // the next song starts from its first sound at beat 0, so it's that far in by the swap
            inCueMs = (cue + swap * beatMs).toLong(),
            inMediaPerBeat = beatMs,
            inSpeed = 1f,
            beatMatched = false,
            inStartBeat = 0f,
        )
    }

    /** always mix with no beat to plan around: still a real blend, this song sinking under a filter while the next comes up through it, after the last sung line where that fits */
    private fun forcedBlend(
        outgoing: CrossmixTrackInput,
        incoming: CrossmixTrackInput,
        naturalEnd: Long,
        out: TrackAnalysis?,
        capMs: Double,
    ): CrossmixPlan {
        val style = CrossmixStyle.FilterSweep
        val beats = 16
        val detected = out?.bpm?.takeIf { it in 70f..180f }?.let { 60_000.0 / it }
        val beatMs = min(detected ?: (capMs / beats), capMs / beats)
        val lengthMs = kotlin.math.ceil(beatMs * beats).toLong()
        val lines = parseLines(outgoing.lyrics)
        val latestStart = (naturalEnd - lengthMs).coerceAtLeast(0L)
        val earliestStart = (outgoing.durationMs - MaxLeadMs).coerceAtLeast(0L)
        val afterLyrics = lines.lastOrNull { it.end in earliestStart..latestStart }?.end
        val start = (afterLyrics ?: latestStart).coerceIn(earliestStart, latestStart.coerceAtLeast(earliestStart))
        val swap = style.swapAt(beats)
        val cue = incoming.analysis?.leadingSilenceEndMs?.coerceAtMost(MaxEntryMs) ?: 0L
        return CrossmixPlan(
            style = style,
            variation = 0,
            lengthBeats = beats,
            swapBeat = swap,
            outStartMs = start,
            outBeatMs = beatMs,
            // the next song starts from its first sound at beat 0, so it's that far in by the swap
            inCueMs = (cue + swap * beatMs).toLong(),
            inMediaPerBeat = beatMs,
            inSpeed = 1f,
            beatMatched = false,
            inStartBeat = 0f,
        )
    }

    /** where the song really ends: before any trailing silence */
    private fun naturalEnd(track: CrossmixTrackInput): Long {
        val analysis = track.analysis
        val silence = analysis?.trailingSilenceStartMs?.takeIf { analysis.complete && it > track.durationMs / 2 }
        return min(track.durationMs, silence ?: track.durationMs)
    }

    private data class Line(val start: Long, val end: Long)

    private val SyncedStamp = Regex("""\[\d{1,2}:\d{2}""")

    private fun parseLines(lyrics: String?): List<Line> {
        // only lyrics timed to the line say where the voice is; plain text would put it all at 0:00
        if (lyrics.isNullOrBlank() || !SyncedStamp.containsMatchIn(lyrics)) return emptyList()
        val entries = runCatching { LyricsUtils.parseLyrics(lyrics) }.getOrNull().orEmpty()
            .filter { it.text.isNotBlank() && it.time >= 0L }.sortedBy { it.time }.distinctBy { it.time }
        return entries.mapIndexed { index, entry ->
            // a line lasts until the next one, or ~4 s for the last
            val next = entries.getOrNull(index + 1)?.time ?: (entry.time + 4_000L)
            val estimate = (entry.text.length * 105L + 900L).coerceIn(1800L, 8000L)
            Line(entry.time, min(next, entry.time + estimate))
        }
    }
}
