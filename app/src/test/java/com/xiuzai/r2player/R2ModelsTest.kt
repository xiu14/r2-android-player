package com.xiuzai.r2player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class R2ModelsTest {
    private fun entry(name: String, isDirectory: Boolean = false, modified: String = "") = LibraryEntry(
        name = name,
        path = "/videos/$name",
        isDirectory = isDirectory,
        size = 0L,
        modified = modified,
        thumbnailUrl = null,
    )

    @Test
    fun naturalOrderSortsEpisodeNumbersByValue() {
        val names = listOf("第10集.mp4", "第2集.mp4", "第1集.mp4", "EP10.mkv", "ep2.mkv", "EP1.mkv")
        val sorted = names.sortedWith { a, b -> naturalCompare(a, b) }
        assertEquals(
            listOf("EP1.mkv", "ep2.mkv", "EP10.mkv", "第1集.mp4", "第2集.mp4", "第10集.mp4"),
            sorted,
        )
    }

    @Test
    fun naturalOrderHandlesLeadingZerosAndPrefixes() {
        assertTrue(naturalCompare("a", "a1") < 0)
        assertTrue(naturalCompare("S01E02", "S01E10") < 0)
        assertTrue(naturalCompare("ep1", "ep01") < 0)
        assertTrue(naturalCompare("ep01", "ep2") < 0)
        assertEquals(0, naturalCompare("same.mp4", "same.mp4"))
    }

    @Test
    fun sortEntriesPutsFoldersFirst() {
        val entries = listOf(entry("b10.mp4"), entry("Season 2", isDirectory = true), entry("b2.mp4"))
        assertEquals(
            listOf("Season 2", "b2.mp4", "b10.mp4"),
            sortEntries(entries, SortMode.Name).map { it.name },
        )
    }

    @Test
    fun sortByModifiedShowsNewestFirst() {
        val entries = listOf(
            entry("old.mp4", modified = "2024-01-01T00:00:00Z"),
            entry("unknown.mp4"),
            entry("new.mp4", modified = "2025-06-01T12:00:00+08:00"),
        )
        assertEquals(
            listOf("new.mp4", "old.mp4", "unknown.mp4"),
            sortEntries(entries, SortMode.Modified).map { it.name },
        )
    }

    @Test
    fun parseModifiedTreatsPlaceholdersAsUnknown() {
        assertEquals(0L, parseModified(""))
        assertEquals(0L, parseModified("0001-01-01T00:00:00Z"))
        assertEquals(0L, parseModified("not a date"))
        assertEquals(1_700_000_000_000L, parseModified("2023-11-14T22:13:20Z"))
    }

    @Test
    fun formatModifiedOmitsCurrentYear() {
        val zone = ZoneId.of("Asia/Shanghai")
        val millis = parseModified("2025-03-04T05:06:00+08:00")
        val sameYearNow = parseModified("2025-12-01T00:00:00+08:00")
        val nextYearNow = parseModified("2026-01-02T00:00:00+08:00")
        assertEquals("03-04 05:06", formatModified(millis, zone, sameYearNow))
        assertEquals("2025-03-04 05:06", formatModified(millis, zone, nextYearNow))
        assertEquals("", formatModified(0L, zone, sameYearNow))
    }

    @Test
    fun pathHelpersStayInsideRoot() {
        assertEquals("/movies", parentPath("/movies/action", "/movies"))
        assertNull(parentPath("/movies", "/movies"))
        assertTrue(isInsideRoot("/movies/a", "/movies"))
        assertTrue(!isInsideRoot("/moviesX/a", "/movies"))
        assertEquals(
            listOf("movies", "action", "2024"),
            breadcrumbs("/movies/action/2024", "/movies").map { it.name },
        )
    }

    @Test
    fun hlsGetsExplicitMimeType() {
        assertEquals("application/x-mpegURL", mimeTypeForExtension("m3u8"))
        assertNull(mimeTypeForExtension("mp4"))
        assertTrue(!entry("clip.wmv").playable)
        assertTrue(entry("clip.mkv").playable)
    }
}
