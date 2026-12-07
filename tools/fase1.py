import asyncio, time
from bleak import BleakClient, BleakScanner

MAC = "25:09:12:00:01:E7"
NOTIFY = "0000ffe4-0000-1000-8000-00805f9b34fb"

async def main():
    dev = await BleakScanner.find_device_by_address(MAC, timeout=20)
    if not dev:
        print("NO ENCONTRADO: el scooter no aparece en el escaneo")
        return
    print(f"Encontrado: {dev.name} {dev.address}")
    async with BleakClient(dev) as c:
        print("== GATT ==")
        for s in c.services:
            print(f"Servicio {s.uuid} (handle {s.handle}) {s.description}")
            for ch in s.characteristics:
                print(f"  Caract {ch.uuid} (handle {ch.handle}) props={','.join(ch.properties)}")
                for d in ch.descriptors:
                    print(f"    Descriptor {d.uuid} (handle {d.handle})")
        print("== Notificaciones ffe4 (10 s) ==")
        t0 = time.monotonic()
        def cb(_, data):
            print(f"  +{time.monotonic()-t0:6.3f}s  {data.hex(' ').upper()}")
        await c.start_notify(NOTIFY, cb)
        await asyncio.sleep(10)
        await c.stop_notify(NOTIFY)
    print("Desconectado")

asyncio.run(main())
