"""Bluetooth device listing + RFCOMM channel lookup for the BIP Imaging Responder (UUID 0x111B)."""
import asyncio
from winrt.windows.devices.enumeration import DeviceInformation
from winrt.windows.devices.bluetooth import BluetoothDevice, BluetoothCacheMode
from winrt.windows.devices.bluetooth.rfcomm import RfcommServiceId
from winrt.windows.storage.streams import DataReader

def _run(coro): return asyncio.run(coro)

def _addr(dev_id):  # "Bluetooth#Bluetoothe8:..-08:00:46:34:0f:b3" -> "08:00:46:34:0F:B3"
    return dev_id.rsplit('-', 1)[-1].upper()

async def _list(paired):
    sel = BluetoothDevice.get_device_selector_from_pairing_state(paired)
    out = []
    for d in await DeviceInformation.find_all_async_aqs_filter(sel):
        out.append({"name": d.name or "(unnamed)", "addr": _addr(d.id), "id": d.id, "paired": paired})
    return out

def list_devices(include_unpaired=False):
    devs = _run(_list(True))
    if include_unpaired:
        seen = {d["addr"] for d in devs}
        devs += [d for d in _run(_list(False)) if d["addr"] not in seen]
    devs.sort(key=lambda d: (0 if any(k in d["name"].upper() for k in ("SONY", "DCR", "HDR", "CAM")) else 1, d["name"].lower()))
    return devs

def _channel_from_sdp(raw):
    # Protocol descriptor list contains: UUID16 0x0003 (RFCOMM) followed by uint8 channel
    i = raw.find(bytes([0x19, 0x00, 0x03, 0x08]))
    return raw[i + 4] if i >= 0 and i + 4 < len(raw) else None

async def _find(dev_id):
    dev = await BluetoothDevice.from_id_async(dev_id)
    if dev is None: raise RuntimeError("device not found")
    res = await dev.get_rfcomm_services_for_id_with_cache_mode_async(RfcommServiceId.from_short_id(0x111B), BluetoothCacheMode.UNCACHED)
    svcs = list(res.services)
    if not svcs: return None
    attrs = await svcs[0].get_sdp_raw_attributes_with_cache_mode_async(BluetoothCacheMode.UNCACHED)
    buf = attrs.get(0x0004)
    if buf is None: return None
    b = bytearray(buf.length); DataReader.from_buffer(buf).read_bytes(b)
    return _channel_from_sdp(bytes(b))

def find_imaging_channel(dev_id):
    """RFCOMM channel of the camera's imaging service, or None if the device doesn't offer one."""
    return _run(_find(dev_id))

if __name__ == "__main__":
    for d in list_devices(): print(d["name"], d["addr"])
    cam = [d for d in list_devices() if "DCR" in d["name"]]
    if cam: print("channel:", find_imaging_channel(cam[0]["id"]))
