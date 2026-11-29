# Business Definition: T9.2 — Giám sát (Monitoring, Metrics & Structured Logging)

**Status:** Người dùng đã chấp thuận đợt triển khai T9.1–T9.3 ngày 2026-11-29; xem 02-plan.md
**Updated:** 2026-11-29
**Scope:** T9.2 (`roadmap-3-9.md`, `NFR-15`: Spring Boot Actuator metrics bảo mật cho vận hành, log có cấu trúc kèm `requestId` trên mọi request/lỗi 5xx, bộ chỉ số nghiệp vụ theo thời gian thực cho thanh toán treo / `payment REQUIRES_REVIEW` / hoàn tiền chờ / notification lỗi / 7 `@Scheduled` jobs, và kiểm chứng không rò rỉ thông tin nhạy cảm qua log hoặc Actuator).  
**Phụ thuộc:** T9.1 (`[x]`) trong [roadmap-3-9.md](../roadmap-3-9.md).

---

## 1. Bối cảnh và mục tiêu

Sau khi **T9.1** xác nhận toàn bộ 64 test suites (386 tests: 385 PASS / 1 SKIPPED / 0 FAIL / 0 ERROR) hoạt động thông suốt 100% HTTP qua cả 4 vai trò và đạt ngưỡng hiệu năng đồng thời cho **Mobile Android**, bước **T9.2** hoàn thiện lớp **observability (giám sát & chẩn đoán sự cố)** trước bước rà soát bảo mật tổng thể (**T9.3**):

1. **Giám sát tình trạng nghiệp vụ sống còn (Financial & Job Health):**
   - Trong vận hành thật (đặc biệt khi kết nối app Mobile Android + webhook payOS thật), quản trị viên và đội vận hành cần nhìn thấy ngay qua metrics các điểm nghẽn tài chính/hệ thống:
     - Yêu cầu thanh toán còn treo (`payment_request` ở `PENDING`/`READY` gắn đơn đang mở hoặc chờ đối chiếu).
     - Giao dịch thanh toán rơi vào trạng thái cần soát tay (`payment.status = 'REQUIRES_REVIEW'`, ví dụ tiền đến muộn, thừa hoặc trùng lệch).
     - Nghĩa vụ hoàn tiền còn chờ xử lý (`refund_request` trạng thái `PENDING` / `APPROVED` chưa chuyển khoản xong).
     - Tình trạng hàng đợi thông báo thất bại (`notification.status = 'FAILED'`) và kết quả/số lần lỗi của **7 background `@Scheduled` jobs**.
2. **Truy vết sự cố từ lỗi Mobile Android về log backend qua `X-Request-ID`:**
   - Theo checklist Android ở T9.1, mọi `ApiError` trả cho app đều chứa `requestId` (cùng header `X-Request-ID`). Tuy nhiên kiểm tra hiện tại cho thấy:
     - `ApiExceptionHandler` đang trả `500 INTERNAL_ERROR` hoặc `503 SERVICE_UNAVAILABLE` mà **chưa ghi log server** kèm `requestId`.
     - Chưa có `logback-spring.xml` cấu hình structured log (kèm `%X{requestId}` / JSON fields) và cơ chế kiểm chứng che giấu bí mật khi ghi log.
3. **Bảo vệ tuyệt đối thông tin nhạy cảm & giữ nguyên hợp đồng sức khỏe production:**
   - `ProductionApiContractTests` khẳng định `/actuator/health/readiness` (`200`) **không lộ `components`** và `/actuator/env` (`401`) bị khóa. Mọi mở rộng metrics ở T9.2 không được làm rò rỉ cấu hình/biến môi trường/token/STK/mật khẩu.

---

## 2. Khảo sát mã nguồn hiện tại (post-T9.1)

1. **Actuator & Security (`application.yml`, `SecurityConfiguration.kt`, `ApiContractTests.kt`):**
   - [`application.yml`](../../src/main/resources/application.yml#L47-L59): Hiện chỉ có `management.endpoints.web.exposure.include: health`, `show-details: never`, `probes.enabled: true`.
   - [`SecurityConfiguration.kt`](../../src/main/kotlin/com/foodrescue/backend/middleware/SecurityConfiguration.kt#L45-L58): Cho phép công khai `/actuator/health/liveness` và `/actuator/health/readiness`; mọi đường dẫn khác ngoài `/api/v1/**` (và `/docs` ở `dev/test`) đều rơi vào `.anyRequest().denyAll()` (anonymous trả `401`, authenticated thiếu quyền trả `403`).
   - Chưa có `spring-boot-starter-micrometer-metrics` custom binder hay endpoint `/actuator/metrics`.
2. **Logging & Exception Handling (`RequestIdFilter.kt`, `ApiExceptionHandler.kt`, `application-prod.yml`):**
   - [`RequestIdFilter.kt`](../../src/main/kotlin/com/foodrescue/backend/middleware/request/RequestIdFilter.kt): Sinh UUID server-side, đặt vào header `X-Request-ID` và `MDC["requestId"]`, dọn `MDC` ở `finally`.
   - [`ApiExceptionHandler.kt`](../../src/main/kotlin/com/foodrescue/backend/common/exception/ApiExceptionHandler.kt#L32-L34): Nhánh `DataAccessException -> 503` và `else -> 500` **chưa ghi log** exception gốc kèm `requestId` — gây khó khăn khi Mobile Android báo lỗi kèm `requestId` nhưng server không có dòng log tương ứng.
   - Chưa có `src/main/resources/logback-spring.xml` chuẩn hóa format log có cấu trúc kèm `requestId` và masker che token/credential.
3. **7 Background `@Scheduled` Jobs hiện hành:**
   - [`OrderExpiryJob.kt`](../../src/main/kotlin/com/foodrescue/backend/order/service/OrderExpiryJob.kt) (hết hạn giữ hộp 10 phút)
   - [`NoShowOverdueJob.kt`](../../src/main/kotlin/com/foodrescue/backend/pickup/service/NoShowOverdueJob.kt) (đánh dấu quá hạn nhận hàng)
   - [`NoShowCompensationJob.kt`](../../src/main/kotlin/com/foodrescue/backend/pickup/service/NoShowCompensationJob.kt) (mở khóa bồi hoàn no-show sau 48h)
   - [`PaymentReconciliationJob.kt`](../../src/main/kotlin/com/foodrescue/backend/payment/service/PaymentReconciliationJob.kt) (đối chiếu payment treo với payOS)
   - [`LedgerPostingJob.kt`](../../src/main/kotlin/com/foodrescue/backend/finance/service/LedgerPostingJob.kt) (hạch toán `financial_event` vào `ledger_entry`)
   - [`NotificationDispatchJob.kt`](../../src/main/kotlin/com/foodrescue/backend/notification/service/NotificationDispatchJob.kt) (gửi outbox notification/email)
   - [`RateLimitCleanupJob.kt`](../../src/main/kotlin/com/foodrescue/backend/middleware/ratelimit/RateLimitCleanupJob.kt) (dọn bản ghi quota hết hạn)
   - Hiện tất cả các job đều chạy trực tiếp mà **chưa có wrapper/metric đếm số lần chạy, thời gian xử lý, hay số lần lỗi** để cảnh báo vận hành.

---

## 3. Phạm vi

### Trong phạm vi (`T9.2`):
1. **Actuator Metrics & Access Control:**
   - Mở endpoint `metrics` trên Actuator (`health,metrics`), vẫn khóa hoàn toàn `env`, `configprops`, `beans`, `heapdump`, `mappings` và giữ `health.show-details: never`.
   - Giới hạn `/actuator/metrics/**` chỉ cho `ROLE_ADMIN` (anonymous `401`, Customer/Owner/Staff `403`, Admin `200`).
2. **Custom Micrometer Business Metrics & Job Telemetry:**
   - Cung cấp các gauge nghiệp vụ cập nhật chính xác từ DB: thanh toán đang treo, `payment REQUIRES_REVIEW`, nghĩa vụ hoàn chờ xử lý (`PENDING`/`APPROVED`), notification `FAILED`.
   - Bọc giám sát thống nhất cho 7 `@Scheduled` jobs (counter thành công/lỗi + timer thời lượng thực thi + log có cấu trúc khi có item xử lý hoặc lỗi xảy ra).
   - Không gắn các label/tag có cardinality cao hay chứa PII (như `email`, `orderId`, `userId`, `accountNumber`).
3. **Structured Logging kèm `requestId` & Sensitive Data Redaction:**
   - Cấu hình `logback-spring.xml` (structured JSON single-line cho `prod`/default, log đọc thuận tiện có `requestId` cho `dev`), không bật debug HTTP payload hay SQL parameter.
   - Ghi nhận log có cấu trúc kèm `requestId` tại `ApiExceptionHandler` (lỗi `500`/`503`) và các điểm sự kiện trọng yếu (webhook, job error) với cơ chế redact/mask tự động không để lộ `Bearer JWT`, `refreshToken`, `password`, `checksumKey`, `apiKey`, số tài khoản ngân hàng hoặc mã nhận hàng.
4. **Kiểm thử tự động đầy đủ & báo cáo kiểm soát:**
   - Integration & unit test xác minh quyền truy cập `/actuator/metrics/**`, giá trị các business metrics phản ánh đúng trạng thái DB, job error counter tăng khi job lỗi mà không làm vỡ lịch chạy, log JSON có `requestId` và không chứa chuỗi nhạy cảm.

### Ngoài phạm vi (`T9.2`):
1. Rà soát bảo mật OWASP toàn diện (IDOR toàn bộ endpoint, mass assignment, CORS `PUT`/`Idempotency-Key`, security headers, CVE dependency) — thực hiện ngay ở **T9.3**.
2. Backup/restore (`T9.4`) và CI/CD/staging deploy (`T9.5`) — **chừa lại theo yêu cầu người dùng**.
3. Dựng Prometheus/Grafana stack hoặc external log shipper — chỉ cung cấp chuẩn metrics + structured stdout log sẵn sàng thu thập.

---

## 4. Acceptance Criteria (`AC-01`..`AC-06`)

| ID | Given / When / Then |
|---|---|
| **AC-01** | **Given** ứng dụng chạy ở bất kỳ profile nào (`dev`, `test`, `prod`), **When** client gọi `/actuator/metrics` và `/actuator/metrics/{name}`, **Then** Admin nhận `200`, anonymous nhận `401`, Customer/Owner/Staff nhận `403`; đồng thời `/actuator/health/readiness` vẫn `200` không lộ `components` và `/actuator/env` vẫn bị chặn `401`/`403`. |
| **AC-02** | **Given** hệ thống có `payment_request` treo (`PENDING`/`READY` trên đơn `PENDING_PAYMENT`), `payment REQUIRES_REVIEW`, `refund_request` `PENDING`/`APPROVED` và `notification FAILED`, **When** đọc các business metric `foodrescue.*` qua `/actuator/metrics/...` hoặc `MeterRegistry`, **Then** giá trị metric khớp chính xác số lượng thực tế trong PostgreSQL và thay đổi ngay khi trạng thái nghiệp vụ đổi. |
| **AC-03** | **Given** 7 `@Scheduled` jobs vận hành hoặc gặp ngoại lệ mô phỏng trong test, **When** job thực thi xong hoặc gặp lỗi, **Then** counter `foodrescue.jobs.executions{job,outcome}` và timer tương ứng ghi nhận đúng `success` / `error`, đồng thời lỗi được log có cấu trúc mà không nuốt thông tin chẩn đoán. |
| **AC-04** | **Given** một request HTTP hợp lệ hoặc gặp lỗi server `500` / `503`, **When** đọc log ứng dụng sinh ra trong quá trình xử lý request đó, **Then** log chứa đúng trường `requestId` khớp header `X-Request-ID` & field `requestId` của `ApiError`, ở định dạng structured hợp lệ. |
| **AC-05** | **Given** payload hoặc thông báo lỗi chứa token (`Bearer ...`, `refreshToken`), mật khẩu, key payOS, hoặc số tài khoản ngân hàng, **When** hệ thống ghi log ứng dụng/ngoại lệ/job hoặc trả `/actuator/metrics`, **Then** không một chuỗi bí mật nguyên vẹn nào xuất hiện trong log hay metric tags/responses. |
| **AC-06** | **Given** toàn bộ bộ test mới của T9.2 chạy cùng 64 suite hiện có qua Gradle, **Then** tất cả suite đều `PASS` (`0 FAIL / 0 ERROR`, không skip/tắt/xóa test cũ) và có đủ tài liệu kiểm soát `03-implementation-control.txt`. |

---

## 5. Truy vết nguồn nghiệp vụ → AC

| Nguồn nghiệp vụ | Phạm vi đáp ứng | AC |
|---|---|---|
| **T9.2 Card** (`roadmap-3-9.md`) | Actuator metrics, log có cấu trúc kèm `requestId`, chỉ số nghiệp vụ (thanh toán treo, `payment REQUIRES_REVIEW`, hoàn chờ, job lỗi), không lộ thông tin nhạy cảm | AC-01..06 |
| **NFR-15** (`BaoCaoFoodRescue.pdf`) | Không lưu hay lộ dữ liệu nhạy cảm / bí mật vào log, response, công cụ giám sát | AC-01, AC-05 |
| **Ghi nhận từ T9.1** (`03-implementation-control.txt` mục 6) | Mở rộng Actuator từ `/health` sang metrics có phân quyền Admin, log lỗi `500/503` kèm `requestId` ở `ApiExceptionHandler`, theo dõi 7 `@Scheduled` jobs | AC-01..04 |

---

## 6. Quyết định Gate A (`Q1`–`Q4`, đã chấp thuận theo ủy quyền 2026-11-29)

1. **`Q1` (Phạm vi Actuator & phân quyền `/actuator/metrics`)**:
   - *Đề xuất (Recommended):* Chỉ expose `health,metrics` (`management.endpoints.web.exposure.include: health,metrics`), giữ nguyên `health.show-details: never` và khóa toàn bộ `/actuator/env`, `/configprops`, `/beans`, `/heapdump`. Mở quyền đọc `/actuator/metrics/**` chỉ cho **`ROLE_ADMIN`** (anonymous `401`, non-admin `403`) để bảo vệ hạ tầng đồng thời cho phép test & kiểm tra vận hành ngay trên một cổng HTTP.

2. **`Q2` (Danh mục Business Metrics & Job Telemetry `foodrescue.*`)**:
   - *Đề xuất (Recommended):* Cung cấp 4 DB gauges (dùng low-cardinality tags cố định, truy vấn count nhẹ theo index có sẵn):
     1) `foodrescue.payments.pending_requests` (`PaymentRequestStatus` `PENDING`/`READY` gắn đơn `PENDING_PAYMENT`)
     2) `foodrescue.payments.requires_review` (`Payment.status = 'REQUIRES_REVIEW'`)
     3) `foodrescue.refund_requests.pending` (`RefundRequest.status in ('PENDING','APPROVED')`)
     4) `foodrescue.notifications.failed` (`Notification.status = 'FAILED'`)
     Kèm telemetry chung cho **7 `@Scheduled` jobs** (`OrderExpiryJob`, `NoShowOverdueJob`, `NoShowCompensationJob`, `PaymentReconciliationJob`, `LedgerPostingJob`, `NotificationDispatchJob`, `RateLimitCleanupJob`): counter `foodrescue.jobs.executions{job,outcome="success|error"}` và timer `foodrescue.jobs.duration{job}`.

3. **`Q3` (Structured Logging format, `requestId` & Redaction)**:
   - *Đề xuất (Recommended):* Tạo `src/main/resources/logback-spring.xml` dùng JSON log một dòng/sự kiện cho `prod`/mặc định (chứa `timestamp`, `level`, `logger`, `thread`, `requestId` từ MDC, `message`, exception tóm tắt nếu có) và pattern dễ đọc kèm `[requestId=%X{requestId:-none}]` cho `dev`/`test`; đồng thời bổ sung redaction/masking pattern hoặc helper lọc token/mật khẩu/STK/checksum, và log lỗi `500`/`503` kèm `requestId` trong [`ApiExceptionHandler.kt`](../../src/main/kotlin/com/foodrescue/backend/common/exception/ApiExceptionHandler.kt).

4. **`Q4` (Hợp đồng `docs/api/openapi.yaml`)**:
   - *Đề xuất (Recommended):* Endpoint `/actuator/metrics/**` thuộc nhóm vận hành Spring Boot Actuator (không nằm dưới `/api/v1/**`, Mobile Android không gọi), nên **giữ nguyên `docs/api/openapi.yaml` (143 paths / 31 tags)** cho API ứng dụng.

## Ghi nhận đối chiếu và ủy quyền 2026-11-29

- Các Q1–Q4 dùng lựa chọn đề xuất theo phạm vi người dùng đã chấp thuận trong hội thoại; không cần hỏi lại cùng phạm vi.
- NFR-15 trong PDF gốc là thanh toán qua nhà cung cấp/không lưu thẻ; bảo vệ log/cá nhân thuộc NFR-13 và card T9.2. Các nhãn NFR-15 cũ bên trên cần đọc theo hiệu chỉnh này.
- Actuator hiện đã kéo spring-boot-starter-micrometer-metrics transitively; chỉ thiếu custom instrumentation và exposure, không cần thêm starter.
