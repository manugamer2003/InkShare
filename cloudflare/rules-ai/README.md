# Asistente de reglas · beta para todos

La aplicación busca primero en el historial. Cada usuario con sesión Google puede solicitar una respuesta nueva por IA desde el contador, sin cerrar la partida. La pregunta sale del dispositivo hacia Cloudflare. Se guarda en Firebase como borrador; solo aparece en las búsquedas públicas tras revisión y publicación. No introducir datos personales.

## Activación de Cloudflare pendiente

1. Abre el Worker existente **inkshare-reglas → Edit code**.
2. Sustituye todo el código anterior por el contenido de `worker.mjs` de esta carpeta y pulsa **Deploy**. El contenido del archivo es JavaScript compatible con el editor, aunque allí se llame `worker.js`.
3. En **Bindings**, conserva el enlace a Workers AI con nombre **AI**.
4. En **Settings → Variables and Secrets**, añade un **Secret** llamado **FIREBASE_SERVICE_ACCOUNT**, con el JSON completo de la cuenta de servicio del proyecto `inkshare-7527e`. Puede ser la misma cuenta utilizada por el Worker de notificaciones si dispone del rol **Usuario de Cloud Datastore**. El secreto del Worker de notificaciones no se comparte automáticamente con este Worker. No copies esta clave al repositorio ni a la APK.
5. Abre `https://inkshare-reglas.manpez2405.workers.dev/`: debe devolver `mode: community-beta`, `aiConfigured: true` y `firebaseConfigured: true`. Esto comprueba la configuración declarada, no sustituye una consulta real.

No hace falta Cron Trigger para este asistente. No cambies el plan a uno de pago. Firebase permanece en Spark y Cloudflare en Free. La cuota gratuita de IA es compartida por la cuenta; si se agota, las consultas nuevas pueden fallar hasta que se restablezca. El historial permanece disponible. El límite propio de esta beta es **20 intentos de IA al día, UTC**, incluyendo los intentos que fallen después de reservar la cuota. Cada cuenta dispone de 5 intentos diarios; el límite global de 20 se mantiene. Ambos contadores se reservan atómicamente en el servidor, incluso si llegan consultas simultáneas. Se reinician a las 00:00 UTC. Los reintentos con el mismo identificador no vuelven a consumir cuota.

## Prueba en el móvil

Instala la APK 1.1.4 y entra con una cuenta normal. Contador → Consultar reglas. Selecciona Pack Rush, escribe «¿Cuánto lore necesito para ganar en Pack Rush?» y pulsa Buscar en el historial. Si necesitas una nueva respuesta, pulsa Consultar IA y confirma. Espera la respuesta, abre su fuente y verifica el contenido.

La respuesta debe aparecer como **IA · Pendiente de revisión**. Solo la cuenta administradora puede revisar y publicar. En **Administrador · Borradores y respuestas retiradas** puedes recuperarla. Para publicarla, abre **Editar o retirar respuesta**, revisa el contenido y la referencia, marca **Visible en el historial** y guarda. Guardar desde el editor significa que administración la ha revisado.

Puedes volver a los puntos mientras se procesa la consulta. El temporizador continúa. No cierres el proceso de la app para esta primera prueba. Una consulta que quede interrumpida puede recuperarse desde la lista de borradores si el servidor llegó a guardarla. Las respuestas no se regeneran automáticamente al repetir el mismo identificador; vuelve a buscar para empezar un intento nuevo si hubo un fallo definitivo.

## Fuentes y mantenimiento

`reglas-oficiales.json` contiene 122 fragmentos de documentos oficiales: reglas completas 2.3.0 (vigentes desde el 16/10/2026), Pack Rush, Coconut Beta y notas de Hyperia City. Los documentos de formatos y notas fueron consultados el 08/11/2026. Las referencias incluyen la página del PDF.

La búsqueda es por términos con equivalencias español–inglés; no es una búsqueda semántica completa. No se ha incorporado todo el texto de todas las cartas ni todas las erratas históricas. Si falta información, la IA debe pedir aclaración; las citas válidas no garantizan por sí solas una interpretación correcta. Esta beta requiere revisión humana antes de publicar.

Para actualizar fuentes, modifica `SOURCES` en `prepare_sources.py`, descarga los nuevos PDFs y vuelve a generar el JSON con Python y pypdf. Después impórtalo desde **Administrador · Actualizar base de reglas (JSON)**. El nombre del archivo no importa. La estructura y el hash sí; no es el JSON del catálogo de cartas. Una versión publicada es inmutable; el puntero permite volver a importar una versión anterior. Los cambios no modifican las respuestas históricas, que conservan la referencia utilizada: revisa o retira las respuestas afectadas por cambios de reglas.

## Comprobaciones

- Android: `testDebugUnitTest assembleDebug`.
- Worker: `node --test worker.test.mjs` (autenticación, validación, fuentes, idempotencia, concurrencia y límite diario).
- Firestore: pruebas de `firebase-tests`, incluyendo corpus inmutable, borradores y cuotas inaccesibles desde Android.
- El Worker no admite peticiones anónimas de IA y nunca imprime tokens, claves ni preguntas en los registros. GET solo devuelve estado, sin consumir IA.

Pendiente: prueba real móvil → Worker → Workers AI → Firebase después de publicar y configurar el secreto. Dictado y lectura en voz alta quedan para otra fase.

Referencias: https://developers.cloudflare.com/workers-ai/platform/pricing/ y https://developers.cloudflare.com/workers/platform/limits/
