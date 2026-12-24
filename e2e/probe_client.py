#!/usr/bin/env python3
"""Headless Minecraft 26.3 (protocol 777) client for the RestartLounge end-to-end test.

Logs in to a proxy in offline mode, follows configuration/play (including the proxy moving it between servers with a new
configuration phase), answers keep-alives, and writes every title, subtitle, action bar, boss bar, chat line, disconnect and
state change it receives as one JSON line (with seconds since start). Standard library only. Packet ids come from
protocol-777.json (a packet table for protocol 777).

    probe_client.py --host 127.0.0.1 --port 25577 --name Probe --log probe.jsonl [--seconds 300]
"""
import argparse
import json
import os
import socket
import struct
import sys
import time
import uuid
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
PROTOCOL = 777
BOSS_COLORS = ["pink", "blue", "red", "green", "yellow", "purple", "white"]
BOSS_DIVISIONS = ["none", "notched_6", "notched_10", "notched_12", "notched_20"]


def varint(value):
    value &= 0xFFFFFFFF
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        out.append(byte | 0x80 if value else byte)
        if not value:
            return bytes(out)


def read_varint(buf, i):
    result = shift = 0
    while True:
        byte = buf[i]
        i += 1
        result |= (byte & 0x7F) << shift
        shift += 7
        if not byte & 0x80:
            break
    if result >= 1 << 31:
        result -= 1 << 32
    return result, i


def mc_string(text):
    data = text.encode()
    return varint(len(data)) + data


def read_string(buf, i):
    n, i = read_varint(buf, i)
    return bytes(buf[i:i + n]).decode("utf-8", "replace"), i + n


# --- network NBT (1.20.2+: the root tag has no name) ---------------------------------------------------------------
def nbt_payload(buf, i, tag):
    if tag == 1:
        return buf[i], i + 1
    if tag == 2:
        return struct.unpack_from(">h", buf, i)[0], i + 2
    if tag == 3:
        return struct.unpack_from(">i", buf, i)[0], i + 4
    if tag == 4:
        return struct.unpack_from(">q", buf, i)[0], i + 8
    if tag == 5:
        return struct.unpack_from(">f", buf, i)[0], i + 4
    if tag == 6:
        return struct.unpack_from(">d", buf, i)[0], i + 8
    if tag == 7:
        n = struct.unpack_from(">i", buf, i)[0]
        return bytes(buf[i + 4:i + 4 + n]), i + 4 + n
    if tag == 8:
        n = struct.unpack_from(">H", buf, i)[0]
        return bytes(buf[i + 2:i + 2 + n]).decode("utf-8", "replace"), i + 2 + n
    if tag == 9:
        inner = buf[i]
        n = struct.unpack_from(">i", buf, i + 1)[0]
        i += 5
        items = []
        for _ in range(n):
            value, i = nbt_payload(buf, i, inner)
            items.append(value)
        return items, i
    if tag == 10:
        out = {}
        while buf[i] != 0:
            inner = buf[i]
            n = struct.unpack_from(">H", buf, i + 1)[0]
            name = bytes(buf[i + 3:i + 3 + n]).decode("utf-8", "replace")
            out[name], i = nbt_payload(buf, i + 3 + n, inner)
        return out, i + 1
    if tag == 11:
        n = struct.unpack_from(">i", buf, i)[0]
        return list(struct.unpack_from(">%di" % n, buf, i + 4)), i + 4 + 4 * n
    if tag == 12:
        n = struct.unpack_from(">i", buf, i)[0]
        return list(struct.unpack_from(">%dq" % n, buf, i + 4)), i + 4 + 8 * n
    raise ValueError("unknown NBT tag %d" % tag)


def read_nbt(buf, i):
    tag = buf[i]
    if tag == 0:
        return None, i + 1
    return nbt_payload(buf, i + 1, tag)


def component_text(value):
    """Flattens a text component (string, list or compound with text/translate/extra) to plain text."""
    if value is None:
        return ""
    if isinstance(value, str):
        return value
    if isinstance(value, list):
        return "".join(component_text(v) for v in value)
    if isinstance(value, dict):
        text = value.get("text")
        if text is None:
            text = value.get("fallback") or value.get("translate", "")
        return str(text) + "".join(component_text(e) for e in value.get("extra", []))
    return str(value)


def read_component(buf, i):
    value, i = read_nbt(buf, i)
    return component_text(value), i


class Probe:
    def __init__(self, host, port, name, log_path, table, ping_interval=0, address=None):
        self.host, self.port, self.name = host, port, name
        self.address = address or host
        self.t0 = time.monotonic()
        self.log_file = open(log_path, "a", buffering=1, encoding="utf-8")
        self.table = table
        self.state = "login"
        self.compression = -1
        self.sock = None
        self.buf = b""
        self.last = {}
        self.chunks = 0
        self.pose = [0.0, 0.0, 0.0, 0.0, 0.0]  # x, y, z, yaw, pitch after the last teleport
        self.uuid = uuid.uuid3(uuid.NAMESPACE_OID, "OfflinePlayer:" + name)
        self.ping_interval = ping_interval
        self.next_ping = time.monotonic()

    def log(self, event, **fields):
        row = {"t": round(time.monotonic() - self.t0, 2), "wall": round(time.time(), 2), "event": event, **fields}
        self.log_file.write(json.dumps(row, ensure_ascii=False) + "\n")
        print(json.dumps(row, ensure_ascii=False), flush=True)

    def ids(self, state, direction):
        return self.table[state][direction]

    # --- framing ----------------------------------------------------------------------------------------------
    def send(self, pid, body=b""):
        data = varint(pid) + body
        if self.compression >= 0:
            data = (varint(0) + data) if len(data) < self.compression else (varint(len(data)) + zlib.compress(data))
        self.sock.sendall(varint(len(data)) + data)

    def recv_exact(self, n):
        while len(self.buf) < n:
            self.send_ping_if_due()
            try:
                chunk = self.sock.recv(65536)
            except socket.timeout:
                if self.ping_interval:
                    continue
                raise
            if not chunk:
                raise ConnectionError("closed")
            self.buf += chunk
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def read_packet(self):
        length = shift = 0
        while True:
            byte = self.recv_exact(1)[0]
            length |= (byte & 0x7F) << shift
            shift += 7
            if not byte & 0x80:
                break
        data = self.recv_exact(length)
        if self.compression >= 0:
            size, i = read_varint(data, 0)
            data = zlib.decompress(data[i:]) if size else data[i:]
        pid, i = read_varint(data, 0)
        return pid, memoryview(data)[i:]

    def send_ping_if_due(self):
        if not self.ping_interval or self.state != "play" or time.monotonic() < self.next_ping:
            return
        key = time.monotonic_ns()
        self.next_ping = time.monotonic() + self.ping_interval
        self.send(self.ids("play", "serverbound")["ping_request"], struct.pack(">q", key))
        self.log("ping_request", key=key)

    # --- session ----------------------------------------------------------------------------------------------
    def connect(self):
        self.sock = socket.create_connection((self.host, self.port), timeout=60)
        self.sock.settimeout(min(.1, self.ping_interval) if self.ping_interval else 120)
        self.send(0x00, varint(PROTOCOL) + mc_string(self.address) + struct.pack(">H", self.port) + varint(2))
        self.send(0x00, mc_string(self.name) + self.uuid.bytes)
        self.log("connect", host=self.host, port=self.port, name=self.name)

    def run(self, seconds):
        deadline = time.monotonic() + seconds
        cb_conf = {v: k for k, v in self.ids("configuration", "clientbound").items()}
        cb_play = {v: k for k, v in self.ids("play", "clientbound").items()}
        while time.monotonic() < deadline:
            pid, body = self.read_packet()
            if self.state == "login":
                self.on_login(pid, body)
            elif self.state == "configuration":
                self.on_config(cb_conf.get(pid), body)
            else:
                self.on_play(cb_play.get(pid), body)

    def on_login(self, pid, body):
        if pid == 0:
            self.log("disconnect", state="login", reason=body.tobytes().decode("utf-8", "replace"))
            raise SystemExit(3)
        if pid == 1:
            raise SystemExit("server asked for encryption: the proxy must run with online-mode = false")
        if pid == 3:
            self.compression, _ = read_varint(body, 0)
        elif pid == 2:
            self.send(3)  # login acknowledged
            self.state = "configuration"
            self.log("login_success")
            self.send(self.ids("configuration", "serverbound")["client_information"],
                      mc_string("en_us") + bytes([8]) + varint(0) + b"\x01" + b"\x7f" + varint(1) + b"\x00" + b"\x00" + varint(0))
            self.send(self.ids("configuration", "serverbound")["custom_payload"], mc_string("minecraft:brand") + mc_string("probe"))

    def on_config(self, name, body):
        sb = self.ids("configuration", "serverbound")
        if name == "keep_alive":
            self.echo_keepalive(sb["keep_alive"], body)
        elif name == "ping":
            self.send(sb["pong"], body[:4].tobytes())
        elif name == "finish_configuration":
            self.send(sb["finish_configuration"])
            self.state = "play"
            self.log("configuration_finished")
        elif name == "select_known_packs":
            self.send(sb["select_known_packs"], varint(0))
        elif name == "cookie_request":
            self.send(sb["cookie_response"], mc_string(read_string(body, 0)[0]) + b"\x00")
        elif name == "resource_pack_push":
            self.send(sb["resource_pack"], bytes(body[:16]) + varint(1))
        elif name == "code_of_conduct":
            self.send(sb["accept_code_of_conduct"])
        elif name == "disconnect":
            self.log("disconnect", state="configuration", reason=read_component(body, 0)[0])
            raise SystemExit(3)

    def on_play(self, name, body):
        sb = self.ids("play", "serverbound")
        if name == "keep_alive":
            self.echo_keepalive(sb["keep_alive"], body)
        elif name == "ping":
            self.send(sb["pong"], body[:4].tobytes())
        elif name == "pong_response":
            key = struct.unpack_from(">q", body, 0)[0]
            self.log("pong_response", key=key, rtt_ms=(time.monotonic_ns() - key) / 1_000_000.0)
        elif name == "start_configuration":
            self.send(sb["configuration_acknowledged"])
            self.state = "configuration"
            self.log("start_configuration")
        elif name == "login":
            self.log("join_game")
        elif name == "respawn":
            self.log("respawn")
        elif name == "player_position":
            teleport, i = read_varint(body, 0)
            values = struct.unpack_from(">ddd", body, i)
            rotation = struct.unpack_from(">ff", body, i + 48)  # after the position and the delta
            relatives = struct.unpack_from(">i", body, i + 56)[0]
            # Relative bits X, Y, Z, Y_ROT, X_ROT (0 to 4) add to the current pose, as the real client does.
            self.pose = [(self.pose[k] if relatives >> k & 1 else 0.0) + v for k, v in enumerate(values + rotation)]
            # 26.3 echoes the resulting position and rotation with the teleport id.
            self.send(sb["accept_teleportation"], varint(teleport) + struct.pack(">dddff", *self.pose))
            self.log("position", teleport=teleport, relatives=relatives)
        elif name == "chunk_batch_finished":
            self.send(sb["chunk_batch_received"], struct.pack(">f", 25.0))
            self.send(sb["player_loaded"])
        elif name == "level_chunk_with_light":
            self.chunks += 1
        elif name == "disconnect":
            self.log("disconnect", state="play", reason=read_component(body, 0)[0])
            raise SystemExit(3)
        elif name in ("set_title_text", "set_subtitle_text", "set_action_bar_text"):
            text, _ = read_component(body, 0)
            kind = {"set_title_text": "title", "set_subtitle_text": "subtitle", "set_action_bar_text": "actionbar"}[name]
            if text != self.last.get(kind):
                self.last[kind] = text
                self.log(kind, text=text)
        elif name == "clear_titles":
            self.log("clear_titles", reset=bool(body[0]))
            self.last.pop("title", None)
            self.last.pop("subtitle", None)
        elif name == "set_titles_animation":
            self.log("titles_animation", fade_in=struct.unpack_from(">i", body, 0)[0], stay=struct.unpack_from(">i", body, 4)[0],
                     fade_out=struct.unpack_from(">i", body, 8)[0])
        elif name == "system_chat":
            text, i = read_component(body, 0)
            self.log("chat", text=text, overlay=bool(body[i]))
        elif name == "boss_event":
            self.on_boss(body)
        elif name == "sound":
            sound_id, i = read_varint(body, 0)
            sound = read_string(body, i)[0] if sound_id == 0 else str(sound_id - 1)
            self.log("sound", sound=sound)

    def echo_keepalive(self, packet_id, body):
        received = time.monotonic_ns()
        key = struct.unpack_from(">q", body, 0)[0]
        self.send(packet_id, body[:8].tobytes())
        self.log("keepalive", state=self.state, key=key, received_ns=received,
                 replied_ns=time.monotonic_ns())

    def on_boss(self, body):
        bar = str(uuid.UUID(bytes=bytes(body[:16])))[:8]
        action, i = read_varint(body, 16)
        if action == 0:
            text, i = read_component(body, i)
            health = struct.unpack_from(">f", body, i)[0]
            color, i = read_varint(body, i + 4)
            division, i = read_varint(body, i)
            self.log("bossbar_add", bar=bar, text=text, progress=round(health, 3), color=BOSS_COLORS[color], overlay=BOSS_DIVISIONS[division])
            self.last["boss:" + bar] = (text, round(health, 3))
        elif action == 1:
            self.log("bossbar_remove", bar=bar)
        elif action == 2:
            health = round(struct.unpack_from(">f", body, i)[0], 3)
            self.log("bossbar_progress", bar=bar, progress=health)
        elif action == 3:
            text, _ = read_component(body, i)
            self.log("bossbar_title", bar=bar, text=text)
        elif action == 4:
            color, i = read_varint(body, i)
            self.log("bossbar_style", bar=bar, color=BOSS_COLORS[color])


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=25577)
    parser.add_argument("--name", default="Probe")
    parser.add_argument("--log", default="probe.jsonl")
    parser.add_argument("--seconds", type=float, default=300)
    parser.add_argument("--ping-interval", type=float, default=0, help="seconds between normal client-initiated debug-chart ping requests (0 disables)")
    parser.add_argument("--address", help="host name to send in the handshake, for Velocity's forced hosts (default: --host)")
    args = parser.parse_args()
    with open(os.path.join(HERE, "protocol-777.json"), encoding="utf-8") as handle:
        table = json.load(handle)
    probe = Probe(args.host, args.port, args.name, args.log, table, args.ping_interval, args.address)
    probe.connect()
    try:
        probe.run(args.seconds)
    except (ConnectionError, TimeoutError, socket.timeout) as error:
        probe.log("connection_lost", error=str(error))
        return 2
    probe.log("done", chunks=probe.chunks)
    return 0


if __name__ == "__main__":
    sys.exit(main())
