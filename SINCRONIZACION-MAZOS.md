# Sincronización de mazos PC / Android

## Estado
- PC y Android comparten `users/{uid}/decks/{deckId}` con la misma cuenta de Google.
- Las operaciones de creación, edición y borrado requieren conexión; las copias locales siguen disponibles para lectura.
- Reglas de mazos publicadas y verificadas en Firebase. Hace falta instalar el APK actualizado en Android.
- Acceso administrador comprobado con manpez2405@gmail.com. Las reglas remotas coinciden con las probadas; no fue necesario volver a publicarlas.

## Protocolo
Cada documento contiene `schemaVersion: 1`, `name`, `format` (CORE/INFINITY/COCONUT), `commanderId` nullable, `selectedInks`, `counts` con IDs de carta como claves de texto, `revision`, `deleted` y `updatedAt` del servidor.
Las escrituras son transacciones que comprueban la revisión leída. Una edición sobre una versión antigua se rechaza; el usuario recibe la versión actual y puede repetir el cambio. Los clientes ignoran snapshots de escrituras pendientes. El borrado incrementa la revisión y marca `deleted: true`, sin eliminar físicamente el documento.

## Migración y copias
La primera conexión añade los mazos locales sin sobrescribir los remotos. IDs ausentes en PC reciben un UUID que se persiste antes de migrar. Coincidencias distintas se conservan como otro mazo con prefijo `legacy-`. Las marcas de borrado impiden resucitar copias antiguas.
Android conserva el archivo local original con sufijo `.before-cloud`; PC conserva el JSON anterior en la clave localStorage de la cuenta con sufijo `.before-cloud`. Los mazos del antiguo HTML file:// se siguen trasladando con exportación/importación explícita.

## Verificación
- 81 pruebas Android/JVM: sin fallos.
- `assembleDebug`: correcto, APK generado.
- 5 pruebas con Firestore Emulator: permisos, esquema/revisiones, migración repetible y colisiones, escucha entre dos clientes, conflictos, borrados y sesión.
- Regresión general de reglas: 15 pruebas iniciales pasaron; se interrumpió al quedar esperando en pruebas de préstamos ajenas a este cambio. No se considera una ejecución completa de esa suite.
- Falta verificar la sincronización con cuentas y dispositivos reales después de instalar el APK.

## Activación
1. Instalar la actualización de InkShare2, sin desinstalar la versión anterior.
2. Abrir el creador de mazos del móvil y el PC mediante Abrir InkShare.cmd. Entrar con la misma cuenta y esperar el mensaje de sincronización.
3. Crear un mazo de prueba en un dispositivo y comprobar que aparece en el otro.
