# Technical Plan: T9.1 — Test Xuyên Suốt (E2E) và Tải Đồng Thời

**Based on:** [01-business-definition.md](01-business-definition.md), Gate A đã được người dùng duyệt `Q1`–`Q4` ngày 2026-11-28.  
**Status:** Hoàn tất triển khai và kiểm chứng ngày 2026-11-28  
**Updated:** 2026-11-28  
**Scope:** T9.1 (`NFR-1..4`, `NFR-6..7`, `NFR-16..20`, `NFR-22..23` và chuỗi nghiệp vụ liên hoàn `UC-01..87`: bộ integration test HTTP toàn trình 100% không shortcut SQL cho luồng MVP 4 vai trò; 5 luồng rẽ nhánh sự cố xuyên suốt; tải đồng thời `≥ 100` người dùng tranh hộp/webhook/đối soát & hỗn hợp endpoint nóng kèm đo `min/p50/p95/p99/max` đạt ngưỡng `p95 ≤ 3000 ms` (`NFR-1`) và `p95 ≤ 5000 ms` (`NFR-2`); báo cáo kịch bản bấm tay Swagger `/docs` + checklist tích hợp Mobile Android).  
**Phụ thuộc:** T8.5 (`[x]`) trong [roadmap-3-9.md](../roadmap-3-9.md).

---

## 1. Quyết định đã duyệt tại Gate A và Baseline

1. **Các quyết định Gate A đã chốt (`Q1`–`Q4`):**
   - **Q1 (Ranh giới sạch `T9.1 → T9.2 → T9.3`):** T9.1 chỉ bổ sung test + tiện ích đo độ trễ trong `src/test/kotlin/**`, **không sửa mã nghiệp vụ/migration/cấu hình production** trừ khi quá trình test E2E/Load phát hiện bug tích hợp thực sự (nếu phát hiện sẽ dừng ghi nhận rõ và vá kèm regression test). Những hạng mục thuộc T9.2 (Actuator metrics, expose endpoint, audit redaction log) và T9.3 (OWASP IDOR, mass assignment, CORS `PUT`/`Idempotency-Key`, security headers, CVE dependency) thực hiện nối tiếp ngay sau T9.1.
   - **Q2 (Cơ chế tải `≥ 100` concurrent users & đo `p95`):** Thực thi ngay trong JUnit integration test bằng `java.net.http.HttpClient` + `CountDownLatch` trỏ vào Spring Boot `RANDOM_PORT` + PostgreSQL 16 Testcontainers với cấu hình Tomcat & HikariCP mặc định (`maximum-pool-size = 10` mặc định của Spring Boot) để phản ánh đúng năng lực chịu tải thực tế; ghi nhận đầy đủ `min / p50 / p95 / p99 / max` cho từng nhóm API và assert **`p95 ≤ 3000 ms` (`NFR-1`)** cho thao tác thường và **`p95 ≤ 5000 ms` (`NFR-2`)** cho tìm kiếm/lọc.
   - **Q3 (Điều khiển thời gian & job nền trong E2E `100%` HTTP):** Toàn bộ hành động nghiệp vụ đi qua **100% HTTP endpoints** (bao gồm đăng ký, upload file thật, đóng gói hộp thật qua `POST .../boxes`, mở bán, đặt/thanh toán/webhook, bàn giao, khiếu nại, hoàn tiền, đối soát, chi trả, thống kê). Riêng bước dịch thời gian dùng [`PickupTestClock`](../../src/test/kotlin/com/foodrescue/backend/PickupCodeTests.kt#L27) và các job nền đang tắt ở profile `test` (`OrderExpiryService`, `NoShowOverdueService`, `NoShowCompensationService`, `NotificationDispatchService`, `OrderLedgerService`) được gọi trực tiếp qua service bean để mô phỏng cron tick deterministic. *(Lưu ý kỹ thuật: dùng `StoreTestFixtures.makeAdmin` để cấp role `ADMIN` cho tài khoản admin đầu tiên vì API đăng ký công khai không tự phong quyền quản trị).*
   - **Q4 (Bàn giao Mobile Android trong `03-implementation-control.txt`):** Ngoài bảng benchmark `p50/p95` và kịch bản bấm tay Swagger `/docs`, báo cáo kết thúc T9.1 kèm **Checklist & trình tự gọi API chuẩn cho Mobile Android** (login/refresh rotation, `Idempotency-Key`, tiền VND `BigDecimal` nguyên đồng, UTC ISO-8601, xử lý `401/403/409/429` và header `X-Request-ID`).

2. **Baseline hệ thống hiện tại (post-T8.5):**
   - **26** Flyway migrations (`V1`–`V26`), **43** Hibernate entities, **143** OpenAPI paths / **31** tags.
   - Theo [`03-implementation-control.txt`](../t8-5-admin-monitoring-and-stats/03-implementation-control.txt): **62** suites, **376** tests (**375 PASS / 1 SKIPPED** có sẵn tại `SwaggerUiContextPathTests` / **0 FAIL / 0 ERROR**).
   - Toàn bộ build sạch sẽ được chạy xác nhận lại cùng bộ test mới qua `./gradlew.bat --gradle-user-home C:/Users/WIN-LOR/.gradle build --console=plain` ở bước kiểm chứng T9.1 (`AC-05`).

---

## 2. Thiết kế chi tiết

### 2.1. Không thay đổi Production Code & Schema

- **0 migration mới** (giữ nguyên `V1`–`V26`), **0 entity mới** (giữ nguyên **43** entities), **0 thay đổi** tới [`docs/api/openapi.yaml`](../../docs/api/openapi.yaml) (**143** paths / **31** tags) và [`application.yml`](../../src/main/resources/application.yml).
- **Tránh xung đột `TestEvidenceCollector` & `HttpClient` khi chạy tải `≥ 100` luồng:**
  - Hàm `StoreTestFixtures.callWithHeader(...)` tạo một `HttpClient.newHttpClient()` mới trên mỗi request và in 1 dòng `[HTTP]` ra stdout trong `TestEvidenceCollector`. Nếu tạo `140` `HttpClient` cùng lúc ở 100+ luồng sẽ tốn hàng trăm selector thread và ephemeral socket trên Windows, làm sai lệch số đo `p95` của server.
  - Vì vậy, tầng hỗ trợ tải sẽ sử dụng **1 `HttpClient` chia sẻ (HTTP/1.1 keep-alive, `connectTimeout = 10s`, executor pool giới hạn)** gửi thẳng HTTP tới `http://localhost:$port$contextPath` (vẫn là HTTP thật qua Tomcat & toàn bộ Spring filter chain), còn `LatencyRecorder` gom mẫu an toàn bằng `ConcurrentLinkedQueue` và tính thống kê chuẩn.

### 2.2. Tiện ích đo tải & độ trễ: `LatencyRecorder.kt`

- **File mới:** `src/test/kotlin/com/foodrescue/backend/support/LatencyRecorder.kt`
- **Cấu trúc & API nội bộ test:**
  - `data class LoadSample(val group: String, val endpoint: String, val statusCode: Int, val durationMs: Long, val error: String? = null)`
  - `data class GroupStats(val group: String, val count: Int, val statusCounts: Map<Int, Int>, val minMs: Long, val p50Ms: Long, val p95Ms: Long, val p99Ms: Long, val maxMs: Long, val meanMs: Double)`:
    - Công thức nearest-rank deterministic trên danh sách `durationMs` đã sắp xếp tăng dần: index $k = \lceil p \cdot N \rceil - 1$ (giới hạn trong $[0, N-1]$).
  - `class ConcurrentLoadHarness(private val baseUrl: String, private val mapper: ObjectMapper)`:
    - Dùng `HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).executor(Executors.newFixedThreadPool(32)).build()`.
    - `runConcurrent(tasks: List<() -> LoadSample>, timeoutSeconds: Long = 120): List<LoadSample>`: đồng bộ xuất phát bằng `CountDownLatch(1)` trên `ExecutorService` có kích thước `tasks.size` (hỗ trợ `100`–`200` luồng đồng thời thực sự).
    - `summarize(samples: List<LoadSample>): Map<String, GroupStats>` + `printReport(title: String, stats: Map<String, GroupStats>)`: in bảng markdown gọn vào stdout để lưu dấu trong XML report và đưa thẳng số liệu thật vào `03-implementation-control.txt`.
    - Assertions helper:
      - `assertAllStatusIn(samples, allowedStatuses)` (đảm bảo `0` request `5xx` hay timeout/exception).
      - `assertP95AtMost(stats, group, maxMs)` (assert `p95 <= 3000 ms` cho `NFR-1` và `p95 <= 5000 ms` cho `NFR-2`).

### 2.3. Bộ Test E2E Toàn Trình: `E2eWorkflowTests.kt`

- **File mới:** `src/test/kotlin/com/foodrescue/backend/E2eWorkflowTests.kt`
- **Annotations:** `@Import(PickupClockConfiguration::class)` và `@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)` (tách sạch context đồng hồ giống [`PickupCodeTests.kt`](../../src/test/kotlin/com/foodrescue/backend/PickupCodeTests.kt) và [`AdminMonitoringAndStatsTests.kt`](../../src/test/kotlin/com/foodrescue/backend/AdminMonitoringAndStatsTests.kt)).
- **Kế thừa:** `StoreTestFixtures()` (tận dụng `PostgreSQLContainer`, `RecordingAuthMailSender`, `RecordingNotificationSender`, `FakePaymentGateway`, `TestEvidenceCollector`).
- **6 Test Method phủ trọn `AC-01` & `AC-02`:**

  1. **`AC-01 full MVP happy path across all 4 roles via 100 percent HTTP API`**
     - **Chặn mọi shortcut SQL nghiệp vụ** (không gọi `StoreTestFixtures.box(...)`, `StoreTestFixtures.saleBatch(...)`, `StoreTestFixtures.order(...)`, hay `UPDATE customer_order SET status='COMPLETED'`):
       1. **Accounts & RBAC Onboarding:** Đăng ký + verify email (`POST /api/v1/auth/register` → `verify-email` → `login`) cho `Customer 1`, `Owner`, `Staff Packer`, `Staff Cashier`; cấp quyền `ADMIN` qua `makeAdmin` cho tài khoản `Admin`.
       2. **Partner → Store → Payout Account → Staff:** `Owner` upload 2 chứng từ PDF qua `POST /api/v1/files`, nộp `POST /api/v1/partner-applications`; `Admin` duyệt (`APPROVE`). `Owner` lấy `version` từ `GET /api/v1/stores/{id}/profile`, cập nhật lịch mở cửa 7 ngày (`PATCH .../profile`). `Owner` khai báo `PUT /api/v1/stores/{id}/finance/payout-account`; `Admin` xác minh `POST /api/v1/admin/finance/stores/{id}/payout-accounts/{aid}/verify`. `Owner` mời `Staff Packer` (`BOX_PACK, BOX_MANAGE`) và `Staff Cashier` (`PICKUP_HANDLE, ORDER_VIEW, NO_SHOW_CONFIRM`); cả 2 tự chấp nhận qua `POST /api/v1/staff/assignments/{aid}/accept`.
       3. **Catalog → Price Change → Template → Batch → Physical Pack → Publish:** `Owner` tạo 2 món (`Bánh mì` 25.000₫, `Bánh kem` 40.000₫) qua `POST .../menu-items`; đổi giá `Bánh mì` → 28.000₫ qua `PATCH .../menu-items/{itemId}` (sinh `MenuPriceHistory`); upload tài liệu giá `POST .../price-documents`; upload ảnh bìa PNG + tạo `BoxTemplate` (`30.000₫` / tối thiểu `60.000₫`); tạo `SaleBatch` cho ngày mai (`tomorrowAt(9..12)`); **`Staff Packer` tự tay đóng 3 `PhysicalBox` thật** qua `POST .../sale-batches/{batchId}/boxes` (gồm `2 Bánh mì + 1 Bánh kem = 96.000₫ >= 60.000₫`, `inspectionPassed = true`, `requestKey` idempotent); `Owner` mở bán `POST .../status` (`PUBLISH`).
       4. **Discovery → Preview → Order → Pay → Dispatch Notifications → Pickup Code:** `Customer 1` duyệt `GET /api/v1/surprise-boxes`, `GET /api/v1/store-search`, `GET /api/v1/store-map`, và `GET /api/v1/surprise-boxes/{batchId}` (assert không lộ danh sách từng món bên trong hộp); gọi `POST /api/v1/orders/preview`; đặt 2 hộp `POST /api/v1/orders` với `Idempotency-Key` (`60.000₫`, `available` còn `1`); khởi tạo thanh toán `POST /api/v1/orders/{orderId}/payment`; gửi webhook payOS hợp lệ `POST /api/v1/payments/webhooks/payos` (`FakePaymentGateway.webhookFor(...)` → `CONFIRMED`). Gọi `NotificationDispatchService.dispatchDue(clock.time, 50)`; `Customer 1` xem `GET /api/v1/notifications`, đánh dấu đã đọc `POST .../read`; lấy mã nhận hàng `GET /api/v1/orders/{orderId}/pickup-code` (`usable = true`, `Cache-Control: no-store`).
       5. **Handover (`COMPLETED` qua HTTP):** Tua `clock.time` đến `pickupStartsAt` (đồng bộ token nếu hết hạn), `Staff Cashier` verify code (`POST .../pickup-codes/verify`), bắt đầu bàn giao (`POST .../pickup-sessions/start`), hoàn tất bàn giao (`POST .../pickup-sessions/{sid}/complete` → `COMPLETED`).
       6. **Ledger → Settlement → Payout → T8.5 Monitoring:** Gọi `POST /api/v1/admin/finance/ledger/reconcile`; kiểm tra `Owner` `GET .../finance/revenue` & `.../entitlements` (`verifiedPaid = 60.000`, `commission = 6.000`, `storePayable = 54.000`); `Admin` lập `DRAFT` → `CONFIRMED` settlement (`54.000`); `Admin` gọi `GET .../payout-accounts/active-for-payout` đối chiếu STK giải mã, upload biên lai chuyển khoản, ghi `StorePayout` (`VERIFIED`, `54.000`) → `Settlement = PAID`; `Owner` xem `GET .../finance/settlements/{sid}` (số tài khoản che) & tải được ảnh biên lai qua `GET /api/v1/files/{fid}/content`; `Admin` kiểm tra đủ 3 API T8.5 (`menu-price-audit`, `audit-logs`, `finance/statistics`) khẳng định từng con số khớp tuyệt đối.

  2. **`AC-02 branch 1 cancellation before and during pickup with manual refund and box resale`**
     - Chuẩn bị store + 2 `PhysicalBox` thật qua HTTP, mở bán `OPEN`.
     - `Customer 1` đặt & thanh toán Đơn 1 (1 hộp `30.000₫`), hủy trước giờ nhận (`POST /api/v1/orders/{id}/cancel`) → `CANCELLED`, sinh `refund_request(PENDING)`, hộp quay lại `AVAILABLE` (`available` lại là `2`).
     - `Admin` `approve` + `confirm` hoàn tiền thủ công (`FULFILLED`), ledger không âm doanh thu sai.
     - `Customer 2` đặt & thanh toán Đơn 2 trên chính hộp vừa nhả + 1 hộp còn lại (`qty = 2`), tua `clock.time` vào giờ nhận → gọi hủy trực tiếp bị chặn `409 CANCELLATION_REQUIRES_REVIEW` → gửi `POST .../cancellation-requests` kèm ảnh chứng từ → `Admin` quyết định `APPROVE` (hoàn 1 phần `40.000₫`, giữ `20.000₫`, `releaseBoxesToAvailable = true`) → `Admin` xác nhận hoàn tiền (`40.000₫`), kiểm tra sổ cái & trạng thái hộp cuối cùng khớp hoàn toàn.

  3. **`AC-02 branch 2 no-show with 48h notification receipt window and settlement payout`**
     - Full HTTP order (`60.000₫`), thanh toán webhook, tua `clock.time` qua `pickupEndsAt`.
     - `NoShowOverdueService.markOverdue(clock.time)` → `PENDING_NO_SHOW`; `Staff` gọi `POST .../no-show` → `NO_SHOW` (`compensationStatus = HELD`, `retained = 30.000`, `refund = 30.000`).
     - `Admin` `approve` + `confirm` hoàn `30.000₫` cho khách; chạy `NotificationDispatchService.dispatchDue(...)`; kiểm tra trước khi khách đọc thông báo (`POST /api/v1/notifications/{nid}/read`), tua `+72h` vẫn giữ `HELD`; sau khi khách gọi `POST .../read` (bắt đầu cửa sổ 48h), tua `+48h` → `NoShowCompensationService.releaseEligible(clock.time)` chuyển `ELIGIBLE`.
     - Reconcile ledger → lập & chốt `Settlement` (`30.000₫`, `NoShowCase -> SETTLED`) → ghi `StorePayout` (`30.000₫` → `PAID`).

  4. **`AC-02 branch 3 post-delivery complaint and negative adjustment carried into next settlement`**
     - Full HTTP order `60.000₫` + handover `COMPLETED` + reconcile + `Settlement` Kỳ 1 `CONFIRMED` & `PAID` (`54.000₫`).
     - `Customer` nộp khiếu nại `POST /api/v1/complaints` kèm ảnh bằng chứng; `Admin` gọi `request-info`; `Customer` gọi `supplement`; `Admin` gọi `decide` (`PARTIAL`, hoàn `30.000₫`, `responsibility = STORE`) → `Admin` `approve` + `confirm` hoàn `30.000₫` → `Complaint` tự đóng `CLOSED`.
     - Reconcile ledger → `Admin` lập `Settlement` Kỳ 2: assert tự động kéo bút toán `ADJUSTMENT` âm (`-27.000₫` hoặc phần đối trừ cửa hàng theo `LedgerPostingService`), `originalSettlementId = settlement1Id`, `recoveryAmount > 0`, `payableAmount = 0`, chốt `CONFIRMED` xong gọi `StorePayout` bị chặn `409`.

  5. **`AC-02 branch 4 late webhook after expiry moves to REQUIRES_REVIEW and manual refund`**
     - Đặt đơn + tạo payment link qua HTTP; tua `clock.time` `+11 phút` → gọi `OrderExpiryService.expireDue(clock.time)` → đơn `EXPIRED`, hộp nhả lại `AVAILABLE`.
     - Bắn webhook payOS hợp lệ trễ cho `providerOrderCode` đó → trả `outcome = REQUIRES_REVIEW`, đơn giữ nguyên `EXPIRED`, hộp không bị tái phân bổ, sinh `refund_request(PENDING, reason_code = LATE_PAYMENT)` → `Admin` `approve` + `confirm` hoàn tiền `FULFILLED`, kiểm tra `assertBucketsAddUp` trên `/api/v1/admin/payments`.

  6. **`AC-02 branch 5 unfit box intervention and store suspend across mixed in-flight orders`**
     - Mở bán batch có `4` hộp thật qua HTTP. Tạo 3 đơn trên cùng cửa hàng:
       - Đơn A (`1` hộp): `PENDING_PAYMENT`
       - Đơn B (`1` hộp): `CONFIRMED` (đã trả tiền)
       - Đơn C (`1` hộp): `COMPLETED` (đã bàn giao thành công trong giờ nhận)
       - + `1` hộp `AVAILABLE` chưa bán.
     - `Staff` gọi `POST .../boxes/{boxOfOrderB}/unfit` (`Idempotency-Key`, ảnh bằng chứng) → Đơn B chuyển `CANCELLED` + `refund_request(STORE_FAULT, full)` + hộp B `BLOCKED`.
     - Thử `unfit` trên hộp đã giao của Đơn C → tạo `POST_DELIVERY_INCIDENT` (`OPEN Complaint`), giữ nguyên `COMPLETED` và dòng tiền Đơn C.
     - `Admin` gọi `POST /api/v1/admin/stores/{storeId}/status` (`SUSPEND`, `existingOrderHandling = ...` theo API) → Đơn A (`PENDING_PAYMENT`) bị hủy sạch không tạo `refund_request`, hộp chưa bán không còn hiển thị công khai trên `GET /api/v1/surprise-boxes`, không phát sinh sai lệch trạng thái.

### 2.4. Bộ Test Tải Đồng Thời & Đo Độ Trễ: `ConcurrentLoadAndLatencyTests.kt`

- **File mới:** `src/test/kotlin/com/foodrescue/backend/ConcurrentLoadAndLatencyTests.kt`
- **Annotations:** `@Import(PickupClockConfiguration::class)` và `@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)`.
- **Xử lý rate-limit đơn IP (`127.0.0.1`) khi dựng `105` tài khoản test:**
  - `RateLimitPolicy` hiện giới hạn `REGISTER_IP(10)` và `LOGIN_IP(100)` theo IP client trong bảng `auth_rate_limit`. Trong thực tế Mobile Android, 100+ người dùng đến từ hàng trăm IP di động khác nhau, còn trong JUnit toàn bộ thread cùng gọi từ `127.0.0.1`.
  - Vì vậy trong hàm fixture `provisionCustomers(count = 105)`:
    - Vẫn gọi **100% HTTP thật** (`POST /api/v1/auth/register` → `verify-email` → `login`) từng cụm `8` user để tạo `105` account + token thật trong PostgreSQL, giữa các cụm setup chỉ xóa bảng `auth_rate_limit` (`jdbc.update("delete from auth_rate_limit")`) và xóa sạch lại trước khi bấm `CountDownLatch` để bước đo tải không bị nhiễu bởi dữ liệu setup.
    - Ở test hỗn hợp (`AC-04b`), số lượng `/auth/login` đồng thời trong cùng 1 burst đặt ở mức `40`–`50` request (trên tổng `140`–`150` concurrent request hỗn hợp) để nằm trong quota `LOGIN_IP(100)` của một IP `127.0.0.1`, đảm bảo đo thật 100% đường truyền đăng nhập mà không kích hoạt false `429`! (Việc test chống brute-force `429` vẫn thuộc suite auth và sẽ tiếp tục kiểm ở `T9.3`).
- **3 Kịch bản tải & đo `p95` phủ `AC-03` & `AC-04`:**

  1. **`AC-03 105 concurrent customers racing for 15 available boxes allocate zero duplicates and stay within NFR-1`**
     - Setup: `1` store `ACTIVE`, `1` batch `OPEN` chứa đúng **`15` hộp `AVAILABLE`** (`openOffer(..., boxes = 15)` / packed), `105` Customer tokens thật đã sẵn sàng.
     - Action: Đồng loạt phóng **`105` `POST /api/v1/orders` (`qty = 1`)** qua `ConcurrentLoadHarness.runConcurrent(...)` + `CountDownLatch`.
     - Verify:
       - Đúng `15` response `201 CREATED`, đúng `90` response `409 CONFLICT` (`code = NOT_ENOUGH_BOXES`), `0` response `5xx` hay timeout.
       - DB: `count("select count(*) from customer_order") == 15`; `count("select count(*) from box_allocation where status in ('HELD','CONFIRMED')") == 15`; `count("select count(*) from (select box_id from box_allocation where status in ('HELD','CONFIRMED') group by box_id having count(*) > 1) x") == 0`; `available == 0`.
       - Latency: In bảng `min/p50/p95/p99/max` và assert **`p95 <= 3000 ms`**.

  2. **`AC-04a 100 plus concurrent payment webhooks, idempotent replays and settlement payout contention`**
     - Setup: `25` đơn hàng đang `PENDING_PAYMENT` đã khởi tạo payment link + `1` cửa hàng có `Settlement` sắp chốt.
     - Action Wave 1 (`100` luồng đồng thời): Với `25` đơn hàng đó, mỗi đơn bắn đồng thời **4 webhook** (tổng `100` concurrent HTTP `POST /api/v1/payments/webhooks/payos`: 2 webhook cùng `providerTransactionId` trùng để test idempotent + 2 webhook khác `providerTransactionId` trên cùng `providerOrderCode` để test `REQUIRES_REVIEW` dưới tranh chấp).
     - Action Wave 2 (`20` luồng đồng thời trên Settlement & Payout): `10` luồng gọi `POST /api/v1/admin/finance/settlements/{sid}/confirm` cùng lúc trên kỳ đã reconcile + sau khi confirm chạy `10` luồng gọi `POST /api/v1/admin/finance/settlements/{sid}/payouts` với số tiền > 50% cap (`amount = 50% + 1000`).
     - Verify:
       - Tất cả `100` webhook trả `200`, `0` lỗi `500`/deadlock.
       - Mỗi đơn trong `25` đơn đều `CONFIRMED` đúng 1 lần, có đúng `1` `payment(status='VERIFIED')` được áp dụng vào đơn, các thanh toán trùng transaction id không ghi thêm bản ghi `payment`, các giao dịch thừa khác mã chỉ sinh tối đa phần `REQUIRES_REVIEW` + `refund_request(ALREADY_PAID)` mà **không bao giờ cộng đúp tiền vào đơn hay sổ cái**.
       - Wave 2: `confirm` trả `200` idempotent (`1` `audit_log SETLLEMENT_CONFIRMED`, `0` trùng `settlement_line`), `payout` chỉ có đúng `1` lệnh `201 CREATED`, `9` lệnh dư bị chặn `409 CONFLICT` (`remainingPayableAmount >= 0`, `committed <= payableCap`).

  3. **`AC-04b 140 concurrent mixed hot traffic measures p95 against NFR-1 3000ms and NFR-2 5000ms`**
     - Setup: `3` stores `ACTIVE` với `6` `SaleBatch` (`30` hộp tổng cộng, lịch đa ngày/giá/category khác nhau), tạo sẵn `20` đơn hàng để test `/orders/{id}`, xóa `auth_rate_limit` sau setup.
     - Action: Đồng loạt phóng **`140` HTTP requests hỗn hợp** bằng `CountDownLatch`:
       - Nhóm `NFR1_LOGIN` (`40` requests): `POST /api/v1/auth/login` (40 tài khoản khác nhau).
       - Nhóm `NFR1_ACCOUNT_ME` (`25` requests): `GET /api/v1/accounts/me`.
       - Nhóm `NFR1_OFFER_DETAIL` (`25` requests): `GET /api/v1/surprise-boxes/{batchId}`.
       - Nhóm `NFR1_ORDER_DETAIL` (`20` requests): `GET /api/v1/orders/{orderId}`.
       - Nhóm `NFR2_SEARCH_LIST` (`30` requests): luân phiên `GET /api/v1/surprise-boxes?page=0&size=20`, `GET /api/v1/surprise-boxes?categoryCode=BAKERY&maxPrice=50000`, `GET /api/v1/store-search?q=Bánh`, `GET /api/v1/store-map`.
     - Verify:
       - `140/140` requests trả HTTP `200 OK` (`0` lỗi `429`, `0` lỗi `5xx`, `0` connection timeout).
       - In đầy đủ bảng thống kê cho từng nhóm + tổng hợp `NFR-1` & `NFR-2`.
       - Assert:
         - Tổng hợp **`NFR-1`** (tất cả 110 request nhóm `NFR1_*`) và từng nhóm con: **`p95 <= 3000 ms`**.
         - Tổng hợp **`NFR-2`** (tất cả 30 request nhóm `NFR2_*`): **`p95 <= 5000 ms`**.

---

## 3. Kế hoạch triển khai theo từng bước (`T9.1-01`..`T9.1-06`)

| Step | Nội dung công việc | Đầu ra |
|---|---|---|
| **T9.1-01** | Tạo `LatencyRecorder.kt` (`ConcurrentLoadHarness`, nearest-rank percentile, markdown summary printer, assertions). | `src/test/kotlin/com/foodrescue/backend/support/LatencyRecorder.kt` |
| **T9.1-02** | Tạo `E2eWorkflowTests.kt` gồm trọn `AC-01` (100% HTTP MVP 4 roles) + `AC-02` (5 kịch bản rẽ nhánh sự cố). | `src/test/kotlin/com/foodrescue/backend/E2eWorkflowTests.kt` |
| **T9.1-03** | Chạy targeted test `E2eWorkflowTests` qua Gradle, rà log/evidence & sửa nếu có thiếu sót fixture hoặc phát hiện bug tích hợp thực tế (báo cáo rõ nếu chạm prod code). | Pass 6/6 tests trong `E2eWorkflowTests` |
| **T9.1-04** | Tạo `ConcurrentLoadAndLatencyTests.kt` (`105` users tranh `15` hộp, `100` concurrent webhooks + `20` settlement/payout races, `140` mixed hot-endpoint p95 benchmark), chạy targeted verify và thu số liệu `min/p50/p95/p99/max`. | `src/test/kotlin/com/foodrescue/backend/ConcurrentLoadAndLatencyTests.kt` |
| **T9.1-05** | Chạy full Gradle build: `./gradlew.bat --gradle-user-home C:/Users/WIN-LOR/.gradle build --console=plain`; đọc trực tiếp `build/reports/tests/test/index.html` và tất cả `build/test-results/test/TEST-*.xml`. | `BUILD SUCCESSFUL`, 0 FAIL, 0 ERROR |
| **T9.1-06** | Lập báo cáo `03-implementation-control.txt` (bảng p50/p95/p99 thực tế, kịch bản bấm tay Swagger `/docs`, checklist tích hợp Mobile Android, ghi chú cho T9.2 & T9.3); cập nhật `[x] T9.1` trong `roadmap-3-9.md` và whitelist `!docs/specs/t9-1-e2e-and-load-tests/` trong `.gitignore`. | `03-implementation-control.txt`, `roadmap-3-9.md`, `.gitignore` |

---

## 4. Truy vết AC → Task → Kiểm chứng

| AC | Yêu cầu | Task | Test Case |
|---|---|---|---|
| **AC-01** | MVP toàn trình 4 vai trò 100% HTTP API từ rỗng tới thống kê T8.5 | T9.1-02, T9.1-03 | `E2eWorkflowTests :: AC-01 full MVP happy path...` |
| **AC-02** | 5 luồng rẽ nhánh sự cố bảo toàn tồn kho & sổ cái | T9.1-02, T9.1-03 | 5 tests `E2eWorkflowTests :: AC-02 branch 1..5...` |
| **AC-03** | `≥ 100` người dùng đồng thời tranh hộp hữu hạn, không trùng `box_id` | T9.1-01, T9.1-04 | `ConcurrentLoadAndLatencyTests :: AC-03 105 concurrent customers...` |
| **AC-04** | `≥ 100` webhook/race không ghi lặp & `p95 ≤ 3000ms` (`NFR-1`), `≤ 5000ms` (`NFR-2`) | T9.1-01, T9.1-04 | `ConcurrentLoadAndLatencyTests :: AC-04a...`, `AC-04b...` |
| **AC-05** | Full Gradle build xanh cùng 62 suites cũ, đọc HTML/XML | T9.1-05 | `./gradlew.bat build`, `index.html`, `TEST-*.xml` |
| **AC-06** | Số liệu đo, kịch bản Swagger `/docs` & checklist Mobile Android | T9.1-06 | `03-implementation-control.txt` |

---

## 5. Rủi ro kỹ thuật & Rollback

1. **Rủi ro 1 — HikariCP pool mặc định (`10` connection) nghẽn khi `140` HTTP thread đồng thời trên máy local Docker/Testcontainers:**
   - *Biện pháp:* Nhờ giữ nguyên pool mặc định (`10`), ta đo được sức chịu tải trung thực nhất của app. Nếu quá trình test thực tế cho thấy transaction login (`BCrypt` CPU-bound hoặc DB queue) làm `p95` vượt 3000ms trên Docker Testcontainers đơn nhân, sẽ đo tách riêng chi phí BCrypt/Hikari wait, ghi rõ nguyên nhân thực tế vào báo cáo và đánh giá khuyến nghị tuning `Hikari`/`Tomcat`/BCrypt cost (hoặc fix nếu là N+1 query bottleneck) trước khi kết luận.
2. **Rủi ro 2 — Phát hiện bug tích hợp thực sự khi nối 100% HTTP (không dùng SQL shortcut):**
   - *Biện pháp:* Nếu E2E `100% HTTP` bộc lộ bug thực sự ở bất kỳ tầng nào (ví dụ thiếu field DTO, mismatch timezone/version, hoặc thiếu trạng thái chuyển tiếp), sẽ phân tích nguyên nhân gốc rễ, báo cáo rõ trong `03-implementation-control.txt` (mục `PHÁT HIỆN`), và sửa triệt để kèm regression test theo đúng `Q1`.
3. **Rủi ro 3 — Rate limit single-IP (`127.0.0.1`) gây `429` giả trong suite test tải:**
   - *Biện pháp:* Xử lý bằng chiến lược dọn bảng `auth_rate_limit` giữa các batch setup 8 account và giữ số lượng `/auth/login` trong burst hỗn hợp `≤ 40` request (< `LOGIN_IP(100)`), hoàn toàn không sửa hay nới lỏng `RateLimitPolicy` production.
4. **Rollback:** Vì T9.1 chỉ bổ sung test suites & tài liệu spec trong `src/test/kotlin/**` và `docs/specs/t9-1-e2e-and-load-tests/`, có thể gỡ bỏ sạch sẽ 3 file test mới nếu cần mà không chạm tới database migration hay logic nghiệp vụ hiện hành (không thực hiện lệnh Git theo quy ước repo).

## Ghi nhận ổn định kiểm thử trong đợt T9.1–T9.3 (2026-11-29)

- FileUploadTests quota burst có thể qua mốc15 phút của DB clock (đã gặp06:59:57→07:00:01 UTC). Sửa riêng test để xác nhận window reset trước khi điền phần allowance còn lại và assert429; giữ quota30 và kiểm tra quota per-account. Production clock/RateLimitStore/Policy không đổi.

## Tái kiểm chứng 2026-11-29 sau T9.2–T9.3

- Full BUILD SUCCESSFUL (15m 47s); đọc trực tiếp HTML và toàn bộ XML: 69 suites, 400 tests = 399 PASS / 1 SKIPPED có sẵn / 0 FAIL / 0 ERROR. HTML counters 400/0/1, test duration 15m39.79s.
- Existing skip duy nhất: SwaggerUiContextPathTests :: hold disposable browser sandbox until stop signal().
- E2eWorkflowTests 6/6 và ConcurrentLoadAndLatencyTests 3/3 PASS trên mã cuối; p95 tranh hộp 1790ms, normal 2740ms, search 2585ms (giới hạn 3000/3000/5000ms).
- JAR chứa dependency vá và config/OpenAPI đúng bytes; không devtools. Source snapshot 637 files giữ nguyên trong full build; không sửa mã để đóng báo cáo.
