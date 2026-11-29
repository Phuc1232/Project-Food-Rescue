# Kết nối Mobile Android với FoodRescue API

**Ngày:** 2026-11-29. Contract hiện tại: `docs/api/openapi.yaml` (143 paths, 159 operations, 31 tags). T9.2/T9.3 đã nghiệm thu qua full build ngày 2026-11-29; tài liệu mô tả backend, chưa kiểm thử APK Android thật. Kết quả kiểm chứng xem báo cáo từng task.

## 1. Địa chỉ và môi trường

Thiết lập khóa, mail local và bootstrap Admin theo [auth-setup.md](auth-setup.md). Kịch bản tạo Owner/Staff/menu/hộp và chạy đơn đầy đủ nằm trong [báo cáo T9.1](specs/t9-1-e2e-and-load-tests/03-implementation-control.txt), mục Swagger. Tài khoản/dữ liệu Testcontainers không tồn tại trong DB dev sau khi tests kết thúc.

| Môi trường | API root | Ghi chú |
|---|---|---|
| Android Emulator trên máy backend | `http://10.0.2.2:8080` | Thêm `/api/v1/...` cho request; HTTP chỉ ngoại lệ debug |
| Điện thoại thật cùng LAN | `http://<IP-LAN-máy-backend>:8080` | Máy/điện thoại cùng mạng, kiểm tra firewall; localhost trên điện thoại là điện thoại |
| Cloud | `https://<api-domain>` | Chứng chỉ hợp lệ; cấu hình staging/prod riêng |

Tách base URL theo build variant. Không bật trust-all certificates/hostname verifier hoặc HTTP trên release. Debug CA/cleartext exceptions giới hạn ở debug config theo https://developer.android.com/privacy-and-security/security-config. Không nhúng private keys, payOS secrets hay tài khoản DB trong APK.

Native Retrofit/OkHttp không bị CORS của trình duyệt; lỗi kết nối cần kiểm tra host/port/TLS/firewall. WebView hoặc web Admin cần CORS allowlist. Backend trong đợt T9.3 đã thêm PUT/Idempotency-Key; chỉ origin/header trong allowlist được chấp nhận. Xem báo cáo kiểm chứng trước khi tích hợp web.

Local DB trong `compose.yml` publish port 5430, trong khi `.env.example` ghi 5432: nếu dùng compose hiện tại, đặt `DB_URL=jdbc:postgresql://localhost:5430/foodrescue_db` trong cấu hình local. Không đổi port DB cloud dựa vào compose. Tests dùng Testcontainers riêng.

## 2. Đăng nhập và refresh

1. `POST /api/v1/auth/register`, nhập mã 6 số trong thư vào `POST /api/v1/auth/verify-email` `{email, code}`, rồi `POST /api/v1/auth/login`. Quên mật khẩu: `forgot-password` → `reset-password` `{email, code, newPassword}` (mật khẩu 12–128 ký tự). Sai mã 5 lần thì mã bị hủy.
2. Lưu an toàn cặp `{accessToken, expiresAt, refreshToken, refreshExpiresAt, tokenType}`; không ghi token vào log/URL hay backup không được bảo vệ.
3. Mỗi request cần auth dùng `Authorization: Bearer <accessToken>`. Phần lớn API tìm kiếm cũng yêu cầu đăng nhập.
4. Khi 401, chỉ một tiến trình refresh tại một thời điểm trên toàn app (single-flight). Request khác chờ cùng kết quả; trước khi refresh, kiểm tra token đã được request khác thay chưa. Sau refresh lưu cặp mới atomically, gửi lại request tối đa một lần.
5. Refresh token xoay mỗi lần dùng. Dùng lại token cũ có thể thu hồi cả session; không tự retry refresh với token cũ sau timeout chưa rõ kết quả. Khi refresh thất bại/phiên bị thu hồi, xóa token và yêu cầu đăng nhập lại.
6. `POST /api/v1/auth/logout` hoặc `/logout-all` theo màn hình quản lý phiên; không chỉ xóa giao diện đăng nhập.

## 3. Retry và dữ liệu

- Request ghi nghiệp vụ phải theo contract từng operation. Các API đặt đơn/hủy/bàn giao/no-show/khiếu nại có `Idempotency-Key`: tạo một UUID cho một ý định; retry giữ nguyên key **và payload**. Không tạo key mới sau timeout rồi tự coi request trước thất bại. Đóng hộp dùng `requestKey` trong body. Xem danh sách đầy đủ trong OpenAPI, không tự thêm field này vào mọi DTO.
- Retry có backoff và giới hạn; `429` đọc `Retry-After` (giây). Không lặp login/refresh/upload liên tục. Không tự retry mọi lỗi 4xx hoặc mọi POST.
- Tiền VND dùng số nguyên (`Long`/`BigDecimal`), không Float/Double. Giá và policy là snapshot; không tính lại tiền thanh toán từ menu hiện tại.
- Thời gian UTC ISO-8601, parse `Instant`/`OffsetDateTime`; chỉ đổi timezone khi hiển thị. Không cộng cứng +7 giờ vào request.
- DTO request strict: backend từ chối field lạ. Field nullable/enum phải bám schema; trường `version` dùng optimistic locking, khi conflict tải lại dữ liệu trước khi sửa.
- Phân trang: `content, page, size, totalElements, totalPages`; page bắt đầu 0, size <=100; sort whitelist tùy API.
- Upload `POST /api/v1/files`: multipart part `file`, MIME được kiểm bằng chữ ký file, không tin extension. File <=10MB, request mặc định <=12MB, whitelist JPEG/PNG/WebP/PDF. Dùng `fileId` trả về để gắn chứng từ/bằng chứng; không truy cập đường dẫn disk trực tiếp. Request tải file/ảnh được bảo vệ cũng cần Bearer token (cấu hình image loader phù hợp); không đưa token vào query URL.

## 4. Thanh toán, email và quay lại app

`POST /api/v1/orders/{orderId}/payment` trả `PaymentRequestView`: `checkoutUrl`, `qrCode`, `amount`, `expiresAt`, `orderStatus`. Mở URL nhận từ server bằng flow trình duyệt phù hợp. Quay về app hoặc trang return/cancel **không chứng minh thanh toán thành công**; gọi API trạng thái đơn/payment. Backend chỉ xác nhận từ giao dịch đã được xác minh.

Khi chờ kết quả, polling có giới hạn/backoff, dừng khi rời màn hình hoặc đơn đạt trạng thái kết thúc; tránh WorkManager chạy liên tục. Mất mạng hiển thị trạng thái đang xác minh, cho xem lại đơn; không tự chuyển sang CONFIRMED.

`PAYOS_RETURN_URL`, `PAYOS_CANCEL_URL` hiện là URL cấu hình server (xác minh email/đặt lại mật khẩu dùng mã 6 số nên không cần deep link). Trước cloud cần chốt HTTPS landing URL và Android App Links/package/signing certificate tương ứng. Hosting `assetlinks.json`, màn hình callback và lựa chọn Custom Tabs thuộc phần tích hợp Android/hosting; tài liệu này không khẳng định đã có deep link. Mã xác minh/đặt lại mật khẩu không được log hoặc đưa vào analytics.

Thông báo hiện tại là inbox/email: lấy `/api/v1/notifications` và đánh dấu đọc theo OpenAPI. Chưa có FCM; không giả định push background đã được triển khai. Đọc thông báo no-show có ý nghĩa nghiệp vụ mở cửa sổ phản ánh.

## 5. Hiển thị lỗi và kiểm thử kết nối

Lỗi API: `{code,message,requestId,timestamp,fieldErrors}`. Giữ `requestId` (header `X-Request-ID`) để gửi khi báo lỗi; server tự sinh id, không dùng id client để xác nhận danh tính.

| HTTP | Hành động ứng dụng |
|---|---|
| 400 | Hiển thị lỗi field/request; không retry nguyên payload |
| 401 | Single-flight refresh, nếu không được thì đăng nhập lại |
| 403 | Thiếu quyền hoặc scope; không refresh vòng lặp |
| 404 | Tài nguyên không có/không được phép thấy; cập nhật màn hình |
| 409 | Đọc `code`: hết hộp, policy/version thay đổi, chuyển luồng hủy cần xét duyệt, hoặc key dùng sai payload |
| 429 | Theo Retry-After, ngăn spam nút/request |
| 500/502/503 | Hiển thị trạng thái chưa rõ, lưu requestId; tra trạng thái trước khi retry nghiệp vụ ghi |

Smoke test trên emulator và thiết bị thật: login → me → search/detail → preview/place → payment → lấy lại trạng thái → pickup → notifications. Thử mất mạng sau POST, token hết hạn với nhiều request cùng lúc, upload quá cỡ, hết hộp và đổi policy. Các bước dùng tiền thật chỉ do người vận hành chủ động thực hiện sau khi cấu hình; automated tests dùng FakePaymentGateway.
