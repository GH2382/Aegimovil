# Integración Aegimovil + TypeMotion (4 dic 2026)

## Resultado de la combinación

Se tomó como base el proyecto Android nativo de Aegimovil Visual Shell. Se fusionaron recursos de automatización de TypeMotion sin reemplazar los módulos de Automation 4 heredados de Aegisub 3.2.2 que ya estaban en Aegimovil.

### Recursos añadidos al proyecto

- Scripts Lua nuevos en `app/src/main/assets/automation/autoload/`: CleanTags.lua, FadeworksFX.lua, GlitchFX.lua, KaraokeFX.lua, LightFX.lua, OndasRGB_fx.lua, TimeShifter.lua, lyger.GradientByChar.lua.
- Includes nuevos no conflictivos en `app/src/main/assets/automation/include/`: 61 archivos.
- Versiones de TypeMotion de módulos que ya existían se conservaron aparte en `app/src/main/assets/automation/typemotion-reference/include/` (11 conflictos), para no pisar los includes antiguos.
- `select-overlaps.moon` quedó en `app/src/main/assets/automation/moonscript/autoload/` como fuente MoonScript; no se presenta como macro Lua ejecutable.
- Se incorporó el catálogo `es_419` de TypeMotion en `app/src/main/assets/locale/typemotion_es_419.po` como recurso de localización para la futura integración.

Los scripts nuevos se copian a `filesDir/automation/autoload` mediante el mecanismo de seed actual de Aegimovil y aparecen en el inventario del administrador. Esto **no significa que ya se ejecuten**: el host LuaJIT/Automation 4 y su API de Aegisub siguen pendientes. Los archivos conservan sus cabeceras de autor/licencia originales.

## Qué aporta TypeMotion según los archivos entregados

El `LEEME.md` de `TypeMotion_decompilado.zip` identifica TypeMotion como `app.typemotion` v0.1.0, minSdk 26/targetSdk 35, UI Kotlin + Jetpack Compose y motor `libtypemotion.so`. El paquete decompilado contiene recursos/manifest, firmas DEX, scripts de automatización y traducción, pero **no contiene el código fuente Kotlin recuperado**: el propio LEEME indica que faltó JADX/apktool y que los 12 DEX solo se indexaron por clases, métodos y campos.

El índice de clases permite identificar estas ideas arquitectónicas aprovechables:

- `AppState` coordina pantalla actual, scripts, estado del motor, selección y solicitudes.
- `MediaState` separa estado de vídeo/audio, scrub, frame y reproducción.
- `AudioBoxState` separa peaks, karaoke, sílabas y decodificación.
- `EditBoxController` controla edición de texto y operaciones pendientes.
- Pantallas separadas: Home, Editor, Styles, Automation, MyAutomations, Properties, SelectLines y ShiftTimes.

Esto sirve como referencia para separar el `MainActivity` de Aegimovil en controladores de estado por módulo y mejorar la ergonomía móvil. No se copió código Kotlin de TypeMotion porque los fuentes `.kt` no existen en el archivo entregado; copiar firmas no reconstruye su implementación.

## Motor nativo: por qué no se conectó a ciegas

El ZIP `TypeMotion_binarios.zip` contiene `lib/arm64-v8a/libtypemotion.so` (ELF AArch64, Android API 26, NDK r27c). El archivo exporta `JNI_OnLoad` y símbolos de FFMS2 (`FFMS_*`), FreeType (`FT_*`), libass (`ass_*`) y Lua (`lua*`), por lo que sí aporta evidencia de un motor nativo amplio.

Sin embargo, el índice DEX muestra que TypeMotion registra sus métodos nativos sobre `app.typemotion.engine.NativeEngine` y su interfaz `app.typemotion.engine.NativeCallbacks`, con operaciones `init`, `call`, `cancel`, `copyFrame`, `respond` y `shutdown`. Aegimovil usa el paquete `com.aegimobile.studio` y su `NativeBridge` actual expone otra API. El archivo entregado no incluye los fuentes JNI/C++ ni el protocolo/configuración JSON que espera el motor. Además, solo se entregó el binario ARM64; Aegimovil declara otros ABI.

Por seguridad y estabilidad no se copió `libtypemotion.so` a `jniLibs` ni se cambió el `System.loadLibrary`: hacerlo sin reconstruir exactamente el contrato JNI podría provocar `UnsatisfiedLinkError`, fallo de inicialización o cierres en dispositivos. El binario original sigue estando en el ZIP que aportaste.

### Ruta correcta para aprovechar ese motor

1. Reconstruir una interfaz JNI compatible o conseguir el proyecto fuente/headers del motor.
2. Recuperar y documentar el protocolo JSON de `init`/`call`/`respond`, y el formato de `copyFrame`.
3. Crear un adaptador aislado `TypeMotionEngineAdapter` detrás de una interfaz propia de Aegimovil.
4. Probar primero ARM64 en un dispositivo; luego compilar motores equivalentes para `armeabi-v7a` y `x86_64`, o limitar explícitamente los ABI soportados.
5. Solo después sustituir progresivamente los caminos de vídeo/audio/renderizado actuales y comparar ASS contra muestras de referencia.

## Resultado honesto

Esta versión combina ya la colección de scripts, includes y traducción de TypeMotion con el proyecto visual/nativo de Aegimovil. También documenta una arquitectura de estado y el camino de integración del motor. **No afirma que Automation 4 esté ejecutando los scripts ni que el motor binario de TypeMotion se haya integrado en el APK.** El siguiente paso de ingeniería principal es el adaptador JNI + host Automation 4, no rediseñar otra vez la interfaz.
