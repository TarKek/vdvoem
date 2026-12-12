#!/usr/bin/env python3
"""Report fixed failure categories from a private cloudflared log, never raw lines."""
import pathlib
import re
import sys


def classify(text):
    patterns = {
        "rate_limited": r"too many requests|rate.limit|\b429\b",
        "dns_resolution": r"no such host|name resolution|could not resolve",
        "tls_handshake": r"tls handshake|x509:|certificate verify",
        "connection_failure": r"connection refused|network is unreachable|i/o timeout|context deadline exceeded",
        "invalid_arguments": r"flag provided but not defined|incorrect usage|unknown flag",
        "quick_tunnel_request": r"failed to request quick tunnel|error requesting quick tunnel",
        "invalid_response": r"invalid character|failed to unmarshal|unexpected end of json",
    }
    categories = [name for name, pattern in patterns.items() if re.search(pattern, text, re.I)]
    statuses = sorted(set(re.findall(r"(?:status(?: code)?|http(?:/\d(?:\.\d)?)?)\s*[:= ]\s*([45]\d\d)\b", text, re.I)))
    return categories or ["unclassified"], statuses


if __name__ == "__main__":
    categories, statuses = classify(pathlib.Path(sys.argv[1]).read_text(errors="replace"))
    print("Backend E2E: tunnel failure categories=" + ",".join(categories)
          + " http_statuses=" + (",".join(statuses) or "none"))
