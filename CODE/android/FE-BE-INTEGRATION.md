# Kết nối Android ↔ Backend

## Bật/tắt
- Mặc định app gọi API thật (`BuildConfig.USE_REMOTE_API = true`). Chạy bản demo offline: `./gradlew :app:assembleDebug -PUSE_REMOTE_API=false`.
- Địa chỉ API: debug `http://10.0.2.2:8080/` (emulator). Điện thoại thật: `-PAPI_BASE_URL=http://<IP-LAN>:8080/` và thêm IP vào `app/src/debug/res/xml/network_security_config.xml`.

## Đã nối
| Vai trò | Màn hình / repository Remote |
|---|---|
| Chung | Đăng ký → OTP email → đăng nhập, quên mật khẩu, khôi phục phiên, tự refresh token, vai trò từ `/accounts/me`; hộp thư thông báo, badge chưa đọc và đánh dấu đọc cho cả bốn vai trò; nhận/từ chối lời mời làm nhân viên (tab Tài khoản); đổi mật khẩu cho cả bốn vai trò |
| Khách | Tìm hộp/cửa hàng có ảnh bìa, chi tiết hộp (mô tả, cảnh báo dị ứng) và cửa hàng (mô tả, giờ mở cửa hôm nay), đặt đơn (Idempotency-Key), QR payOS + trang thanh toán, chờ server xác nhận, mã nhận hàng, hủy đơn; sau giờ nhận: gửi/bổ sung/rút yêu cầu hủy cần xét duyệt; khiếu nại có ảnh, bổ sung bằng chứng và xem kết quả/khoản đã hoàn; lịch sử đơn đọc mọi trang |
| Staff | Đóng gói hộp (`requestKey`), bàn giao bằng mã của khách (server kiểm), sự cố, no-show, kiểm tra lại hộp / báo hộp không đạt |
| Owner | Hồ sơ đối tác + giấy tờ, xem lý do cần bổ sung và nộp lại; theo dõi/hủy yêu cầu thay đổi tên/địa chỉ/vị trí; tài khoản nhận tiền (thấy trạng thái chờ/đã xác minh), menu + tài liệu giá, mẫu hộp có upload ảnh bìa, đợt bán, đơn + yêu cầu hủy, nhân viên, doanh thu/đối soát, khoản được nhận (UC-48: đủ điều kiện, bù đắp no-show, đang giữ kèm lý do) |
| Admin | Duyệt hồ sơ, duyệt/từ chối yêu cầu đổi tên/địa chỉ/vị trí cửa hàng, khóa/mở cửa hàng, xem đợt bán + hộp đã đóng gói, chặn đợt bán hoặc từng hộp (UC-78), kiểm tra giá menu (UC-75), lịch sử hoạt động có bộ lọc (UC-76), khóa/mở tài khoản, khiếu nại (kể cả đóng hồ sơ), duyệt yêu cầu hủy đơn (chấp thuận kèm số tiền hoàn / từ chối / yêu cầu bổ sung); duyệt hoàn tiền rồi xác nhận/báo thất bại chuyển khoản; lập/rebuild/chốt bảng đối soát, xác minh tài khoản nhận tiền, ghi nhận/xác minh chi trả, chính sách tài chính, thống kê tài chính (UC-79), giao dịch cần can thiệp (BR-30) và đối soát payOS ngay. Mọi danh sách đọc hết các trang |

## Hành vi tích hợp bổ sung
- Thông báo: khách mở từ Tài khoản (badge trên tab); owner/staff/admin có chuông. Chỉ poll số chưa đọc mỗi 60 giây khi lifecycle STARTED. Không có FCM; bản offline ẩn hộp thư. Bấm thông báo mở đơn/khiếu nại hoặc mục xử lý phù hợp với vai trò.
- Ảnh bìa: Coil 3.3 dùng chung `NetworkModule.http.client`, có Bearer và refresh token; đường dẫn tương đối được resolve theo API root đang cấu hình. Chỉ gọi `/surprise-boxes/{batchId}/cover` khi `hasCover`; khi thiếu/lỗi vẫn có ảnh minh họa. Ảnh được bảo vệ không lưu cache trên đĩa/bộ nhớ. Owner chọn JPEG/PNG/WebP tối đa 10 MB, upload `/files`, giữ `coverFileId` khi chỉnh sửa các trường khác.
- Khiếu nại: chờ POST thành công rồi điều hướng bằng UUID server; lỗi gửi giữ bản nháp. Thử lại trong cùng phiên dùng lại file đã upload và cùng khóa/payload nếu nội dung không đổi. Bổ sung chỉ khi server còn AWAITING_EVIDENCE, kiểm tra lại trạng thái trước khi thử lại vì endpoint này không có Idempotency-Key. Tiền hoàn dùng VND nguyên đồng; số được chấp thuận và số đã chuyển hiển thị riêng.
- Hồ sơ: thông tin đang dùng không đổi khi yêu cầu sửa còn PENDING. Owner xem PENDING/APPROVED/REJECTED/CANCELLED, tên/địa chỉ/vị trí đề nghị và lý do xử lý; chỉ PENDING có nút hủy. Nếu đã có yêu cầu chờ duyệt, app báo rõ trước khi gửi thay đổi nhạy cảm mới.

- Phân trang: `allPages` (core/network) đọc trang 0,1,… tới trang cuối (tối đa 20 trang), bỏ bản ghi trùng giữa hai trang. Đơn hàng dùng `size=50` (giới hạn server), danh sách admin `size=100`.
- Lời mời nhân viên: tài khoản chỉ có phân công INVITED vẫn vào giao diện khách; thẻ "Lời mời làm nhân viên" ở tab Tài khoản. Nhận lời → đọc lại `/accounts/me` nên chuyển sang giao diện nhân viên ngay; từ chối cần xác nhận. 409 → báo lời mời đã xử lý/thu hồi.
- Hủy đơn cần xét duyệt: trang hủy hỏi server (`cancellation-preview` + `cancellation`). Trước giờ nhận vẫn hủy ngay như cũ; sau giờ nhận hiển thị trạng thái yêu cầu gần nhất, gửi yêu cầu (Idempotency-Key giữ qua lần thử lại), bổ sung khi NEEDS_INFO, rút khi còn mở. Admin: tab Xử lý → "Yêu cầu hủy"; chấp thuận mặc định hoàn toàn bộ khoản đã xác minh, "lỗi do cửa hàng" buộc hoàn đủ; khóa idempotency sinh từ nội dung quyết định.
- Đổi thông tin cửa hàng (admin): tab Cửa hàng → "Đổi thông tin" so sánh giá trị hiện tại/đề nghị; từ chối bắt buộc lý do; 409 → báo đã có người xử lý.
- Giám sát (admin): đọc đợt bán qua `/stores/{id}/sale-batches` (ADMIN được đọc), hộp của tối đa 10 đợt chưa kết thúc gần nhất; đợt BLOCKED hiện lý do chặn, đợt đã kết thúc không còn nút chặn.

- Đổi mật khẩu: server thu hồi mọi phiên (mọi thiết bị) nên app đăng nhập lại ngay bằng mật khẩu mới. Sai mật khẩu hiện tại → báo lỗi, phiên giữ nguyên. Nếu đăng nhập lại thất bại hoặc một request nền chạm đúng lúc phiên cũ bị thu hồi, app đưa về màn đăng nhập.
- Xác minh tài khoản nhận tiền (UC-42/82): backend từ chối chi trả khi tài khoản chưa xác minh. Chi tiết đối soát hiện "Tài khoản chờ xác minh" + nút xác minh (gửi kèm phiên bản; chủ cửa hàng vừa đổi tài khoản → 409, tải lại). Không có thao tác "từ chối" tài khoản.
- Đóng khiếu nại: server tự đóng khi khoản hoàn cuối cùng được xác nhận chuyển; nút đóng tay chỉ là đường dự phòng khi hồ sơ còn DECIDED. Còn khoản hoàn chưa xong → báo rõ.
- Chặn hộp (UC-78): chỉ hộp đang sẵn sàng/cần kiểm tra lại; lý do 10–500 ký tự; khóa idempotency theo hộp + lý do. Server hủy/hoàn đơn đang dùng hộp.
- Giao dịch lạc (BR-30): danh sách "Cần xử lý" = chưa khớp đơn + đã nhận chờ kiểm tra. Gán cho đơn không xác nhận đơn mà mở nghĩa vụ hoàn tiền (Tài chính → Hoàn tiền).
- Thống kê / khoản được nhận: lọc 7 ngày, 30 ngày (mặc định), tháng này (theo giờ Việt Nam), toàn thời gian.

## Khác biệt / giới hạn đã biết
- Màn hình giữ ID kiểu `Int`; lớp Remote giữ UUID server bên cạnh (`stableIntId`).
- Số điện thoại khách, nhóm cửa hàng, tên người liên hệ, khu vực chỉ lưu trên máy (server không có trường).
- Món ăn: server không có ảnh/đơn vị (mặc định "suất"); tài liệu giá đã gửi không xóa được.
- Đợt bán: server không có "số lượng" — đợt bán số hộp đã đóng; đợt DRAFT vẫn đóng gói được (phải có hộp mới công khai).
- Hoàn tiền thủ công: không có thao tác "từ chối" nghĩa vụ hoàn. Xác nhận chuyển khoản cần mã giao dịch ngân hàng, thời gian chuyển và chứng từ.
- Đối soát: server không có thao tác VOID; app chỉ cho các hành động server hỗ trợ. Tạo payout phải là PENDING; xác minh cần thời gian chuyển và chứng từ. Danh sách dùng số tài khoản che bớt, chỉ lấy số đầy đủ khi thực hiện chi trả.
- Bản offline không hỗ trợ hộp thư server, upload ảnh bìa hay bổ sung khiếu nại server; cũng không có lời mời nhân viên, yêu cầu hủy cần xét duyệt và hai hàng chờ admin mới.
- Yêu cầu hủy chưa đính kèm ảnh (server cho `attachmentIds` nhưng app chỉ gửi lý do). Chi tiết yêu cầu hủy phía admin lấy tên khách từ danh sách (API chi tiết không trả tên).
- Nhân viên đang làm cho một cửa hàng chỉ thấy lời mời mới khi chuyển sang giao diện khách; app vẫn làm việc với phân công ACTIVE đầu tiên.
- Danh sách admin/khách tải chi tiết từng bản ghi sau khi đọc hết trang (N+1); ổn với dữ liệu đồ án, cần API tóm tắt đủ trường nếu dữ liệu lớn.

## Kiểm thử
- Build + unit + biên dịch kiểm thử UI (không cần emulator): `sh ./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest`. Không chạy `gradlew --stop` vì có thể tắt backend của phiên khác.
- Unit: MockWebServer kiểm tầng mạng, ánh xạ DTO, phân trang/thông báo; ViewModel kiểm giữ bản nháp và chờ xác nhận khiếu nại. `ArchitectureBoundaryTest` phải xanh.
- E2E JVM với backend thật (opt-in), không đụng DB dev:
  1. `docker run -d --name fr-fe-e2e-db -e POSTGRES_DB=foodrescue_e2e -e POSTGRES_USER=e2e -e POSTGRES_PASSWORD=e2e-only -p 5441:5432 postgres:16-alpine3.22`
  2. Backend: trong `CODE/backend` đặt `DB_URL=jdbc:postgresql://localhost:5441/foodrescue_e2e DB_USER=e2e DB_PASSWORD=e2e-only PORT=8081 PAYMENT_GATEWAY=fake`
     (kèm các khóa trong `.env`), chạy `sh ./gradlew --no-daemon bootRun --args="--spring.profiles.active=dev"`; Mailpit ở `:8025`.
  3. Dựng dữ liệu: `python3 CODE/android/scripts/e2e/setup_staff.py > /tmp/staff.json` (tương tự `setup_offer.py`, `setup_owner.py`, `setup_admin.py`).
  4. Trong `CODE/android`: `FOODRESCUE_E2E_BASE_URL=http://localhost:8081/ FOODRESCUE_E2E_SETUP=/tmp/staff.json sh ./gradlew --no-daemon :app:testDebugUnitTest --tests '*RemoteStaffE2ETest'`
     (khách: thêm `FOODRESCUE_E2E_CUSTOMER_EMAIL`, `FOODRESCUE_E2E_PASSWORD`, `FOODRESCUE_E2E_BATCH_ID` từ `setup_offer.py`).
  Script xóa bảng `auth_rate_limit` và dời giờ nhận đơn bằng SQL — **chỉ dùng cho DB tạm này**.
  Mỗi suite cần dựng lại dữ liệu mới; không dùng lại batch đã hoàn tất/đã dời giờ nhận của suite khác.

  | Suite | Dữ liệu / luồng |
  |---|---|
  | `RemoteAuthE2ETest` | BASE_URL + Mailpit; đăng ký, OTP, đăng nhập, đổi tên, đặt lại mật khẩu, đăng xuất |
  | `RemoteCustomerE2ETest` | `setup_offer.py` + biến môi trường khách ở trên; đặt/thanh toán/nhận mã |
  | `RemoteStaffE2ETest` | `setup_staff.py`; đóng gói và bàn giao |
  | `RemoteOwnerE2ETest` | `setup_owner.py`; hồ sơ cần bổ sung → nộp lại → duyệt; yêu cầu đổi tên → hủy/từ chối/chấp thuận; menu/hộp/nhân viên/đơn |
  | `RemoteAdminE2ETest` | `setup_admin.py`; quản trị và hoàn tiền: duyệt → fail → confirm |
  | `RemoteSettlementE2ETest` | `setup_staff.py`; đơn hoàn tất → draft/rebuild → chốt → xác minh tài khoản qua app → payout thất bại → xác minh |
  | `RemoteNotificationE2ETest` | `setup_staff.py`; outbox → hộp thư khách, đọc từng mục/đọc tất cả |
  | `RemoteCoverE2ETest` | `setup_staff.py`; upload ảnh, giữ fileId khi sửa mẫu, tìm hộp có ảnh và tải bằng client có Bearer; thiếu token bị 401 |
  | `RemoteFollowUpE2ETest` | `setup_staff.py`; lời mời nhận/từ chối → `/accounts/me` có store; admin từ chối/duyệt đổi tên; chi tiết hộp/cửa hàng; giám sát đợt bán + hộp; lịch sử đơn phân trang; hủy sau giờ nhận: gửi → yêu cầu bổ sung → bổ sung → chấp thuận 30.000đ |
  | `RemoteMissingUseCasesE2ETest` | `setup_staff.py`; chặn một hộp, kiểm tra giá, lịch sử lọc theo đối tượng, thống kê, khoản được nhận, tiền lạc → gán đơn → từ chối gán lần hai, đối soát payOS, đổi mật khẩu (sai → từ chối, đúng → đăng nhập lại) |
  | `RemoteComplaintE2ETest` | `setup_staff.py`; ảnh → request-info → bổ sung ảnh → PARTIAL 12.000đ → duyệt/xác nhận chuyển → khách thấy đã hoàn → hồ sơ tự đóng |

- UI (Compose, cần emulator): `./gradlew :app:connectedDebugAndroidTest`.
