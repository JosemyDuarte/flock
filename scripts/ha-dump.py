#!/usr/bin/env python3
"""Dump the raw Home Assistant state of every entity in one area, over the WebSocket API.

Usage: ha-dump.py <base-url> <area name> [out.json]
The token is read from ~/.config/flock/ha-token and never printed. Needs `pip install websockets`.
"""
import asyncio
import json
import pathlib
import ssl
import sys

import websockets


async def call(ws, msg_id, payload):
    await ws.send(json.dumps({"id": msg_id, **payload}))
    while True:
        reply = json.loads(await ws.recv())
        if reply.get("id") == msg_id:
            if not reply.get("success", True):
                raise RuntimeError(reply)
            return reply["result"]


async def main(base, area_name, out):
    token = pathlib.Path("~/.config/flock/ha-token").expanduser().read_text().strip()
    url = base.rstrip("/").replace("https://", "wss://").replace("http://", "ws://") + "/api/websocket"
    async with websockets.connect(url, ssl=ssl.create_default_context() if url.startswith("wss") else None, max_size=None) as ws:
        hello = json.loads(await ws.recv())
        await ws.send(json.dumps({"type": "auth", "access_token": token}))
        auth = json.loads(await ws.recv())
        if auth["type"] != "auth_ok":
            raise SystemExit(f"auth failed: {auth['type']}")
        areas = await call(ws, 1, {"type": "config/area_registry/list"})
        devices = await call(ws, 2, {"type": "config/device_registry/list"})
        entities = await call(ws, 3, {"type": "config/entity_registry/list"})
        states = await call(ws, 4, {"type": "get_states"})

    matches = [a for a in areas if a["name"].lower() == area_name.lower()]
    if not matches:
        raise SystemExit(f"no area {area_name!r}; areas: {sorted(a['name'] for a in areas)}")
    area_id = matches[0]["area_id"]
    device_area = {d["id"]: d["area_id"] for d in devices}
    device_info = {d["id"]: {k: d.get(k) for k in ("manufacturer", "model", "model_id", "name", "sw_version", "hw_version")} for d in devices}
    in_area = {
        e["entity_id"]: e
        for e in entities
        if (e.get("area_id") or device_area.get(e.get("device_id"))) == area_id
    }
    dump = {
        "ha_version": hello.get("ha_version"),
        "area": matches[0],
        "entities": [
            {
                "state": s,
                "registry": {k: in_area[s["entity_id"]].get(k) for k in ("platform", "device_id", "disabled_by", "entity_category", "original_device_class")},
                "device": device_info.get(in_area[s["entity_id"]].get("device_id")),
            }
            for s in states
            if s["entity_id"] in in_area
        ],
    }
    text = json.dumps(dump, indent=2, sort_keys=True)
    if out:
        pathlib.Path(out).write_text(text)
    print(text)


if __name__ == "__main__":
    asyncio.run(main(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else None))
