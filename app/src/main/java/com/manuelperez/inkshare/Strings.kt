package com.manuelperez.inkshare

import android.app.Application
import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import java.io.File

/** Atajos para leer textos de strings.xml (traducibles) desde ViewModels y otras clases. */
fun AndroidViewModel.str(@StringRes id: Int, vararg args: Any?): String = AppLanguage.localized(getApplication<Application>()).str(id, *args)
// Sin argumentos se usa getString(id) para no interpretar un "%" literal como formato.
fun Context.str(@StringRes id: Int, vararg args: Any?): String = if (args.isEmpty()) getString(id) else getString(id, *args)

/** Textos para código sin Context a mano (descargas, sincronización, reglas...). Se inicializa en InkShareApplication. */
object Texts {
    private var app: Context? = null
    fun init(context: Context) { app = context.applicationContext }
    fun get(@StringRes id: Int, vararg args: Any?): String =
        app?.let { AppLanguage.localized(it).str(id, *args) } ?: JvmStrings.text("string", id, null, args)
    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
        app?.let { AppLanguage.localized(it).resources.getQuantityString(id, count, *args) } ?: JvmStrings.text("plurals", id, count, args)
}

/**
 * Idioma de la app elegido en Cuenta. "" = el del sistema.
 * Las pantallas lo aplican solas (AppCompat); para los textos que se leen desde la aplicación
 * (ViewModels, sincronización...) se crea un contexto con ese idioma.
 */
object AppLanguage {
    /** Códigos de idioma disponibles; deben coincidir con res/xml/locales_config.xml y las carpetas values-xx. */
    val available = listOf("", "es", "en")
    fun current(): String = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()[0]?.language.orEmpty()
    fun set(tag: String) = androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
        if (tag.isEmpty()) androidx.core.os.LocaleListCompat.getEmptyLocaleList() else androidx.core.os.LocaleListCompat.forLanguageTags(tag))
    private var cached: Pair<String, Context>? = null
    fun localized(context: Context): Context {
        val tags = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags()
        if (tags.isEmpty()) return context
        cached?.let { (key, value) -> if (key == tags) return value }
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocales(android.os.LocaleList.forLanguageTags(tags))
        return context.createConfigurationContext(config).also { cached = tags to it }
    }
}

/**
 * Solo para los tests de JVM, donde no hay app Android: lee los textos en español
 * directamente de res/values/strings.xml. En el móvil nunca se usa.
 */
private object JvmStrings {
    private val file = listOf("src/main/res/values/strings.xml", "app/src/main/res/values/strings.xml").map(::File).firstOrNull { it.exists() }
    private val xml by lazy { file?.readText().orEmpty() }
    private fun names(kind: String): Map<Int, String> = runCatching {
        Class.forName("com.manuelperez.inkshare.R\$$kind").fields.associate { it.getInt(null) to it.name }
    }.getOrDefault(emptyMap())
    private val ids = mapOf("string" to lazy { names("string") }, "plurals" to lazy { names("plurals") })
    private fun clean(raw: String): String {
        var t = raw.trim()
        if (t.length >= 2 && t.startsWith('"') && t.endsWith('"')) t = t.substring(1, t.length - 1)
        return t.replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"").replace("\\@", "@").replace("\\?", "?")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
    fun text(kind: String, id: Int, count: Int?, args: Array<out Any?>): String {
        val name = ids[kind]?.value?.get(id) ?: return "$kind:$id"
        val raw = if (kind == "string") Regex("<string name=\"$name\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)
        else Regex("<plurals name=\"$name\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let { block ->
            val quantity = if (count == 1) "one" else "other"
            Regex("<item quantity=\"$quantity\">(.*?)</item>").find(block)?.groupValues?.get(1)
        }
        val value = clean(raw ?: return "$kind:$name")
        return if (args.isEmpty()) value.replace("%%", "%") else String.format(java.util.Locale.ROOT, value, *args)
    }
}
