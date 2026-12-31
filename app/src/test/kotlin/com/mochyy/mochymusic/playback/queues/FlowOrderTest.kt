package com.mochyy.mochymusic.playback.queues

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

class FlowOrderTest {
    @Test fun brokenSearchKeepsLibrary() = runBlocking {
        val search = async { flowSource<String> { error("catalog unavailable") } }
        val library = async { flowSource { listOf("a:A", "b:B") } }
        assertEquals(listOf("a:A", "b:B"), search.await() + library.await())
    }

    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun cancelledMixStaysCancelled() {
        runBlocking { flowSource<String> { throw kotlinx.coroutines.CancellationException("new mix") } }
    }

    private val session = FlowOrder(setOf("old"))

    private fun rank(vararg raw: String) =
        session.arrange(raw.toList(), { it.substringBefore(':') }, { it.substringAfter(':') })

    @Test fun topicAndOfficialAreTheSameArtist() {
        rank("seed:A")
        assertEquals("b:B", rank("other:A - Topic", "b:B").first())
    }

    @Test fun sessionRemembersSeedAndPreviousPages() {
        assertEquals(listOf("seed:A"), rank("seed:A"))
        val page = rank("seed:A", "a:a", "old:B", "c:C", "d:D", "c:X")
        assertEquals("c:C", page.first())
        assertEquals(4, page.size)
        assertEquals(emptyList<String>(), rank("c:C", "a:A"))
    }

    @Test fun shortCatalogStillPlaysEveryUniqueSong() {
        assertEquals(listOf("x:X", "y:X", "z:X"), rank("x:X", "y:X", "z:X"))
    }

    @Test fun noArtistMetadataPreservesProviderRanking() {
        val ids = (0..200).map { it.toString() }
        assertEquals(ids, session.arrange(ids + ids, { it }, { "" }))
    }

    @Test fun likesAffectLaterPagesButDoNotOverrideArtistSpacing() {
        val order = FlowOrder(preferred = setOf("like", "same"))
        order.arrange(listOf("seed"), { it }, { "A" })
        val result = order.arrange(listOf("other","same","like"), { it }, { if (it == "same") "a" else it })
        assertEquals(listOf("like", "other", "same"), result)
    }

    @Test fun metadataIsReadOncePerUniqueTrack() {
        var calls = 0
        val ids = (1..2000).map { it.toString() }
        val result = session.arrange(ids + ids + "", { it }, { calls++; "Artist" })
        assertEquals(ids, result)
        assertEquals(ids.size, calls)
    }

    @Test fun learnedScoresReorderWithoutRemovingSongs() {
        val mix = FlowOrder(taste = { when (it) { "skip" -> -8; "repeat" -> 6; else -> 0 } })
        assertEquals(listOf("repeat","new","skip"), mix.arrange(listOf("skip","new","repeat"), { it }, { it }))
    }

    @Test fun trackStationNeverLooksAtTasteOrHistory() {
        val station = FlowOrder(setOf("first"), setOf("last")) { error("personal signal read") }
        val ids = listOf("first", "second", "last", "", "first")
        assertEquals(ids.take(3), station.related(ids) { it })
        assertEquals(listOf("new"), station.related(listOf("second","new","first")) { it })
    }

    @Test fun balanceDoesNotLetAnOldLikeOverrideFrequentSkips() {
        val mix = FlowOrder(preferred = setOf("skip")) { if (it == "skip") -10 else 0 }
        val ids = listOf("skip", "a", "b")
        assertEquals(listOf("a","b","skip"), mix.arrange(ids, { it }, { it }))
    }
    @Test fun newTrackByFavoriteArtistCanMoveAhead() {
        val mix = FlowOrder(artistTaste = { if (it == "экси") 4 else 0 })
        assertEquals("b", mix.arrange(listOf("a","b"), { it }, { if (it == "b") "ЭКСИ - Topic" else "other" }).first())
        val station = FlowOrder(artistTaste = { error("track radio must ignore artist taste") })
        assertEquals(listOf("a","b"), station.related(listOf("a","b","a")) { it })
    }
    @Test fun duplicateEditions() {
        assertEquals(recordingKey("Сон","Экси","1"), recordingKey("Сон (Official Audio)","ЭКСИ - Topic","2"))
    }
    @Test fun discoveryMix() {
        val songs = (1..10).toList()
        val fresh = (11..20).toList()
        assertEquals(songs, blendDiscovery(songs, fresh, 0).take(10))
        assertEquals(fresh, blendDiscovery(songs, fresh, 100).take(10))
        assertEquals(4, blendDiscovery(songs, fresh, 40).take(10).count { it > 10 })
    }

    @Test fun discoveryAcrossPages() {
        val known = (0..20).map { "k$it" }.toSet()
        val mix = FlowOrder(discovery=50, familiar=known)
        val songs = (0..3).flatMap { page ->
            val ids = (0..3).map { it + page*4 }
            mix.arrange(ids.map { "k$it" } + ids.map { "n$it" }, { it }, { it })
        }
        assertEquals(32, songs.distinct().size)
        assertEquals(16, songs.take(32).chunked(2).count { pair -> pair.count { it in known } == 1 })
    }
    @Test fun pureRadioNeverUsesTaste() {
        val mix = FlowOrder(discovery=0,familiar=setOf("b"),taste={ -10 })
        assertEquals(listOf("a","b"),mix.related(listOf("a","b","a")) { it })
    }

    @Test fun artistChannelsAndSpacesAcrossPages() {
        rank("1:Моя группа")
        assertEquals("3:Другой", rank("2:МОЯ\u00a0 группа (Official) — Topic", "3:Другой").first())
        assertEquals("official records", flowArtistKey("Official Records"))
    }

    @Test fun fiftyTracksWithPageOverlap() {
        val ids = (0..5).flatMap { page ->
            session.arrange((page*9..page*9+10).map { it.toString() }, { it }, { it })
        }
        assertEquals(56, ids.size)
        assertEquals(50, ids.take(50).toSet().size)
    }
    @Test fun nineDistinctScenarios() {
        assertEquals(9, flowScenarios.values.map { it.second }.distinct().size)
        assertEquals(setOf("Спорт","Ночь","За рулём","Грусть","Утро","Фокус","Вечеринка","Андеграунд","Энергия"),
            flowScenarios.values.map { it.first }.toSet())
    }

    @Test fun adultAndSnoozeAreIndependent() {
        for (explicit in listOf(false, true)) for (clean in listOf(false, true)) {
            assertEquals(false, flowAllowed(explicit, clean, 101, 100))
            assertEquals(!(explicit && clean), flowAllowed(explicit, clean, 100, 100))
        }
    }

    @Test fun tripReserveAndUnknownLength() {
        val reserve = 128L * 1024 * 1024
        val durations = listOf(10, -1, 100)
        assertEquals(0, tripLimit(durations, reserve))
        assertEquals(1, tripLimit(durations, reserve + 440000))
        assertEquals(2, tripLimit(durations, reserve + 220L * 44000))
        assertEquals(3, tripLimit(durations, Long.MAX_VALUE))
    }

    @Test fun recentArtistsSurviveSessionRefreshEvenUnderStrongTaste() {
        val mix = FlowOrder(preferred = setOf("A"), taste = { if (it == "A") 10 else -10 })
        listOf("A", "B", "C").forEach(mix::rememberArtist)
        val ranked = mix.arrange(listOf("A","B","C","D"), { it }, { it })
        assertEquals("D", ranked.first())
        assertEquals("A", ranked[1])
    }

    @Test fun recordingVariantsAreNotCollapsed() {
        val versions = listOf("", " (Remix)", " (Live)", " (Cover)", " (Radio Edit)", " (Slowed)", " (Remastered)")
        val keys = versions.map { recordingKey("Сон$it", "Экси", "id") }
        assertEquals(versions.size, keys.distinct().size)
        assertEquals(keys.first(), recordingKey(" СОН [Official Video]", "ЭКСИ — Topic", "other"))
    }

    @Test fun wheelResumesRestoredSessionUnlessModeChanged() {
        assertEquals(false, resumeFlow(false, true, 0, 0))
        assertEquals(true, resumeFlow(true, false, 0, -1))
        assertEquals(true, resumeFlow(true, false, 2, 2))
        assertEquals(false, resumeFlow(true, false, 3, 2))
    }

    @Test fun snoozeExpiresAtExactlySevenDaysWithoutChangingTrackRadio() {
        val start = 1_800_000_000_000L
        val expiry = snoozeUntil(start)
        assertEquals(start + 604_800_000L, expiry)
        assertEquals(false, flowAllowed(false, false, expiry, expiry - 1))
        assertEquals(true, flowAllowed(false, false, expiry, expiry))
        assertEquals(listOf("muted"), FlowOrder().related(listOf("muted")) { it })
    }

    @Test fun artistBeyondFirstAlbumStillAppearsSecond() {
        rank("seed:A")
        val rows = (1..80).map { "$it:A - Topic" } + listOf("b:B","c:C","d:D")
        assertEquals(listOf("b:B","c:C","d:D"), rank(*rows.toTypedArray()).take(3))
    }

    @Test fun boundedPageLeavesReserveForNextRequest() {
        val songs = (1..30).map { "$it:A" } + (31..60).map { "$it:B" }
        val result = (1..5).flatMap {
            session.page(songs, 12, { it.substringBefore(':') }, { it.substringAfter(':') })
        }
        assertEquals(60, result.distinct().size)
        assertEquals(false, result.zipWithNext().any { it.first.last() == it.second.last() })
    }

    @Test fun sameArtistDoesNotWinAgainstAvailableAlternative() {
        val mix = FlowOrder(discovery = 100, familiar = setOf("b"), taste = { if (it == "b") -10 else 10 })
        mix.rememberArtist("B")
        mix.rememberArtist("A")
        assertEquals("b", mix.page(listOf("a","b"), 1, { it }, { it }).single())
    }

    @Test fun pagedFallbackAvoidsDuplicatesAndExhaustsSafely() {
        assertEquals(listOf("one"), session.page(listOf("one","one"), 5, { it }, { "solo" }))
        assertEquals(emptyList<String>(), session.page(listOf("one"), 5, { it }, { "solo" }))
        assertEquals(listOf("two"), session.page(listOf("one","two"), 5, { it }, { "solo" }))
    }

    @Test fun discoveryCanReachBeyondTheProviderWindow() {
        val known = (1..100).map { "known$it" }
        val fresh = (1..100).map { "fresh$it" }
        for (source in listOf(known + fresh, fresh + known)) {
            for (percent in listOf(0, 20, 50, 80, 100)) {
                val order = FlowOrder(discovery = percent, familiar = known.toSet())
                val songs = order.page(source, 10, { it }, { it })
                assertEquals(percent / 10, songs.count { it in fresh })
            }
        }
    }

    @Test fun scoreIsSampledOncePerArtistButRefreshedOnNextPage() {
        var samples = 0
        val mix = FlowOrder(artistTaste = { samples++; 0 })
        val ids = (1..60).map { it.toString() }
        repeat(2) { mix.page(ids, 10, { it }, { if (it.length == 1) "A" else "A - Topic" }) }
        assertEquals(2, samples)
    }

    @Test fun fixedModesReflectTheirEffectiveBalance() {
        assertEquals(0, flowDiscoveryTarget(2, 60))
        assertEquals(100, flowDiscoveryTarget(1, 20))
        assertEquals(60, flowDiscoveryTarget(13, 60))
        assertEquals(100, flowDiscoveryTarget(0, 300))
    }

    @Test fun localClockSelectsFourDistinctStartingPoints() {
        assertEquals(4, (0..23).map(::flowTimeQuery).distinct().size)
        assertEquals(flowTimeQuery(23), flowTimeQuery(5))
        assertEquals(flowTimeQuery(6), flowTimeQuery(10))
        assertEquals(flowTimeQuery(11), flowTimeQuery(16))
        assertEquals(flowTimeQuery(17), flowTimeQuery(21))
    }

    @Test fun anchorsFavorIndependentArtistsAndNeverUseLocalIds() {
        val items = listOf("LOCAL_1:A", "2:seed - Topic", "3:B", "4:B - Topic", "5:C", "6:D", "7:E", "8:F")
        assertEquals(listOf("5", "3", "7"), flowAnchors(items, "Seed", setOf("5"), setOf("6"),
            { it.substringBefore(':') }, { it.substringAfter(':') }, { it != "8:F" }))
    }

    @Test fun blockedAndLocalFilesCannotSeedRemoteRequests() {
        assertEquals(emptyList<String>(), flowAnchors(listOf("LOCAL_1", "blocked", "file"), "a",
            emptySet(), emptySet(), { it }, { it }, { it.startsWith("LOCAL_") }))
    }

    @Test fun sparseLibraryKeepsLookingForArtists() {
        assertEquals(false, flowHasVariety(List(100) { "Artist - Topic" }) { it })
        assertEquals(false, flowHasVariety(listOf("a","b","c","d")) { it })
        assertEquals(true, flowHasVariety(List(8) { "artist ${it % 4}" }) { it })
    }

    @Test fun pairedSkipsAreTemporaryAndBounded() {
        val window = FlowSkipWindow()
        assertEquals(emptySet<String>(), window.skip("A", 0))
        assertEquals(setOf("a","b"), window.skip("B - Topic", 60000))
        window.skip("C", 61000)
        assertEquals(setOf("b","c","d"), window.skip("D", 62000))
        assertEquals(emptySet<String>(), window.skip("E", 122001))
        window.clear()
        assertEquals(emptySet<String>(), window.skip("F", 122002))
    }

    @Test fun skipChangesOnlyTheFirstAvailableSlot() {
        val songs = listOf("A - Topic", "B", "C", "D")
        assertEquals(listOf("C", "A - Topic", "B", "D"), afterSkips(songs, setOf("a","b")) { it })
        assertEquals(songs, afterSkips(songs, setOf("a","b","c","d")) { it })
    }

    @Test fun thirdAppearanceIsDeferredAcrossPageBoundary() {
        val order = FlowOrder(preferred = setOf("a"))
        listOf("a","b","c","d","a","e","f","g").forEach(order::rememberArtist)
        assertEquals(listOf("new","a"), order.arrange(listOf("a","new"), { it }, { it }))
    }

    @Test fun randomizedCatalogsKeepEveryUniqueTrack() {
        val random = kotlin.random.Random(1361)
        repeat(100) {
            val ids = (1..random.nextInt(1,180)).map(Int::toString)
            val order = FlowOrder(discovery = random.nextInt(101), familiar = ids.take(ids.size/2).toSet())
            val input = (ids + ids).shuffled(random)
            val result = buildList<String> {
                while (size < ids.size) {
                    val page = order.page(input, 12, { it }, { "artist ${it.toInt() % 7}" })
                    check(page.isNotEmpty())
                    addAll(page)
                }
            }
            assertEquals(ids.size, result.size)
            assertEquals(ids.toSet(), result.toSet())
        }
    }

    @Test fun referenceTemposCanMixInHalfTime() {
        assertEquals(6, flowPairBonus(75f,148f,1))
        assertEquals(6, flowPairBonus(148f,75f,1))
        assertEquals(0, flowPairBonus(75f,110f,null))
        assertEquals(0, flowPairBonus(Float.NaN,100f,null))
        assertEquals(0, flowPairBonus(null,null,null))
    }

    @Test fun compatibleBeatDoesNotSacrificeArtistVariety() {
        val order = FlowOrder()
        order.pairBonus = { _, next -> if (next == "neutral") 0 else 6 }
        order.arrange(listOf("seed"), { it }, { "A" })
        assertEquals("match",order.arrange(listOf("neutral","repeat","match"), { it },
            { if (it == "repeat") "A - Topic" else it }).first())
    }

    @Test fun reserveIncludesArtistsBeyondLongAlbums() {
        val tracks = List(250) { "A" } + listOf("B","C","D")
        val reserve = flowReserve(tracks, 160) { it }
        assertEquals(160,reserve.size)
        assertEquals(listOf("A","B","C","D"),reserve.take(4))
        assertEquals(emptyList<String>(),flowReserve(tracks,0) { it })
    }

    @Test fun cachedPairMatchCannotOverrideStrongDislike() {
        val order = FlowOrder(taste = { if (it == "skip") -10 else 0 })
        order.previousId = "seed"
        order.pairBonus = { _, _ -> 6 }
        assertEquals("other",order.arrange(listOf("skip","other"),{ it },{ it }).first())
    }

    @Test fun liveBalanceKeepsHistoryAndChangesNextPage() {
        val known = (0..40).map { "k$it" }.toSet()
        val all = known.toList() + (0..40).map { "n$it" }
        val order = FlowOrder(discovery = 0, familiar = known)
        fun page() = order.page(all, 10, { it }, { it })
        val a = page()
        order.retune(100)
        val b = page()
        order.retune(50)
        val c = page()
        assertEquals(10,a.count { it in known })
        assertEquals(0,b.count { it in known })
        assertEquals(5,c.count { it in known })
        assertEquals(30,(a+b+c).distinct().size)
    }

    @Test fun balanceCannotResurrectPlayedTracks() {
        val order = FlowOrder(discovery = 50)
        val ids = listOf("a","b","c")
        order.arrange(ids,{ it },{ it })
        order.retune(-30)
        order.retune(320)
        assertEquals(emptyList<String>(), order.arrange(ids,{ it },{ it }))
    }

    @Test fun prefersBridgeWithCompatibleFollowUp() {
        val order = FlowOrder()
        order.previousId = "seed"
        order.pairBonus = { from, to ->
            when {
                from == "seed" && to != "finish" -> 4
                from == "bridge" && to == "finish" -> 6
                else -> 0
            }
        }
        assertEquals(listOf("bridge", "finish", "solo"),
            order.arrange(listOf("solo", "bridge", "finish"), { it }, { it }))
    }

    @Test fun bridgeDoesNotOverrideArtistSpacing() {
        val order = FlowOrder()
        order.previousId = "seed"
        order.rememberArtist("same")
        order.pairBonus = { _, _ -> 6 }
        assertEquals("other", order.arrange(listOf("same", "other"), { it }, { it }).first())
    }

    @Test fun freshArtistBeyondRecentWindow() {
        val recent = (1..20).map { "old$it" }
        val order = FlowOrder(recent.toSet())
        assertEquals(listOf("fresh"), order.page(recent + "fresh",1,{ it },{ it }))
    }

    @Test fun quotaCannotPromoteStronglyRejectedTrack() {
        val order = FlowOrder(discovery=100, familiar=setOf("known"), taste={ if(it=="skip") -10 else 0 })
        assertEquals(listOf("known","skip"),order.arrange(listOf("skip","known"),{ it },{ it }))
    }

    @Test fun repeatedArtistAndTranslatedVideoLabels() {
        val key = recordingKey("Ночь","Город","a")
        assertEquals(key,recordingKey("Город — Ночь (Официальный клип)","Город - Topic","b"))
        assertEquals(key,recordingKey("Город - Ночь [Official Lyric Video]","Город","c"))
        assertEquals(false,key == recordingKey("Городской - Ночь","Город","d"))
    }

    @Test fun metadataNoiseDoesNotSplitRecordings() {
        val key = recordingKey("Let's Go", "A", "id")
        for (version in listOf("Let’s Go (Official Visualizer)", "Let's Go — Official Audio",
            "Ｌet's Go [Визуализатор]", "Let's Go\u200b (Аудио версия)")) {
            assertEquals(key, recordingKey(version,"Ａ Official Artist Channel","other"))
        }
    }

    @Test fun repeatedSkipsKeepDistinctArtists() {
        val recent = FlowSkipWindow()
        recent.skip("a", 0)
        recent.skip("b", 1000)
        recent.skip("b", 2000)
        assertEquals(setOf("a","b","c"),recent.skip("c",3000))
    }

    @Test fun avoidUnknownCreditWhenAlternativeIsNear() {
        val order = FlowOrder()
        assertEquals(listOf("a",""), order.arrange(listOf("","a"),{"id$it"},{it}))
    }

    @Test fun repeatedArtistWaitsPastThree() {
        val order = FlowOrder()
        listOf("a","b","c","d").forEach(order::rememberArtist)
        assertEquals("e", order.arrange(listOf("a","e"),{it},{it}).first())
    }

    @Test fun zeroRequestAvoidsTasteWork() {
        val order = FlowOrder(taste = { error("unexpected lookup") })
        assertEquals(emptyList<String>(), order.page(listOf("a"),0,{it},{it}))
    }

    @Test fun duplicatedAnchorDoesNotConsumeAnArtist() {
        val seeds = listOf("1:A","1:B","2:B","3:C")
        assertEquals(listOf("1","2","3"), flowAnchors(seeds,"D",emptySet(),emptySet(),
            {it.substringBefore(":")},{it.substringAfter(":")},{true}))
    }
}
