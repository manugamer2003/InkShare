package com.manuelperez.inkshare

import android.app.Application
import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import java.io.File

/** Atajos para leer textos de strings.xml (traducibles) desde ViewModels y otras clases. */
fun AndroidViewModel.str(@StringRes id: Int, vararg args: Any?): String = getApplication<Application>().str(id, *args)
// Sin argumentos se usa getString(id) para no interpretar un "%" literal como formato.
fun Context.str(@StringRes id: Int, vararg args: Any?): String = if (args.isEmpty()) getString(id) else getString(id, *args)

/** Textos para código sin Context a mano (descargas, sincronización, reglas...). Se inicializa en InkShareApplication. */
object Texts {
    private var app: Context? = null
    fun init(context: Context) { app = context.applicationContext }
    fun get(@StringRes id: Int, vararg args: Any?): String =
        app?.str(id, *args) ?: JvmStrings.text("string", id, null, args)
    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
        app?.resources?.getQuantityString(id, count, *args) ?: JvmStrings.text("plurals", id, count, args)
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
