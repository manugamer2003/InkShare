package com.manuelperez.inkshare

/** Decide qué avisos merecen ocupar sitio en la cabecera de la colección. */
object CollectionHeader {
    /** Estados normales (de strings.xml): no aportan nada si todo va bien, así que no se muestran. */
    val quietTexts = listOf(
        R.string.collection_sync_coleccion_guardada_en_el_movil, R.string.collection_sync_coleccion_sincronizada_con_firebase_y,
        R.string.collection_sync_leyendo_coleccion_del_movil, R.string.collection_vm_coleccion_sincronizada_con_firebase,
        R.string.collection_vm_coleccion_de_solo_lectura, R.string.collection_vm_conectando_con_tu_coleccion_en,
        R.string.collection_vm_cargando_catalogo, R.string.collection_vm_cartas_nombres_en_ingles,
        R.string.collection_vm_cambio_guardado_en_el_movil)

    /** Convierte "Colección de @%1$s · Solo lectura" en una expresión que acepta cualquier valor en %1$s. */
    private fun pattern(format: String) = Regex(format.split(Regex("%\\d+\\\$[sd]"))
        .joinToString(".*") { Regex.escape(it) })

    /** [quiet] son los textos de [quietTexts] ya leídos de strings.xml en el idioma actual. */
    fun quiet(text: String?, quiet: List<String>): Boolean {
        val value = text.orEmpty().trim()
        return value.isEmpty() || quiet.any { pattern(it.trim()).matches(value) }
    }
}
