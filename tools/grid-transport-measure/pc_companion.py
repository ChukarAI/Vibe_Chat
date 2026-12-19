#!/usr/bin/env python3
"""PC companion for Vibe Grid transport measurement (BLE vs Wi-Fi).

Wi-Fi (stdlib only):
    python pc_companion.py wifi [--port 20133] [--log wifi.csv]
    Receives framed payloads from the phone's Grid transport test,
    replies OK, logs bytes/ms/Mbps per transfer.

BLE (optional, needs `pip install bless`):
    python pc_companion.py ble [--log ble.csv]
    Advertises the Vibe Grid GATT service so the phone can scan,
    pair, and send test payloads; reassembles frames, replies OK,
    logs bytes/ms/Mbps. Experimental: bless support varies by OS
    (best on Linux/Windows; macOS advertising is limited).

Wire format (Wi-Fi): 8-byte big-endian length, then payload bytes.
Reply: b"OK\n". One transfer per connection (matches BLE on-demand).
BLE frames: [seq:2 BE][total:2 BE][payload], same as GridBle.kt.
"""
import argparse
import csv
import socket
import sys
import time

SERVICE_UUID = "e53e0e50-00c4-455d-a994-17f42ccd13af"
COMMAND_UUID = "14581116-3097-4083-97fd-0ff56dff71aa"
RESULT_UUID = "3ffa5818-9de1-4850-9823-37e841a2f6d1"


def log_row(path, transport, nbytes, ms):
    mbps = (nbytes * 8 / 1e6) / (ms / 1000) if ms > 0 else 0.0
    line = f"{transport},{nbytes},{ms:.1f},{mbps:.3f},ok,"
    print(line, flush=True)
    if path:
        with open(path, "a", newline="") as f:
            csv.writer(f).writerow([transport, nbytes, f"{ms:.1f}", f"{mbps:.3f}", "ok", ""])


def wifi_server(port, log):
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", port))
    srv.listen(5)
    host = socket.gethostbyname(socket.gethostname())
    print(f"Wi-Fi companion on {host}:{port} — enter this IP in the phone Grid transport test.")
    print("transport,bytes,ms,mbps,status,error")
    while True:
        conn, _addr = srv.accept()
        with conn:
            start = time.perf_counter()
            header = b""
            while len(header) < 8:
                chunk = conn.recv(8 - len(header))
                if not chunk:
                    break
                header += chunk
            if len(header) < 8:
                continue
            total = int.from_bytes(header, "big")
            got = 0
            while got < total:
                chunk = conn.recv(min(65536, total - got))
                if not chunk:
                    break
                got += len(chunk)
            conn.sendall(b"OK\n")
            log_row(log, "wifi", got, (time.perf_counter() - start) * 1000)


def ble_server(log):
    try:
        import asyncio
        from bless import (  # type: ignore
            BlessServer,
            BlessGATTCharacteristic,
            GATTCharacteristicProperties,
            GATTAttributePermissions,
        )
    except ImportError:
        sys.exit("BLE mode needs bless:  pip install bless")

    frames = {}
    state = {"total": None, "start": None}

    def on_write(characteristic, value, **_kw):
        if state["start"] is None:
            state["start"] = time.perf_counter()
        seq = int.from_bytes(value[0:2], "big")
        total = int.from_bytes(value[2:4], "big")
        state["total"] = total
        frames[seq] = bytes(value[4:])
        if len(frames) == total:
            nbytes = sum(len(v) for v in frames.values())
            ms = (time.perf_counter() - state["start"]) * 1000
            log_row(log, "ble", nbytes, ms)
            frames.clear()
            state.update(total=None, start=None)
            # Framed OK reply on the result characteristic.
            reply = (0).to_bytes(2, "big") + (1).to_bytes(2, "big") + b"OK"
            result_char.value = bytearray(reply)
            server.update_value(SERVICE_UUID, RESULT_UUID)

    async def run():
        global server, result_char
        server = BlessServer(name="Vibe Grid PC")
        await server.add_new_service(SERVICE_UUID)
        await server.add_new_characteristic(
            SERVICE_UUID, COMMAND_UUID,
            GATTCharacteristicProperties.write,
            None, GATTAttributePermissions.writeable,
        )
        await server.add_new_characteristic(
            SERVICE_UUID, RESULT_UUID,
            GATTCharacteristicProperties.read | GATTCharacteristicProperties.notify,
            None, GATTAttributePermissions.readable,
        )
        result_char = server.get_characteristic(RESULT_UUID)
        server.get_characteristic(COMMAND_UUID).write = on_write
        await server.start()
        print("BLE companion advertising Vibe Grid service. Scan + pair from the phone, then run the transport test.")
        print("transport,bytes,ms,mbps,status,error")
        while True:
            await asyncio.sleep(3600)

    asyncio.run(run())


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("mode", choices=["wifi", "ble"])
    ap.add_argument("--port", type=int, default=20133)
    ap.add_argument("--log", default="")
    args = ap.parse_args()
    if args.mode == "wifi":
        wifi_server(args.port, args.log or None)
    else:
        ble_server(args.log or None)
