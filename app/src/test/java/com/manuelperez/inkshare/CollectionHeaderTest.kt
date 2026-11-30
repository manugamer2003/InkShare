package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class CollectionHeaderTest {
    // Mismos textos que en strings.xml (español).
    private val quiet = listOf("Colección guardada en el móvil · Sin cambios pendientes de envío.",
        "Colección sincronizada con Firebase y guardada en el móvil.", "Leyendo colección del móvil…",
        "Colección sincronizada con Firebase", "Colección de @%1\$s · Solo lectura",
        "Conectando con tu colección en Firebase…", "Cargando catálogo…", "%1\$s cartas · nombres en inglés",
        "Cambio guardado en el móvil. La sincronización es automática.")

    @Test fun normalStatesAreHidden() {
        listOf(null, "", "Colección guardada en el móvil · Sin cambios pendientes de envío.", "Colección sincronizada con Firebase",
            "Colección de @pepe · Solo lectura", "Leyendo colección del móvil…", "Conectando con tu colección en Firebase…",
            "Cargando catálogo…", "2345 cartas · nombres en inglés", "Cambio guardado en el móvil. La sincronización es automática.")
            .forEach { assertTrue(it.toString(), CollectionHeader.quiet(it, quiet)) }
    }
    @Test fun problemsAndScanMessagesAreShown() {
        listOf("Guardado en el móvil · 3 cambios pendientes de enviar. Se enviarán al tener conexión.",
            "Error al sincronizar: sin red", "No se puede leer el archivo local. No se ha borrado: x",
            "Leyendo la fotografía…", "Sin coincidencias. Prueba otra foto o busca por nombre.",
            "Conecta a Internet para comprobar que sois amigos mutuos.")
            .forEach { assertFalse(it, CollectionHeader.quiet(it, quiet)) }
    }
    @Test fun quietListMatchesResources() = assertEquals(quiet.size, CollectionHeader.quietTexts.size)
}
