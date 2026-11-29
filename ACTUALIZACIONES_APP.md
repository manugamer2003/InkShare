# Publicar actualizaciones de InkShare

La app comprueba `https://github.com/manugamer2003/InkShare/releases/latest/download/inkshare-update.json` al abrirse (como máximo cada seis horas). En Ajustes, «Comprobar actualizaciones de InkShare» permite consultarlo en cualquier momento. La APK solo se descarga al pulsar el botón. Android confirma la instalación.

## Cada nueva versión

1. Aumentar `versionCode` en `app/build.gradle.kts`; nunca reutilizar un número. Cambiar también `versionName`.
2. Generar `assembleDebug` con la misma clave privada que firma las instalaciones actuales. No borrar ni regenerar `C:\Users\Propietario\.android\debug.keystore`, y no subirla a GitHub.
3. Ejecutar desde la raíz del proyecto:

   ```powershell
   .\tools\prepare-release.ps1 -Notes 'Descripción de las novedades'
   ```

4. En `manugamer2003/InkShare`, crear una release con la etiqueta que indica el script, por ejemplo `v1.1.0`. Adjuntar la APK y `inkshare-update.json` desde la carpeta `releases/v1.1.0`. Conservar exactamente sus nombres.
5. Publicarla como release estable y Latest. No regenerar la APK después de generar el JSON; si cambia, repetir el script para actualizar su huella y tamaño.

La primera versión con actualizador es 1.1.0, código 2. Se instala manualmente encima de la versión actual. Las siguientes deben tener código 3 o superior.

La descarga verifica tamaño y SHA-256; antes de instalar se comprueban identificador, versión superior, Android compatible y certificado de firma. Se rechazan enlaces ajenos al repositorio. No se instala nada automáticamente ni se necesita un token de GitHub en la app. Una release no publicada o una conexión fallida no impiden usar InkShare.

## Prueba en un móvil

Instalar 1.1.0 manualmente, publicar una versión posterior con su JSON, comprobar que aparece el aviso y pulsar Descargar. Probar cancelar/reintentar, denegar/permitir el permiso de instalación y confirmar finalmente la actualización. Verificar que se conservan la sesión, colección y preferencias.
