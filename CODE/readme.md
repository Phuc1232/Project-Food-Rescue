# FoodRescue

FoodRescue gồm ứng dụng Android Kotlin/Jetpack Compose và API Spring Boot/Kotlin, PostgreSQL. Android mặc định dùng API thật (`USE_REMOTE_API=true`). API `/api/v1` cung cấp xác thực JWT, quản lý cửa hàng/nhân viên, đóng hộp, đặt hàng, thanh toán payOS, bàn giao, No-show, khiếu nại, hoàn tiền và đối soát.

## Chạy backend

Các lệnh bên dưới bắt đầu từ thư mục `CODE` của bản clone. Cấu hình JDK 21 và khởi động Docker trước khi chạy backend. Nếu cần các tài khoản khách, nhân viên, chủ cửa hàng và Admin để thử trên điện thoại, làm theo [hướng dẫn dữ liệu demo](backend/dev/seed/README.md).

Yêu cầu JDK 21 và Docker. Trong `backend/`, sao chép `.env.example` thành `.env`, điền cấu hình xác thực theo [hướng dẫn](backend/docs/auth-setup.md), các key ring pickup/payout và mật khẩu database. Không đưa khóa thật vào Git.

```powershell
cd backend
$env:DB_PASSWORD = '<local-password>'
$env:DB_URL = 'jdbc:postgresql://localhost:5430/foodrescue_db'
docker compose up -d db
.\gradlew.bat bootRun --args='--spring.profiles.active=dev'
```

Compose công bố PostgreSQL ở cổng **5430**; `application.yml` mặc định dùng 5432, vì vậy cần đặt `DB_URL` như trên. Flyway tự chạy migration khi khởi động; Hibernate kiểm tra schema. API mặc định ở cổng 8080.

Dùng `PAYMENT_GATEWAY=fake` để phát triển. Để tích hợp payOS, đặt `PAYMENT_GATEWAY=payos`, `PAYOS_CLIENT_ID`, `PAYOS_API_KEY`, `PAYOS_CHECKSUM_KEY`, return/cancel URL trong môi trường backend. Cấu hình webhook theo [tài liệu backend](backend/README.md); URL phải truy cập được từ payOS và khóa checksum phải khớp kênh thanh toán. Khoản hoàn được xử lý theo quy trình quản trị viên và đối chiếu chuyển khoản.

## Chạy Android

Mở `android/` trong Android Studio, cài SDK theo `android/app/build.gradle.kts` (compile/target SDK 37), cập nhật `android/local.properties` theo SDK cục bộ. Namespace `com.foodrescue.app`, application ID `com.example.foodrescue`.

```powershell
cd android
.\gradlew.bat assembleDebug testDebugUnitTest
# Chế độ demo cục bộ
.\gradlew.bat assembleDebug -PUSE_REMOTE_API=false
```

Emulator mặc định gọi `http://10.0.2.2:8080/`. Cấu trúc mã gồm `app` (điều hướng/phiên), `core` (HTTP, lưu trữ, giao diện), `feature` (nghiệp vụ), `dashboard` (Customer, Owner, Staff, Admin) và `di` (cung cấp repository/viewmodel).

### Điện thoại thật qua ADB

Chế độ này dùng để phát triển trên máy của từng người. Để phát hành APK dùng qua Internet, triển khai backend ở một địa chỉ HTTPS mà các thiết bị truy cập được, rồi đặt `API_BASE_URL` thành URL đó khi build bản release.

Chạy backend trên máy tính ở cổng 8080. Bật USB debugging trên điện thoại và kết nối bằng ADB. Trong `CODE/android`, dùng serial của điện thoại ở dòng có trạng thái `device` để chuyển tiếp cổng và cài APK debug.

```powershell
adb devices -l
$serial = '<serial-điện-thoại>'
adb -s $serial reverse tcp:8080 tcp:8080
.\gradlew.bat :app:assembleDebug '-PAPI_BASE_URL=http://127.0.0.1:8080/'
adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
```

Mở FoodRescue trên điện thoại. Nếu kết nối lại thiết bị, kiểm tra chuyển tiếp bằng `adb -s $serial reverse --list`. Để dùng Wi-Fi LAN trực tiếp, đặt `API_BASE_URL` thành địa chỉ máy chạy backend và thêm host đó vào danh sách HTTP của `android/app/src/debug/res/xml/network_security_config.xml` trong bản làm việc của bạn.

## Kiểm thử

```powershell
cd backend
.\gradlew.bat test
cd ../android
.\gradlew.bat testDebugUnitTest
```

Để chạy bộ kiểm thử giao diện trên thiết bị đã chọn ở trên, dùng cùng thư mục `CODE/android` và cùng giá trị `$serial`. Hai APK phải được build từ cùng bản mã nguồn.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest '-PAPI_BASE_URL=http://127.0.0.1:8080/'
adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
adb -s $serial install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $serial shell am instrument -w com.example.foodrescue.test/androidx.test.runner.AndroidJUnitRunner
```

Backend có unit/contract/workflow tests, các bài tích hợp dùng PostgreSQL Testcontainers và cần Docker. Android có unit tests và các bài `Remote*E2ETest` chạy khi đặt `FOODRESCUE_E2E_BASE_URL` và `FOODRESCUE_E2E_SETUP`; xem [E2eSupport](android/app/src/test/java/com/foodrescue/app/e2e/E2eSupport.kt) để chuẩn bị dữ liệu. Chạy unit test thông thường không thay thế nghiệm thu backend live hay kiểm tra UI trên thiết bị.

## Chính sách tài chính

Theo phương án A trong [PLANNING.md](PLANNING.md), schema hiện tại giữ nguyên: Admin chỉnh hoa hồng, tỷ lệ giữ lại No-show và điều khoản hủy/hoàn dạng văn bản; cửa sổ tranh chấp 48 giờ. Android hiển thị nội dung từ server. Các trường số phút trong chế độ demo không phải cấu hình được lưu trên backend.

## Các kết nối đã bổ sung

Tài khoản khách có danh sách phiên đăng nhập và thu hồi từng phiên. Màn đặt hộp gọi preview để kiểm tra giá, tồn kho, giờ nhận và điều khoản trước xác nhận. Yêu cầu hủy cần xét duyệt cho phép đính kèm tối đa 5 ảnh/PDF, mỗi tệp tối đa 10 MB.

Tìm kiếm gọi server với từ khóa tối đa 100 ký tự, vị trí/bán kính, mã nhóm món, khoảng giá, sắp xếp và số trang. Backend tìm từ khóa trong tên hộp/cửa hàng/nhóm món; ký tự wildcard được xử lý như văn bản thường. Bản đồ lấy cửa hàng theo biên camera; với vùng lớn hơn 2 × 2 độ, người dùng cần phóng to.

## Tài chính chi tiết và live E2E

Owner mở **Doanh thu → Sổ cái & đối soát** để xem từng kỳ, khoản đang giữ, lệnh chi và sổ cái từng đơn. **Cửa hàng → Lịch sử cửa hàng** đọc nhật ký từ server. Admin mở một giao dịch để tải chi tiết thanh toán, dòng tiền của đơn và các bút toán; nút **Đối chiếu bút toán sổ cái** ghi lại những sự kiện tài chính chưa được hạch toán, tách với đối soát trạng thái payOS. Chi tiết yêu cầu đổi thông tin cửa hàng được tải lại trước khi ra quyết định.

Có thể chạy toàn bộ 12 kịch bản repository live E2E trên database và Mailpit tạm bằng Docker, Python 3.10+, OpenSSL và JDK 21:

```powershell
.\backend\gradlew.bat -p backend bootJar
python android/scripts/e2e/run_suite.py
# Chạy lại một kịch bản khi cần
python android/scripts/e2e/run_suite.py --classes RemotePlanningE2ETest
```

Runner cần các cổng 8081, 5439, 8025, 1026 còn trống; từ chối dùng lại container có sẵn. Runner tạo khóa JWT/key ring tạm, dùng cổng thanh toán fake và chỉ gửi thư vào Mailpit cục bộ. Báo cáo JUnit và log lưu trong `tmp/live-e2e-*/`; khi hoàn tất, runner dừng backend và xóa đúng container mà nó tạo. Dữ liệu seed/khóa riêng tạm được dọn sau lượt chạy. Nghiệm thu trực quan giao diện cần thiết bị hoặc emulator Android riêng.
