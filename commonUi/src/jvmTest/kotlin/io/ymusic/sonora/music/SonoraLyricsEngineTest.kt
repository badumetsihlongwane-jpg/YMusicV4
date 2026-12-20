package io.ymusic.sonora.music

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SonoraLyricsEngineTest {

    @Test
    fun extractTrackQuery_cleans_youtube_decorations_and_splits_artist_title() {
        val (title1, artist1) = SonoraLyricsParser.extractTrackQuery(
            "Burna Boy - Last Last (Official Music Video)",
            "Burna Boy - Topic",
        )
        assertEquals("Last Last", title1)
        assertEquals("Burna Boy", artist1)

        val (title2, artist2) = SonoraLyricsParser.extractTrackQuery(
            "Water [Official Audio] (feat. Travis Scott)",
            "TylaVEVO",
        )
        assertEquals("Water", title2)
        assertEquals("Tyla", artist2)
    }

    @Test
    fun parseLrc_parses_single_and_multi_timestamp_lines_in_order() {
        val lrc = """
            [00:12.50]First line
            [00:20.00][01:00.250]Chorus line
            [00:16.00]Second line
        """.trimIndent()

        val parsed = SonoraLyricsParser.parseLrc(lrc)
        assertEquals(4, parsed.size)
        assertEquals(12_500L, parsed[0].startMs)
        assertEquals(16_000L, parsed[0].endMs)
        assertEquals("First line", parsed[0].text)
        assertEquals(16_000L, parsed[1].startMs)
        assertEquals("Second line", parsed[1].text)
        assertEquals(20_000L, parsed[2].startMs)
        assertEquals("Chorus line", parsed[2].text)
        assertEquals(60_250L, parsed[3].startMs)
        assertEquals("Chorus line", parsed[3].text)
    }

    @Test
    fun parseWebVtt_decodes_entities_strips_tags_and_deduplicates_rolling_asr() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:04.000
            <c>Hello &amp; welcome</c>

            00:00:04.000 --> 00:00:08.000
            Hello &amp; welcome
            It&#39;s a <00:00:05.500><c>brand new day</c>

            00:10.000 --> 00:14.000
            Keep the rhythm going
        """.trimIndent()

        val lines = SonoraLyricsParser.parseWebVtt(vtt)
        assertEquals(3, lines.size)
        assertEquals("Hello & welcome", lines[0].text)
        assertEquals(1_000L, lines[0].startMs)
        assertEquals("It's a brand new day", lines[1].text)
        assertEquals(4_000L, lines[1].startMs)
        assertEquals("Keep the rhythm going", lines[2].text)
        assertEquals(10_000L, lines[2].startMs)
    }

    @Test
    fun computeLookaheadWindow_returns_active_and_next_10_seconds_lines() {
        val lines = listOf(
            TimedLyricLine(0, 0L, 4_000L, "Intro"),
            TimedLyricLine(1, 5_000L, 9_000L, "Line at 5s"),
            TimedLyricLine(2, 11_000L, 14_000L, "Line at 11s"),
            TimedLyricLine(3, 15_000L, 18_000L, "Line at 15s"),
            TimedLyricLine(4, 22_000L, 26_000L, "Line at 22s"),
        )

        val win = SonoraLyricsParser.computeLookaheadWindow(lines, positionMs = 6_000L, lookaheadMs = 10_000L)
        assertEquals(1, win.activeIndex)
        assertEquals("Line at 5s", win.activeLine?.text)
        // Window is (6_000, 16_000] -> should include 11s (+5s) and 15s (+9s), NOT 22s.
        assertEquals(listOf("Line at 11s", "Line at 15s"), win.upcoming.map { it.line.text })
        assertEquals(listOf(5_000L, 9_000L), win.upcoming.map { it.startsInMs })

        val offWin = SonoraLyricsParser.computeLookaheadWindow(lines, positionMs = 6_000L, lookaheadMs = 0L)
        assertEquals(1, offWin.activeIndex)
        assertTrue(offWin.upcoming.isEmpty())
    }

    @Test
    fun parseCaptionTracksFromPlayerResponse_supports_flattened_and_nested_formats() {
        val flat = """
            {
              "captionTracks": [
                {"languageCode": "en", "name": "English", "baseUrl": "https://example.test/tt?lang=en", "isAsr": false, "isDefault": true}
              ]
            }
        """.trimIndent()
        val flatTracks = SonoraLyricsParser.parseCaptionTracksFromPlayerResponse(flat)
        assertEquals(1, flatTracks.size)
        assertEquals("en", flatTracks[0].languageCode)
        assertEquals("English", flatTracks[0].name)

        val nested = """
            {
              "captions": {
                "playerCaptionsTracklistRenderer": {
                  "captionTracks": [
                    {"languageCode": "zu", "name": {"simpleText": "Zulu"}, "baseUrl": "https://example.test/tt?lang=zu", "kind": "asr"}
                  ]
                }
              }
            }
        """.trimIndent()
        val nestedTracks = SonoraLyricsParser.parseCaptionTracksFromPlayerResponse(nested)
        assertEquals(1, nestedTracks.size)
        assertEquals("zu", nestedTracks[0].languageCode)
        assertEquals("Zulu", nestedTracks[0].name)
        assertTrue(nestedTracks[0].isAsr)

        assertNull(SonoraLyricsParser.computeLookaheadWindow(emptyList(), 0L).activeLine)
    }
}
