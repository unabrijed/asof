import base64, hashlib, hmac, json, struct, subprocess, tempfile, unittest
from pathlib import Path
from verify_seal import Rejected, check

b64 = lambda x: base64.b64encode(x).decode()
DAY = 86400000
T0 = 1798618440000  # 2026-12-30 08:14 UTC


def fetched(amount):
    return json.dumps({"kind": "bank", "environment": "practice", "country": "GB", "bank": "Test bank", "source": "Practice bank", "holder": "",
                       "number": "", "account": "sample", "currency": "GBP", "amount": amount, "reply": "0" * 64, "signed": False}).encode()


class Log:
    """A second implementation of the format, signing with openssl."""
    def __init__(self, folder, name="k"):
        self.pem = Path(folder) / name
        subprocess.run(["openssl", "genpkey", "-algorithm", "EC", "-pkeyopt", "ec_paramgen_curve:P-256", "-out", self.pem], check=True, capture_output=True)
        self.key = subprocess.run(["openssl", "pkey", "-in", self.pem, "-pubout", "-outform", "DER"], check=True, capture_output=True).stdout
        self.entries, self.opened, self.previous = [], {}, hashlib.sha256(self.key).digest()

    def add(self, time, amount="1204.16", show=True, data=None):
        salt, data = bytes([len(self.entries)]) * 32, data or fetched(amount)
        commit = hmac.new(salt, data, hashlib.sha256).digest()
        message = b"asof-seal-v1" + self.previous + struct.pack(">QQ", len(self.entries), time) + commit
        sig = subprocess.run(["openssl", "dgst", "-sha256", "-sign", self.pem], input=message, check=True, capture_output=True).stdout
        if show: self.opened[str(len(self.entries))] = {"salt": b64(salt), "data": b64(data)}
        self.entries.append({"time": time, "commit": b64(commit), "sig": b64(sig)})
        self.previous = hashlib.sha256(message).digest()
        return self.previous.hex()

    def export(self, **change):
        return json.dumps({"format": "asof-seal/1", "key": b64(self.key), "entries": self.entries, "opened": self.opened, **change})


# Written by Seal.export in the Android app (SealTest.kt), so both implementations must agree.
FROM_KOTLIN = r'''{
  "format" : "asof-seal/1",
  "key" : "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEVee8KwoVxGgtrevMA0k+6QCXba24rkr3zVk/VBaKIWhYbMzQE6uYCBTcsy8CIj13BcjM13XebVWgnIfLxoFnvg==",
  "entries" : [ {
    "time" : 1798445640000,
    "commit" : "CtLpPLpdVELe1XbTI8tUr6iI8ud3g+yfRSmJXAPljZM=",
    "sig" : "MEUCIFPXdfDl3sk6klxMDbsPEyJ/l3U5NmCSnlcv5vWFUpGMAiEAu4LdUdHHHGPsKlW5aJVtOqShdiyF9VW/dygK90LB6mA="
  }, {
    "time" : 1798532040000,
    "commit" : "NHgZ/HuClH+lsIHWe4qkZeKVt4+NRUZjHVpnewCVDEg=",
    "sig" : "MEYCIQDAn4eb/eHuRaewWd3shfnwfKq30YKVzse4XnVebrhFjQIhAMFDB7Rmvkzqpzb6hPDg62hA4z7Ua2WBOwfUTh2ODC+D"
  }, {
    "time" : 1798618440000,
    "commit" : "vDJIDQFVvJJFtOWrjL+LdcmO0c9sp0W7dF9zDsnER2Y=",
    "sig" : "MEQCIBgnylUPDzl7e34j/sB/g+RwWFG6S6Iriqvtlzi1k+V6AiAfkqHcReYmpJlEPmvrWDVMjgLhcq3yz/9iRfOgUJLN3Q=="
  } ],
  "opened" : {
    "1" : {
      "salt" : "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
      "data" : "eyJraW5kIjoiYmFuayIsImVudmlyb25tZW50Ijoic2FuZGJveCIsImNvdW50cnkiOiJHQiIsImJhbmsiOiJTdGFybGluZyBCYW5rIiwic291cmNlIjoiU3RhcmxpbmciLCJob2xkZXIiOiIiLCJudW1iZXIiOiIiLCJhY2NvdW50Ijoic2FtcGxlIiwiY3VycmVuY3kiOiJHQlAiLCJhbW91bnQiOiIxMjUxLjkwIiwicmVwbHkiOiI0NDEzNmZhMzU1YjM2NzhhMTE0NmFkMTZmN2U4NjQ5ZTk0ZmI0ZmMyMWZlNzdlODMxMGMwNjBmNjFjYWFmZjhhIiwic2lnbmVkIjpmYWxzZX0="
    },
    "2" : {
      "salt" : "AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
      "data" : "eyJraW5kIjoiYmFuayIsImVudmlyb25tZW50Ijoic2FuZGJveCIsImNvdW50cnkiOiJHQiIsImJhbmsiOiJTdGFybGluZyBCYW5rIiwic291cmNlIjoiU3RhcmxpbmciLCJob2xkZXIiOiIiLCJudW1iZXIiOiIiLCJhY2NvdW50Ijoic2FtcGxlIiwiY3VycmVuY3kiOiJHQlAiLCJhbW91bnQiOiIxMjA0LjE2IiwicmVwbHkiOiI0NDEzNmZhMzU1YjM2NzhhMTE0NmFkMTZmN2U4NjQ5ZTk0ZmI0ZmMyMWZlNzdlODMxMGMwNjBmNjFjYWFmZjhhIiwic2lnbmVkIjpmYWxzZX0="
    }
  }
}'''


class VerifySeal(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.folder = tempfile.TemporaryDirectory(); cls.addClassCleanup(cls.folder.cleanup)
        cls.log = Log(cls.folder.name)
        cls.heads = [cls.log.add(T0 - 2 * DAY, "1260.40", show=False), cls.log.add(T0 - DAY, "1251.90"), cls.log.add(T0)]

    def rejects(self, data, pin=None):
        with self.assertRaises(Rejected): check(data, pin, now=T0)

    def changed(self, edit):
        file = json.loads(self.log.export()); edit(file); return json.dumps(file)

    def test_intact_log_shows_only_what_was_opened(self):
        facts = check(self.log.export(), now=T0)
        self.assertEqual((3, self.heads[2], None, []), (facts["entries"], facts["head"], facts["added"], facts["warnings"]))
        self.assertEqual([1, 2], [i for i, *_ in facts["shown"]])
        self.assertIn("GBP 1204.16", facts["shown"][1][2])

    def test_pin_accepts_a_log_that_only_grew(self):
        self.assertEqual(2, check(self.log.export(), self.heads[0], now=T0)["added"])
        self.assertEqual(0, check(self.log.export(), self.heads[2].upper(), now=T0)["added"])

    def test_pin_catches_a_log_cut_short_or_rewritten(self):
        self.rejects(self.changed(lambda f: (f["entries"].pop(), f["opened"].pop("2"))), self.heads[2])
        other = Log(self.folder.name, "other"); other.add(T0 - 2 * DAY, "9000.00"); other.add(T0)
        check(other.export(), now=T0)  # intact by itself
        self.rejects(other.export(), self.heads[0])

    def test_any_edit_breaks_the_chain(self):
        def swap(f): f["entries"][0], f["entries"][1] = f["entries"][1], f["entries"][0]
        def backdate(f): f["entries"][2]["time"] -= 1
        def thin(f): del f["entries"][0]; f["opened"] = {}
        def recommit(f): f["entries"][1]["commit"] = b64(bytes(32))
        for edit in (swap, backdate, thin, recommit): self.rejects(self.changed(edit))

    def test_another_key_or_another_amount_is_rejected(self):
        other = Log(self.folder.name, "second")
        self.rejects(self.log.export(key=b64(other.key)))
        fake = b64(fetched("9204.16"))
        self.rejects(self.changed(lambda f: f["opened"]["2"].update(data=fake)))
        self.rejects(self.changed(lambda f: f["opened"].update({"0": f["opened"]["1"]})))

    def test_malformed_files_are_rejected(self):
        for bad in ("[]", "{", self.log.export(format="asof-seal/2"), self.log.export(extra=1), self.log.export(key=b64(b"x" * 91)),
                    self.log.export().replace('"opened"', '"format": "asof-seal/1", "opened"')):
            self.rejects(bad)

    def test_clock_trouble_and_hidden_same_day_entries_are_reported(self):
        log = Log(self.folder.name, "clock")
        log.add(T0, "900.00", show=False); log.add(T0 + 600000, "1204.16"); log.add(T0 - DAY, show=False)
        facts = check(log.export(), now=T0)
        self.assertEqual(1, facts["shown"][0][3])
        self.assertEqual(2, len(facts["warnings"]))

    def test_fetched_balance_names_its_bank_and_reply(self):
        # The same text Seal.fetched writes in the Android app (SealTest.kt).
        reply = hashlib.sha256(b'{"clearedBalance":{"currency":"GBP","minorUnits":120416}}').hexdigest()
        self.assertEqual(reply, "0ff97c6afbb3838fa4bbef74e07276cec970de5c691e56c9c5e8cdcc93abad9c")
        item = ('{"kind":"bank","environment":"sandbox","country":"GB","bank":"Starling Bank","source":"Starling","holder":"","number":"",'
                '"account":"0a1b2c3d-0000-4000-8000-00000000abcd","currency":"GBP","amount":"1204.16",'
                '"reply":"' + reply + '","signed":false}')
        # bunq's signed reply names the holder and the IBAN.
        named = (item.replace('"holder":""', '"holder":"Test Person"').replace('"number":""', '"number":"NL00BUNQ0000000000"')
                 .replace('"signed":false', '"signed":true').replace('"country":"GB"', '"country":"NL"'))
        log = Log(self.folder.name, "bank")
        log.add(T0, data=item.encode()); log.add(T0 + 1, data=named.encode())
        bare, full = (shown[2].split("\n") for shown in check(log.export(), now=T0)["shown"])
        self.assertEqual(["GBP 1204.16", "Bank     Starling Bank, GB", "Holder   not reported by the bank", "Account  not reported by the bank",
                          "Source   fetched by the app through Starling (sandbox), connection ending 00abcd"], bare[:5])
        self.assertEqual("Reply    SHA-256 " + reply + ": no bank signature, so only the phone vouches for it", bare[5])
        self.assertEqual(["Holder   Test Person", "Account  NL00BUNQ0000000000"], full[2:4])
        self.assertIn("the bank signed it", full[5])
        for bad in (item.replace('"signed":false', '"signed":"no"'), item.replace(reply, "00"), item.replace(',"signed":false', ""),
                    item.replace('"country":"GB",', ""), item.replace('"country":"GB"', '"country":"gb"'), item.replace('"holder":"",', "")):
            other = Log(self.folder.name, "bad" + str(len(bad)))
            other.add(T0, data=bad.encode())
            with self.assertRaises(Rejected): check(other.export(), now=T0)

    def test_log_written_by_the_android_app(self):
        facts = check(FROM_KOTLIN, now=T0 + DAY)
        self.assertEqual(3, facts["entries"])
        self.assertEqual(["GBP 1204.16", "Bank     Starling Bank, GB"], facts["shown"][-1][2].split("\n")[:2])

    def test_typed_balance_is_rejected(self):
        log = Log(self.folder.name, "typed")
        log.add(T0, data=b'{"kind":"manual","country":"GB","bank":"Test bank","currency":"GBP","amount":"1204.16"}')
        self.rejects(log.export())


if __name__ == "__main__":
    # Prints a log for SealTest.kt to verify.
    with tempfile.TemporaryDirectory() as folder:
        log = Log(folder); log.add(T0 - DAY, "1251.90", show=False); log.add(T0)
        print(log.export())
