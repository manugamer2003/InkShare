# Guardado local y sincronización de la colección

## Prueba en Android Studio

1. Instala esta versión encima de la anterior, sin borrar datos. Ábrela con Internet, entra en Colección y espera a «Colección sincronizada con Firebase y guardada en el móvil». Esta primera conexión también guarda el perfil verificado para entrar después sin red.
2. Activa modo avión. Añade/quita copias normales y foil, escanea una carta y guarda un lote desde Revisar lote. Las cantidades deben cambiar inmediatamente. Un lote sin confirmar todavía no forma parte de la colección guardada.
3. Cierra y vuelve a abrir la app manteniendo el modo avión. Las cantidades confirmadas y los cambios pendientes deben seguir ahí.
4. Ve a Contador o Mi cuenta y recupera Internet. No hace falta volver a Colección. En Mi cuenta puedes ver el estado y pedir una sincronización.
5. Comprueba en Firebase o en otro dispositivo que las cantidades coinciden. Cierra/reabre y pulsa sincronizar de nuevo: las cartas no deben duplicarse.
6. Con dos dispositivos, añade una copia offline en uno y otra online en el otro. Al sincronizar deben conservarse ambas adiciones.
7. Cierra sesión con cambios pendientes: estos quedan en el archivo de esa cuenta. Entra con otra cuenta y comprueba que no aparecen sus cartas. Al volver a la primera cuenta se reanuda el envío.

Android decide cuándo ejecutar trabajos en segundo plano. Con la app forzada a detenerse desde Ajustes no se reanudan hasta abrirla. El ahorro de batería puede retrasar el envío. No desinstales ni borres datos mientras haya cambios pendientes.

## Funcionamiento

- Archivo privado por UID: `noBackupFilesDir/collections/<sha256-del-uid>.json`. Contiene la última base confirmada, la colección visible completa, la cola y los identificadores aceptados. AtomicFile sustituye el archivo después de escribirlo por completo. Un archivo inválido produce un error visible; no se reemplaza por una colección vacía.
- Cada edición confirmada se guarda primero en disco. No se sustituye ciegamente toda la colección remota: se aplican diferencias para conservar las ediciones de otros dispositivos.
- WorkManager espera una conexión y reintenta errores. El coordinador es compartido por todas las pantallas. Las cuentas tienen archivos, colas y trabajos independientes.
- Cada transacción escribe las cantidades y un recibo inmutable en `users/{uid}/scanBatches/{operationId}`. Si se pierde la respuesta o se cierra el proceso, el recibo impide aplicar el mismo cambio otra vez. Se reutilizan las reglas existentes, sin publicar reglas nuevas.
- Los lotes confirmados usan un único recibo y una transacción para todas sus cartas (máximo 100 acabados distintos).
- Si otra edición provoca una cantidad fuera de 0–9999, la cola conserva el cambio y avisa. Mi cuenta permite descartar explícitamente solo ese cambio/lote en conflicto y continuar. La resolución requiere Internet y también usa el recibo para ser idempotente.
- La primera autenticación y el registro del nombre siguen siendo online. Solo un perfil previamente verificado de la misma cuenta puede abrirse offline. Préstamos, amigos e importaciones siguen requiriendo conexión; las colecciones ajenas mantienen su comprobación de permisos en servidor.
- Las copias adicionales intentan sincronizar antes de leer Firebase. No se cambia Firebase Spark, Cloudflare ni la facturación. Las operaciones consumen las cuotas habituales de Firestore.

## Validación automática

`gradlew.bat testDebugUnitTest assembleDebug lintDebug -Pkotlin.incremental=false`

Las nuevas pruebas cubren guardado/restauración del JSON, separación de UID, archivos dañados, reintentos de lote antes/después del reconocimiento, conservación de ediciones posteriores, cambios concurrentes y límites. La prueba real de modo avión y segundo dispositivo requiere un móvil; no se ha ejecutado automáticamente.
