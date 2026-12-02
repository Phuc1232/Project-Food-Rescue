"""Owner with a SUBMITTED application (not approved), admin, customer. Prints JSON."""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_lib import *
sql("delete from auth_rate_limit")  # temp e2e DB only
tag = str(int(time.time()))
E = {k: f"e2e-{k}-{tag}@example.test" for k in ("owner", "admin", "customer")}
owner = user(E["owner"], "Chủ tiệm"); user(E["admin"], "Admin"); user(E["customer"], "Khách hàng")
make_admin(E["admin"])
s, app = call("/api/v1/partner-applications", "POST", {"storeName": f"Tiệm Admin {tag}", "address": "12 Lê Lợi, Phường Sài Gòn, Quận 1, TP.HCM", "wardCode": "26740", "latitude": 10.7769, "longitude": 106.7009,
    "timezone": "Asia/Ho_Chi_Minh", "contactPhone": "0901234567", "businessDescription": "Bánh mì",
    "openingHours": [{"dayOfWeek": d, "opensAt": "00:00", "closesAt": "23:59"} for d in range(1, 8)],
    "documents": [{"type": "BUSINESS_REGISTRATION", "fileId": upload(owner, "dkkd.pdf")}, {"type": "FOOD_SAFETY", "fileId": upload(owner, "attp.pdf")}]}, owner)
assert s == 201, (s, app)
print(json.dumps({**E, "password": PW, "store": app["store"]["id"], "storeName": f"Tiệm Admin {tag}"}))
