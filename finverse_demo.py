"""Finverse test bank only: one balance, then the link is deleted. Never accept an institution from a client."""
import http.client
import json
import re
import secrets
import time
import urllib.parse as url
from decimal import Decimal

from starling_gateway import Gateway

BANK="testbank"
# Two-decimal currencies only. VND, IDR and JPY need their own scale.
CURRENCIES={"HKD","SGD","MYR","PHP","USD","GBP","EUR"}

class Finverse(Gateway):
    callback_path="/finverse/callback"
    wait=30  # Seconds to wait for Finverse to fetch the accounts. Real banks can take minutes.

    def call(self,method,path,token=None,data=None,form=False):
        headers={"Accept":"application/json","User-Agent":"AsOf-Sandbox/1.0"}
        if token:
            headers["Authorization"]="Bearer "+token
        body=None
        if data is not None:
            headers["Content-Type"]="application/x-www-form-urlencoded" if form else "application/json"
            body=url.urlencode(data) if form else json.dumps(data)
        # Finverse serves its test bank from the production host. The app itself must stay a Test app.
        conn=http.client.HTTPSConnection("api.prod.finverse.net",timeout=8)
        try:
            conn.request(method,path,body=body,headers=headers)
            reply=conn.getresponse()
            raw=reply.read(524289)
            if not 200<=reply.status<300 or len(raw)>524288:
                raise OSError("Finverse request failed")
            return json.loads(raw,parse_float=Decimal)
        finally:
            conn.close()

    def customer(self):
        return self.call("POST","/auth/customer/token",data={"client_id":self.client,
            "client_secret":self.secret,"grant_type":"client_credentials"})["access_token"]

    def start(self,challenge,*,web=False):
        if not web:
            raise ValueError()
        ticket=super().start(challenge,web=True)
        link=self.call("POST","/link/token",self.customer(),{
            "client_id":self.client,"user_id":"asof-"+secrets.token_hex(8),"redirect_uri":self.redirect,
            "state":ticket["state"],"grant_type":"client_credentials","response_mode":"form_post",
            "response_type":"code","institution_id":BANK,"link_mode":"test",
            # The default calls the redirect address in the background and never returns the browser.
            "ui_mode":"auto_redirect",
            "products_requested":["ACCOUNTS"]})["link_url"]
        target=url.urlsplit(link)
        if target.scheme!="https" or not re.fullmatch(r"link\.[a-z]+\.finverse\.net",target.netloc):
            raise ValueError()
        return dict(ticket,url=link)

    # Called by finish once the ticket and verifier match.
    def tokens(self,*,code,redirect_uri,**_):
        data=self.call("POST","/auth/token",self.customer(),{"client_id":self.client,"code":code,
            "redirect_uri":redirect_uri,"grant_type":"authorization_code"},form=True)
        return {"access_token":data["access_token"]}

    def balance(self,token):
        try:
            until=time.monotonic()+self.wait
            while True:
                state=self.call("GET","/login_identity",token)
                if state["institution"]["institution_id"]!=BANK:
                    raise PermissionError()
                status=state["login_identity"].get("product_status",{}).get("accounts",{}).get("status")
                if status in ("SUCCESS","WARNING"):
                    break
                if status in ("ERROR","NOT_SUPPORTED","NOT_AVAILABLE") or time.monotonic()>until:
                    raise OSError("No accounts")
                time.sleep(2)
            for row in self.call("GET","/accounts",token)["accounts"]:
                value=row["balance"]
                if row["account_type"]["type"]!="DEPOSIT" or row.get("is_parent") or value["currency"] not in CURRENCIES:
                    continue
                minor=value["value"]*100
                if type(value["value"]) not in (Decimal,int) or int(minor)!=minor:
                    raise ValueError()
                return {"minor":int(minor),"currency":value["currency"]}
            raise OSError("No supported account")
        finally:
            # Removes the login and every record Finverse fetched with it.
            self.call("DELETE","/login_identity",token)
