import struct
from unittest.mock import Mock
import unittest

from probe_client import Probe, component_text, mc_string, read_component, read_nbt, varint, read_varint


def nbt_string(text):
    data = text.encode()
    return bytes([8]) + struct.pack(">H", len(data)) + data


def nbt_compound(**fields):
    out = bytes([10])
    for name, (tag, payload) in fields.items():
        out += bytes([tag]) + struct.pack(">H", len(name)) + name.encode() + payload
    return out + b"\x00"


class ProbeTest(unittest.TestCase):
    def test_varint_round_trip(self):
        for value in (0, 1, 127, 128, 255, 25565, 2097151, -1):
            self.assertEqual(read_varint(varint(value), 0)[0], value)

    def test_plain_string_component(self):
        text, end = read_component(nbt_string("Server is restarting..."), 0)
        self.assertEqual(text, "Server is restarting...")
        self.assertEqual(end, len(nbt_string("Server is restarting...")))

    def test_compound_with_extra(self):
        inner = bytes([8]) + struct.pack(">H", 6) + b" extra"
        extra = struct.pack(">bi", 8, 1) + struct.pack(">H", 6) + b" extra"
        data = nbt_compound(text=(8, struct.pack(">H", 5) + b"00:23"), extra=(9, extra))
        text, _ = read_component(data, 0)
        self.assertEqual(text, "00:23 extra")
        self.assertEqual(inner[0], 8)

    def test_flatten(self):
        self.assertEqual(component_text(["a", {"text": "b", "extra": ["c"]}]), "abc")
        self.assertEqual(component_text(None), "")

    def test_end_tag(self):
        self.assertEqual(read_nbt(b"\x00", 0), (None, 1))

    def test_named_sound_packet(self):
        probe = Probe.__new__(Probe)
        probe.ids = Mock(return_value={})
        probe.log = Mock()
        probe.on_play("sound", memoryview(varint(0) + mc_string("entity.player.levelup") + b"\x00"))
        probe.log.assert_called_once_with("sound", sound="entity.player.levelup")

    def test_keepalive_is_echoed_without_changing_key(self):
        probe = Probe.__new__(Probe)
        probe.state = "play"
        probe.send = Mock()
        probe.log = Mock()
        body = struct.pack(">q", -2_147_483_648)
        probe.echo_keepalive(0x1C, memoryview(body))
        probe.send.assert_called_once_with(0x1C, body)
        event, = probe.log.call_args.args
        fields = probe.log.call_args.kwargs
        self.assertEqual(event, "keepalive")
        self.assertEqual(fields["key"], -2_147_483_648)
        self.assertGreaterEqual(fields["replied_ns"], fields["received_ns"])

    def test_debug_pong_reports_client_observed_rtt(self):
        probe = Probe.__new__(Probe)
        probe.ids = Mock(return_value={})
        probe.log = Mock()
        with unittest.mock.patch("probe_client.time.monotonic_ns", return_value=1_500_000_000):
            probe.on_play("pong_response", memoryview(struct.pack(">q", 1_000_000_000)))
        probe.log.assert_called_once_with("pong_response", key=1_000_000_000, rtt_ms=500.0)


if __name__ == "__main__":
    unittest.main()
