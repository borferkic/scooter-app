import asyncio, time, os
from bleak import BleakClient, BleakScanner

MAC = "25:09:12:00:01:E7"
NOTIFY = "0000ffe4-0000-1000-8000-00805f9b34fb"
WRITE = "0000ffe9-0000-1000-8000-00805f9b34fb"
PIN_FILE = os.path.expanduser("~/Work/scooter/tools/pin.txt")

def frame(code, data=b""):
    body = bytes([0xA5, 4 + len(data), code]) + data
    return body + bytes([sum(body) & 0xFF])

def masked(b, pin):
    # Oculta los 6 bytes del PIN (y la suma, que lo revelaría) en tramas A5 0A 01
    if len(b) == 10 and b[0] == 0xA5 and b[2] == 0x01:
        return "A5 0A 01 ** ** ** ** ** ** **"
    return b.hex(" ").upper()

async def main():
    pin = os.environ.get("SCOOTER_PIN") or open(PIN_FILE).read().strip()
    assert 1 <= len(pin) <= 6 and pin.isdigit(), "el PIN debe tener de 1 a 6 dígitos"
    pin = pin.ljust(6, "0")  # la app original rellena con ceros a la derecha
    pin_bytes = bytes(int(d) for d in pin)
    cmds = [
        ("PIN", frame(0x01, pin_bytes)),
        ("Estado", bytes.fromhex("A5 04 03 AC")),
        ("Límites velocidad", bytes.fromhex("A5 04 14 BD")),
        ("Errores", bytes.fromhex("A5 04 0E B7")),
    ]
    assert cmds[1][1] == frame(0x03) and cmds[2][1] == frame(0x14) and cmds[3][1] == frame(0x0E)
    dev = await BleakScanner.find_device_by_address(MAC, timeout=20)
    if not dev:
        print("NO ENCONTRADO"); return
    async with BleakClient(dev) as c:
        t0 = time.monotonic()
        def cb(_, data):
            print(f"  +{time.monotonic()-t0:6.3f}s  RX {masked(data, pin)}")
        await c.start_notify(NOTIFY, cb)
        for name, b in cmds:
            print(f"  +{time.monotonic()-t0:6.3f}s  TX {name}: {masked(b, pin)}")
            await c.write_gatt_char(WRITE, b, response=True)
            await asyncio.sleep(0.5)
        await asyncio.sleep(5)
        await c.stop_notify(NOTIFY)
    print("Desconectado")

asyncio.run(main())
