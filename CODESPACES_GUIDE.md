# Compilar AegiMobile Studio desde el teléfono con Codespaces + Actions

Este es el flujo recomendado para trabajar desde Android sin instalar Android Studio, Gradle, el Android SDK ni el NDK en el teléfono. Codespaces sirve para abrir y actualizar el repositorio en la nube; GitHub Actions es el que instala el toolchain Android y compila la APK.

## Primera vez

1. Abre tu repositorio en GitHub desde Chrome (mejor que la app de GitHub para esta parte).
2. Pulsa **Code** → pestaña **Codespaces** → **Create codespace on main**. Si tu rama principal se llama `master`, selecciona esa rama.
3. Se abrirá Visual Studio Code en el navegador. Espera a que cargue el espacio de trabajo.
4. En el panel **Explorer**, pulsa el menú `...` y elige **Upload Files**. Sube `AegiMobileStudio-Codespaces-Ready.zip` desde Descargas. El ZIP debe quedar en la raíz del espacio de trabajo, junto a los archivos del repositorio.
5. Abre **Terminal → New Terminal** y ejecuta:

   ```bash
   unzip -q AegiMobileStudio-Codespaces-Ready.zip -d /tmp/aegi-mobile
   cp -a /tmp/aegi-mobile/AegiMobileStudio/. .
   rm AegiMobileStudio-Codespaces-Ready.zip
   ```

   Si el archivo tiene otro nombre, cambia únicamente el nombre de la primera y tercera línea. El comando `cp` coloca el contenido real del proyecto en la raíz del repositorio, donde deben quedar `settings.gradle.kts`, `build.gradle.kts`, `app/` y `.github/`.

6. Confirma que estás en la carpeta correcta:

   ```bash
   ls
   ```

   Debes ver `settings.gradle.kts`, `app`, `gradle.properties` y `.github`.

7. Guarda y sube los cambios:

   ```bash
   git status
   git add -A
   git commit -m "Integrate AegiMobile Studio Android updates"
   git push origin main
   ```

   Si tu rama principal es `master`, reemplaza `main` por `master`. Codespaces suele tener la autenticación Git configurada para el repositorio desde el que se creó; no pegues un PAT en los comandos ni en el chat.

## Cada actualización posterior

1. Abre GitHub → repositorio → **Code → Codespaces** y vuelve a abrir el Codespace existente.
2. Sube el ZIP nuevo desde Explorer → `...` → **Upload Files**.
3. Descomprímelo, copia el contenido del directorio `AegiMobileStudio/` sobre la raíz del repositorio y elimina el ZIP temporal.
4. Ejecuta `git add -A`, `git commit -m "Describe la actualización"` y `git push origin main`.

Antes de reemplazar el contenido, asegúrate de que cualquier cambio propio que quieras conservar ya esté guardado en Git. No subas `local.properties`, archivos `.jks`, keystores ni secretos.

## Descargar la APK desde Actions

1. Vuelve a GitHub → tu repositorio → **Actions**.
2. Abre la ejecución más reciente de **Android APK and native checks**.
3. Comprueba que **Native C++ tests** y **Android Debug APK** terminan en verde.
4. En la parte inferior de la ejecución, bajo **Artifacts**, descarga `AegiMobileStudio-debug`.
5. Descomprime ese artefacto; `AegiMobileStudio-debug.apk` es la aplicación que debes instalar.

Cada push a `main` o `master` lanza la compilación. También puedes lanzarla desde **Actions → Android APK and native checks → Run workflow**.

## Importante: GitHub Codespaces y Actions no son lo mismo

- **Codespaces** es el editor/terminal Linux remoto donde subes el ZIP, reemplazas los archivos y haces `git push`.
- **Actions** es el servidor CI que ejecuta pruebas e instala Android SDK, NDK, CMake y Gradle para compilar la APK.
- No uses `github.dev` pensando que es un Codespace: `github.dev` sirve para editar archivos, pero no ofrece el terminal Linux completo ni la ejecución de compilaciones.
- Codespaces tiene cuotas de uso incluidas según el plan y puede generar cargos al superar las cuotas si la facturación está habilitada. Detén o elimina el Codespace cuando termines de trabajar.

## Si Actions falla

Abre la ejecución roja → abre el trabajo `Android Debug APK` → despliega el primer paso que falló. Copia el primer error real (no solo las últimas líneas del log). Una ejecución roja no produce una APK válida.
