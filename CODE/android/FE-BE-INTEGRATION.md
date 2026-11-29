# Kết nối Android ↔ Backend

## Bật/tắt
- Mặc định app gọi API thật (`BuildConfig.USE_REMOTE_API = true`). Chạy bản demo offline: `./gradlew :app:assembleDebug -PUSE_REMOTE_API=false`.
- Địa chỉ API: debug `http://10.0.2.2:8080/` (emulator). Điện thoại thật: `-PAPI_BASE_URL=http://<IP-LAN>:8080/` và thêm IP vào `app/src/debug/res/xml/network_security_config.xml`.

## Đã nối
| Vai trò | Màn hình / repository Remote |
|---|---|
| Chung | Đăng ký → OTP email → đăng nhập, quên mật khẩu, khôi phục phiên, tự refresh token, vai trò từ `/accounts/me` |
| Khách | Tìm hộp/cửa hàng, đặt đơn (Idempotency-Key), QR payOS + trang thanh toán, chờ server xác nhận, mã nhận hàng, hủy đơn, khiếu nại |
| Staff | Đóng gói hộp (`requestKey`), bàn giao bằng mã của khách (server kiểm), sự cố, no-show, kiểm tra lại hộp / báo hộp không đạt |
| Owner | Hồ sơ đối tác + giấy tờ, sửa hồ sơ (tên/địa chỉ/vị trí qua yêu cầu thay đổi), tài khoản nhận tiền, menu + tài liệu giá, mẫu hộp, đợt bán, đơn + yêu cầu hủy, nhân viên, doanh thu/đối soát |
| Admin | Duyệt hồ sơ, khóa/mở cửa hàng, chặn đợt bán, khóa/mở tài khoản, khiếu nại, duyệt hoàn tiền, đối soát/chi trả, chính sách tài chính |

## Khác biệt / giới hạn đã biết
- Màn hình giữ ID kiểu `Int`; lớp Remote giữ UUID server bên cạnh (`stableIntId`).
- Số điện thoại khách, nhóm cửa hàng, tên người liên hệ, khu vực chỉ lưu trên máy (server không có trường).
- Món ăn: server không có ảnh/đơn vị (mặc định "suất"); tài liệu giá đã gửi không xóa được.
- Đợt bán: server không có "số lượng" — đợt bán số hộp đã đóng; đợt DRAFT vẫn đóng gói được (phải có hộp mới công khai).
- Hoàn tiền: admin chỉ duyệt số tiền trong app; xác nhận chuyển khoản (mã giao dịch + chứng từ) chưa có màn hình. Không có "từ chối" nghĩa vụ hoàn.
- Đối soát: chưa có màn tạo bảng đối soát mới; không hủy (VOID) được.
- Thông báo: API sẵn sàng nhưng app chưa có màn hình thông báo; ảnh bìa hộp chưa hiển thị.

## Kiểm thử
- Unit: `./gradlew :app:testDebugUnitTest` (MockWebServer cho tầng mạng, ánh xạ DTO, luồng ViewModel).
- E2E JVM với backend thật (opt-in), không đụng DB dev:
  1. `docker run -d --name fr-fe-e2e-db -e POSTGRES_DB=foodrescue_e2e -e POSTGRES_USER=e2e -e POSTGRES_PASSWORD=e2e-only -p 5441:5432 postgres:16-alpine3.22`
  2. Backend: trong `CODE/backend` đặt `DB_URL=jdbc:postgresql://localhost:5441/foodrescue_e2e DB_USER=e2e DB_PASSWORD=e2e-only PORT=8081 PAYMENT_GATEWAY=fake`
     (kèm các khóa trong `.env`), chạy `sh ./gradlew --no-daemon bootRun --args="--spring.profiles.active=dev"`; Mailpit ở `:8025`.
  3. Dựng dữ liệu: `python3 CODE/android/scripts/e2e/setup_staff.py > /tmp/staff.json` (tương tự `setup_offer.py`, `setup_owner.py`, `setup_admin.py`).
  4. `FOODRESCUE_E2E_BASE_URL=http://localhost:8081/ FOODRESCUE_E2E_SETUP=/tmp/staff.json ./gradlew :app:testDebugUnitTest --tests '*RemoteStaffE2ETest'`
     (khách: thêm `FOODRESCUE_E2E_CUSTOMER_EMAIL`, `FOODRESCUE_E2E_PASSWORD`, `FOODRESCUE_E2E_BATCH_ID` từ `setup_offer.py`).
  Script xóa bảng `auth_rate_limit` và dời giờ nhận đơn bằng SQL — **chỉ dùng cho DB tạm này**.
- UI (Compose, cần emulator): `./gradlew :app:connectedDebugAndroidTest`.
