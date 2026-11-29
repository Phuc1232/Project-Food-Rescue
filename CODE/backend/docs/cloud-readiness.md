# Chuẩn bị backend FoodRescue lên cloud

**Ngày:** 2026-11-29. Phạm vi đợt hiện tại T9.1–T9.3. Đây là checklist chuẩn bị, chưa phải bằng chứng đã deploy hoặc sẵn sàng production.

## 1. Ranh giới ứng dụng và hạ tầng

| Hạng mục | Yêu cầu trước khi vận hành | Phần thực hiện |
|---|---|---|
| API Android | HTTPS domain, certificate hợp lệ, timeout/limit và callback URL | Tài liệu ở T9.3; edge/hosting ở T9.5 |
| Dữ liệu | PostgreSQL bền vững; Flyway chạy kiểm soát, ddl-auto validate | Nền đã có; deploy ở T9.5 |
| Files | Mount persistent volume ngoài source vào FILE_STORAGE_DIR | LocalDiskFileStorage hiện tại; provision ở T9.5 |
| Bí mật | Secret injection và key files mount read-only; không bake vào image | Hướng dẫn ở T9.3; hạ tầng ở T9.5 |
| Quan sát | Structured stdout, metrics có ACL, health/readiness | Triển khai T9.2, cần kiểm chứng trước dùng |
| Backup | DB + files + key recovery, restore thử DB trống, retention | T9.4 |
| Build/release | Dockerfile non-root, image/OS scan, CI, staging smoke/rollback | T9.5 |

## 2. Cấu hình bắt buộc

- Active profile `prod`. Production dùng payOS và yêu cầu credentials hợp lệ; không dùng profile prod để mô phỏng tiền thật trong automated tests.
- `DB_URL/DB_USER/DB_PASSWORD`: database cloud riêng staging/prod, kết nối private/TLS theo provider; pool vừa giới hạn kết nối DB và số replicas. Không dùng mật khẩu dev mặc định.
- `JWT_PRIVATE_KEY_LOCATION/JWT_PUBLIC_KEY_LOCATION/JWT_KEY_ID/JWT_ISSUER/JWT_AUDIENCE`, `RATE_LIMIT_KEY_SECRET`: key ngoài repo, phân quyền file; giữ stable qua restart/replica để phiên không hỏng ngoài dự kiến.
- `PICKUP_CODE_ACTIVE_KEY_ID/PICKUP_CODE_KEYS`, `PAYOUT_ACCOUNT_ACTIVE_KEY_ID/PAYOUT_ACCOUNT_KEYS`: key rings độc lập. Rotation giữ key cũ còn cần giải mã; backup dữ liệu thiếu key không phục hồi được các trường mã hóa.
- `PAYOS_CLIENT_ID/PAYOS_API_KEY/PAYOS_CHECKSUM_KEY`: secret server; webhook HTTPS `/api/v1/payments/webhooks/payos`; callback URL khớp flow Android đã chốt. Không đặt khóa ở APK.
- SMTP production/TLS, MAIL_FROM và AUTH_ACTION_BASE_URL có domain hợp lệ; thử verify/reset/mail delivery ở staging có kiểm soát.
- `FILE_STORAGE_DIR` persistent, FILE_MAX_SIZE/FILE_MAX_REQUEST_SIZE khớp reverse proxy và client; `.env.example` chỉ chứa placeholder.

## 3. Edge proxy và scale

Backend hiện `server.forward-headers-strategy: none`. Không đổi thành tin mọi forwarded header. Đặt app trong private network, chỉ proxy truy cập; cấu hình TLS termination/HSTS tại edge, bảo đảm không truy cập app bypass HTTPS qua public port. `TRUSTED_PROXY_CIDRS` chỉ CIDR proxy thực tế, để rate limit lấy IP đúng; không khai báo 0.0.0.0/0 để tiện.

Health probes `/actuator/health/liveness`, `/readiness`: liveness không phụ thuộc DB; readiness có DB, không xuất details. Metrics chỉ dành cho vận hành, cần adapter hoặc danh tính scrape phù hợp khi tích hợp hệ thống giám sát. Không expose env/heapdump/configprops/SQL logs qua public internet. Swagger bị khóa trong prod.

File hiện lưu đĩa local theo D4: nhiều replicas cần cùng storage bền vững phù hợp hoặc adapter object storage được thiết kế riêng; không scale ngang với disk riêng rồi giả định mọi replica đọc được file. Kiểm tra cơ chế DB locks/leases/idempotency của jobs khi tăng replicas; metrics counter theo process, gauges DB phản ánh tập dữ liệu chung, không cộng gauges giống nhau của các replicas thành tổng nghiệp vụ.

## 4. Điều kiện hoàn tất

- T9.1 E2E/load, T9.2 monitoring và T9.3 security reports có bằng chứng đạt trên mã cuối.
- Test tải lại trên cấu hình staging thực tế: kết quả local Testcontainers không chứng minh p95 cloud hoặc SLA tháng.
- Không còn finding high/critical chưa đánh giá/xử lý; audit runtime/library và image/OS có timestamp.
- T9.4 restore drill đạt, bao gồm DB/files/keys.
- T9.5 build/deploy/staging HTTPS và Android device smoke đạt; webhook/mail kết nối được, rollback có người chịu trách nhiệm.

Chưa chọn cloud provider, chưa tạo tài nguyên tính phí, chưa dựng CI hoặc triển khai môi trường công khai trong phạm vi T9.1–T9.3.
