#!/usr/bin/env python3
"""Prueba de los límites de las marchas eco (0), D (1) y S (2) con el scooter sobre la base.

  --eco N --d N --s N  fija peatón 6 y esos límites (eco 10-20, D 20-30, S 30-45: rangos de la app original)
  sin opciones         solo lee los límites y mide (útil después de apagar y encender el scooter)
Luego mide la velocidad máxima de las marchas 0, 1 y 2, 10 s cada una.

Uso:
  read -s -p "PIN: " SCOOTER_PIN && echo && SCOOTER_PIN=$SCOOTER_PIN \
    ./venv/bin/python limites_ds.py --eco 15 --d 30 --s 40 2>&1 | tee -a ../logs/limites_ds.txt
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


def decode(b):
    d = b[3:]
    flags = d[9]
    return {"vel": ((d[1] << 8) | d[2]) / 10, "luz": bool(flags & 0x20),
            "asist": bool(flags & 0x08), "crucero": bool(flags & 0x04),
            "marcha": flags & 0x03, "bloq": bool(flags & 0x80), "flags": flags}


async def enter(msg):
    await asyncio.get_running_loop().run_in_executor(None, input, f"\n>>> {msg} (Enter para seguir) ")


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--eco", type=int, help="límite de la marcha eco (0), 10 a 20")
    ap.add_argument("--d", type=int, help="límite de la marcha D (1), 20 a 30")
    ap.add_argument("--s", type=int, help="límite de la marcha S (2), 30 a 45")
    args = ap.parse_args()
    fijar = args.d is not None or args.s is not None or args.eco is not None
    eco = args.eco if args.eco is not None else 10
    d = args.d if args.d is not None else 20
    sv = args.s if args.s is not None else 30
    if not (10 <= eco <= 20 and 20 <= d <= 30 and 30 <= sv <= 45):
        sys.exit("Rangos de la app original: eco 10-20, D 20-30, S 30-45 km/h")
    pin = os.environ.get("SCOOTER_PIN", "")
    if not (1 <= len(pin) <= 6 and pin.isdigit()):
        sys.exit("Falta SCOOTER_PIN (1 a 6 dígitos)")
    digits = [int(c) for c in pin.ljust(6, "0")]
    q: asyncio.Queue = asyncio.Queue()

    async with BleakClient(MAC, timeout=20) as c:
        await c.start_notify(NOTIFY, lambda _, d: q.put_nowait(bytes(d)))

        lock = asyncio.Lock()

        async def send(f, nombre):
            async with lock:
                while not q.empty():
                    q.get_nowait()
                await c.write_gatt_char(WRITE, f, response=True)
                print(f"TX {nombre}: {hexs(f) if f[2] != 1 else 'A5 0A 01 ** ** ** ** ** ** **'}")
                # Muestra cualquier respuesta directa a la orden (la app original las ignoraba).
                try:
                    while True:
                        r = await asyncio.wait_for(q.get(), 0.4)
                        if len(r) > 2 and r[2] == 0x03:
                            continue  # estado del mantenimiento de conexión
                        print(f"   RX {hexs(r)}")
                        if f[2] == 1:
                            return r
                except asyncio.TimeoutError:
                    return None

        async def status():
            async with lock:
                while not q.empty():
                    q.get_nowait()
                await c.write_gatt_char(WRITE, frame(0x03), response=True)
                end = time.monotonic() + 1
                while time.monotonic() < end:
                    try:
                        r = await asyncio.wait_for(q.get(), end - time.monotonic())
                    except asyncio.TimeoutError:
                        break
                    if len(r) >= 13 and r[0] == 0x5A and r[2] == 0x03:
                        return decode(r)
                return None

        async def keepalive():
            # El scooter corta la conexión si pasa unos segundos sin recibir nada
            # (la app original pedía el estado cada segundo). Lo imitamos.
            while True:
                await asyncio.sleep(1)
                try:
                    await status()
                except Exception as e:
                    print(f"   mantenimiento: {e}")
                    return

        def show(s):
            if s:
                print(f"   estado: marcha={s['marcha']} luz={'sí' if s['luz'] else 'no'} "
                      f"crucero={'sí' if s['crucero'] else 'no'} asist={'sí' if s['asist'] else 'no'} "
                      f"bloq={'sí' if s['bloq'] else 'no'} vel={s['vel']} (banderas {s['flags']:08b})")
            else:
                print("   sin estado")

        r = await send(frame(0x01, *digits), "PIN")
        if not r or r[:4] != bytes([0x5A, 0x05, 0x01, 0x01]):
            sys.exit("PIN no aceptado")
        print("PIN aceptado")
        ka = asyncio.create_task(keepalive())
        s = await status(); show(s)
        if s and s["bloq"]:
            await send(frame(0x02, 0), "desbloquear"); show(await status())

        await send(frame(0x14), "leer límites")
        if fijar:
            await send(frame(0x13, 6, eco, d, sv), f"fijar límites 6/{eco}/{d}/{sv}")
            await send(frame(0x14), "leer límites")

        for marcha in (0, 1, 2):
            await enter(f"MARCHA {marcha}: al pulsar Enter tendrás 10 s para acelerar A FONDO")
            await send(frame(0x05, marcha), f"marcha {marcha}")
            vmax = 0.0
            end = time.monotonic() + 10
            while time.monotonic() < end:
                s = await status()
                if s:
                    vmax = max(vmax, s["vel"])
                await asyncio.sleep(0.3)
            print(f"   velocidad máxima en marcha {marcha}: {vmax} km/h  (¡suelta el acelerador!)")
        await send(frame(0x05, 2), "dejar en marcha 2")
        ka.cancel()
        print("\nFin.")


if __name__ == "__main__":
    asyncio.run(main())
