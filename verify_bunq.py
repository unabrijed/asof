#!/usr/bin/env python3
"""Check a signed bunq balance exported from AsOf Demo. Needs Python 3.9+ and openssl.

  python3 verify_bunq.py asof-bunq-2026-12-30.json
  python3 verify_bunq.py FILE --pin SHA256     bunq offline: use a fingerprint you confirmed earlier

bunq gives every installation its own signing key, so a valid signature alone means nothing: anyone
can make a key and sign a file. This asks bunq, over TLS, which key it issued, and compares.
Exit codes: 0 confirmed, 1 rejected, 2 signature matches but bunq has not confirmed the key.
"""
import argparse, base64, hashlib, json, re, ssl, subprocess, sys, tempfile, urllib.error, urllib.request
from datetime import datetime, timezone
from pathlib import Path

HOST = "https://public-api.sandbox.bunq.com"  # Never taken from the file.
FIELDS = {"format", "environment", "receivedAt", "body", "signature", "serverKey", "installationToken"}


class Rejected(Exception): pass
class Unreachable(Exception): pass


def need(ok, why):
    if not ok: raise Rejected(why)


def strict(data):
    def pairs(items):
        need(len({k for k, _ in items}) == len(items), "repeated JSON field")
        return dict(items)
    try: return json.loads(data, object_pairs_hook=pairs)
    except (ValueError, RecursionError): raise Rejected("not valid JSON") from None


def item(root, name):
    found = [x[name] for x in root["Response"] if name in x]
    need(len(found) == 1, "unexpected reply from bunq")
    return found[0]


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *_): return None  # Keep the token on HOST.


def get(path, token):
    request = urllib.request.Request(HOST + "/v1/" + path, headers={
        "X-Bunq-Client-Authentication": token, "User-Agent": "AsOf-Verifier/1", "Cache-Control": "no-cache"})
    try:
        with urllib.request.build_opener(NoRedirect).open(request, timeout=20) as reply:
            return strict(reply.read(65536))
    except urllib.error.HTTPError as e:
        if e.code in (400, 401, 403, 404): raise Rejected("bunq does not recognise this installation") from None
        raise Unreachable(f"bunq returned HTTP {e.code}") from None
    except (urllib.error.URLError, OSError) as e:
        hint = " (Python has no root certificates. Set SSL_CERT_FILE.)" if isinstance(getattr(e, "reason", None), ssl.SSLCertVerificationError) else ""
        raise Unreachable("could not reach bunq securely" + hint) from None


def bunq_key(token):
    """The public key bunq says it issued to this installation, as DER."""
    number = item(get("installation", token), "Id")["id"]
    need(type(number) is int and number > 0, "unexpected reply from bunq")
    pem = item(get(f"installation/{number}/server-public-key", token), "ServerPublicKey")["server_public_key"]
    return base64.b64decode("".join(x for x in pem.split("\n") if "-----" not in x))


def signed(key, body, signature):
    with tempfile.TemporaryDirectory() as folder:
        k, s, b = (Path(folder) / n for n in "ksb")
        k.write_text("-----BEGIN PUBLIC KEY-----\n" + base64.encodebytes(key).decode() + "-----END PUBLIC KEY-----\n")
        s.write_bytes(signature); b.write_bytes(body)
        return subprocess.run(["openssl", "dgst", "-sha256", "-verify", k, "-signature", s, b],
                              capture_output=True).returncode == 0


def check(data, pin=None, fetch=bunq_key):
    """Return (confirmed, facts). Raises Rejected for anything that does not hold."""
    file = strict(data)
    need(isinstance(file, dict) and set(file) == FIELDS and file["format"] == "asof-bunq-balance/1"
         and file["environment"] == "sandbox", "not an AsOf bunq export")
    try:
        body, signature, key = (base64.b64decode(file[x], validate=True) for x in ("body", "signature", "serverKey"))
        token = file["installationToken"]
        need(re.fullmatch(r"[!-~]{8,8192}", token) and type(file["receivedAt"]) is int, "damaged export")
        received = datetime.fromtimestamp(file["receivedAt"] / 1000, timezone.utc)
    except (TypeError, ValueError, OverflowError, OSError): raise Rejected("damaged export") from None
    need(signed(key, body, signature), "the signature does not match the balance")

    fingerprint, problem = hashlib.sha256(key).hexdigest(), None
    if pin: need(pin.lower().replace(":", "") == fingerprint, "the key is not the one you confirmed earlier")
    else:
        try: need(fetch(token) == key, "bunq issued a different key. This file was not signed by bunq")
        except Unreachable as e: problem = str(e)
        except (KeyError, TypeError, ValueError): problem = "bunq sent an unexpected reply"

    try:
        root = strict(body)
        need(len(root["Response"]) == 1, "not a single account balance")
        account = item(root, "MonetaryAccountBank")
        value, currency = account["balance"]["value"], account["balance"]["currency"]
        need(currency == "EUR" and re.fullmatch(r"-?(0|[1-9][0-9]{0,15})\.[0-9]{2}", value), "not a EUR balance")
        # bunq-signed identity fields, when present.
        aliases = [f'{a.get("name", "")} {a["value"]}'.strip() for a in account.get("alias") or [] if a.get("type") == "IBAN"]
        facts = {"balance": f"{currency} {value}", "account": str(account["id"]), "holder": ", ".join(aliases),
                 "updated": str(account.get("updated", "")), "received": f"{received:%Y-%m-%d %H:%M} UTC",
                 "fingerprint": fingerprint, "problem": problem}
    except (KeyError, TypeError, AttributeError): raise Rejected("not a bunq account balance") from None
    return problem is None, facts


def printable(text): return "".join(c if c.isprintable() else "?" for c in text)


def main():
    options = argparse.ArgumentParser(description="Check a signed bunq balance exported from AsOf Demo.")
    options.add_argument("file", type=Path)
    options.add_argument("--pin", help="key fingerprint you confirmed with bunq earlier")
    args = options.parse_args()
    try:
        with args.file.open("rb") as f: data = f.read(262145)
        need(len(data) <= 262144, "file is too large")
        confirmed, facts = check(data, args.pin)
    except (Rejected, OSError) as e:
        print("REJECTED ", printable(str(e))); return 1
    if confirmed: print("CONFIRMED  bunq signed this balance" + ("  (key matched your earlier fingerprint)" if args.pin else ""))
    else: print("NOT CONFIRMED  The signature matches the key in the file, but anyone can make such a key.\n              " + facts["problem"])
    print("SANDBOX    Fictional customer and money")
    rows = [("Balance", "balance"), ("Account", "account"), ("Holder and IBAN", "holder"), ("Account updated", "updated"),
            ("Saved by phone", "received"), ("Key SHA-256", "fingerprint")]
    for label, name in rows:
        if facts[name]: print(f"  {label:<17}{printable(facts[name])}")
    print("The saved time comes from the phone, not bunq. The balance may have changed since.")
    return 0 if confirmed else 2


if __name__ == "__main__": sys.exit(main())
