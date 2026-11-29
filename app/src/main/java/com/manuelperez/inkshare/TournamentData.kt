package com.manuelperez.inkshare

import java.net.URI
import org.json.JSONObject

data class TournamentPlayer(val name: String, val rank: Long?, val points: Long?, val wins: Long?, val losses: Long?, val draws: Long?, val registrationStatus: String = "COMPLETE") {
    fun display() = "$name\nPuesto: ${rank?.takeIf { it > 0 } ?: "Sin publicar"} · Puntos: ${points ?: "—"}\nVictorias: ${wins ?: "—"} · Derrotas: ${losses ?: "—"} · Empates: ${draws ?: "—"}"
}
object TournamentData {
    fun eventId(url: String): String {
        val uri = try { URI(url.trim()) } catch (_: Exception) { throw IllegalArgumentException("Introduce una URL válida del torneo.") }
        require(uri.scheme.equals("https", true) && uri.host.equals("tcg.ravensburgerplay.com", true) && uri.userInfo == null && (uri.port == -1 || uri.port == 443)) { "Usa un enlace HTTPS de tcg.ravensburgerplay.com/events/…" }
        return requireNotNull(Regex("^/events/([0-9]{1,12})/?$").matchEntire(uri.path)?.groupValues?.get(1)) { "El enlace debe abrir un torneo: /events/714240" }
    }
    fun players(name: String, load: (Int) -> String): List<TournamentPlayer> {
        require(name.trim().isNotEmpty()) { "Escribe el usuario que quieres buscar." }
        return allPlayers(load).filter { it.name.contains(name.trim(), true) }.sortedByDescending { it.name.equals(name.trim(), true) }
    }
    fun allPlayers(load: (Int) -> String): List<TournamentPlayer> {
        val found = linkedMapOf<Long, TournamentPlayer>()
        val visited = mutableSetOf<Int>()
        var page = 1
        while (true) {
            check(visited.add(page) && visited.size <= 100) { "No se pudo completar la consulta del torneo. Abre la página oficial." }
            val root = JSONObject(load(page))
            val rows = root.getJSONArray("results")
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val username = row.optString("best_identifier")
                fun number(key: String): Long? = if (!row.has(key) || row.isNull(key)) null else row.getLong(key)
                found[row.getLong("id")] = TournamentPlayer(username, number("final_place_in_standings"), number("total_match_points"), number("matches_won"), number("matches_lost"), number("matches_drawn"), row.optString("registration_status", "UNKNOWN"))
            }
            if (root.isNull("next_page_number") || !root.has("next_page_number")) break
            page = root.getInt("next_page_number"); check(page > 0)
        }
        return found.values.toList()
    }
}
