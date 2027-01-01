#!/usr/bin/env python3
"""Build bounded NETRA Select feeds from fixed third-party public sources.

This is a preliminary TCP reachability filter, not a proxy login, tunnel throughput,
privacy, exit-IP reputation, or per-user ISP quality test.
"""
from __future__ import annotations
import argparse, base64, concurrent.futures, hashlib, ipaddress, json, socket, time
import urllib.error, urllib.parse, urllib.request
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from statistics import mean
from typing import Any
import yaml

ROOT = Path(__file__).resolve().parent
ALLOWED_SOURCE_HOST = "raw.githubusercontent.com"
MAX_SOURCE_BYTES = 5 * 1024 * 1024
MAX_TOTAL_CANDIDATES = 5000
INITIAL_SCAN_LIMIT = 240
CONFIRM_LIMIT = 60
MAX_PER_FORMAT = 30
UNVERIFIED_UDP_RESERVE = 3
SUPPORTED_PROTOCOLS = {"ss","shadowsocks","vmess","vless","trojan","hysteria2","hy2","tuic","wireguard"}
UDP_PROTOCOLS = {"hysteria2","hy2","tuic","wireguard"}

@dataclass(frozen=True)
class Candidate:
    name: str
    protocol: str
    host: str
    port: int
    network: str
    feed_format: str
    raw: Any
    source_name: str
    source_url: str
    fingerprint: str

    @property
    def tcp_testable(self) -> bool:
        network = self.network.lower()
        return self.protocol.lower() not in UDP_PROTOCOLS and "udp" not in network and "quic" not in network

def _decode_b64(text: str) -> str | None:
    compact = "".join(text.strip().split())
    if not compact:
        return None
    padded = compact + ("=" * ((4 - len(compact) % 4) % 4))
    for decoder in (base64.urlsafe_b64decode, base64.b64decode):
        try:
            result = decoder(padded.encode("ascii")).decode("utf-8", errors="strict").strip()
            if result:
                return result
        except Exception:
            pass
    return None

def _fingerprint(protocol: str, host: str, port: int, credential: str) -> str:
    raw = f"{protocol.lower()}|{host.lower()}|{port}|{credential}".encode()
    return hashlib.sha256(raw).hexdigest()

def _clean_name(value: Any, fallback: str) -> str:
    text = str(value or fallback).replace("\r", " ").replace("\n", " ").strip()
    return " ".join(text.split())[:100] or fallback

def _brand_name(name: str) -> str:
    clean = _clean_name(name, "Selected node")
    return clean[:96] if clean.lower().startswith("netra") else f"NETRA • {clean}"[:96]

def _yaml_candidates(payload: str, source: dict[str, str]) -> list[Candidate]:
    try:
        document = yaml.safe_load(payload)
    except yaml.YAMLError:
        return []
    if not isinstance(document, dict):
        return []
    nodes = document.get("proxies")
    if not isinstance(nodes, list):
        nodes = document.get("outbounds")
    if not isinstance(nodes, list):
        return []
    result = []
    for index, node in enumerate(nodes):
        if not isinstance(node, dict):
            continue
        protocol = str(node.get("type") or node.get("protocol") or "").lower()
        if protocol not in SUPPORTED_PROTOCOLS:
            continue
        host = str(node.get("server") or node.get("address") or "").strip()
        try:
            port = int(node.get("port") or node.get("server_port") or 0)
        except (TypeError, ValueError):
            continue
        if not host or port < 1 or port > 65535 or len(host) > 253 or any(c.isspace() for c in host):
            continue
        name = _clean_name(node.get("name"), f"{protocol.upper()} node {index + 1}")
        network = str(node.get("network") or node.get("transport") or ("udp" if protocol in UDP_PROTOCOLS else "tcp"))
        credential = "|".join(str(node.get(k, "")) for k in ("uuid","password","psk","private-key","public-key","cipher","token"))
        result.append(Candidate(name, protocol, host, port, network, "yaml", dict(node),
                                source["name"], source["url"], _fingerprint(protocol, host, port, credential)))
    return result

def _uri_candidate(line: str, source: dict[str, str]) -> Candidate | None:
    line = line.strip()
    if not line or line.startswith("#") or line.startswith("//"):
        return None
    try:
        parsed = urllib.parse.urlsplit(line)
        scheme = parsed.scheme.lower()
        protocol = "hysteria2" if scheme == "hy2" else ("shadowsocks" if scheme == "ss" else scheme)
        if protocol not in SUPPORTED_PROTOCOLS:
            return None
        if scheme == "vmess":
            encoded = line.split("://",1)[1].split("#",1)[0]
            decoded = _decode_b64(encoded)
            if not decoded:
                return None
            obj = json.loads(decoded)
            host = str(obj.get("add") or obj.get("address") or "").strip()
            port = int(obj.get("port") or 0)
            name = _clean_name(obj.get("ps") or obj.get("remarks"), "VMess node")
            network = str(obj.get("net") or "tcp")
            credential = str(obj.get("id") or "")
        else:
            host = parsed.hostname or ""
            port = parsed.port or 443
            name = urllib.parse.unquote(parsed.fragment) or f"{protocol.upper()} node"
            network = urllib.parse.parse_qs(parsed.query).get("type", ["tcp"])[0]
            credential = parsed.username or ""
            if parsed.password:
                credential += ":" + parsed.password
        if not host or int(port) < 1 or int(port) > 65535 or len(host) > 253 or any(c.isspace() for c in host):
            return None
        return Candidate(_clean_name(name, protocol.upper()+" node"), protocol, host, int(port), network,
                         "uri", line, source["name"], source["url"],
                         _fingerprint(protocol, host, int(port), credential))
    except (ValueError, TypeError, json.JSONDecodeError):
        return None

def parse_payload(payload: str, source: dict[str, str]) -> list[Candidate]:
    parsed = _yaml_candidates(payload, source)
    if parsed:
        return parsed
    text = payload.strip()
    if "://" not in text:
        decoded = _decode_b64(text)
        if decoded and "://" in decoded:
            text = decoded
    return [candidate for line in text.splitlines()
            if (candidate := _uri_candidate(line, source)) is not None]

class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

def _fetch_source(source: dict[str, str]):
    url = source["url"]
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or parsed.hostname != ALLOWED_SOURCE_HOST:
        return source, None, "Source is outside HTTPS raw.githubusercontent.com allowlist"
    try:
        answers = socket.getaddrinfo(parsed.hostname, 443, type=socket.SOCK_STREAM)
        if not answers or any(not ipaddress.ip_address(a[4][0].split("%")[0]).is_global for a in answers):
            return source, None, "Source DNS returned no public address"
        request = urllib.request.Request(url, headers={
            "User-Agent": "NETRA-Select/1.0", "Accept": "text/plain, application/yaml, */*"})
        with urllib.request.build_opener(_NoRedirect()).open(request, timeout=18) as response:
            final = urllib.parse.urlsplit(response.geturl())
            if final.scheme != "https" or final.hostname != ALLOWED_SOURCE_HOST:
                return source, None, "Redirect outside allowed host rejected"
            data = response.read(MAX_SOURCE_BYTES + 1)
            if len(data) > MAX_SOURCE_BYTES:
                return source, None, "Feed exceeds 5 MiB safety limit"
            return source, data.decode("utf-8-sig", errors="replace"), None
    except urllib.error.HTTPError as exc:
        return source, None, f"HTTP {exc.code}; redirects are not followed"
    except Exception as exc:
        return source, None, f"Fetch failed: {type(exc).__name__}"

def _sample_evenly(items: list[Candidate], limit: int) -> list[Candidate]:
    if limit <= 0 or not items:
        return []
    if len(items) <= limit:
        return items
    step = len(items) / float(limit)
    return [items[min(len(items)-1, int((i+0.5)*step))] for i in range(limit)]

def _balance_candidates_by_source(items: list[Candidate], limit: int) -> tuple[list[Candidate], int]:
    """Give each upstream source a fair quota before applying the global candidate cap."""
    if limit <= 0 or not items:
        return [], 0
    buckets: dict[str, list[Candidate]] = {}
    for candidate in items:
        buckets.setdefault(candidate.source_url, []).append(candidate)
    if not buckets:
        return [], 0
    per_source_limit = max(1, (limit + len(buckets) - 1) // len(buckets))
    balanced: list[Candidate] = []
    for bucket in buckets.values():
        balanced.extend(_sample_evenly(bucket, per_source_limit))
    return balanced[:limit], per_source_limit

def _probe_tcp(candidate: Candidate, timeout: float = 1.5):
    dns_start = time.perf_counter()
    try:
        answers = socket.getaddrinfo(candidate.host, candidate.port, type=socket.SOCK_STREAM)
    except Exception:
        return {"success": False}
    dns_ms = (time.perf_counter() - dns_start) * 1000.0
    seen = set()
    for family, socktype, proto, _canon, sockaddr in answers:
        ip_text = sockaddr[0].split("%")[0]
        try:
            if not ipaddress.ip_address(ip_text).is_global:
                continue
        except ValueError:
            continue
        if (family, ip_text) in seen:
            continue
        seen.add((family, ip_text))
        sock = socket.socket(family, socktype, proto)
        try:
            sock.settimeout(timeout)
            start = time.perf_counter()
            sock.connect(sockaddr)
            return {"success": True, "rtt_ms": (time.perf_counter()-start)*1000.0, "dns_ms": dns_ms}
        except OSError:
            pass
        finally:
            sock.close()
    return {"success": False}

def _quality_score(samples):
    good = [s for s in samples if s.get("success") and "rtt_ms" in s]
    if len(good) < 2:
        return None
    rtts = [float(s["rtt_ms"]) for s in good]
    dns = [float(s.get("dns_ms",1000.0)) for s in good]
    jitter = mean([abs(a-b) for a,b in zip(rtts,rtts[1:])]) if len(rtts)>1 else 500.0
    success = len(good)/max(1,len(samples))*100.0
    score = (0.40*max(0.0,100.0-mean(rtts)/20.0)
             +0.30*success
             +0.20*max(0.0,100.0-jitter/10.0)
             +0.10*max(0.0,100.0-mean(dns)/20.0))
    return {"score":round(score,2),"rtt_ms":round(mean(rtts),1),"jitter_ms":round(jitter,1),
            "success_rate":round(success,1),"dns_ms":round(mean(dns),1)}

def _probe_many(candidates, timeout, workers):
    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1,workers)) as pool:
        futures = {pool.submit(_probe_tcp,c,timeout):c for c in candidates}
        result = []
        for future in concurrent.futures.as_completed(futures):
            candidate = futures[future]
            try:
                result.append((candidate,future.result()))
            except Exception:
                result.append((candidate,{"success":False}))
        return result

def _export_uri(candidate: Candidate) -> str:
    parsed = urllib.parse.urlsplit(str(candidate.raw))
    fragment = urllib.parse.quote(_brand_name(candidate.name), safe="-._~")
    return urllib.parse.urlunsplit(parsed._replace(fragment=fragment))

def _render_yaml(candidates: list[Candidate]) -> str:
    nodes = []
    for candidate in candidates:
        item = dict(candidate.raw)
        item["name"] = _brand_name(candidate.name)
        nodes.append(item)
    return yaml.safe_dump({"proxies":nodes}, allow_unicode=True, sort_keys=False,
                          default_flow_style=False, width=120)

def build_selection(candidates: list[Candidate]):
    # A single oversized feed must not consume the global cap and starve later sources.
    balanced_candidates, per_source_limit = _balance_candidates_by_source(candidates, MAX_TOTAL_CANDIDATES)
    deduped, seen = [], set()
    for candidate in balanced_candidates:
        if candidate.fingerprint not in seen:
            seen.add(candidate.fingerprint)
            deduped.append(candidate)
    tcp = [c for c in deduped if c.tcp_testable]
    udp = [c for c in deduped if not c.tcp_testable]

    first_pass = _probe_many(_sample_evenly(tcp, INITIAL_SCAN_LIMIT), timeout=1.5, workers=64)
    reachable = [(c,m) for c,m in first_pass if m.get("success") and "rtt_ms" in m]
    reachable.sort(key=lambda pair:(float(pair[1]["rtt_ms"]),float(pair[1].get("dns_ms",1000))))
    confirmation = [c for c,_ in reachable[:CONFIRM_LIMIT]]

    def confirm(candidate):
        return candidate, _quality_score([_probe_tcp(candidate,1.7) for _ in range(3)])
    confirmed = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=48) as pool:
        for candidate, metrics in pool.map(confirm, confirmation):
            if metrics:
                confirmed.append((candidate,metrics))
    confirmed.sort(key=lambda pair:pair[1]["score"], reverse=True)

    selected = {"yaml":[],"uri":[]}
    for feed_format in ("yaml","uri"):
        ranked = [(c,m) for c,m in confirmed if c.feed_format == feed_format]
        top = ranked[:max(0,MAX_PER_FORMAT-UNVERIFIED_UDP_RESERVE)]
        selected[feed_format].extend(c for c,_ in top)
        reserves = [c for c in udp if c.feed_format == feed_format]
        selected[feed_format].extend(_sample_evenly(reserves,
            min(UNVERIFIED_UDP_RESERVE, MAX_PER_FORMAT-len(selected[feed_format]))))

    total = sum(len(v) for v in selected.values())
    if total < 3 or len(confirmed) < 3:
        raise RuntimeError(f"Only {total} configs passed ({len(confirmed)} TCP confirmations). Existing published feed was not replaced.")
    selected_by_source: dict[str, int] = {}
    for group in selected.values():
        for candidate in group:
            selected_by_source[candidate.source_name] = selected_by_source.get(candidate.source_name, 0) + 1

    summary = {
        "brand":"NETRA Select",
        "generated_at":datetime.now(timezone.utc).isoformat(timespec="seconds").replace("+00:00","Z"),
        "candidate_count_before_sampling":len(candidates),
        "candidate_count":len(deduped),
        "per_source_candidate_limit":per_source_limit,
        "tcp_candidates_sampled":min(len(tcp),INITIAL_SCAN_LIMIT),
        "tcp_reachable_first_pass":len(reachable),
        "tcp_confirmed":len(confirmed),
        "selected_yaml":len(selected["yaml"]),
        "selected_uri":len(selected["uri"]),
        "selected_total":total,
        "udp_quic_unverified":sum(1 for v in selected.values() for c in v if not c.tcp_testable),
        "selected_by_source":selected_by_source,
        "score_location":"GitHub Actions runner; preliminary filter only",
        "sources_used":[],
        "sources_failed":[],
        "quality_note":"TCP reachability and short-term RTT/jitter/loss samples only. Not proxy authentication, VPN throughput, privacy, exit-IP reputation, or a guarantee for every user's ISP route."
    }
    return selected, summary

def run(output_dir: Path):
    sources = json.loads((ROOT/"sources.json").read_text(encoding="utf-8"))
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        fetched = list(pool.map(_fetch_source,sources))
    candidates, used, failed = [], [], []
    for source, body, error in fetched:
        if error or body is None:
            failed.append({"name":source["name"],"reason":error or "Empty response"})
            continue
        parsed = parse_payload(body,source)
        if not parsed:
            failed.append({"name":source["name"],"reason":"No supported proxy entries"})
            continue
        candidates.extend(parsed)
        used.append({"name":source["name"],"url":source["url"],"parsed":len(parsed)})
    if not candidates:
        raise RuntimeError("No public configs could be parsed; the previous deployment remains untouched.")
    selected, summary = build_selection(candidates)
    for source in used:
        source["selected"] = summary["selected_by_source"].get(source["name"], 0)
    summary["sources_used"], summary["sources_failed"] = used, failed

    feeds = output_dir/"feeds"
    data = output_dir/"data"
    feeds.mkdir(parents=True,exist_ok=True)
    data.mkdir(parents=True,exist_ok=True)
    (feeds/"netra-select.yaml").write_text(_render_yaml(selected["yaml"]) if selected["yaml"] else "proxies: []\n",encoding="utf-8")
    (feeds/"netra-select.txt").write_text(
        "\n".join(_export_uri(c) for c in selected["uri"])+"\n" if selected["uri"] else "# No URI nodes passed this cycle\n",
        encoding="utf-8")
    (feeds/"README.txt").write_text(
        "NETRA Select is a curated index of third-party community public proxy configurations.\n"
        "NETRA does not operate or own the underlying relay endpoints.\n"
        "TCP reachability is preliminary only; final selection is performed on the user's device.\n",
        encoding="utf-8")
    (data/"summary.json").write_text(json.dumps(summary,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    return summary

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--output",default=str(ROOT.parent.parent/"site"))
    args=parser.parse_args()
    print(json.dumps(run(Path(args.output)),ensure_ascii=False,indent=2))

if __name__=="__main__":
    main()
