#!/usr/bin/env python3
"""Prueba de la función 5 (límites de velocidad) con el scooter sobre la base.

Paso a paso, esperando a que pulses Enter entre pasos:
  1. Lee los límites (A5 04 14).
  2. Marchas 0 y 4: 10 s para acelerar a fondo en cada una.
  3. Fija los límites con el formato de la app original, BAJANDO solo la marcha D
     de 20 a 15 km/h (peatón 6, eco 10, D 15, S 30), lee la respuesta y mide la marcha 1.
  4. Restaura los valores por defecto (6, 10, 20, 30) y vuelve a medir la marcha 1.
Solo baja un límite y luego lo restaura; nunca sube ninguno.
Al final deja la marcha 2. NO bloquea el scooter.

Uso:
  read -s -p "PIN: " SCOOTER_PIN && echo && SCOOTER_PIN=$SCOOTER_PIN \
    ./venv/bin/python limites.py 2>&1 | tee ../logs/limites.txt
"""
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

        async def medir(marcha):
            await enter(f"MARCHA {marcha}: al pulsar Enter tendrás 10 s para acelerar A FONDO")
            await send(frame(0x05, marcha), f"marcha {marcha}")
            show(await status())
            vmax = 0.0
            end = time.monotonic() + 10
            while time.monotonic() < end:
                s = await status()
                if s:
                    vmax = max(vmax, s["vel"])
                await asyncio.sleep(0.3)
            print(f"   velocidad máxima en marcha {marcha}: {vmax} km/h  (¡suelta el acelerador!)")

        print("\n1/4 LEER LÍMITES")
        await send(frame(0x14), "leer límites")

        print("\n2/4 MARCHAS 0 Y 4")
        await medir(0)
        await medir(4)

        await enter("3/4 FIJAR LÍMITES con D bajada a 15 km/h (peatón 6, eco 10, D 15, S 30)")
        await send(frame(0x13, 6, 10, 15, 30), "fijar límites 6/10/15/30")
        await send(frame(0x14), "leer límites")
        await medir(1)

        await enter("4/4 RESTAURAR LÍMITES por defecto (6, 10, 20, 30)")
        await send(frame(0x13, 6, 10, 20, 30), "fijar límites 6/10/20/30")
        await send(frame(0x14), "leer límites")
        await medir(1)

        await send(frame(0x05, 2), "volver a marcha 2"); show(await status())
        ka.cancel()
        print("\nFin. El scooter queda encendido y desbloqueado, en marcha 2.")


if __name__ == "__main__":
    asyncio.run(main())
