# Business Definition: T9.1 — Test Xuyên Suốt (E2E) và Tải Đồng Thời

**Status:** Chờ duyệt Gate A  
**Updated:** 2026-11-28  
**Scope:** T9.1 (`NFR-1..4`, `NFR-6..7`, `NFR-16..20`, `NFR-22..23` và chuỗi nghiệp vụ liên hoàn `UC-01..87`: bộ integration test HTTP toàn trình từ đăng ký → đối tác → menu/đợt/đóng hộp → đặt/trả tiền → bàn giao → đối soát/chi trả/thống kê; 5 luồng rẽ nhánh sự cố xuyên suốt; tải đồng thời `≥ 100` người dùng tranh hộp/webhook/đối soát kèm đo độ trễ `p95`; bộ kịch bản bấm thử Swagger `/docs` sẵn sàng trước khi nối ứng dụng Mobile Android).  
**Phụ thuộc:** T8.5 (`[x]`) trong [roadmap-3-9.md](../roadmap-3-9.md).

---

## 1. Bối cảnh và mục tiêu

Toàn bộ chức năng nghiệp vụ từ Giai đoạn 0 đến Giai đoạn 8 (**T0 → T8.5**) đã hoàn tất, với giao diện mục tiêu là **ứng dụng Mobile Android** phục vụ cả 4 vai trò (`Customer`, `Store Owner`, `Store Staff`, `Administrator`) qua cùng hệ thống REST API `/api/v1/**` (`NFR-21`, `NFR-25`).

Trong các task T2.1 → T8.5, 62 test suite đã kiểm chứng từng phân hệ nhưng đa phần setup điều kiện đầu vào bằng SQL tắt (ví dụ tạo sẵn `SaleBatch` / `CustomerOrder` / đánh dấu `COMPLETED` trực tiếp trong DB) và mới thử tranh chấp ở quy mô nhỏ (`2..6` luồng). Trước khi kết nối với Mobile Android và thực hiện tiếp T9.2 (giám sát/log sạch) & T9.3 (rà soát bảo mật OWASP/CORS), **T9.1** nhằm chứng minh:

1. **Tính thông suốt 100% qua HTTP API thật:** Một tài khoản mới tinh có thể đi trọn vẹn cả vòng đời nghiệp vụ của nền tảng mà không vấp lỗi khớp DTO, thiếu liên kết trạng thái hay phụ thuộc dữ liệu mồi SQL.
2. **Độ tin cậy khi xảy ra sự cố & rẽ nhánh:** Hủy đơn, hoàn tiền thủ công, No-show + cửa sổ 48h, khiếu nại sau giao + điều chỉnh sau chốt kỳ, tiền đến muộn sau hết hạn, hộp không đạt / khóa cửa hàng khi có đơn tồn đều giữ nguyên bất biến tiền và tồn kho.
3. **Sức chịu tải đồng thời & độ trễ cho Mobile Android:** Kiểm chứng **`≥ 100` người dùng đồng thời** (`NFR-4`) không bán trùng hộp hay ghi nhận giao dịch lặp (`NFR-3`), đồng thời đo độ trễ thực tế **`p95`** đạt ngưỡng **`≤ 3s`** cho thao tác thường (`NFR-1`) và **`≤ 5s`** cho tìm kiếm/lọc (`NFR-2`).

Nguồn nghiệp vụ & phi chức năng trích xuất từ `../../DOCX/BaoCaoFoodRescue.pdf`:
- **Trang 20 (`NFR-1`):** Thao tác thông thường (đăng nhập, xem tài khoản, xem chi tiết Surprise Box, xem đơn hàng) phản hồi **trong vòng 3 giây cho ít nhất 95% yêu cầu (`p95 ≤ 3000 ms`)**.
- **Trang 20 (`NFR-2`):** Tìm kiếm, lọc và hiển thị danh sách Surprise Box phản hồi **trong vòng 5 giây cho ít nhất 95% yêu cầu (`p95 ≤ 5000 ms`)**.
- **Trang 20 (`NFR-3`, `NFR-4`):** Hỗ trợ **tối thiểu 100 người dùng hoạt động đồng thời**; giữ chỗ, tạo đơn, xác nhận thanh toán và bàn giao nhất quán, không bán trùng hộp, không ghi nhận giao dịch nhiều lần.
- **Trang 20–21 (`NFR-6`, `NFR-7`, `NFR-16..20`):** Nhất quán khi lỗi mạng/gửi lặp/tranh hộp; chỉ xác nhận giao dịch sau kiểm tra chữ ký/trạng thái; số liệu và lịch sử truy vết khớp tuyệt đối.

---

## 2. Khảo sát mã & hạ tầng kiểm thử hiện tại

1. **Hiện trạng sau T8.5 ([03-implementation-control.txt](../t8-5-admin-monitoring-and-stats/03-implementation-control.txt)):**
   - **62** suites, **376** tests (**375 PASS / 1 SKIPPED / 0 FAIL / 0 ERROR**), **26** Flyway migrations (`V1`–`V26`), **43** Hibernate entities, **143** OpenAPI paths / **31** tags.
   - Đang chạy lại baseline full build (`task-1264`) để xác nhận trạng thái xanh trực tiếp trên phiên hiện tại trước khi chuyển sang Gate B.
2. **Hạ tầng test có sẵn (`src/test/kotlin/com/foodrescue/backend/support/`):**
   - [`AuthTestFixtures.kt`](../../src/test/kotlin/com/foodrescue/backend/support/AuthTestFixtures.kt) & [`StoreTestFixtures.kt`](../../src/test/kotlin/com/foodrescue/backend/support/StoreTestFixtures.kt): Spring Boot `RANDOM_PORT` + PostgreSQL 16 Testcontainers + `FakePaymentGateway` + `RecordingAuthMailSender` + `RecordingNotificationSender` + `TestEvidenceCollector` (đã đo sẵn `durationMs` từng HTTP call!).
   - [`PickupTestClock`](../../src/test/kotlin/com/foodrescue/backend/PickupCodeTests.kt#L27): cho phép tua thời gian UTC deterministic để đi qua toàn bộ vòng đời (đến giờ nhận hàng, quá giờ nhận hàng, `+48h` hết hạn tranh chấp no-show) mà không phải ngủ chờ thời gian thật.
   - Các service job định kỳ trong test profile (`orders.expiry-job-enabled=false`, `orders.no-show-job-enabled=false`, `finance.ledger-job-enabled=false`, `notifications.dispatch-job-enabled=false`, `payments.reconcile-job-enabled=false`) được test gọi trực tiếp qua service bean để mô phỏng cron tick có khóa an toàn.
3. **Điểm lưu ý phục vụ Mobile Android (ghi nhận ban đầu):**
   - Toàn bộ response thời gian trả về ISO-8601 UTC; tiền trả về `BigDecimal` nguyên đồng (`scale 0`); phân trang dùng `PageResponse`; lỗi dùng `ApiError(code, message, requestId, fieldErrors)` kèm header `X-Request-ID`.
   - Cấu hình CORS / Security headers / Actuator metrics sẽ được rà soát & tăng cường chuyên sâu ở **T9.2** và **T9.3** (đã phát hiện sẵn ghi chú cần kiểm tra ở `SecurityConfiguration.kt` cho `T9.3` như `PUT` và `Idempotency-Key` nếu có web client sau này, không sửa ngoài phạm vi tại T9.1).

---

## 3. Người dùng và quyền trong kịch bản xuyên suốt

Kiểm chứng tương tác xuyên suốt giữa **4 vai trò** trên cùng hệ thống backend:
1. **`Customer`:** đăng ký, xác thực email, tìm kiếm/lọc/bản đồ, xem chi tiết offer, preview/đặt đơn, thanh toán, hủy đơn, xem/đọc thông báo, lấy mã nhận hàng, khiếu nại & bổ sung bằng chứng, xem tiến độ hoàn tiền.
2. **`Store Owner`:** đăng ký đối tác, bổ sung/cập nhật giờ mở cửa, mời & phân quyền nhân viên, quản lý menu/giá/tài liệu tham chiếu, tạo `BoxTemplate`, tạo & mở bán `SaleBatch`, xem doanh thu/quyền lợi/đối soát, khai báo tài khoản nhận tiền.
3. **`Store Staff` (quyền cụ thể `BOX_PACK`, `BOX_MANAGE`, `PICKUP_HANDLE`, `ORDER_VIEW`, `NO_SHOW_CONFIRM`):** nhận lời mời làm việc, đóng gói & kiểm định `PhysicalBox`, xem đơn cửa hàng, xác minh mã nhận & bàn giao, xử lý no-show / kiểm hộp lại / báo hộp không đạt.
4. **`Administrator` (`ADMIN`):** duyệt đối tác, khóa/mở cửa hàng, tạo chính sách tài chính (nếu đổi), duyệt hủy/hoàn tiền thủ công, xử lý khiếu nại, đối chiếu payment/reconcile, xác minh tài khoản nhận tiền, lập/chốt `Settlement` & chi trả `StorePayout`, xem kiểm tra giá menu / nhật ký `audit_log` / thống kê tài chính (`T8.5`).

---

## 4. Các luồng chính cần kiểm chứng

### 4.1. Luồng MVP Toàn trình (Happy Path 100% HTTP API)
1. **Onboarding & Setup:** Customer/User đăng ký + verify email + login → nộp hồ sơ đối tác (upload file PNG/PDF thật qua `POST /api/v1/files`) → Admin duyệt → Owner cập nhật lịch 7 ngày & khai báo `StorePayoutAccount` → Admin verify tài khoản nhận tiền → Owner mời 2 Staff (`BOX_PACK`/`BOX_MANAGE` và `PICKUP_HANDLE`/`ORDER_VIEW`/`NO_SHOW_CONFIRM`) → Staff xác nhận tham gia.
2. **Menu → Template → Batch → Pack → Publish:** Owner tạo nhiều `MenuItem` + upload `PriceReferenceDocument` → đổi giá 1 món (ghi `MenuPriceHistory`) → tạo `BoxTemplate` + cover image → tạo `SaleBatch` → Staff đóng gói các `PhysicalBox` thật qua `POST .../boxes` (`inspectionPassed=true`) → Owner publish đợt (`OPEN`).
3. **Discovery → Order → Pay → Pickup:** Customer tìm kiếm bằng `GET /api/v1/surprise-boxes` + `store-search` + `store-map` + `detail` (xác minh không lộ danh sách món) → `preview` → `POST /api/v1/orders` với `Idempotency-Key` → `POST .../payment` → webhook payOS (`FakePaymentGateway`) xác nhận → verify `notification` outbox đã tạo + dispatch email/in-app → Customer lấy pickup code → đến giờ nhận hàng (`PickupTestClock`) → Staff verify pickup code → start & complete handover (`COMPLETED`).
4. **Ledger → Settlement → Payout → Monitoring:** Chạy hạch toán sổ cái (`POST /api/v1/admin/finance/ledger/reconcile` hoặc `OrderLedgerService`) → Admin tạo & chốt `Settlement` (`CONFIRMED`) → reveal tài khoản nhận tiền & ghi `StorePayout` (`VERIFIED` + ảnh biên lai) → Owner & Customer kiểm tra lại đơn/tiền/thông báo/chứng từ → Admin kiểm tra đủ 3 endpoint T8.5 (`menu-price-audit`, `audit-logs`, `finance/statistics`) khớp từng đồng.

### 4.2. Năm luồng rẽ nhánh & sự cố liên hoàn
1. **Hủy đơn & Hoàn tiền + Tái bán hộp:** Customer hủy trước giờ nhận (`auto refund`) & hủy trong giờ nhận (`CANCELLATION_REQUIRES_REVIEW` → Admin `APPROVE` → `AdminRefundController` `approve` + `confirm`) → xác nhận hộp đủ điều kiện quay lại `AVAILABLE` và một Customer thứ 2 đặt mua thành công hộp đó.
2. **No-show & Cửa sổ 48h:** Quá `pickup_ends_at` → `NoShowOverdueService` đánh dấu `PENDING_NO_SHOW` → Staff `NO_SHOW_CONFIRM` xác nhận `NO_SHOW` → Admin hoàn phần dư cho khách → khoản bù ở trạng thái `HELD` → Customer gọi `POST /api/v1/notifications/{id}/read` (căn cứ nhận thông báo) → tua `PickupTestClock` qua `+48h` → `NoShowCompensationService.releaseEligible` chuyển `ELIGIBLE` → gom vào `Settlement` thành công.
3. **Khiếu nại sau giao & Điều chỉnh sau chốt kỳ (`Adjustment`):** Đơn `COMPLETED` đã chốt `Settlement` kỳ 1 → Customer gửi khiếu nại kèm ảnh → Admin `request-info` → Customer bổ sung → Admin quyết định hoàn một phần (`PARTIAL`) + xác nhận hoàn tiền → sinh `ADJUSTMENT` âm đi tự động vào `Settlement` kỳ 2 gắn `previousSettlement`.
4. **Tiền đến muộn sau hết hạn (`EXPIRED` + `REQUIRES_REVIEW`):** Đơn hết 10 phút giữ hộp → `OrderExpiryService` chuyển `EXPIRED`, nhả hộp → webhook payOS bắn về muộn → đơn giữ nguyên `EXPIRED`, hộp không bị phân bổ trùng, sinh bản ghi `payment REQUIRES_REVIEW` + `refund_request PENDING`, Admin xác nhận hoàn tiền xong xuôi.
5. **Hộp không đạt (`BLOCKED`) & Admin khóa cửa hàng khi có đơn tồn:** Đóng 1 đợt gồm nhiều hộp cho các đơn ở trạng thái `PENDING_PAYMENT`, `CONFIRMED`, `DELIVERED` → đánh dấu hộp lỗi `unfit` / khóa cửa hàng `SUSPEND` → kiểm tra đơn `PENDING_PAYMENT` bị hủy + nhả hộp sạch, đơn `CONFIRMED` chuyển hoàn 100% `STORE_FAULT`, đơn `DELIVERED` chuyển `POST_DELIVERY_INCIDENT` (`Complaint`), không làm rơi tiền hay tạo 2 kết quả trái ngược.

### 4.3. Tải đồng thời (`≥ 100` concurrent users) & Đo `p95`
1. **Thử thách tranh hộp 100+ luồng (`NFR-3`, `NFR-4`):**
   - Dựng `100` tài khoản Customer có access token sẵn, đồng loạt bắn `POST /api/v1/orders` cùng lúc (`CountDownLatch`) vào đợt bán chỉ có số hộp giới hạn (ví dụ `15` hộp).
   - Xác minh: đúng `15` đơn `201 CREATED` (hoặc tổng quantity đúng bằng `15`), `85` request nhận `409 NOT_ENOUGH_BOXES` (không có `500`, không deadlock, không một `box_id` nào xuất hiện ở 2 active `box_allocation`, tồn còn lại `0`).
2. **Thử thách hỗn hợp 100+ request đồng thời trên các API nóng (`NFR-1`, `NFR-2`, `NFR-4`):**
   - Song song bắn lưu lượng đăng nhập/xem `/me`, tìm kiếm/lọc `surprise-boxes`, xem chi tiết offer, xem chi tiết đơn, webhook trùng lặp, và xác nhận bàn giao / chốt đối soát.
   - Thu thập độ trễ từng request HTTP thật, tính `min`, `p50`, `p95`, `p99`, `max`, in bảng kết quả vào log & báo cáo; kiểm định **`p95 ≤ 3000 ms` (`NFR-1`)** cho thao tác thường và **`p95 ≤ 5000 ms` (`NFR-2`)** cho tìm kiếm/lọc.

---

## 5. Quy tắc & giới hạn thực hiện

- **Chỉ viết test + hạ tầng báo cáo test, không tự sửa code nghiệp vụ trừ khi phát hiện bug tích hợp thực sự** (nếu gặp lỗi ở bất kỳ module nào trong quá trình E2E/Load, dừng báo cáo/ghi rõ nguyên nhân và bổ sung test hồi quy khi sửa).
- **Không dùng dữ liệu giả ngoài quy định `CLAUDE.md`:** Dùng PostgreSQL Testcontainers, `FakePaymentGateway`, mail/notification stub; tuyệt đối không gọi payOS thật hay DB Compose.
- **Tài khoản & khóa:** Toàn bộ 100+ user test và `PickupTestClock` dùng key test nội bộ trong `TestAuthKeys`.

---

## 6. Phạm vi

### Trong phạm vi (`T9.1`):
1. Bộ test E2E toàn trình (`Happy Path` + 5 luồng rẽ nhánh sự cố) qua 100% HTTP API thật.
2. Bộ test tải đồng thời `≥ 100` người dùng đồng thời + đo & khẳng định ngưỡng `p95` (`NFR-1`, `NFR-2`, `NFR-4`).
3. Toàn bộ build Gradle xanh không tắt/xóa/skip test cũ, báo cáo `03-implementation-control.txt` kèm bảng đo hiệu năng và **checklist/kịch bản bấm thử Swagger (`/docs`) + trình tự tích hợp Mobile Android**.

### Ngoài phạm vi (`T9.1` — xử lý riêng ở bước sau):
1. Actuator business metrics, cấu hình expose endpoints & kiểm log sạch (**T9.2** — làm ngay sau T9.1).
2. Rà soát bảo mật OWASP toàn diện (IDOR toàn bộ endpoint, mass assignment, security headers, CORS `PUT`/`Idempotency-Key`, CVE dependency) (**T9.3** — làm ngay sau T9.2).
3. Backup/restore (`T9.4`) và CI/CD/Docker/staging deploy (`T9.5`) — **chừa lại theo yêu cầu người dùng**.

---

## 7. Acceptance Criteria (`AC-01`..`AC-06`)

| ID | Given / When / Then |
|---|---|
| **AC-01** | **Given** hệ thống trống (chỉ có migration + reference tables), **When** chạy trọn vẹn kịch bản MVP từ đăng ký → duyệt cửa hàng → nhân viên → menu/giá → mẫu hộp → đợt bán → đóng hộp → mở bán → tìm kiếm → đặt đơn → thanh toán → bàn giao → hạch toán → đối soát → chi trả → thống kê quản trị qua 100% HTTP API, **Then** toàn bộ bước trả HTTP hợp lệ, dữ liệu giữa Customer/Owner/Staff/Admin và sổ cái/đối soát khớp 100%. |
| **AC-02** | **Given** 5 kịch bản rẽ nhánh (hủy trước/trong giờ + hoàn + tái bán; no-show + 48h + settlement; khiếu nại sau chốt + adjustment kỳ sau; tiền đến muộn sau `EXPIRED`; hộp `BLOCKED` & khóa cửa hàng có đơn tồn), **When** thực thi xuyên suốt qua HTTP API + job dịch vụ + `Clock`, **Then** không phát sinh trạng thái mâu thuẫn, không mất hay trùng tiền/hộp, mọi nghĩa vụ hoàn/giữ/thu hồi khớp sổ cái. |
| **AC-03** | **Given** `≥ 100` người dùng đồng thời tranh mua số hộp hữu hạn (`NFR-4`), **When** gửi đồng thời `POST /api/v1/orders` vào cùng đợt mở bán, **Then** tổng số hộp giữ/đặt thành công bằng đúng số hộp `AVAILABLE`, các request dư trả `409 NOT_ENOUGH_BOXES` (không `500`, không deadlock), không có `box_id` bị phân bổ trùng. |
| **AC-04** | **Given** `≥ 100` tác vụ đồng thời gồm webhook trùng lặp/tranh hết hạn, chốt/chi đối soát và lưu lượng đọc/tìm kiếm/đăng nhập hỗn hợp (`NFR-1`, `NFR-2`, `NFR-3`, `NFR-4`), **When** đo độ trễ trên các endpoint HTTP thật, **Then** không ghi trùng giao dịch/chi trả và `p95` thao tác thường `≤ 3000 ms`, `p95` tìm kiếm `≤ 5000 ms`. |
| **AC-05** | **Given** bộ test mới chạy cùng toàn bộ 62 suite hiện có bằng `./gradlew.bat --gradle-user-home C:/Users/WIN-LOR/.gradle build --console=plain`, **Then** `BUILD SUCCESSFUL` với `0 FAIL / 0 ERROR`, không skip/tắt/xóa bất kỳ test cũ nào. |
| **AC-06** | **Given** mục tiêu chuẩn bị nối Mobile Android & kiểm tra tay trên Swagger `/docs`, **When** đóng task T9.1, **Then** cung cấp đầy đủ bảng đo `p50`/`p95` và kịch bản tuần tự các API (kèm header/payload mẫu, lỗi chuẩn `ApiError`) trong `03-implementation-control.txt`. |

---

## 8. Truy vết nguồn nghiệp vụ → AC

| Nguồn nghiệp vụ | Phạm vi đáp ứng | AC |
|---|---|---|
| **T9.1 Card** (`roadmap-3-9.md`) | Test HTTP kịch bản MVP, các nhánh sự cố, tải `≥ 100` concurrent users, đo `p95`, kịch bản Swagger | AC-01..06 |
| **NFR-1, NFR-2** (Trang 20) | `p95 ≤ 3s` thao tác thường; `p95 ≤ 5s` tìm kiếm/lọc Surprise Box | AC-04, AC-06 |
| **NFR-3, NFR-4, NFR-6, NFR-7, NFR-16..20** (Trang 20–21) | `≥ 100` người dùng đồng thời; không bán trùng/ghi lặp; toàn vẹn snapshot, sổ cái, lịch sử | AC-01..04 |
| **CLAUDE.md** §2, §8 | Tuần tự Gate A/B, Testcontainers + FakePaymentGateway, full Gradle build đọc HTML/XML | AC-05, AC-06 |

---

## 9. Quyết định cần duyệt tại Gate A (`Q1`–`Q4`)

1. **`Q1` (Ranh giới T9.1 trước khi làm tiếp T9.2 & T9.3):**
   - *Đề xuất (Recommended):* T9.1 tập trung hoàn toàn vào kiểm thử E2E xuyên suốt, tải đồng thời `≥ 100` users và đo `p95` (chỉ sửa code nếu phát hiện bug tích hợp thực sự); giữ nguyên T9.2 (Actuator/Log sạch) và T9.3 (OWASP/CORS/CVE) làm nối tiếp ngay sau T9.1 để kiểm soát sạch từng bước.
   *(Xác nhận giữ ranh giới T9.1 → T9.2 → T9.3 như trên?)*

2. **`Q2` (Cách thức chạy tải `100+` luồng trên Testcontainers & ngưỡng `p95`):**
   - *Đề xuất (Recommended):* Chạy trong JUnit integration test với `100` luồng HTTP client thật (`java.net.http.HttpClient`) bắn đồng thời (`CountDownLatch`) vào server Spring Boot nhúng + PostgreSQL Testcontainers (không cần cài thêm công cụ ngoài như k6/JMeter), đo trực tiếp `p50`/`p95`/`p99` và khẳng định `p95 ≤ 3000 ms` (`NFR-1`) và `≤ 5000 ms` (`NFR-2`). Nếu `100` kết nối đồng thời chạm giới hạn connection pool Testcontainers mặc định gây lỗi transient/queue quá 3s, ghi nhận thẳng vào báo cáo & điều chỉnh/đề xuất cấu hình pool rõ ràng trong Gate B.
   *(Xác nhận cơ chế benchmark Java `100+` concurrent HTTP calls ngay trong test suite Gradle?)*

3. **`Q3` (Điều khiển thời gian và background jobs trong E2E `100%` HTTP):**
   - *Đề xuất (Recommended):* Toàn bộ hành động nghiệp vụ đi qua **100% HTTP endpoints** (từ đăng ký, upload file, đóng gói hộp thật `POST .../boxes`, đặt/trả tiền, bàn giao, khiếu nại, đối soát, chi trả); riêng bước tua thời gian dùng `PickupTestClock` và các job nền bị tắt trong profile `test` (`OrderExpiryService`, `NoShowOverdueService`, `NoShowCompensationService`, `NotificationDispatchService`, `OrderLedgerService`) gọi qua bean dịch vụ tương ứng để mô phỏng cron tick deterministic.
   *(Xác nhận cơ chế mô phỏng thời gian & cron tick này cho E2E?)*

4. **`Q4` (Tài liệu bàn giao cho Mobile Android trong `03-implementation-control.txt`):**
   - *Đề xuất (Recommended):* Ngoài kịch bản bấm Swagger, bổ sung mục **Trình tự gọi API chuẩn cho Mobile Android** (login/refresh token rotation, `Idempotency-Key`, payload/currency VND nguyên đồng, UTC ISO-8601, xử lý `401/403/409/429` và `X-Request-ID`) để dùng ngay khi bắt đầu ghép giao diện Android.
   *(Xác nhận bổ sung mục checklist tích hợp Mobile Android vào báo cáo kết thúc T9.1?)*
