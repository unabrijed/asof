import base64, json, subprocess, tempfile, unittest
from pathlib import Path
from verify_bunq import Rejected, Unreachable, check

BODY = b'{"Response":[{"MonetaryAccountBank":{"id":457,"updated":"2026-12-30 08:14:02.000000","alias":[{"type":"IBAN","value":"NL00BUNQ0000000000","name":"Test Person"}],"balance":{"currency":"EUR","value":"120.41"}}}]}'


class Signer:
    def __init__(self, folder, name):
        self.key = Path(folder) / name
        subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", self.key], check=True, capture_output=True)
        self.der = subprocess.run(["openssl", "pkey", "-in", self.key, "-pubout", "-outform", "DER"], check=True, capture_output=True).stdout

    def export(self, body=BODY, **change):
        sig = subprocess.run(["openssl", "dgst", "-sha256", "-sign", self.key], input=body, check=True, capture_output=True).stdout
        b64 = lambda x: base64.b64encode(x).decode()
        return json.dumps({"format": "asof-bunq-balance/1", "environment": "sandbox", "receivedAt": 1798618442000,
                           "body": b64(body), "signature": b64(sig), "serverKey": b64(self.der),
                           "installationToken": "installation-token", **change})


class VerifyBunq(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.folder = tempfile.TemporaryDirectory(); cls.addClassCleanup(cls.folder.cleanup)
        cls.bank, cls.forger = Signer(cls.folder.name, "bank"), Signer(cls.folder.name, "forger")

    def bunq(self, token): self.assertEqual(token, "installation-token"); return self.bank.der

    def test_confirmed(self):
        ok, facts = check(self.bank.export(), fetch=self.bunq)
        self.assertTrue(ok)
        self.assertEqual((facts["balance"], facts["holder"]), ("EUR 120.41", "Test Person NL00BUNQ0000000000"))

    def test_forged_key_is_rejected(self):
        with self.assertRaisesRegex(Rejected, "different key"): check(self.forger.export(), fetch=self.bunq)

    def test_changed_cent_is_rejected(self):
        body = base64.b64encode(BODY.replace(b"120.41", b"120.42")).decode()
        with self.assertRaisesRegex(Rejected, "signature"): check(self.bank.export(body=BODY) .replace(base64.b64encode(BODY).decode(), body), fetch=self.bunq)

    def test_outage_never_confirms_without_a_pin(self):
        def down(_): raise Unreachable("down")
        ok, facts = check(self.forger.export(), fetch=down)
        self.assertFalse(ok)
        bank = check(self.bank.export(), fetch=self.bunq)[1]["fingerprint"]
        self.assertTrue(check(self.bank.export(), pin=bank, fetch=down)[0])
        with self.assertRaises(Rejected): check(self.forger.export(), pin=bank, fetch=down)

    def test_other_signed_replies_are_rejected(self):
        for body in (b'{"Response":[]}', b"[]", BODY.replace(b"EUR", b"USD"), BODY.replace(b"MonetaryAccountBank", b"Payment"),
                     BODY.replace(b'"120.41"', b"120.41"), BODY.replace(b'"id":457', b'"id":457,"id":458')):
            with self.subTest(body[:60]), self.assertRaises(Rejected): check(self.bank.export(body), fetch=self.bunq)
        for change in ({"environment": "production"}, {"extra": 1}, {"signature": "x"}, {"receivedAt": True}):
            with self.subTest(change), self.assertRaises(Rejected): check(self.bank.export(**change), fetch=self.bunq)


if __name__ == "__main__": unittest.main()
