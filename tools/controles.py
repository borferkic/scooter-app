#!/usr/bin/env python3
"""Prueba de la función 4 con el scooter sobre la base (rueda en el aire).

Paso a paso, y esperando a que pulses Enter entre pasos:
  1. Luz: la enciende y la apaga.
  2. Marchas 1, 2 y 3: en cada una tienes 10 s para acelerar a fondo; muestra la velocidad máxima.
  3. Crucero y asistencia: los activa y desactiva y comprueba el estado.
Al final deja la marcha 2, la luz apagada y el crucero y la asistencia desactivados.
NO bloquea el scooter (en el tuyo, bloquear lo apaga).

Uso:
  read -s -p "PIN: " SCOOTER_PIN && echo && SCOOTER_PIN=$SCOOTER_PIN \
    ./venv/bin/python controles.py 2>&1 | tee ../logs/controles.txt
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

        await enter("1/3 LUZ: mira la luz del scooter")
        await send(frame(0x04, 1), "luz encendida"); await asyncio.sleep(1); show(await status())
        await enter("¿Se encendió la luz? Apúntalo")
        await send(frame(0x04, 0), "luz apagada"); await asyncio.sleep(1); show(await status())

        for marcha in (1, 2, 3):
            await enter(f"2/3 MARCHA {marcha}: al pulsar Enter tendrás 10 s para acelerar A FONDO")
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

        await enter("3/3 CRUCERO Y ASISTENCIA (con la rueda parada)")
        await send(frame(0x08, 1), "crucero sí"); show(await status())
        await send(frame(0x08, 0), "crucero no"); show(await status())
        await send(frame(0x07, 1), "asistencia sí"); show(await status())
        await send(frame(0x07, 0), "asistencia no"); show(await status())

        await send(frame(0x05, 2), "volver a marcha 2"); show(await status())
        ka.cancel()
        print("\nFin. El scooter queda encendido y desbloqueado, en marcha 2.")


if __name__ == "__main__":
    asyncio.run(main())
