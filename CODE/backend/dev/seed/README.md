# Dữ liệu mẫu PostgreSQL FoodRescue

Bộ dữ liệu dành cho database local/test đã chạy Flyway **V1–V27**. Không đưa vào migration và không tự chạy trong production. `demo.sql` chạy được bằng psql hoặc Query Tool của pgAdmin/DBeaver; toàn bộ dữ liệu nằm trong một transaction. Không xóa dữ liệu có sẵn, không tắt trigger lịch sử. Chạy lại sẽ bỏ qua toàn bộ seed v1, không đặt lại mật khẩu, trạng thái hay ngày giờ.

## Chạy nhanh trên Windows

Từ thư mục `CODE`, sau khi database Compose và backend đã khởi động thành công ít nhất một lần để tạo schema:

```powershell
# Terminal chạy backend: nạp thêm khóa demo rồi khởi động lại backend.
. ./backend/dev/seed/demo-env.ps1
# Giữ cấu hình DB/JWT/RATE_LIMIT_KEY_SECRET hiện có theo backend/docs/auth-setup.md.
cd backend
./gradlew.bat bootRun --args="--spring.profiles.active=dev"
```

Trong terminal thứ hai, từ `CODE`:

```powershell
./backend/dev/seed/seed-demo.ps1
```

Mặc định: container `foodrescue_db_container`, DB `foodrescue_db`, user `foodrescue`, thư mục file `$HOME/.foodrescue/files`. Nếu backend có `FILE_STORAGE_DIR` riêng, phải truyền đúng thư mục:

```powershell
./backend/dev/seed/seed-demo.ps1 -Container foodrescue_db_container -Database foodrescue_db -User foodrescue -FileStorageDir 'C:/path/to/backend/uploads'
```

PostgreSQL cài trực tiếp hoặc dùng pgAdmin: mở `demo.sql`, chạy trên DB đã migrate. Sao chép `assets/demo-document.pdf` tới 6 đường dẫn `fileStorage[].relativePath` trong `manifest.json`, tính từ thư mục `FILE_STORAGE_DIR` của backend. Đây là cấu trúc `<2 ký tự>/<2 ký tự>/<storage_key 64 ký tự>` của LocalDiskFileStorage. Script PowerShell ở trên tự thực hiện việc này. Có thể kiểm tra SQL bằng:

```powershell
psql -h localhost -p 5430 -U foodrescue -d foodrescue_db -v ON_ERROR_STOP=1 -f ./backend/dev/seed/demo.sql
psql -h localhost -p 5430 -U foodrescue -d foodrescue_db -v ON_ERROR_STOP=1 -f ./backend/dev/seed/verify.sql
```

Các khóa `demo-v1` và mật khẩu bên dưới là thông tin công khai chỉ phục vụ demo. `demo-env.ps1` giữ các khóa khác có sẵn, thêm khóa demo để đọc mã nhận hàng/tài khoản chi trả mẫu; backend phải được khởi động lại sau khi nạp. Script chọn payment `fake` và tắt email thông báo. Không cấu hình payOS thật để thử bộ này. Giao dịch mẫu trong SQL không tồn tại tại cổng thanh toán thật hoặc bộ nhớ fake gateway; để thử tạo link/thanh toán, tạo đơn mới trong app.

## Tài khoản

Mật khẩu chung: **`Demo-foodrescue-123!`**. Tài khoản đã xác minh email; hash Argon2id đúng cấu hình backend.

| Email | Dùng để kiểm tra |
| --- | --- |
| `admin@demo.foodrescue.test` | Admin: hồ sơ đối tác, đổi thông tin, khiếu nại, thanh toán, hoàn tiền, sổ cái, đối soát |
| `customer@demo.foodrescue.test` | Customer có 9 đơn ở các trạng thái khác nhau |
| `customer2@demo.foodrescue.test` | Customer mới, chưa có đơn |
| `owner1@demo.foodrescue.test` | Tiệm bánh Cô Ba: menu, tài liệu giá, đóng hộp, vận hành, nhân viên, tài chính |
| `owner2@demo.foodrescue.test` | Cơm nhà An, Quận 3 |
| `owner3@demo.foodrescue.test` | Rau xanh Thảo Điền, TP Thủ Đức |
| `owner4@demo.foodrescue.test` | Trà bánh Bình Thạnh |
| `owner5@demo.foodrescue.test` | Hồ sơ đối tác đang chờ duyệt |
| `owner6@demo.foodrescue.test` | Cửa hàng tạm khóa |
| `staff@demo.foodrescue.test` | Nhân viên ACTIVE ở tiệm bánh, đủ 6 quyền Staff |
| `invited@demo.foodrescue.test` | Lời mời INVITED để thử chấp nhận/từ chối/thu hồi |
| `revoked@demo.foodrescue.test` | Nhân viên đã thu hồi quyền |
| `newowner@demo.foodrescue.test` | Chưa có cửa hàng, dùng thử đăng ký đối tác |
| `locked@demo.foodrescue.test` | Tài khoản bị khóa, không đăng nhập được trước khi Admin mở khóa |

## Kịch bản có sẵn

- 6 cửa hàng TP.HCM, 4 cửa hàng hoạt động, 4 nhóm món và khoảng giá 25.000–40.000đ để thử tìm kiếm, lọc, bản đồ.
- Mỗi cửa hàng hoạt động có menu, bảng giá PDF, mẫu hộp, phiên OPEN tương lai, OPEN trong giờ nhận, ENDED, DRAFT và PAUSED. Có 64 hộp AVAILABLE cùng các hộp gắn với đơn. PDF là tài liệu giả lập có đánh dấu DEMO, dùng chung cho hồ sơ và bằng chứng.
- `DEMO-ORD-001`: chờ thanh toán, còn thời gian giữ hộp khi vừa seed; `002`: đã xác nhận, chưa đến giờ nhận; `003`: đã xác nhận và đang trong giờ nhận; `004`: hoàn tất; `005`: hoàn tất và có khiếu nại OPEN; `006`: cửa hàng hủy, đã hoàn 30.000đ; `007`: NO_SHOW, có khoản hoàn APPROVED chưa chi; `008`: hết hạn; `009`: PENDING_NO_SHOW để Staff xác nhận.
- Mã nhận hàng `002`: **`DEMA000000000002`**; `003`: **`DEMA000000000003`**. Đơn `003` dùng thử xác minh và bàn giao ngay. Mã đọc được khi backend có key `demo-v1`.
- `DEMO-SET-001`: kỳ đối soát đã chi giả lập, có dòng sổ cái và lệnh chi VERIFIED. `DEMO-SET-002`: kỳ nháp để thử xây dựng lại/đối soát. Tài khoản ngân hàng `0000000000` hoàn toàn giả, không chuyển tiền vào số này. Kỳ nháp cần rebuild từ API trước khi xác nhận để backend chụp fingerprint mới.
- Có yêu cầu đổi tên cửa hàng PENDING, lịch sử cửa hàng, thông báo trong inbox, bằng chứng PDF và danh sách nhân viên ACTIVE/INVITED/REVOKED.

Giá trị tài chính lấy từ phiên bản chính sách hiện có trong DB. Với chính sách mặc định 10% hoa hồng và 50% giữ lại No-show: đơn 30.000đ có hoa hồng 3.000đ, cửa hàng nhận 27.000đ, No-show giữ 15.000đ và hoàn 15.000đ. Đơn đang mở chưa phân bổ hết doanh thu nên sổ cái có thể chưa cân; No-show còn hoàn tiền chờ chi cũng chưa cân.

Ngày giờ tính từ lúc chạy seed theo giờ DB, hiển thị Asia/Ho_Chi_Minh. Phiên tương lai bắt đầu sau 2 giờ; phiên bàn giao bắt đầu trước 1 giờ và kết thúc sau 3 giờ. Dữ liệu sẽ già đi theo thời gian, job backend có thể đổi trạng thái hợp lệ. Muốn demo lại từ đầu, dùng **database test mới**, chạy backend migrate rồi seed; không có script reset/xóa lịch sử. `manifest.json` chứa UUID để tra cứu bằng API/SQL. Upload/preview ảnh và quản lý phiên đăng nhập có thể thử bằng thao tác thật trong app; seed không tạo phiên đăng nhập hay token giả.
