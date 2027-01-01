import base64
import json
import secrets
import unittest
from decimal import Decimal
from unittest.mock import patch

from finverse_demo import Finverse
from plaid_demo import PlaidDemo
from starling_gateway import Gateway, TrueLayer, challenge_for
from test_starling_site import site, visit


class BankChecks(unittest.TestCase):
    def test_pages(self):
        for path in ("/demo", "/checks", "/terms", "/privacy"):
            code, page = visit(path)
            self.assertEqual(code, 200)
            self.assertNotIn(b"@@", page)
        self.assertNotIn(b"fetch(", visit("/demo")[1])
        page = visit("/checks")[1]
        self.assertIn(b"Download results", page)
        for value in (b"localStorage", b"sessionStorage", b"indexedDB", b"document.cookie"):
            self.assertNotIn(value, page)

    def test_combined_site(self):
        self.assertIn('href="/#waitlist"', site.render("/demo"))
        self.assertIn('href="/demo"', site.render("/privacy"))
        provider = Gateway("synthetic", "test", "bank.example")
        env = {"REQUEST_METHOD":"GET", "HTTP_HOST":"asof.example", "PATH_INFO":"/checks",
               "QUERY_STRING":"ignored=1"}
        with patch.object(site, "gateway", provider):
            def headers(status, pairs):
                self.assertEqual(status, "307 Temporary Redirect")
                self.assertEqual(dict(pairs)["Location"], "https://bank.example/checks")
                self.assertEqual(dict(pairs)["Cache-Control"], "no-store")
            self.assertEqual(site.application(env, headers), [b""])
            env["HTTP_HOST"] = "bank.example"
            self.assertIn(b"Bank checks", site.application(env, lambda *args: None)[0])

    def test_finverse_test_bank(self):
        provider = Finverse("synthetic", "test", "example.invalid")
        provider.wait = 0
        verifier = secrets.token_urlsafe(32)
        row = {"account_type":{"type":"CARD"}, "balance":{"currency":"HKD","value":Decimal("-5.00")}}
        cash = {"account_type":{"type":"DEPOSIT"}, "balance":{"currency":"SGD","value":Decimal("70013.12")}}
        def replies(link="https://link.prod.finverse.net/onboarding?token=t", bank="testbank", status="SUCCESS"):
            return {"/auth/customer/token":{"access_token":"customer"}, "/link/token":{"link_url":link},
                    "/auth/token":{"access_token":"login"}, "/accounts":{"accounts":[row, cash]},
                    "/login_identity":{"institution":{"institution_id":bank},
                                       "login_identity":{"product_status":{"accounts":{"status":status}}}}}
        with patch.object(site, "finverse", provider), patch.object(provider, "call") as call:
            def answer(data):
                call.reset_mock()
                call.side_effect = lambda method, path, *args, **kwargs: data[path]
            answer(replies(link="https://evil.example/"))
            self.assertEqual(visit("/checks/finverse/start", {"challenge":challenge_for(verifier)})[0], 400)
            answer(replies())
            code, data = visit("/checks/finverse/start", {"challenge":challenge_for(verifier)})
            self.assertEqual(code, 200)
            start = json.loads(data)
            sent = call.call_args.args[3]
            self.assertEqual((sent["institution_id"], sent["link_mode"], sent["ui_mode"]), ("testbank", "test", "auto_redirect"))
            self.assertEqual(sent["state"], start["state"])
            code, page = visit("/finverse/callback", query="state="+start["state"]+"&code=synthetic")
            self.assertEqual(code, 200)
            self.assertIn(b"BroadcastChannel", page)
            payload = dict(state=start["state"], ticket=start["ticket"], code="test", verifier=verifier)
            for changes, expected in (({}, 200), ({"bank":"dbs-sg"}, 403), ({"status":"ERROR"}, 502),
                                      ({"status":"IN_PROGRESS"}, 502)):
                answer(replies(**changes))
                with patch("finverse_demo.time.sleep"):
                    code, data = visit("/checks/finverse", payload)
                self.assertEqual(code, expected)
                if expected == 200:
                    self.assertEqual(json.loads(data), {"currency":"SGD","minor":7001312})
                # The link is deleted however the read ends.
                call.assert_called_with("DELETE", "/login_identity", "login")
            answer(replies())
            self.assertEqual(visit("/checks/finverse", dict(payload, verifier=secrets.token_urlsafe(32)))[0], 403)
            call.assert_not_called()

    def test_finverse_for_android(self):
        provider = Finverse("synthetic", "test", "example.invalid")
        provider.wait = 0
        verifier = secrets.token_urlsafe(32)
        def account(key, unit, value, kind="DEPOSIT"):
            return {"account_id":key, "account_type":{"type":kind}, "balance":{"currency":unit,"value":Decimal(value)}}
        status = {name:{"status":"SUCCESS"} for name in ("accounts", "account_numbers", "identity")}
        data = {"/auth/customer/token":{"access_token":"customer"}, "/auth/token":{"access_token":"login"},
                "/link/token":{"link_url":"https://link.prod.finverse.net/onboarding?token=t"},
                "/login_identity":{"institution":{"institution_id":"testbank"}, "login_identity":{"product_status":status}},
                "/accounts":{"accounts":[account("a1","HKD","19806.58"), account("c1","SGD","-5.00","CARD"), account("a2","SGD","7")]},
                "/account_numbers/a1":{"account_number":{"number":"111123456666"}},
                "/account_numbers/a2":{"account_number":{"number":"123456789"}},
                "/identity":{"identity":{"names":[{"full_name":"Test Person","account_ids":["a1","a2"]},
                                                  {"full_name":"Second Person","account_ids":["a2"]}]}}}
        answer = lambda method, path, *args, **kwargs: data[path]
        with patch.object(site, "finverse", provider), patch.object(provider, "call", side_effect=answer) as call:
            start = {"flow":"android-v1", "challenge":challenge_for(verifier)}
            self.assertEqual(visit("/finverse/start", dict(start, identifiers="yes"))[0], 400)
            self.assertEqual(visit("/finverse/refresh", {"refresh":"r"})[0], 404)
            code, body = visit("/finverse/start", start)
            self.assertEqual(code, 200)
            self.assertEqual(call.call_args.args[3]["products_requested"], ["ACCOUNTS","ACCOUNT_NUMBERS","IDENTITY"])
            begun = json.loads(body)
            self.assertIn(b"return-to-app", visit("/finverse/callback", query="state="+begun["state"]+"&code=synthetic")[1])
            payload = dict(state=begun["state"], ticket=begun["ticket"], code="test", verifier=verifier)
            code, body = visit("/finverse/finish", payload)
            self.assertEqual(code, 200)
            # Two names for one account leave the holder blank.
            self.assertEqual(json.loads(body), {"accounts":[
                {"minor":1980658, "currency":"HKD", "number":"111123456666", "holder":"Test Person"},
                {"minor":700, "currency":"SGD", "number":"123456789", "holder":""}]})
            call.assert_called_with("DELETE", "/login_identity", "login")
            self.assertEqual(visit("/checks/finverse", payload)[0], 400)
            status["identity"] = {"status":"ERROR"}
            self.assertEqual([row["holder"] for row in json.loads(visit("/finverse/finish", payload)[1])["accounts"]], ["", ""])
            status["account_numbers"] = {"status":"IN_PROGRESS"}
            self.assertEqual(visit("/finverse/finish", payload)[0], 502)
            call.assert_called_with("DELETE", "/login_identity", "login")
        with patch.object(site, "finverse", None):
            self.assertEqual(visit("/finverse/start", start)[0], 503)

    def test_plaid_one_time(self):
        provider = PlaidDemo("synthetic", "test")
        row = {"type":"depository", "account_id":"test-id",
               "balances":{"iso_currency_code":"GBP","current":Decimal("23.99")}}
        for result, status in (({"accounts":[row]}, 200), ({"accounts":[]}, 502)):
            with patch.object(site, "plaid", provider), patch.object(provider, "post", side_effect=[
                    {"public_token":"public-sandbox-test"}, {"access_token":"access-sandbox-test"}, result, {}
            ]) as send:
                code, data = visit("/checks/plaid", {})
                self.assertEqual(code, status)
                if code == 200:
                    self.assertEqual(json.loads(data), {"currency":"GBP","minor":2399})
                send.assert_called_with("/item/remove", access_token="access-sandbox-test")
        with patch.object(site, "plaid", None):
            self.assertEqual(visit("/checks/plaid", {})[0], 503)

    def test_simplefin_fixed_demo(self):
        claim = "https://beta-bridge.simplefin.org/simplefin/claim/DEMO-v2-" + "A"*20
        page = base64.b64encode(claim.encode()).decode()
        row = {"id":"Demo Checking","balance":"-4.12","currency":"USD","balance-date":1234}
        with patch.object(site.checks, "request", side_effect=[
                page, "https://demo:test@beta-bridge.simplefin.org/simplefin",
                {"errors":[], "accounts":[row]}]) as send:
            self.assertEqual(visit("/checks/simplefin", {"url":"https://example.invalid"})[0], 400)
            code, data = visit("/checks/simplefin", {})
            self.assertEqual(code, 200)
            self.assertEqual(json.loads(data), {"currency":"USD","minor":-412})
            self.assertTrue(all(call.args[0] == site.checks.BRIDGE for call in send.call_args_list))
        with patch.object(site.checks, "request", side_effect=[page, "https://demo:test@example.invalid/simplefin"]) as send:
            self.assertEqual(visit("/checks/simplefin", {})[0], 502)
            self.assertEqual(send.call_count, 2)

    def test_web_approval(self):
        for name, kind, attr, responses in [
            ("starling", Gateway, "gateway", [{"accounts":[{"currency":"GBP","accountUid":"test-id"}]},
                                             {"clearedBalance":{"currency":"GBP","minorUnits":203}}]),
            ("truelayer", TrueLayer, "truelayer", [{"results":[{"currency":"GBP","account_id":"test-id"}]},
                                                  {"results":[{"currency":"GBP","current":Decimal("2.03")}]}])
        ]:
            provider = kind("test", "dummy", "example.invalid")
            path = "/checks/" + name
            verifier = secrets.token_urlsafe(32)
            challenge = challenge_for(verifier)
            with patch.object(site, attr, provider), patch.object(provider, "tokens", return_value={
                    "access_token":"synthetic", "refresh_token":"private"
            }) as exchange, patch.object(site.checks, "request", side_effect=responses):
                code, data = visit(path + "/start", {"challenge":challenge})
                self.assertEqual(code, 200)
                start = json.loads(data)
                self.assertNotIn(start["ticket"], start["url"])
                payload = dict(state=start["state"], ticket=start["ticket"], code="test", verifier=verifier)
                with self.assertRaises(ValueError):
                    provider.finish(**payload)
                mobile = provider.start(challenge)
                self.assertEqual(visit(path, dict(payload, state=mobile["state"], ticket=mobile["ticket"]))[0], 400)
                self.assertEqual(visit(path, dict(payload, verifier=secrets.token_urlsafe(32)))[0], 403)
                with patch("time.time", return_value=site.time.time()+305):
                    self.assertEqual(visit(path, payload)[0], 403)
                exchange.assert_not_called()
                for suffix in ("&code=synthetic-callback-code", "&error=access_denied"):
                    code, page = visit(provider.callback_path, query="state="+start["state"]+suffix)
                    self.assertEqual(code, 200)
                    self.assertIn(b"BroadcastChannel", page)
                    self.assertNotIn(start["state"].encode(), page)
                    self.assertNotIn(b"synthetic-callback-code", page)
                code, data = visit(path, payload)
                self.assertEqual(code, 200)
                self.assertEqual(json.loads(data), {"currency":"GBP","minor":203})
                exchange.assert_called_once()
