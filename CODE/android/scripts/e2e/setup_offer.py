"""Seed an orderable offer (3 packed boxes, published batch). Prints JSON."""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_lib import *
sql("delete from auth_rate_limit")
tag = str(int(time.time()))
owner_email, admin_email, customer_email = f"e2e-owner-{tag}@example.test", f"e2e-admin-{tag}@example.test", f"e2e-customer-{tag}@example.test"
owner = user(owner_email, "Chủ tiệm E2E"); admin = user(admin_email, "Admin E2E"); user(customer_email, "Khách E2E")
sql(f"insert into account_role(id,created_at,updated_at,version,account_id,role) select '{uuid.uuid4()}',now(),now(),0,id,'ADMIN' from account where login_identifier='{admin_email}'")
s, app = call("/api/v1/partner-applications", "POST", {"storeName": f"Tiệm E2E {tag}", "address": "12 Lê Lợi, Phường Sài Gòn, Quận 1, TP.HCM", "wardCode": "26740", "latitude": 10.7769, "longitude": 106.7009,
    "timezone": "Asia/Ho_Chi_Minh", "contactPhone": "0901234567", "businessDescription": "Bánh mì, bánh ngọt",
    "openingHours": [{"dayOfWeek": d, "opensAt": "06:00", "closesAt": "21:00"} for d in range(1, 8)],
    "documents": [{"type": "BUSINESS_REGISTRATION", "fileId": upload(owner, "dkkd.pdf")}, {"type": "FOOD_SAFETY", "fileId": upload(owner, "attp.pdf")}]}, owner)
assert s == 201, (s, app); store = app["store"]["id"]
s, b = call(f"/api/v1/admin/partner-applications/{app['current']['id']}/decision", "POST", {"decision": "APPROVE"}, admin); assert s == 200, (s, b)
zone = business_zone(); day = datetime.datetime.now(zone).date() + datetime.timedelta(days=1)
at = lambda h: datetime.datetime.combine(day, datetime.time(h), zone).astimezone(datetime.timezone.utc).isoformat().replace("+00:00", "Z")
s, t = call(f"/api/v1/stores/{store}/box-templates", "POST", {"name": "Hộp bánh E2E", "categoryCode": "BAKERY", "description": "Bánh trong ngày",
    "safetyWarnings": "Có gluten", "defaultSellingPrice": 30000, "defaultMinimumValue": 60000}, owner); assert s == 201, (s, t)
s, bt = call(f"/api/v1/stores/{store}/sale-batches", "POST", {"templateId": t["id"], "orderDeadline": at(9), "pickupStartsAt": at(10), "pickupEndsAt": at(12)}, owner); assert s == 201, (s, bt)
for i in range(3):
    bid = uuid.uuid4()
    sql(f"""insert into physical_box(id,created_at,version,updated_at,store_id,current_batch_id,box_code,packed_by_id,packed_at,total_listed_value,safe_until,storage_instructions,safety_warnings,status)
      select '{bid}',now(),0,now(),'{store}','{bt['id']}','BX-{str(bid)[:8]}',id,now(),70000,now()+interval '3 days','Ngăn mát','Có gluten','AVAILABLE' from account where login_identifier='{owner_email}'""")
s, b = call(f"/api/v1/stores/{store}/sale-batches/{bt['id']}/status", "POST", {"action": "PUBLISH"}, owner); assert s == 200, (s, b)
print(json.dumps({"customerEmail": customer_email, "password": PW, "batchId": bt["id"], "storeId": store, "ownerEmail": owner_email, "adminEmail": admin_email}))
