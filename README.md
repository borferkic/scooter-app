# Scooter

App Android nativa (Kotlin + Jetpack Compose) para controlar mi scooter por Bluetooth LE.

- Protocolo BLE: escritura en el servicio `ffe5` / característica `ffe9`, notificaciones en el servicio `ffe0` / característica `ffe4`.
- Sin Internet ni telemetría: la app no declara el permiso `INTERNET`. Solo pide permisos de Bluetooth (escaneo y conexión), servicio en primer plano y notificaciones.
- Android 12 o superior (minSdk 31).

## Compilar

Necesita JDK 17 y el SDK de Android (platform 35, build-tools 35.0.0). Pon la ruta del SDK en `local.properties` (`sdk.dir=...`).

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

El APK queda en `app/build/outputs/apk/release/app-release.apk`.

## tools/

Scripts de Python (con [bleak](https://github.com/hbldh/bleak)) que usé para estudiar el protocolo: conexión, controles, velocidad, límites y cambio de PIN. El PIN se pasa por la variable de entorno `SCOOTER_PIN` (o `PIN_ACTUAL` / `PIN_NUEVO` en `cambiar_pin.py`), nunca en el código.
