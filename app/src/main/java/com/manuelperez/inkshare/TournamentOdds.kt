package com.manuelperez.inkshare

import kotlin.random.Random
import org.json.JSONObject

data class TournamentFormat(val rounds: Int?, val cut: Int?, val activeSwiss: Boolean) {
    companion object {
        fun parse(text: String): TournamentFormat {
            val root = JSONObject(text)
            val phases = root.optJSONArray("tournament_phases")
            val items = if (phases == null) emptyList() else (0 until phases.length()).map { phases.getJSONObject(it) }
            val swiss = items.filter { it.optString("round_type") == "SWISS" }
            val rounds = swiss.singleOrNull()?.optInt("number_of_rounds")?.takeIf { it > 0 }
                ?: root.optInt("number_of_rounds").takeIf { it > 0 }
            val cut = root.optInt("top_cut_size").takeIf { it in listOf(4, 8) }
                ?: items.map { it.optInt("rank_required_to_enter_phase") }.firstOrNull { it in listOf(4, 8) }
            val active = root.optJSONObject("settings")?.optString("event_lifecycle_status") == "EVENT_IN_PROGRESS"
            val knockout = items.any { it.optString("round_type") != "SWISS" && it.optString("status") in listOf("IN_PROGRESS", "COMPLETE", "COMPLETED") }
            return TournamentFormat(rounds, cut, active && !knockout)
        }
    }
}
object TournamentOdds {
    data class Estimate(val percent: Double, val remaining: Int, val maxPoints: Long)
    fun estimate(players: List<TournamentPlayer>, target: Int, rounds: Int, cut: Int, trials: Int = 2000): Estimate {
        require(players.size in 2..512 && target in players.indices && rounds in 1..15 && cut in listOf(4,8) && trials > 0)
        val played = players.map { p ->
            require(p.wins != null && p.losses != null && p.draws != null && p.points != null)
            require(p.wins in 0..15 && p.losses in 0..15 && p.draws in 0..15 && p.points in 0..100)
            (p.wins + p.losses + p.draws).toInt().also { require(it <= rounds) }
        }
        // Withdrawn players retain their score but do not play simulated future matches.
        val eligible = players.map { it.registrationStatus in listOf("COMPLETE", "ACTIVE", "CHECKED_IN") }
        require(eligible[target]) { Texts.get(R.string.tournament_odds_el_jugador_no_esta_activo) }
        require(played.filterIndexed { index, _ -> eligible[index] }.distinct().size <= 1) { Texts.get(R.string.tournament_odds_hay_resultados_de_ronda_pendientes) }
        val random = Random(714240)
        var successes = 0
        repeat(trials) {
            val scores = players.map { it.points!!.toInt() }.toMutableList()
            for (round in 1..rounds) {
                val pool = players.indices.filter { eligible[it] && played[it] < round }.shuffled(random).sortedByDescending { scores[it] }
                var i = 0
                while (i < pool.size) {
                    val a = pool[i++]
                    if (i == pool.size) { scores[a] += 3; break }
                    val b = pool[i++]
                    when (random.nextInt(100)) {
                        in 0..9 -> { scores[a]++; scores[b]++ }
                        in 10..54 -> scores[a] += 3
                        else -> scores[b] += 3
                    }
                }
            }
            val ranking = players.indices.filter { eligible[it] }.shuffled(random).sortedByDescending { scores[it] }
            if (target in ranking.take(cut)) successes++
        }
        return Estimate(successes * 100.0 / trials, rounds - played[target], players[target].points!! + 3L * (rounds - played[target]))
    }
}
