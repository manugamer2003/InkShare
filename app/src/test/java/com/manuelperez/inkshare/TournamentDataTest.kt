package com.manuelperez.inkshare
import org.junit.Assert.*
import org.junit.Test

class TournamentDataTest {
 @Test fun validatesOfficialEventLinks() {
  assertEquals("714240",TournamentData.eventId("https://tcg.ravensburgerplay.com/events/714240?foo=bar"))
  for (url in listOf("http://tcg.ravensburgerplay.com/events/1", "https://evil.test/events/1", "https://tcg.ravensburgerplay.com@evil.test/events/1", "https://tcg.ravensburgerplay.com/events/../1", "https://tcg.ravensburgerplay.com/events/abc"))
   assertThrows(IllegalArgumentException::class.java) { TournamentData.eventId(url) }
 }
 @Test fun searchesLaterPagesWithoutCaseSensitivity() {
  val pages=mutableListOf<Int>()
  val players=TournamentData.players("manuugg2003") { page ->
   pages+=page
   if(page==1) """{"results":[],"next_page_number":2}"""
   else """{"results":[{"id":5380483,"best_identifier":"MaNuUGG2003","matches_won":1,"matches_lost":3,"matches_drawn":0,"total_match_points":3,"final_place_in_standings":12}],"next_page_number":null}"""
  }
  assertEquals(listOf(1,2),pages)
  assertEquals(12L,players.single().rank)
  assertEquals(3L,players.single().points)
 }
 @Test fun missingStatsAreNotInventedAndNoMatchesIsEmpty() {
  val data="""{"results":[{"id":1,"best_identifier":"Player"}],"next_page_number":null}"""
  assertNull(TournamentData.players("Player") {data}.single().rank)
  assertTrue(TournamentData.players("other") {data}.isEmpty())
 }
 @Test fun loopOrBrokenResponseCannotPretendToBeNoMatches() {
  assertThrows(IllegalStateException::class.java) { TournamentData.players("a") { """{"results":[],"next_page_number":1}""" } }
  assertThrows(org.json.JSONException::class.java) { TournamentData.players("a") { "{}" } }
 }
}
