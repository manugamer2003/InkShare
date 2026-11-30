package com.manuelperez.inkshare

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object AppUpdates {
    @Suppress("DEPRECATION")
    fun version(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    @Suppress("DEPRECATION")
    fun installed(context: Context): PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    private fun connect(url: String): HttpURLConnection {
        var next = url
        repeat(6) {
            require(AppRelease.trustedDownload(next)) { Texts.get(R.string.app_updates_origen_de_descarga_no_permitido) }
            val connection = (URL(next).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false; connectTimeout = 15000; readTimeout = 20000
                setRequestProperty("User-Agent", "InkShare-Android-Updater")
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = try { connection.responseCode } catch (e: Exception) { connection.disconnect(); throw e }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val target = connection.getHeaderField("Location"); connection.disconnect()
                require(!target.isNullOrBlank())
                next = URL(URL(next), target).toString()
            } else return connection
        }
        error(Texts.get(R.string.app_updates_demasiadas_redirecciones))
    }
    suspend fun latest(): AppRelease? = withContext(Dispatchers.IO) {
        val connection = connect(AppRelease.MANIFEST)
        try {
            if (connection.responseCode == 404) return@withContext null
            check(connection.responseCode == 200) { Texts.get(R.string.app_updates_github_no_responde_correctamente_prueba, connection.responseCode) }
            val text = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) {
                    ensureActive(); val n = input.read(buffer); if (n < 0) break
                    require(output.size() + n <= 64_000) { Texts.get(R.string.app_updates_informacion_de_actualizacion_demasiado_g) }
                    output.write(buffer, 0, n)
                }
                output.toString("UTF-8")
            }
            AppRelease.parse(text)
        } finally { connection.disconnect() }
    }
    suspend fun download(context: Context, release: AppRelease, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        val part = File.createTempFile("update-", ".part", folder)
        val connection = connect(release.url)
        try {
            check(connection.responseCode == 200) { context.str(R.string.app_updates_no_se_pudo_descargar_la, connection.responseCode) }
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L; var last = -1
            connection.inputStream.use { input -> part.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while (true) {
                    ensureActive(); val n = input.read(buffer); if (n < 0) break
                    received += n
                    require(received <= release.size) { context.str(R.string.app_updates_el_tamano_de_la_apk) }
                    digest.update(buffer, 0, n); output.write(buffer, 0, n)
                    val percent = (received * 100 / release.size).toInt()
                    if (percent != last) { last = percent; progress(percent) }
                }
            } }
            require(received == release.size && digest.digest().joinToString("") { "%02x".format(it) } == release.sha256) { context.str(R.string.app_updates_la_descarga_esta_incompleta_o) }
            validateApk(context, part, release)
            val destination = File(folder, "InkShare-${release.code}.apk")
            check(part.renameTo(destination)) { context.str(R.string.app_updates_no_se_pudo_guardar_la) }
            destination
        } finally { connection.disconnect(); if (part.exists()) part.delete() }
    }
    @Suppress("DEPRECATION")
    fun validateApk(context: Context, file: File, release: AppRelease) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pm = context.packageManager
        val current = pm.getPackageInfo(context.packageName, flags)
        val incoming = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags)) { context.str(R.string.app_updates_el_archivo_no_es_una) }
        require(incoming.packageName == context.packageName) { context.str(R.string.app_updates_la_apk_no_corresponde_a) }
        require(version(incoming) == release.code && version(incoming) > version(current)) { context.str(R.string.app_updates_la_version_de_la_apk) }
        require((incoming.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) <= Build.VERSION.SDK_INT) { context.str(R.string.app_updates_esta_version_requiere_un_android) }
        fun signatures(info: PackageInfo): Set<String> = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            .orEmpty().map { it.toCharsString() }.toSet()
        require(signatures(current).isNotEmpty() && signatures(incoming) == signatures(current)) { context.str(R.string.app_updates_la_firma_no_coincide_con) }
    }
    fun offer(activity: AppCompatActivity) {
        val prefs = activity.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong("checked", 0)
        if (now >= last && now - last < 6 * 60 * 60 * 1000L) return
        prefs.edit().putLong("checked", now).apply()
        activity.lifecycleScope.launch {
            try {
                val release = latest() ?: return@launch
                if (release.code <= version(installed(activity)) || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                AlertDialog.Builder(activity).setTitle("InkShare ${release.name} disponible")
                    .setMessage(release.notes.ifBlank { activity.str(R.string.app_updates_hay_una_nueva_version_de) })
                    .setPositiveButton(activity.str(R.string.common_actualizar)) { _, _ -> activity.startActivity(Intent(activity, AppUpdateActivity::class.java)) }
                    .setNegativeButton(activity.str(R.string.app_updates_mas_tarde), null).show()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Opening the application must work without internet. */ }
        }
    }
}
