"""Public pages and stateless sandbox token exchange."""
import base64, hashlib
import html
import json
import os
import time
import urllib.parse
from collections import deque
from http import HTTPStatus
from pathlib import Path

from starling_gateway import Gateway, TrueLayer, KEY, WEB_STATE
from starling_site import checks
from plaid_demo import PlaidDemo
from finverse_demo import Finverse

def configured(prefix="STARLING",kind=Gateway):
    client=os.getenv(prefix+"_CLIENT_ID","").strip()
    secret=os.getenv(prefix+"_CLIENT_SECRET","").strip()
    host=os.getenv("ASOF_HOST") or os.getenv("VERCEL_PROJECT_PRODUCTION_URL")
    return kind(client,secret,host) if client and secret and host else None

gateway=configured()
truelayer=configured("TRUELAYER",TrueLayer)
finverse=configured("FINVERSE",Finverse)
plaid=PlaidDemo.configured(None if os.getenv("VERCEL") else Path(__file__).resolve().parents[1]/".env")
template=Path(__file__).with_name("index.html").read_text()
script=Path(__file__).with_name("preview.js").read_text()
checks_script=Path(__file__).with_name("checks.js").read_text()
landscape=Path(__file__).with_name("landscape.svg").read_text()
checks_markup=Path(__file__).with_name("checks.html").read_text()
web_return=Path(__file__).with_name("web_return.js").read_text()
return_script=Path(__file__).with_name("return.js").read_text()
asset_links=json.loads(Path(__file__).with_name("assetlinks.json").read_text())
def contours():
    # The landing page's hero lines, from landing/src/preview.js.
    paths=[]
    for i in range(45):
        t=i/44
        paths.append("M-10 %d C%d %d %d %d 745 %d S1180 %d 1450 %d"%(465+195*t,200+100*t,620+85*t,364+130*t,740-220*t,518+115*t,70+560*t,202+160*t))
    return '<svg class="waves" viewBox="0 0 1440 700" preserveAspectRatio="none" aria-hidden="true"><path d="'+"".join(paths)+'"/></svg>'
waves=contours()
def script_hash(source):
    return base64.b64encode(hashlib.sha256(source.encode()).digest()).decode()
digest=script_hash(script)
checks_digest=script_hash(checks_script)
web_digest=script_hash(web_return)
return_digest=script_hash(return_script)
calls=deque()
CALLBACKS=("/callback","/truelayer/callback","/finverse/callback")
pages={
    "/demo": ("AsOf balance demo", "Try a fictional bank outage. See how a balance saved in AsOf stays readable on your phone when your bank app is down.", "Balance preview"),
    "/checks": ("Bank checks", "Request a sample balance from a provider sandbox and download the results.", "Bank checks"),
    "web": ("Sandbox <em>approved.</em>", "Return to the bank checks tab to continue.", "Bank checks"),
    "/privacy": ("Your log stays <em>on your phone.</em>", "This sandbox uses simulated bank accounts. Do not use real account details or credentials here.", "Privacy"),
    "/terms": ("For testing <em>only.</em>", "Use fictional accounts and test balances. This independent demo offers no payments, financial advice or guarantee of a balance.", "Demo terms"),
    "ok": ("Return to <em>AsOf.</em>", "Unlock the app to finish. If it does not open, install the latest version.", "Bank connection"),
    "error": ("Not <em>connected.</em>", "Approval was declined or ran out of time. Start again in the app.", "Bank connection"),
    "waiting": ("Not ready <em>yet.</em>", "UK bank connections are off. Try the SimpleFIN sample in the app.", "Bank connection"),
}
def render(key):
    heading,description,tag=pages[key]
    brand=os.environ.get("PILOT_NAME","").strip() or "AsOf"
    show={"/demo":"home","/checks":"checks","/privacy":"privacy","/terms":"terms"}.get(key,"result")
    return template.replace("@@CHECKS@@",checks_markup if key=="/checks" else "").replace(
        "@@WAVES@@",waves if show in ("home","result") else "").replace(
        "@@LAND@@",landscape if key=="/demo" else "").replace("@@PAGE@@",show).replace("@@TITLE@@",heading).replace("@@TAG@@",tag).replace(
        "@@COPY@@",html.escape(description)).replace("@@BRAND@@",html.escape(brand)).replace(
        "@@HIDE@@","hidden" if key in ("/demo","/checks") else "").replace(
        "@@PLAID@@","Configured" if plaid else "Setup pending").replace(
        "@@TRUE@@","Configured" if truelayer else "Access pending").replace(
        "@@FIN@@","Configured" if finverse else "Setup pending").replace(
        "@@STAR@@","Configured" if gateway else "Setup pending").replace(
        "@@SCRIPT@@","<script>"+script+"</script>" if key=="/demo" else
        '<script>'+checks_script+'</script>' if key=="/checks" else
        '<script>'+web_return+'</script>' if key=="web" else
        '<script>'+return_script+'</script>' if key=="ok" else "")

def valid_callback(query):
    if len(query)>8192:
        return False
    params=urllib.parse.parse_qs(query,keep_blank_values=True,max_num_fields=12)
    state=params["state"][0]
    if any(len(values)!=1 for values in params.values()) or not (KEY.fullmatch(state) or WEB_STATE.fullmatch(state)):
        return False
    if ("code" in params)==("error" in params):
        return False
    value=params.get("error",params.get("code"))[0]
    return 1<=len(value)<=4096 and value.isascii() and all(33<=ord(c)<=126 for c in value)

def endpoint(env):
    path=env["PATH_INFO"]
    method=env["REQUEST_METHOD"]
    if method in ("GET","HEAD"):
        if path in ("/demo","/checks","/privacy","/terms"):
            return 200,render(path)
        if path=="/.well-known/assetlinks.json":
            return 200,asset_links
        if path=="/health":
            return 200,{"ok":True,"revision":(os.getenv("VERCEL_GIT_COMMIT_SHA") or os.getenv("ASOF_RELEASE","local"))[:12],"starlingConfigured":gateway is not None,
                "trueLayerConfigured":truelayer is not None,"plaidConfigured":plaid is not None,
                "finverseConfigured":finverse is not None}
        if path in CALLBACKS and method=="GET":
            provider={"/truelayer/callback":truelayer,"/finverse/callback":finverse}.get(path,gateway)
            if provider is None:
                return 503,render("waiting")
            try:
                query=env.get("QUERY_STRING","")
                if valid_callback(query):
                    state=urllib.parse.parse_qs(query)["state"][0]
                    return 200,render("web" if WEB_STATE.fullmatch(state) else "ok")
            except (ValueError,KeyError,TypeError):
                pass
            return 400,render("error")
        return 404,{}
    if method!="POST":
        return 404,{}
    check=checks.ROUTES.get(path)
    if check:
        provider={"plaid":plaid,"simplefin":checks.simplefin,"starling":gateway,"truelayer":truelayer,"finverse":finverse}[check]
    elif path in ("/plaid/start","/plaid/balance"):
        provider=plaid
    else:
        provider=gateway
        if path.startswith("/truelayer/"):
            provider=truelayer
            path=path[len("/truelayer"):]
        elif path in ("/finverse/start","/finverse/finish"):
            provider=finverse
            path=path[len("/finverse"):]
        if path not in {"/start","/finish","/refresh"}:
            return 404,{}
    if provider is None:
        return 503,{"error":"setup_pending"}
    now=time.monotonic()
    while calls and calls[0] < now-60:
        calls.popleft()
    if len(calls)>=60:
        return 429,{}
    calls.append(now)
    if env.get("CONTENT_TYPE","").split(";")[0].lower()!="application/json":
        return 415,{}
    try:
        n=int(env.get("CONTENT_LENGTH") or 0)
        if not 1<=n<=32768:
            return 413,{}
        args=json.loads(env["wsgi.input"].read(n))
        if type(args)!=dict or not all(type(v)==str for v in args.values()):
            raise ValueError()
        if check:
            return checks.run(check,provider,path.endswith("/start"),args)
        if path=="/plaid/start":
            if args!={"demo":"UK"}:
                return 400,{}
            return 200,provider.start()
        if path=="/plaid/balance":
            return 200,provider.balance(args["token"])
        if path=="/start":
            if args.get("flow")!="android-v1":
                return 426,{"error":"update_android_pilot"}
            if args.keys()-{"challenge","flow","identifiers"} or args.get("identifiers","no") not in ("yes","no"):
                return 400,{}
            return 200,provider.start(args["challenge"],identifiers=args.get("identifiers")=="yes")
        if path=="/finish":
            if set(args)!={"state","verifier","ticket","code"}:
                return 400,{}
            tokens=provider.finish(args["state"],args["verifier"],args["ticket"],args["code"])
            if provider is finverse:
                # Finverse's token stays here. The app gets the balances.
                return 200,{"accounts":provider.accounts(tokens["access_token"],details=True)}
            return 200,tokens
        if (args.keys()-{"refresh","identifiers"} or args.get("identifiers","no") not in ("yes","no")
                or not 1<=len(args["refresh"])<=8192):
            raise ValueError()
        return 200,provider.tokens(identifiers=args.get("identifiers")=="yes",
                                   grant_type="refresh_token",refresh_token=args["refresh"])
    except OverflowError:
        return 429,{}
    except PermissionError:
        return 403,{}
    except (KeyError,ValueError,TypeError,RecursionError):
        return 400,{}
    except Exception:
        return 502,{}

def application(env, start_response):
    # BroadcastChannel requires the original checks tab and the bank callback
    # to share an origin. Never redirect callback URLs or API requests.
    if env["PATH_INFO"] == "/checks" and env["REQUEST_METHOD"] in ("GET", "HEAD"):
        provider = gateway or truelayer or finverse
        host = env.get("HTTP_HOST")
        if provider and host and host != urllib.parse.urlsplit(provider.redirect).netloc:
            start_response("307 Temporary Redirect", [
                ("Location", urllib.parse.urljoin(provider.redirect, "/checks")),
                ("Cache-Control", "no-store"), ("X-Robots-Tag", "noindex, nofollow"),
                ("Referrer-Policy", "no-referrer")])
            return [b""]
    try:
        code,data=endpoint(env)
    except Exception:
        code,data=502,{}

    page=isinstance(data,str)
    body=(data if page else json.dumps(data)).encode()
    allowed_script=return_digest if env["PATH_INFO"] in CALLBACKS else digest
    connect=""
    if env["PATH_INFO"]=="/checks":
        allowed_script=checks_digest
        connect="connect-src 'self'; "
    elif page and '<script>'+web_return+'</script>' in data:
        allowed_script=web_digest
    headers=[
        ("Content-Type","text/html; charset=utf-8" if page else "application/json"),
        ("Content-Length",str(len(body))),
        ("Cache-Control","no-store"),("X-Robots-Tag","noindex, nofollow"),
        ("X-Content-Type-Options","nosniff"),("Referrer-Policy","no-referrer"),
        ("Permissions-Policy","camera=(), microphone=(), geolocation=()"),
        ("Content-Security-Policy","default-src 'none'; "+connect+"script-src 'sha256-"+allowed_script+"'; style-src 'unsafe-inline'; img-src data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"),
    ]
    start_response(str(code)+" "+HTTPStatus(code).phrase,headers)
    return [b"" if env["REQUEST_METHOD"]=="HEAD" else body]
