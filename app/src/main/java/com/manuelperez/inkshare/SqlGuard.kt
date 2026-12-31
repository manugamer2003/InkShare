package com.manuelperez.inkshare

/**
 * Comprueba que una consulta de la herramienta SQL sea de solo lectura y una sola sentencia.
 * Es una ayuda para dar un mensaje claro: la base de datos se abre además en modo solo lectura.
 */
object SqlGuard {
    sealed class Result {
        data class Ok(val sql: String) : Result()
        data class Error(val reason: Reason) : Result()
    }
    enum class Reason { EMPTY, NOT_SELECT, MULTIPLE }

    /** Quita comentarios y el contenido de los textos entre comillas para analizar solo el código SQL. */
    private fun code(sql: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < sql.length) {
            val c = sql[i]
            when {
                sql.startsWith("--", i) -> { i = sql.indexOf('\n', i).let { if (it < 0) sql.length else it } }
                sql.startsWith("/*", i) -> { i = sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 } }
                c == '\'' || c == '"' -> {
                    var j = i + 1
                    while (j < sql.length) {
                        if (sql[j] == c) { if (j + 1 < sql.length && sql[j + 1] == c) j += 2 else break } else j++
                    }
                    out.append(' '); i = j + 1
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    fun check(input: String): Result {
        val sql = input.trim().trimEnd(';').trim()
        val plain = code(sql).trim()
        if (plain.isEmpty()) return Result.Error(Reason.EMPTY)
        if (';' in plain) return Result.Error(Reason.MULTIPLE)
        val first = plain.split(Regex("\\s+|\\(")).firstOrNull { it.isNotEmpty() }?.uppercase()
        if (first != "SELECT" && first != "WITH") return Result.Error(Reason.NOT_SELECT)
        return Result.Ok(sql)
    }
}
