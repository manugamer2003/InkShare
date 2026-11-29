package com.manuelperez.inkshare
import org.junit.Assert.*
import org.junit.Test
class TournamentOddsTest {
 private fun player(name:String, points:Long=0, wins:Long=0, losses:Long=0) = TournamentPlayer(name,null,points,wins,losses,0)
 @Test fun missingFormatDoesNotInventRoundsOrCut() {
  val f=TournamentFormat.parse("""{"settings":{"event_lifecycle_status":"EVENT_IN_PROGRESS"},"tournament_phases":[{"round_type":"SWISS","number_of_rounds":0}],"top_cut_size":null}""")
  assertNull(f.rounds); assertNull(f.cut); assertTrue(f.activeSwiss)
 }
 @Test fun readsPublishedCutAndDetectsKnockout() {
  val f=TournamentFormat.parse("""{"settings":{"event_lifecycle_status":"EVENT_IN_PROGRESS"},"top_cut_size":8,"tournament_phases":[{"round_type":"SWISS","number_of_rounds":5},{"round_type":"SINGLE_ELIMINATION","status":"IN_PROGRESS"}]}""")
  assertEquals(5,f.rounds); assertEquals(8,f.cut); assertFalse(f.activeSwiss)
 }
 @Test fun equalPlayersHaveApproximatelyEqualChances() {
  val estimate=TournamentOdds.estimate((1..16).map {player("p$it")},0,4,4)
  assertTrue(estimate.percent in 20.0..30.0)
  assertEquals(4,estimate.remaining); assertEquals(12L,estimate.maxPoints)
 }
 @Test fun completedResultsSeparateCertainByPointsFromImpossible() {
  val players=(1..16).map {player("p$it", if(it<=4) 12 else 0, if(it<=4) 4 else 0, if(it<=4) 0 else 4)}
  assertEquals(100.0,TournamentOdds.estimate(players,0,4,4).percent,0.0)
  assertEquals(0.0,TournamentOdds.estimate(players,15,4,4).percent,0.0)
 }
 @Test fun partialRoundAndInconsistentRoundCountAreRejected() {
  val players=listOf(player("a",3,1),player("b"))
  assertThrows(IllegalArgumentException::class.java) {TournamentOdds.estimate(players,0,3,4)}
  assertThrows(IllegalArgumentException::class.java) {TournamentOdds.estimate(players,0,0,4)}
 }
}
