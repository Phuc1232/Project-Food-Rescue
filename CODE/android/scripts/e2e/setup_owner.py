"""Owner without store + admin + customer + would-be staff (all verified). Prints JSON."""
import sys, os; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_lib import *
sql("delete from auth_rate_limit")  # temp e2e DB only
tag = str(int(time.time()))
E = {k: f"e2e-{k}-{tag}@example.test" for k in ("owner", "admin", "customer", "helper")}
for k, v in E.items(): user(v, k.capitalize())
make_admin(E["admin"])
print(json.dumps({**E, "password": PW}))
