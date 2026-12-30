#!/usr/bin/env python3
"""Check a sealed balance log exported from AsOf. Needs Python 3.9+ and openssl. Works offline.

  python3 verify_seal.py asof-log.json
  python3 verify_seal.py FILE --pin HEAD     HEAD is the head this script printed for an earlier export

The log is a chain. Entry i is an ECDSA P-256 signature, by the phone's key, over 92 bytes:

  "asof-seal-v1" | previous (32) | i (8, big-endian) | time (8, big-endian, ms since 1970 UTC) | commit (32)

previous is the SHA-256 of the 92 bytes of the entry before, or of the key (DER) for entry 0.
commit is HMAC-SHA256(salt, data), so the owner can show one balance and withhold the rest.
data is JSON. kind "bank" is a balance the app fetched: the bank and its country, the service it came through,
the holder's name and the account number as the bank's reply gave them (empty when it gave neither), the amount,
the SHA-256 of the reply the app stored and whether the bank signed that reply.
kind "manual" is a balance the owner typed, with the bank and country the owner chose.
The head is the SHA-256 of the last entry's 92 bytes.

A log that passes was not changed, reordered or thinned after it was written. Passing alone does not show
when it was written: the owner can make a new key and write a whole new log. A head you saved earlier does.
A holder and an account number are what the bank's reply said, as the phone recorded it. Unless the bank signed
that reply, the phone is the only witness. Nothing here shows that the person holding the file is the holder.
Times come from the phone's clock. Exit codes: 0 continues from your pin, 1 rejected, 2 intact but not pinned.
"""
import argparse, base64, hashlib, hmac, json, re, struct, subprocess, sys, tempfile, time
from datetime import datetime, timezone
from pathlib import Path

P256 = bytes.fromhex("3059301306072a8648ce3d020106082a8648ce3d030107034200")  # DER header of a P-256 public key
LATEST = 253402300799999  # year 9999


class Rejected(Exception): pass


def need(ok, why):
    if not ok: raise Rejected(why)


def strict(data):
    def pairs(items):
        need(len({k for k, _ in items}) == len(items), "repeated JSON field")
        return dict(items)
    try: return json.loads(data, object_pairs_hook=pairs)
    except (ValueError, RecursionError): raise Rejected("not valid JSON") from None


def b64(text, size=None):
    try: raw = base64.b64decode(text, validate=True)
    except (TypeError, ValueError): raise Rejected("damaged export") from None
    need(size is None or len(raw) == size, "damaged export")
    return raw


def day(ms): return datetime.fromtimestamp(ms / 1000, timezone.utc)


def describe(data):
    """What an opened entry says, one fact per line. Unknown kinds are named, not interpreted."""
    try: item = strict(data)
    except Rejected: item = None
    need(isinstance(item, dict) and type(item.get("kind")) is str, "an opened entry is not AsOf data")
    money = lambda: (re.fullmatch(r"[A-Z]{3}", item["currency"]) and re.fullmatch(r"-?[0-9]{1,19}(\.[0-9]{1,4})?", item["amount"])
                     and len(item["bank"]) <= 120 and re.fullmatch(r"[A-Z]{2}", item.get("country", "ZZ")))
    if item["kind"] == "bank":
        need(set(item) == {"kind", "environment", "country", "bank", "source", "holder", "number", "account", "currency", "amount",
                           "reply", "signed"}
             and all(type(item[k]) is str for k in item if k != "signed") and type(item["signed"]) is bool and money()
             and re.fullmatch(r"[0-9a-f]{64}", item["reply"]) and len(item["source"]) <= 120 and len(item["account"]) <= 300
             and len(item["environment"]) <= 32 and len(item["holder"]) <= 120 and len(item["number"]) <= 40,
             "an opened entry is not a balance")
        said = lambda value: value or "not reported by the bank"
        signed = ("the bank signed it. Check that signature with the bank's own export" if item["signed"]
                  else "no bank signature, so only the phone vouches for it")
        return "\n".join([f'{item["currency"]} {item["amount"]}',
                          f'Bank     {item["bank"]}, {item["country"]}',
                          f'Holder   {said(item["holder"])}',
                          f'Account  {said(item["number"])}',
                          f'Source   fetched by the app through {item["source"]} ({item["environment"]}), connection ending {item["account"][-6:]}',
                          f'Reply    SHA-256 {item["reply"]}: {signed}'])
    if item["kind"] != "manual": return "kind " + item["kind"][:32] + ", not read by this version"
    # Logs written before the country was recorded have no country field.
    need(set(item) - {"country"} == {"kind", "bank", "currency", "amount"} and all(type(v) is str for v in item.values())
         and money(), "an opened entry is not a balance")
    return "\n".join([f'{item["currency"]} {item["amount"]}',
                      f'Bank     {item["bank"]}' + (f', {item["country"]}' if "country" in item else ""),
                      "Source   typed in by the owner. No bank confirmed the amount, the holder or the account"])


def check(data, pin=None, now=None):
    """Return facts about an intact log. Raises Rejected for anything that does not hold."""
    file = strict(data)
    need(isinstance(file, dict) and set(file) == {"format", "key", "entries", "opened"} and file["format"] == "asof-seal/1"
         and type(file["entries"]) is list and isinstance(file["opened"], dict), "not an AsOf sealed log")
    key, entries = b64(file["key"], 91), file["entries"]
    need(key.startswith(P256), "not a P-256 key")
    need(len(entries) <= 20000, "too many entries")
    previous, heads, times = hashlib.sha256(key).digest(), [], []
    # ponytail: one openssl process per entry, about 10 ms each. Use a library if logs grow past a few thousand.
    with tempfile.TemporaryDirectory() as folder:
        k, s = Path(folder) / "k", Path(folder) / "s"
        k.write_text("-----BEGIN PUBLIC KEY-----\n" + base64.encodebytes(key).decode() + "-----END PUBLIC KEY-----\n")
        heads.append(previous.hex())
        for i, entry in enumerate(entries):
            need(isinstance(entry, dict) and set(entry) == {"time", "commit", "sig"} and type(entry["time"]) is int
                 and 0 <= entry["time"] <= LATEST, "damaged export")
            message = b"asof-seal-v1" + previous + struct.pack(">QQ", i, entry["time"]) + b64(entry["commit"], 32)
            s.write_bytes(b64(entry["sig"]))
            ok = subprocess.run(["openssl", "dgst", "-sha256", "-verify", k, "-signature", s],
                                input=message, capture_output=True).returncode == 0
            need(ok, f"entry {i} was changed, moved or not signed by this log's key")
            previous = hashlib.sha256(message).digest()
            heads.append(previous.hex()); times.append(entry["time"])

    added = None
    if pin is not None:
        pin = pin.strip().lower()
        need(pin in heads, "this log does not continue from the head you saved. It was rewritten or cut short")
        added = len(entries) - heads.index(pin)

    shown = []
    for name, opening in file["opened"].items():
        need(re.fullmatch(r"0|[1-9][0-9]{0,5}", name) and int(name) < len(entries) and isinstance(opening, dict)
             and set(opening) == {"salt", "data"}, "damaged export")
        i, salt, body = int(name), b64(opening["salt"], 32), b64(opening["data"])
        need(hmac.compare_digest(hmac.new(salt, body, hashlib.sha256).digest(), b64(entries[i]["commit"])),
             f"entry {i} does not contain the data shown for it")
        same_day = [j for j, t in enumerate(times) if day(t).date() == day(times[i]).date() and str(j) not in file["opened"]]
        shown.append((i, times[i], describe(body), len(same_day)))
    now = int(time.time() * 1000) if now is None else now
    warnings = [f"entry {i} is dated before entry {i - 1}: the phone's clock went backwards" for i in range(1, len(times)) if times[i] < times[i - 1]]
    warnings += [f"entry {i} is dated in the future" for i, t in enumerate(times) if t > now + 300000]
    return {"entries": len(entries), "head": heads[-1], "fingerprint": hashlib.sha256(key).hexdigest(), "added": added,
            "first": times[0] if times else None, "last": times[-1] if times else None,
            "shown": sorted(shown), "warnings": warnings}


def printable(text): return "".join(c if c.isprintable() else "?" for c in text)


def main():
    options = argparse.ArgumentParser(description="Check a sealed balance log exported from AsOf.")
    options.add_argument("file", type=Path)
    options.add_argument("--pin", help="head printed for an earlier export of the same log")
    args = options.parse_args()
    try:
        with args.file.open("rb") as f: data = f.read(8388609)
        need(len(data) <= 8388608, "file is too large")
        facts = check(data, args.pin)
    except (Rejected, OSError) as e:
        print("REJECTED ", printable(str(e))); return 1
    stamp = lambda ms: f"{day(ms):%Y-%m-%d %H:%M} UTC"
    if args.pin: print(f"UNCHANGED  This log continues from the head you saved. {facts['added']} entries were added after it.")
    else: print("INTACT, NOT PINNED  Nothing was changed after it was written, but the owner could have written\n"
                "                    all of it today. Save the head below and check a later export with --pin.")
    print(f"  Entries     {facts['entries']}" + (f"   {stamp(facts['first'])} to {stamp(facts['last'])}" if facts["entries"] else ""))
    for i, when, what, hidden in facts["shown"]:
        print(f"  #{i:<10}{stamp(when)}  " + "\n              ".join(map(printable, what.split("\n"))))
        if hidden: print(f"              {hidden} more on that day not shown")
    print(f"  Not shown   {facts['entries'] - len(facts['shown'])}")
    for w in facts["warnings"]: print("  WARNING    ", w)
    print(f"  Key SHA-256 {facts['fingerprint']}\n  Head        {facts['head']}")
    print("Times come from the phone's clock. Balances may have changed since.\n"
          "A holder or account number is what the bank's reply said. Match the holder to the person's ID yourself.")
    return 0 if args.pin else 2


if __name__ == "__main__": sys.exit(main())
