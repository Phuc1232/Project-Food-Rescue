"""Shared helpers for the opt-in live-backend E2E seeds (backend on :8081, Mailpit on :8025, DB container fr-fe-e2e-db)."""
import json, re, subprocess, sys, time, uuid, urllib.request, urllib.error, datetime, zoneinfo
API = "http://localhost:8081"; MAIL = "http://localhost:8025"; PW = "Long-password-123!"

def business_zone():
    try:
        return zoneinfo.ZoneInfo("Asia/Ho_Chi_Minh")
    except zoneinfo.ZoneInfoNotFoundError:
        # Vietnam uses UTC+7 without daylight saving for the test dates; Windows Python may lack tzdata.
        return datetime.timezone(datetime.timedelta(hours=7), "Asia/Ho_Chi_Minh")

def call(path, method="GET", body=None, token=None, headers=None, raw=None, ctype="application/json"):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(API + path, data=data, method=method)
    if data is not None: req.add_header("Content-Type", ctype)
    if token: req.add_header("Authorization", "Bearer " + token)
    for k, v in (headers or {}).items(): req.add_header(k, v)
    try:
        with urllib.request.urlopen(req) as r: txt = r.read().decode(); return r.status, (json.loads(txt) if txt else None)
    except urllib.error.HTTPError as e:
        txt = e.read().decode(); return e.code, (json.loads(txt) if txt.startswith("{") else txt)
def code_for(email, subject):
    for _ in range(60):
        with urllib.request.urlopen(f"{MAIL}/api/v1/search?query=to:{email}") as r: msgs = json.loads(r.read())["messages"]
        m = next((m for m in msgs if subject in m["Subject"]), None)
        if m:
            with urllib.request.urlopen(f"{MAIL}/api/v1/message/{m['ID']}") as r: return re.search(r"\b(\d{6})\b", json.loads(r.read())["Text"]).group(1)
        time.sleep(0.25)
    raise SystemExit("no mail for " + email)
def sql(q):
    return subprocess.run(["docker", "exec", "fr-fe-e2e-db", "psql", "-U", "e2e", "-d", "foodrescue_e2e", "-tAc", q], check=True, capture_output=True, text=True).stdout.strip()
def user(email, name):
    s, b = call("/api/v1/auth/register", "POST", {"email": email, "password": PW, "displayName": name}); assert s == 201, (s, b)
    s, b = call("/api/v1/auth/verify-email", "POST", {"email": email, "code": code_for(email, "xác minh")}); assert s == 204, (s, b)
    s, b = call("/api/v1/auth/login", "POST", {"email": email, "password": PW}); assert s == 200, (s, b); return b["accessToken"]
def upload(token, name):
    boundary = uuid.uuid4().hex; content = b"%PDF-1.4\n" + b"0" * 200 + b"\n%%EOF\n"
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{name}\"\r\nContent-Type: application/pdf\r\n\r\n").encode() + content + f"\r\n--{boundary}--\r\n".encode()
    s, b = call("/api/v1/files", "POST", token=token, raw=body, ctype=f"multipart/form-data; boundary={boundary}"); assert s == 201, (s, b); return b["id"]

def store_for(owner, admin, tag, upload_fn=None):
    s, app = call("/api/v1/partner-applications", "POST", {"storeName": f"Tiệm E2E {tag}", "address": "12 Lê Lợi, Phường Sài Gòn, Quận 1, TP.HCM", "wardCode": "26740", "latitude": 10.7769, "longitude": 106.7009,
        "timezone": "Asia/Ho_Chi_Minh", "contactPhone": "0901234567", "businessDescription": "Bánh mì, bánh ngọt",
        "openingHours": [{"dayOfWeek": d, "opensAt": "00:00", "closesAt": "23:59"} for d in range(1, 8)],
        "documents": [{"type": "BUSINESS_REGISTRATION", "fileId": upload(owner, "dkkd.pdf")}, {"type": "FOOD_SAFETY", "fileId": upload(owner, "attp.pdf")}]}, owner)
    assert s == 201, (s, app)
    s, b = call(f"/api/v1/admin/partner-applications/{app['current']['id']}/decision", "POST", {"decision": "APPROVE"}, admin); assert s == 200, (s, b)
    return app["store"]["id"]
def make_admin(email):
    sql(f"insert into account_role(id,created_at,updated_at,version,account_id,role) select '{uuid.uuid4()}',now(),now(),0,id,'ADMIN' from account where login_identifier='{email}'")
