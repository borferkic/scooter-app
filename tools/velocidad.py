#!/usr/bin/env python3
"""Prueba de velocidad con el scooter sobre la base (rueda en el aire).

Conecta por BLE, envía el PIN y lee el estado cada 0,5 s durante N segundos,
mostrando velocidad, batería, marcha, luz y bloqueo, más la trama en bruto.
Solo envía órdenes de LECTURA y, si hace falta, desbloquea para que la rueda gire.
Con --probar-bloqueo, AL FINAL bloquea y comprueba el cambio (el scooter se apaga).

Uso:
  read -s -p "PIN: " SCOOTER_PIN && echo && SCOOTER_PIN=$SCOOTER_PIN \
    ./venv/bin/python velocidad.py [--segundos 60] [--probar-bloqueo] \
    | tee ../logs/velocidad.txt
"""
import argparse
import asyncio
import os
import sys
import time

from bleak import BleakClient

MAC = "25:09:12:00:01:E7"
WRITE = "0000ffe9-0000-1000-8000-00805f9b34fb"
NOTIFY = "0000ffe4-0000-1000-8000-00805f9b34fb"


def frame(code, *data):
    body = bytes([0xA5, 3 + len(data) + 1, code, *data])
    return body + bytes([sum(body) & 0xFF])


def hexs(b):
    return " ".join(f"{x:02X}" for x in b)


def decode_status(b):
    d = b[3:]
    if len(d) < 10:
        return None
    flags = d[9]
    return {
        "bateria": d[0],
        "vel": ((d[1] << 8) | d[2]) / 10,
        "total": ((d[3] << 8) | d[4]) / 10,
        "viaje": ((d[5] << 8) | d[6]) / 10,
        "bloq": bool(flags & 0x80),
        "luz": bool(flags & 0x20),
        "crucero": bool(flags & 0x04),
        "marcha": flags & 0x03,
    }


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--segundos", type=int, default=60)
    ap.add_argument("--probar-bloqueo", action="store_true")
    args = ap.parse_args()

    pin = os.environ.get("SCOOTER_PIN", "")
    if not (1 <= len(pin) <= 6 and pin.isdigit()):
        sys.exit("Falta SCOOTER_PIN (1 a 6 dígitos)")
    digits = [int(c) for c in pin.ljust(6, "0")]

    t0 = time.monotonic()
    queue: asyncio.Queue = asyncio.Queue()

    def on_notify(_, data: bytearray):
        queue.put_nowait(bytes(data))

    async with BleakClient(MAC, timeout=20) as client:
        print(f"Conectado a {MAC}")
        await client.start_notify(NOTIFY, on_notify)

        await client.write_gatt_char(WRITE, frame(0x01, *digits), response=True)
        print("TX PIN: A5 0A 01 ** ** ** ** ** ** **")
        try:
            r = await asyncio.wait_for(queue.get(), 3)
        except asyncio.TimeoutError:
            sys.exit("El scooter no respondió al PIN")
        if r[:3] != bytes([0x5A, 0x05, 0x01]) or r[3] != 0x01:
            sys.exit(f"PIN no aceptado: {hexs(r)}")
        print("PIN aceptado")

        async def status():
            while not queue.empty():
                queue.get_nowait()
            await client.write_gatt_char(WRITE, frame(0x03), response=True)
            end = time.monotonic() + 1.0
            while time.monotonic() < end:
                try:
                    r = await asyncio.wait_for(queue.get(), end - time.monotonic())
                except asyncio.TimeoutError:
                    break
                if len(r) > 3 and r[0] == 0x5A and r[2] == 0x03:
                    return r, decode_status(r)
                print(f"   otra RX: {hexs(r)}")
            return None, None

        async def set_lock(locked):
            for intento in range(1, 4):
                await client.write_gatt_char(WRITE, frame(0x02, 1 if locked else 0), response=True)
                print(f"TX {'bloquear' if locked else 'desbloquear'} (intento {intento})")
                for _ in range(3):
                    _, s = await status()
                    if s and s["bloq"] == locked:
                        print(f"   confirmado: bloqueado={locked}")
                        return True
            print(f"   NO confirmado: bloqueado={locked}")
            return False

        # La rueda solo gira desbloqueado.
        _, s = await status()
        if s and s["bloq"]:
            print("El scooter está bloqueado: lo desbloqueo para la prueba de velocidad")
            await set_lock(False)

        print(f"Leyendo estado {args.segundos} s. Acelera la rueda en la base cuando quieras.")
        print("   t(s)  vel km/h  bat %  marcha  luz  bloq  trama")
        end = time.monotonic() + args.segundos
        errores = 0
        while time.monotonic() < end:
            try:
                raw, s = await status()
                errores = 0
            except Exception as e:  # p. ej. BleakGATTProtocolError o desconexión
                errores += 1
                print(f"{time.monotonic() - t0:7.1f}  error al escribir: {e} "
                      f"(conectado={client.is_connected})")
                if not client.is_connected or errores >= 5:
                    print("Se perdió la conexión con el scooter. Fin.")
                    return
                await asyncio.sleep(1)
                continue
            t = time.monotonic() - t0
            if s:
                print(f"{t:7.1f}  {s['vel']:8.1f}  {s['bateria']:5d}  {s['marcha']:6d}  "
                      f"{'sí' if s['luz'] else 'no':>3}  {'sí' if s['bloq'] else 'no':>4}  {hexs(raw)}")
            else:
                print(f"{t:7.1f}  sin respuesta de estado")
            await asyncio.sleep(0.5)
        if args.probar_bloqueo:
            # Va al final porque tu scooter se apaga del todo al bloquearlo.
            _, s = await status()
            if not s or s["vel"] > 0:
                print("Prueba de bloqueo omitida: velocidad > 0 o sin estado")
            else:
                try:
                    await set_lock(True)
                except Exception as e:
                    print(f"   el scooter se apagó tras bloquear ({e})")
        print("Fin. Desconectando.")


if __name__ == "__main__":
    asyncio.run(main())
