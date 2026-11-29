"""Store with a menu item, a DRAFT batch (no boxes yet) and an invited+accepted staff member. Prints JSON."""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_lib import *
sql("delete from auth_rate_limit")  # temp e2e DB only
tag = str(int(time.time()))
E = {k: f"e2e-{k}-{tag}@example.test" for k in ("owner", "admin", "staff", "customer")}
owner = user(E["owner"], "Chủ tiệm"); admin = user(E["admin"], "Admin"); staff = user(E["staff"], "Nhân viên"); user(E["customer"], "Khách")
make_admin(E["admin"]); store = store_for(owner, admin, tag)
s, item = call(f"/api/v1/stores/{store}/menu-items", "POST", {"name": "Bánh mì bơ", "categoryCode": "BAKERY", "listedPrice": 30000,
    "ingredients": "Bột mì, bơ", "safetyWarnings": "Có gluten"}, owner); assert s == 201, (s, item)
zone = zoneinfo.ZoneInfo("Asia/Ho_Chi_Minh"); day = datetime.datetime.now(zone).date() + datetime.timedelta(days=1)
at = lambda h: datetime.datetime.combine(day, datetime.time(h), zone).astimezone(datetime.timezone.utc).isoformat().replace("+00:00", "Z")
s, t = call(f"/api/v1/stores/{store}/box-templates", "POST", {"name": "Hộp bánh nhân viên", "categoryCode": "BAKERY", "description": "Bánh trong ngày",
    "safetyWarnings": "Có gluten", "defaultSellingPrice": 30000, "defaultMinimumValue": 60000}, owner); assert s == 201, (s, t)
s, bt = call(f"/api/v1/stores/{store}/sale-batches", "POST", {"templateId": t["id"], "orderDeadline": at(9), "pickupStartsAt": at(10), "pickupEndsAt": at(12)}, owner); assert s == 201, (s, bt)
s, inv = call(f"/api/v1/stores/{store}/staff", "POST", {"email": E["staff"], "permissions": ["MENU_VIEW", "BOX_PACK", "BOX_MANAGE", "PICKUP_HANDLE", "ORDER_VIEW", "NO_SHOW_CONFIRM"]}, owner); assert s == 201, (s, inv)
s, b = call(f"/api/v1/staff/assignments/{inv['assignmentId']}/accept", "POST", token=staff); assert s == 200, (s, b)
s, ow = call("/api/v1/auth/login", "POST", {"email": E["owner"], "password": PW})
print(json.dumps({"store": store, "batch": bt["id"], "menuItem": item["item"]["id"], "staff": E["staff"], "owner": E["owner"], "customer": E["customer"], "admin": E["admin"], "password": PW}))
