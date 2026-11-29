package com.manuelperez.inkshare

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object RulesAiClient {
    suspend fun ask(question: String, format: String, requestId: String): String {
        val user = FirebaseAuth.getInstance().currentUser ?: error("Inicia sesión.")
        val token = user.getIdToken(false).await().token ?: error("No se pudo verificar la sesión.")
        return withContext(Dispatchers.IO) {
            val connection = URL("https://inkshare-reglas.manpez2405.workers.dev/ask").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15000
                connection.readTimeout = 90000
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val payload = JSONObject().put("question", question).put("format", format).put("requestId", requestId)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { reader ->
                    val buffer = CharArray(1024)
                    val output = StringBuilder()
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        check(output.length + count <= 16000) { "Respuesta demasiado grande." }
                        output.append(buffer, 0, count)
                    }
                    output.toString()
                }.orEmpty()
                val response = runCatching { JSONObject(text) }.getOrNull()
                check(code in 200..299) { response?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "No se pudo consultar la IA ($code)." }
                check(FirebaseAuth.getInstance().currentUser?.uid == user.uid) { "La sesión ha cambiado." }
                response?.getString("answerId")?.takeIf { it.matches(Regex("ai_[a-fA-F0-9-]{36}")) }
                    ?: error("Respuesta no válida del asistente.")
            } finally { connection.disconnect() }
        }
    }
}
