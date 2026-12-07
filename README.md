<div align="center">
  <img width="96" height="96" alt="Scooter icon" src="docs/images/icon-256.png" />

  <h1>Scooter</h1>

  <a href="https://github.com/borferkic/scooter-app/releases/latest"><img src="https://img.shields.io/github/v/release/borferkic/scooter-app?style=flat-square&color=2ea44f" alt="Latest release" /></a>
  <a href="https://github.com/borferkic/scooter-app/releases"><img src="https://img.shields.io/github/downloads/borferkic/scooter-app/total?style=flat-square&color=555" alt="Downloads" /></a>
  <img src="https://img.shields.io/badge/Platform-Android%2012%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Platform: Android 12+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0" />
  <img src="https://img.shields.io/badge/Jetpack-Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="License: MIT" /></a>
  <br />
  <a href="https://paypal.me/borissdk"><img src="https://img.shields.io/badge/Donate-PayPal-00457C?style=flat-square&logo=paypal&logoColor=white" alt="Donate with PayPal" /></a>
  <a href="https://patreon.com/borissdk"><img src="https://img.shields.io/badge/Support-Patreon-F96854?style=flat-square&logo=patreon&logoColor=white" alt="Support on Patreon" /></a>

  <p><a href="#english">English</a> | <a href="#espanol">Español</a></p>
</div>

<a id="english"></a>

**A native Android app for my electric scooter: it talks to it directly over Bluetooth LE, with no Internet, no account and no telemetry.**

Latest release: `0.3.0`.

<div align="center">
  <img alt="Home screen connected to the scooter, with speed, battery, controls and gears" src="docs/images/home-connected.png" width="420" />
</div>

---

## Features

- **Home**
  - Live speed, battery, trip, total distance and ride time.
  - `lock` / `unlock` with confirmation: the app reads the status back until the scooter confirms the change, and it refuses to lock while moving.
  - Light, autopilot (cruise control) and assist toggles, each one marked as confirmed once the scooter answers.
  - Gear selector: `ECO` 10 km/h, `D` 20 km/h, `S` 30 km/h and `WALK` 6 km/h.
- **PIN**
  - Sent once per connection. A wrong PIN is never retried, so the scooter is not blocked.
  - Saved only if you ask, encrypted with an Android Keystore key that never leaves the phone, and left out of backups.
- **Connection**
  - Finds the scooter, connects and reconnects on its own if the link drops.
  - A foreground service keeps it connected with the screen off, with a `Disconnect` button in the notification.
- **Diagnostics**
  - Response time, signal (dBm) and reconnections.
  - Speed test: keeps the top speed measured in each gear, with the wheel off the ground.
  - Self-test: PIN accepted, status frame with a valid checksum, response under 300 ms, signal readable, walk mode present.
  - Live frame log with the PIN hidden, and `export`.
- **Borizilla style**
  - Dark theme in the Omarchy terminal look, with the Borizilla logo riding a scooter as the icon.
  - English and Spanish, following the phone's language.

## Screenshots

| Diagnostics | About |
|---|---|
| ![Diagnostics with the speed test per gear, response, signal and live frames](docs/images/diagnostics-speed-test.png) | ![About with contact links, version and permissions](docs/images/about.png) |

## Quick start

1. Download `scooter-0.3.0.apk` from the [latest release](https://github.com/borferkic/scooter-app/releases/latest), or build it (see Build and run).
2. Install it on the phone, or with `adb install -r scooter-0.3.0.apk`.
3. Open **Scooter**, allow Bluetooth, type the PIN and press `[ connect ]`.

> [!IMPORTANT]
> The app talks to one scooter, identified by its Bluetooth address in `ScooterRepository.kt`. To use it with another one, change `SCOOTER_MAC` there.

> [!NOTE]
> Unofficial and not affiliated with the scooter's maker. The protocol was worked out by observation on my own scooter (HH- family, it advertises itself as `DM-…`), so other models may behave differently.

## Requirements

- Android 12 or newer (minSdk 31) with Bluetooth LE.
- To build: JDK 17, and the Android SDK with platform 35 and build-tools 35.0.0.

## How it works

```text
┌────────────────────────────────────────────────────────────────┐
│        Scooter — BLE GATT                                      │
│        write: service ffe5 / char ffe9                         │
│        notify: service ffe0 / char ffe4                        │
└───────────────────────────────┬────────────────────────────────┘
                                ▼
┌────────────────────────────────────────────────────────────────┐
│ Frame — A5 <len> <cmd> <data…> <sum>  (app → scooter)          │
│         5A <len> <cmd> <data…> <sum>  (scooter → app)          │
│ len counts every byte; sum = all previous bytes mod 256        │
└───────────────────────────────┬────────────────────────────────┘
                                ▼
┌────────────────────────────────────────────────────────────────┐
│ ScooterConnection + ScooterService — connect, PIN, reconnect   │
│ LockController — lock / unlock with status read-back           │
└───────────────────────────────┬────────────────────────────────┘
                                ▼
                 Home · Diagnostics · About (Compose)
```

| Cmd | Function | Data |
| --- | --- | --- |
| `01` | PIN | 6 digits, one byte each (shorter PINs padded with zeros) |
| `02` | Lock | `01` lock, `00` unlock |
| `03` | Status | answer: battery, speed, distances, time and flags |
| `04` | Light | `00` off, `01` on |
| `05` | Gear | `00` eco, `01` D, `02` S, `03` walk |
| `06` | Change PIN | current 6 digits + new 6 digits |
| `07` | Assist | `00` / `01` |
| `08` | Autopilot | `00` / `01` |

## Privacy and safety

- **No Internet**: the app does not declare the `INTERNET` permission. It asks only for Bluetooth (scan and connect), the foreground service and notifications.
- **No telemetry**: no analytics, no account, no cloud. The app makes no network connection at all.
- **Local data only**: the saved PIN and settings stay in the app's private storage on the phone, excluded from backups.
- **PIN**: never written in the code or in the logs. In the app it is kept only if you tick `remember PIN on this phone`.

## Build and run

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Set `sdk.dir=/path/to/Android/Sdk` in `local.properties` first. The APK is written to `app/build/outputs/apk/release/app-release.apk`.

## Project structure

```text
scooter-app/
├── app/src/main/java/dev/boris/scooter/
│   ├── ble/        # GATT connection (ScooterConnection) and lock with read-back (LockController)
│   ├── data/       # ScooterRepository and the encrypted PIN (PinStore, Android Keystore)
│   ├── protocol/   # frames, commands and status decoding
│   ├── service/    # foreground service that keeps the connection
│   └── ui/         # Home, Diagnostics and About screens, theme
├── app/src/test/   # protocol unit tests
├── docs/images/    # README images
└── tools/          # Python scripts used to study the protocol
```

`tools/` holds the Python scripts (with [bleak](https://github.com/hbldh/bleak)) used to work out the protocol: connection, controls, speed, limits and PIN change. The PIN goes in the `SCOOTER_PIN` environment variable (`PIN_ACTUAL` / `PIN_NUEVO` in `cambiar_pin.py`), never in the code:

```bash
read -s -p "PIN: " SCOOTER_PIN && echo && SCOOTER_PIN=$SCOOTER_PIN ./venv/bin/python controles.py
```

## License and contributing

Scooter is distributed under the MIT License. See [LICENSE](LICENSE).

## Support the project

If you like Scooter and find it useful, you can support its development through **[PayPal](https://paypal.me/borissdk)** or **[Patreon](https://patreon.com/borissdk)**. Thank you for helping keep the project moving forward.

<a href="https://paypal.me/borissdk"><img src="https://img.shields.io/badge/Donate-PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white" alt="Donate with PayPal" /></a>
<a href="https://patreon.com/borissdk"><img src="https://img.shields.io/badge/Support-Patreon-F96854?style=for-the-badge&logo=patreon&logoColor=white" alt="Support on Patreon" /></a>

---

<a id="espanol"></a>

## Español

**Una app Android nativa para mi scooter eléctrico: habla con él directamente por Bluetooth LE, sin Internet, sin cuenta y sin telemetría.**

Última versión: `0.3.0`.

<div align="center">
  <img alt="Pantalla de inicio conectada al scooter, con velocidad, batería, controles y marchas" src="docs/images/home-connected.png" width="420" />
</div>

### Funcionalidades

- **Inicio**
  - Velocidad, batería, viaje, distancia total y tiempo de viaje en vivo.
  - `bloquear` / `desbloquear` con confirmación: la app vuelve a leer el estado hasta que el scooter confirma el cambio, y no bloquea si está en marcha.
  - Luz, autopiloto (control de crucero) y asistencia, cada uno marcado como confirmado cuando el scooter responde.
  - Selector de marcha: `ECO` 10 km/h, `D` 20 km/h, `S` 30 km/h y `WALK` 6 km/h.
- **PIN**
  - Se envía una vez por conexión. Un PIN incorrecto nunca se reintenta, así que el scooter no se bloquea.
  - Se guarda solo si lo pides, cifrado con una clave del Android Keystore que nunca sale del teléfono, y fuera de las copias de seguridad.
- **Conexión**
  - Busca el scooter, se conecta y se reconecta solo si se corta.
  - Un servicio en primer plano lo mantiene conectado con la pantalla apagada, con un botón `Desconectar` en la notificación.
- **Diagnóstico**
  - Tiempo de respuesta, señal (dBm) y reconexiones.
  - Prueba de velocidad: guarda la velocidad máxima medida en cada marcha, con la rueda en el aire.
  - Autotest: PIN aceptado, trama de estado con suma válida, respuesta en menos de 300 ms, señal legible y modo peatón presente.
  - Registro de tramas en vivo con el PIN oculto, y `exportar`.
- **Estilo Borizilla**
  - Tema oscuro con el aspecto de terminal de Omarchy, y de icono el logo de Borizilla montado en un scooter.
  - Español e inglés, según el idioma del teléfono.

### Capturas

| Diagnóstico | About |
|---|---|
| ![Diagnóstico con la prueba de velocidad por marcha, respuesta, señal y tramas en vivo](docs/images/diagnostics-speed-test.png) | ![About con los enlaces de contacto, la versión y los permisos](docs/images/about.png) |

### Inicio rápido

1. Descarga `scooter-0.3.0.apk` del [último release](https://github.com/borferkic/scooter-app/releases/latest), o compílalo (ver Compilar y ejecutar).
2. Instálalo en el teléfono, o con `adb install -r scooter-0.3.0.apk`.
3. Abre **Scooter**, permite el Bluetooth, escribe el PIN y pulsa `[ conectar ]`.

> [!IMPORTANT]
> La app habla con un solo scooter, identificado por su dirección Bluetooth en `ScooterRepository.kt`. Para usarla con otro, cambia ahí `SCOOTER_MAC`.

> [!NOTE]
> No es oficial ni está relacionada con el fabricante del scooter. El protocolo se dedujo observando mi propio scooter (familia HH-, se anuncia como `DM-…`), así que otros modelos pueden comportarse distinto.

### Requisitos

- Android 12 o superior (minSdk 31) con Bluetooth LE.
- Para compilar: JDK 17 y el SDK de Android con platform 35 y build-tools 35.0.0.

### Cómo funciona

- **BLE**: escribe en el servicio `ffe5` / característica `ffe9` y recibe notificaciones del servicio `ffe0` / característica `ffe4`.
- **Trama**: `A5 <long> <cmd> <datos…> <suma>` de la app al scooter y `5A …` de vuelta. `<long>` cuenta todos los bytes y `<suma>` es la suma de los anteriores, módulo 256.
- **Órdenes**: `01` PIN, `02` bloqueo, `03` estado, `04` luz, `05` marcha, `06` cambio de PIN, `07` asistencia y `08` autopiloto (la tabla completa está en la sección en inglés).

### Privacidad y seguridad

- **Sin Internet**: la app no declara el permiso `INTERNET`. Solo pide Bluetooth (buscar y conectar), el servicio en primer plano y notificaciones.
- **Sin telemetría**: sin analíticas, sin cuenta y sin nube. La app no hace ninguna conexión de red.
- **Solo datos locales**: el PIN guardado y los ajustes quedan en el almacenamiento privado de la app en el teléfono, fuera de las copias de seguridad.
- **PIN**: nunca está escrito en el código ni en los registros. En la app solo se guarda si marcas `recordar PIN en este teléfono`.

### Compilar y ejecutar

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Antes, pon `sdk.dir=/ruta/a/Android/Sdk` en `local.properties`. El APK queda en `app/build/outputs/apk/release/app-release.apk`.

### Estructura

`app/` es la app (Kotlin + Jetpack Compose): `ble/` conexión GATT y bloqueo, `data/` repositorio y PIN cifrado, `protocol/` tramas y órdenes, `service/` servicio en primer plano y `ui/` las pantallas Inicio, Diagnóstico y About.

`tools/` tiene los scripts de Python (con [bleak](https://github.com/hbldh/bleak)) con los que se estudió el protocolo: conexión, controles, velocidad, límites y cambio de PIN. El PIN va en la variable de entorno `SCOOTER_PIN` (`PIN_ACTUAL` / `PIN_NUEVO` en `cambiar_pin.py`), nunca en el código:

```bash
read -s -p "PIN: " SCOOTER_PIN && echo && SCOOTER_PIN=$SCOOTER_PIN ./venv/bin/python controles.py
```

### Licencia y contribuciones

Scooter se distribuye bajo la licencia MIT. Consulta [LICENSE](LICENSE).

### Apoya el proyecto

Si te gusta Scooter y te resulta útil, puedes apoyar su desarrollo mediante **[PayPal](https://paypal.me/borissdk)** o **[Patreon](https://patreon.com/borissdk)**. Gracias por ayudar a que el proyecto siga avanzando.

<a href="https://paypal.me/borissdk"><img src="https://img.shields.io/badge/Donar-PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white" alt="Donar con PayPal" /></a>
<a href="https://patreon.com/borissdk"><img src="https://img.shields.io/badge/Apoyar-Patreon-F96854?style=for-the-badge&logo=patreon&logoColor=white" alt="Apoyar en Patreon" /></a>
