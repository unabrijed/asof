"""One-shot balance reads on fixed sandbox hosts. Never return a provider payload."""
import base64
import http.client
import json
import re
from decimal import Decimal
from urllib.parse import urlsplit

from finverse_demo import CURRENCIES
from starling_gateway import KEY, WEB_STATE

ROUTES = {
    "/checks/plaid": "plaid", "/checks/simplefin": "simplefin",
    "/checks/starling/start": "starling", "/checks/starling": "starling",
    "/checks/truelayer/start": "truelayer", "/checks/truelayer": "truelayer",
    "/checks/finverse/start": "finverse", "/checks/finverse": "finverse",
}
BRIDGE = "beta-bridge.simplefin.org"


def request(host, path, *, auth=None, claim=False, raw=False):
    headers = {"Accept": "*/*" if raw else "application/json",
               "User-Agent": "AsOf-Sandbox/1.0", "Cache-Control": "no-cache"}
    if auth:
        headers["Authorization"] = auth
    conn = http.client.HTTPSConnection(host, timeout=7)
    try:
        conn.request("POST" if claim else "GET", path, body=b"" if claim else None, headers=headers)
        reply = conn.getresponse()
        if reply.status != 200:
            raise OSError("Sandbox request failed")
        body = reply.read(524289)
        if len(body) > 524288:
            raise ValueError()
        return body.decode() if raw else json.loads(body, parse_float=Decimal)
    finally:
        conn.close()


def simplefin():
    # Same one-use, demo-only setup as Android's SimpleFinDemo.
    page = request(BRIDGE, "/info/developers", raw=True)
    paths = set()
    for token in re.findall(r"aHR0cHM6Ly9i[A-Za-z0-9+/=]{50,180}", page):
        try:
            value = base64.b64decode(token, validate=True).decode()
        except ValueError:
            continue
        if re.fullmatch(r"https://beta-bridge\.simplefin\.org/simplefin/claim/DEMO-v2-[A-Z0-9]{20}", value):
            paths.add(urlsplit(value).path)
    if len(paths) != 1:
        raise ValueError()
    access = request(BRIDGE, paths.pop(), claim=True, raw=True).strip()
    match = re.fullmatch(r"https://([a-zA-Z0-9._~-]{1,128}:[a-zA-Z0-9._~-]{1,256})@beta-bridge\.simplefin\.org/simplefin", access)
    if not match:
        raise ValueError()
    auth = "Basic " + base64.b64encode(match[1].encode()).decode()
    data = request(BRIDGE, "/simplefin/accounts?balances-only=1&account=Demo%20Checking", auth=auth)
    row, = data["accounts"]
    if (data["errors"] or row.get("transactions") or row["id"] != "Demo Checking"
            or row["currency"] != "USD" or row["balance-date"] <= 0
            or not re.fullmatch(r"-?(0|[1-9][0-9]{0,15})(\.[0-9]{1,2})?", row["balance"])):
        raise ValueError()
    return {"minor": int(Decimal(row["balance"]) * 100), "currency": "USD"}


def uk_balance(name, token):
    starling = name == "starling"
    host, path, rows, field = (
        ("api-sandbox.starlingbank.com", "/api/v2/accounts", "accounts", "accountUid")
        if starling else ("api.truelayer-sandbox.com", "/data/v1/accounts", "results", "account_id")
    )
    auth = "Bearer " + token
    accounts = request(host, path, auth=auth)[rows]
    account = next(row[field] for row in accounts if row["currency"] == "GBP")
    if not re.fullmatch(r"[A-Za-z0-9_-]{1,256}", account):
        raise ValueError()
    data = request(host, path + "/" + account + "/balance", auth=auth)
    if starling:
        if data.get("accountUid", account) != account:
            raise ValueError()
        balance = data["clearedBalance"]
        minor = balance["minorUnits"]
    else:
        balance, = data["results"]
        current = balance["current"]
        if type(current) not in (Decimal, int) or not -10**13 < current < 10**13 or int(current*100) != current*100:
            raise ValueError()
        minor = int(current*100)
    if balance["currency"] != "GBP":
        raise ValueError()
    return {"minor": minor, "currency": "GBP"}


def run(name, provider, start, args):
    if start:
        if set(args) != {"challenge"} or not KEY.fullmatch(args["challenge"]):
            return 400, {}
        return 200, provider.start(args["challenge"], web=True)
    oauth = name in ("starling", "truelayer", "finverse")
    if oauth:
        if (set(args) != {"state", "ticket", "verifier", "code"} or
                not WEB_STATE.fullmatch(args["state"]) or not KEY.fullmatch(args["verifier"])):
            return 400, {}
    elif args:
        return 400, {}
    stage = "approval" if oauth else "balance"
    try:
        if oauth:
            tokens = provider.finish(**args, web=True)
            stage = "balance"
            token = tokens["access_token"]
            result = provider.balance(token) if name == "finverse" else uk_balance(name, token)
        elif name == "plaid":
            result = provider.start(one_time=True)
        else:
            result = provider()
        minor = result["minor"]
        if type(minor) != int or abs(minor) >= 2**53 or result["currency"] not in CURRENCIES:
            raise ValueError()
        return 200, {"minor": minor, "currency": result["currency"]}
    except OverflowError:
        return 429, {"error": "rate_limit"}
    except PermissionError:
        return 403, {"error": stage}
    except Exception:
        return 502, {"error": stage}
