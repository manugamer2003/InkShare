# Constructor de mazos

Acceso desde Colección. Permite crear, renombrar, editar, reabrir y eliminar mazos Core e Infinity. Coconut permite elegir primero uno de los 25 comandantes de formatCoconutCards.json y consultar su imagen y habilidades desde el editor. Los mazos son borradores hasta completar 60 cartas legales. No hay un máximo reglamentario de 60.

La cantidad máxima se agrupa por nombre completo entre ediciones y acabados. Se admiten hasta dos tintas, contando ambas en cartas de doble tinta. Las excepciones de copias se leen de maxCopiesInDeck: ausencia significa cuatro, null significa sin límite; números explícitos incluyen dos (The Glass Slipper) y 99 (Dalmatian Puppy). La legalidad individual se lee de allowedInFormats y respeta allowedInTournamentsFromDate. El catálogo ya incorpora reimpresiones: no se decide la legalidad únicamente por la edición. Los metadatos ausentes no habilitan una carta.

Los mazos se guardan automáticamente en un AtomicFile privado por UID, dentro de noBackupFilesDir. No se suben aún a Firebase, no reservan cartas ni modifican la colección. Permiten planificar cartas que todavía no se tienen. La cifra de propiedad muestra las copias de esa edición, normales más foil, incluyendo las prestadas.

La fecha del catálogo aparece en la pantalla de formatos. No se promete actualización automática de rotación o prohibidas: se debe actualizar allCardsLorcana.json cuando cambien. Catálogo incluido: 2026-09-04. Reglas verificadas el 2026-09-29:
- https://files.disneylorcana.com/Tournament-Rules-7.14.2026_Update_EN.pdf
- https://www.disneylorcana.com/en-US/news/2026/08/rotation
- https://www.disneylorcana.com/en-US/news/2026/03/card-bans

Prueba manual: crear Core, añadir dos tintas e intentar una tercera; añadir cuatro copias y una quinta de otra edición del mismo nombre; comprobar excepciones en Infinity; cerrar y reabrir para verificar persistencia; comprobar selección de comandante y límites Coconut y que la colección conserva las cantidades. Pulsación larga amplía imágenes.

Coconut: por petición del usuario se usa la legalidad Infinity, con mínimo 60 cartas sin contar el comandante, hasta tres tintas incluyendo todas las tintas del comandante, una copia por nombre completo entre ediciones. Hasta cuatro de la carta asociada; Nick Wilde permite cuatro Pawpsicle. Se respetan los límites explícitos de la propia carta (incluido ilimitado). El comandante se guarda por número en el archivo local; los mazos antiguos sin comandante siguen siendo compatibles. Su selección es fija para cada mazo. Las habilidades del catálogo se muestran en inglés.
Referencia: https://files.disneylorcana.com/FormatCoconut_Rules.pdf
