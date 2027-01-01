import unittest
from netra_select import _brand_name, _export_uri, _balance_candidates_by_source, parse_payload, Candidate

SOURCE={"name":"Test community feed","url":"https://raw.githubusercontent.com/example/repo/main/test.yaml"}

class NetraSelectParserTests(unittest.TestCase):
    def test_parses_clash_yaml_and_keeps_transport_fields(self):
        payload="""proxies:
  - name: Germany test
    type: vless
    server: 203.0.113.9
    port: 443
    uuid: 123e4567-e89b-12d3-a456-426614174000
    tls: true
    network: tcp
"""
        nodes=parse_payload(payload,SOURCE)
        self.assertEqual(1,len(nodes))
        self.assertEqual("vless",nodes[0].protocol)
        self.assertEqual("tcp",nodes[0].network)

    def test_large_source_cannot_starve_smaller_sources(self):
        def node(source_name, source_url, index):
            return Candidate(
                name=f"{source_name} {index}",
                protocol="vless",
                host=f"{source_name.lower()}-{index}.example",
                port=443,
                network="tcp",
                feed_format="yaml",
                raw={},
                source_name=source_name,
                source_url=source_url,
                fingerprint=f"{source_name}-{index}",
            )

        candidates = (
            [node("Large", "https://raw.githubusercontent.com/a/b/main/list.yaml", i) for i in range(100)]
            + [node("Small", "https://raw.githubusercontent.com/c/d/main/list.yaml", i) for i in range(10)]
        )
        balanced, per_source_limit = _balance_candidates_by_source(candidates, 12)
        counts = {}
        for item in balanced:
            counts[item.source_name] = counts.get(item.source_name, 0) + 1
        self.assertEqual(6, per_source_limit)
        self.assertEqual(12, len(balanced))
        self.assertEqual({"Large": 6, "Small": 6}, counts)

    def test_parses_vless_uri_and_brands_display_name(self):
        nodes=parse_payload("vless://uuid@example.com:443?security=tls&type=grpc#Frankfurt",SOURCE)
        self.assertEqual(1,len(nodes))
        self.assertEqual("Frankfurt",nodes[0].name)
        self.assertTrue(_brand_name(nodes[0].name).startswith("NETRA"))

    def test_rejects_unknown_protocol(self):
        self.assertEqual([],parse_payload("custom://secret@example.com:443#test",SOURCE))

    def test_udp_protocol_is_not_mislabeled_as_tcp_tested(self):
        node=parse_payload("hysteria2://password@example.com:443?sni=cdn.example#UDP",SOURCE)[0]
        self.assertFalse(node.tcp_testable)

    def test_uri_fragment_is_rebranded_without_changing_endpoint(self):
        node=parse_payload("vless://uuid@example.com:443?security=tls#Original%20Name",SOURCE)[0]
        exported=_export_uri(node)
        self.assertIn("example.com:443",exported)
        self.assertIn("NETRA",exported)
        self.assertTrue(exported.startswith("vless://"))

if __name__=="__main__":
    unittest.main()
