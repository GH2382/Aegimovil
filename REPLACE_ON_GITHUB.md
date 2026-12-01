# Reemplazar el proyecto Aegimovil en GitHub

Este ZIP contiene el proyecto con los dos arreglos Kotlin incluidos:
- `AssRenderType` usa `io.github.peerless2012.ass.media.type.AssRenderType`.
- El contenido de `ScrollView` usa `ViewGroup.LayoutParams`.

## Desde GitHub Codespaces (recomendado)
1. Abre `https://github.com/GH2382/Aegimovil`.
2. Pulsa **Code → Codespaces** y abre tu Codespace existente (o crea uno).
3. Sube `Aegimovil-Ready-to-Replace.zip` al directorio raíz del repositorio.
4. En la terminal ejecuta:

```bash
unzip -o Aegimovil-Ready-to-Replace.zip -d .
rm Aegimovil-Ready-to-Replace.zip
git status --short
```

5. Revisa los cambios y ejecuta:

```bash
git add -A
git commit -m "Fix Android build and update Aegimovil project"
git push origin main
```

6. En GitHub abre **Actions** y espera el workflow `Aegimovil - Android APK and native checks`.
7. Si `Aegimovil Android Debug APK` pasa, abre el run y descarga el artefacto `Aegimovil-debug`.

No uses `github.dev` para ejecutar estos comandos: necesitas un Codespace con terminal.

## Importante
El ZIP no certifica que el APK Android compile. Los tests C++ se ejecutaron localmente y pasaron; el build Android debe confirmarse en Actions. LuaJIT/Automation 4, waveform/espectrograma y otras funciones marcadas como pendientes en `IMPLEMENTATION_STATUS.md` siguen pendientes.
