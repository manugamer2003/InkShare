package com.manuelperez.inkshare

/** Decide qué avisos merecen ocupar sitio en la cabecera de la colección. */
object CollectionHeader {
    // Estados normales: no aportan nada si todo va bien, así que no se muestran.
    private val quietPrefixes = listOf(
        "Colección guardada en el móvil · Sin cambios", "Colección sincronizada", "Colección de @",
        "Leyendo colección", "Conectando con tu colección", "Cargando catálogo", "Cambio guardado en el móvil")
    private val catalogLoaded = Regex("^\\d+ cartas · nombres en inglés$")
    fun quiet(text: String?): Boolean {
        val value = text.orEmpty().trim()
        return value.isEmpty() || catalogLoaded.matches(value) || quietPrefixes.any { value.startsWith(it) }
    }
}
