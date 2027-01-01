"""Finverse test bank only: one sign-in, one read, then the link is deleted. Never accept an institution from a client.

Finverse can refresh in the background only by storing the customer's bank login, so every read needs a new sign-in."""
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

    def start(self,challenge,identifiers=False,*,web=False):
        if identifiers:
            raise ValueError()
        ticket=super().start(challenge,web=web)
        link=self.call("POST","/link/token",self.customer(),{
            "client_id":self.client,"user_id":"asof-"+secrets.token_hex(8),"redirect_uri":self.redirect,
            "state":ticket["state"],"grant_type":"client_credentials","response_mode":"form_post",
            "response_type":"code","institution_id":BANK,"link_mode":"test",
            # The default calls the redirect address in the background and never returns the browser.
            "ui_mode":"auto_redirect",
            # The app also saves the account number and the holder's name. The web check shows neither.
            "products_requested":["ACCOUNTS"] if web else ["ACCOUNTS","ACCOUNT_NUMBERS","IDENTITY"]})["link_url"]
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
        return self.accounts(token)[0]

    def accounts(self,token,details=False):
        try:
            until=time.monotonic()+self.wait
            done=("SUCCESS","WARNING")
            while True:
                state=self.call("GET","/login_identity",token)
                if state["institution"]["institution_id"]!=BANK:
                    raise PermissionError()
                products=state["login_identity"].get("product_status",{})
                status=[products.get(name,{}).get("status") for name in
                        (("accounts","account_numbers","identity") if details else ("accounts",))]
                late=time.monotonic()>until
                failed=[value in ("ERROR","NOT_SUPPORTED","NOT_AVAILABLE") for value in status]
                # The balance and number are required. The name is not.
                if any(failed[:2]) or (late and any(value not in done for value in status[:2])):
                    raise OSError("No accounts")
                if late or all(value in done or bad for value,bad in zip(status,failed)):
                    break
                time.sleep(2)
            names=[]
            if details and status[2] in done:
                names=self.call("GET","/identity",token)["identity"].get("names",[])
            found=[]
            for row in self.call("GET","/accounts",token)["accounts"]:
                value=row["balance"]
                if row["account_type"]["type"]!="DEPOSIT" or row.get("is_parent") or value["currency"] not in CURRENCIES:
                    continue
                minor=value["value"]*100
                if type(value["value"]) not in (Decimal,int) or int(minor)!=minor:
                    raise ValueError()
                item={"minor":int(minor),"currency":value["currency"]}
                if details:
                    # Finverse's own account id changes at each sign-in. The number does not.
                    key=row["account_id"]
                    if not re.fullmatch(r"[A-Za-z0-9_-]{1,64}",key):
                        raise ValueError()
                    item["number"]=self.call("GET","/account_numbers/"+key,token)["account_number"]["number"]
                    # Several names can share one login. Save one only when it is the only name for this account.
                    holders={name["full_name"] for name in names if key in (name.get("account_ids") or [])}
                    item["holder"]=holders.pop() if len(holders)==1 else ""
                found.append(item)
            if not found:
                raise OSError("No supported account")
            return found
        finally:
            # Removes the login and every record Finverse fetched with it.
            self.call("DELETE","/login_identity",token)
