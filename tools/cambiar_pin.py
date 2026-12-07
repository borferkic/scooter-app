#!/usr/bin/env python3
"""Cambia el PIN del scooter y comprueba que el nuevo funciona.

Orden: A5 10 06 + 6 dígitos actuales + 6 dígitos nuevos + suma (PIN cortos se
rellenan con ceros por la derecha, como la app original). Respuesta esperada 5A 05 06 01.
Después se desconecta, vuelve a conectar con el PIN NUEVO y confirma que lo acepta.
Si no lo acepta, prueba con el PIN anterior para que sepas cuál quedó activo.

Uso (los PIN no se ven al escribirlos):
  read -s -p "PIN actual: " PIN_ACTUAL && echo && read -s -p "PIN nuevo: " PIN_NUEVO && echo && \\
    PIN_ACTUAL=$PIN_ACTUAL PIN_NUEVO=$PIN_NUEVO ./venv/bin/python cambiar_pin.py
"""
import asyncio
import os
import sys

from bleak import BleakClient

MAC = "25:09:12:00:01:E7"
WRITE = "0000ffe9-0000-1000-8000-00805f9b34fb"
NOTIFY = "0000ffe4-0000-1000-8000-00805f9b34fb"


def frame(code, *data):
    body = bytes([0xA5, 3 + len(data) + 1, code, *data])
    return body + bytes([sum(body) & 0xFF])


def digits(pin):
    return [int(c) for c in pin.ljust(6, "0")]


def valid(pin):
    return 1 <= len(pin) <= 6 and pin.isdigit()


async def try_pin(pin):
    q: asyncio.Queue = asyncio.Queue()
    async with BleakClient(MAC, timeout=20) as c:
        await c.start_notify(NOTIFY, lambda _, d: q.put_nowait(bytes(d)))
        await c.write_gatt_char(WRITE, frame(0x01, *digits(pin)), response=True)
        try:
            while True:
                r = await asyncio.wait_for(q.get(), 3)
                if r[:3] == bytes([0x5A, 0x05, 0x01]):
                    return r[3] == 0x01
        except asyncio.TimeoutError:
            return None


async def main():
    old, new = os.environ.get("PIN_ACTUAL", ""), os.environ.get("PIN_NUEVO", "")
    if not (valid(old) and valid(new)):
        sys.exit("Los PIN deben tener de 1 a 6 dígitos")
    if old.ljust(6, "0") == new.ljust(6, "0"):
        sys.exit("El PIN nuevo es igual al actual")

    q: asyncio.Queue = asyncio.Queue()
    async with BleakClient(MAC, timeout=20) as c:
        await c.start_notify(NOTIFY, lambda _, d: q.put_nowait(bytes(d)))
        await c.write_gatt_char(WRITE, frame(0x01, *digits(old)), response=True)
        r = await asyncio.wait_for(q.get(), 3)
        if r[:4] != bytes([0x5A, 0x05, 0x01, 0x01]):
            sys.exit("El PIN actual no fue aceptado; no se cambió nada")
        print("PIN actual aceptado")
        while not q.empty():
            q.get_nowait()
        await c.write_gatt_char(WRITE, frame(0x06, *digits(old), *digits(new)), response=True)
        print("TX cambiar PIN: A5 10 06 ** ** ** ** ** ** ** ** ** ** ** ** **")
        resp = None
        try:
            while True:
                r = await asyncio.wait_for(q.get(), 3)
                if len(r) > 2 and r[2] == 0x06:
                    resp = r
                    break
                if len(r) > 2 and r[2] != 0x03:
                    print("   RX " + " ".join(f"{x:02X}" for x in r))
        except asyncio.TimeoutError:
            pass
        print("   respuesta:", " ".join(f"{x:02X}" for x in resp) if resp else "ninguna")

    await asyncio.sleep(2)
    print("Reconectando con el PIN NUEVO...")
    ok = await try_pin(new)
    if ok:
        print("PIN NUEVO aceptado. Cambio completado.")
        return
    print("El PIN nuevo NO fue aceptado. Probando el anterior...")
    await asyncio.sleep(2)
    ok_old = await try_pin(old)
    print("El PIN anterior sigue activo." if ok_old else
          "Ninguno de los dos fue aceptado: avísame antes de hacer nada más.")


if __name__ == "__main__":
    asyncio.run(main())
