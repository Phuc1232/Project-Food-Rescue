# Technical Plan: T9.2 — Giám sát

**Ngày:** 2026-11-29. **Trạng thái:** Hoàn tất triển khai và kiểm chứng ngày 2026-11-29.

## 1. Quyết định và phạm vi

Người dùng yêu cầu làm chung T9.1–T9.3 và đã chấp thuận đề xuất trong hội thoại ngày 2026-11-29. Đây là ủy quyền triển khai cả Gate A/B trong đợt này, bao gồm các sửa đổi middleware, exception handler, jobs, cấu hình và tài liệu đã nêu; không yêu cầu duyệt lại cùng phạm vi. T9.1 đã hoàn thành, dùng lại E2E/load làm regression. Không làm T9.4/T9.5, không deploy, commit hoặc dùng giao dịch thật.

Giữ 26 migrations, 43 entities, 143 API paths và 31 tags. Metrics vận hành không thuộc OpenAPI ứng dụng. Không thay công thức tiền hay ranh giới transaction của nghiệp vụ.

Đối chiếu PDF gốc Chương 3, trang PDF 20–21: NFR-13 bảo vệ thông tin cá nhân/giao dịch/tài khoản nhận tiền; NFR-15 yêu cầu thanh toán qua nhà cung cấp, không lưu thông tin thẻ. Tài liệu Gate A cũ gắn NFR-15 trực tiếp với bảo mật log chưa chính xác; privacy/log thuộc NFR-13 và yêu cầu card T9.2. Không thay đổi nội dung NFR nguồn.

## 2. Thiết kế

- Expose `health,metrics`; `/actuator/metrics` và con chỉ ADMIN; anonymous 401, vai trò khác 403. Health probes không lộ components. `env/configprops/heapdump/beans/mappings` tiếp tục khóa. Metrics có thể thu qua adapter giám sát ở bước triển khai hạ tầng sau; chưa dựng Prometheus/Grafana.
- Micrometer đã có qua Actuator: không thêm starter không cần thiết. Gauges SQL COUNT theo trạng thái thực: `foodrescue.payments.pending_requests` (PENDING/READY và order PENDING_PAYMENT), `foodrescue.payments.requires_review`, `foodrescue.refund_requests.pending` (PENDING/APPROVED), `foodrescue.notifications.failed`. Tham chiếu gauge được giữ bởi singleton bean. Không dùng id/email làm tags; chi phí COUNT cần theo dõi ở cloud.
- `JobTelemetry` dùng counter `foodrescue.jobs.executions{job,outcome}` và timer `foodrescue.jobs.duration{job}` với whitelist đúng 7 job. Đo toàn lần drain, giữ nguyên logic batch/locks/retry. Ghi nhận lỗi rồi ném lại để scheduler hiện hành xử lý, không báo thành công giả. Không thay đổi API service gọi trực tiếp từ tests.
- Encoder Logback dùng dependency JSON đã có, tạo JSON một dòng ở prod/default, format đọc dễ ở dev/test; prod thắng khi nhiều profile. Lấy requestId MDC, sanitize message; throwable chỉ xuất class và vị trí stack/cause, bỏ message chứa payload/SQL/secret. Redact credential fields, Bearer/JWT, email, bank/pickup fields ở cả format. Không log body, query string, Authorization hoặc SQL binds.
- Request completion log: HTTP method/status/duration/route template, requestId server-side; không log path/query người dùng tự truyền. Giữ header và MDC cleanup hiện hành. Exception handler log 500/503 gồm mã lỗi và exception type/stack an toàn, kể cả ApiException 503.

## 3. File và kiểm thử

| File/nhóm | Công việc | AC |
|---|---|---|
| `monitoring/BusinessMetrics.kt` | DB gauges | 02,05 |
| `monitoring/JobTelemetry.kt`, 7 `*Job.kt` | counter/timer và lỗi | 03,05 |
| `monitoring/logging/*`, `logback-spring.xml` | encoder/redaction | 04,05 |
| `ApiExceptionHandler.kt`, `RequestIdFilter.kt` | trace lỗi và request | 04,05 |
| `application.yml`, `SecurityConfiguration.kt` | exposure và ACL | 01 |
| `MonitoringTests.kt`, `MonitoringLoggingTests.kt`, `JobTelemetryTests.kt` | test trước, RED rồi GREEN | 01–06 |
| `docs/operations-monitoring.md` | metrics, cảnh báo, requestId, giới hạn | 06 |

Test bằng PostgreSQL Testcontainers/FakePaymentGateway. Kiểm tra anonymous/Customer/Owner/Staff/Admin; số metric thay đổi theo DB; thất bại job ghi error và không tăng success; JSON hợp lệ và không có sentinel secret; requestId khớp header/lỗi. Dùng lại production/docs/security contract suites. Sau T9.3 chạy E2E/load và toàn bộ suite, đọc XML/HTML trực tiếp.

## 4. Checklist và rollout

- [x] Baseline xanh sau khôi phục Docker: BUILD SUCCESSFUL 13m29s, 64 suites / 386 tests (385 PASS / 1 existing SKIPPED).
- [x] TDD RED với endpoint metrics chưa mở.
- [x] Metrics/ACL; logging và trace; 7 jobs.
- [x] Tests mục tiêu 14/14 PASS; guide và report đã soạn, chờ bổ sung full build.
- [x] Regression tổng hợp T9.1–T9.3; cập nhật roadmap.

Rollback bằng gỡ instrumentation/config/encoder; không có dữ liệu hay migration cần rollback. Không tắt/skip test. Nếu baseline có lỗi nghiệp vụ, ghi nhận và dừng theo quy định repo; lỗi môi trường cần khôi phục trước khi sửa production.

## 5. Nguồn kỹ thuật

- https://docs.spring.io/spring-boot/reference/actuator/endpoints.html
- https://docs.spring.io/spring-boot/4.1/reference/features/logging.html
- https://docs.micrometer.io/micrometer/reference/concepts/gauges.html

- Full suite phát hiện cache nhiều Spring contexts giữ pool vượt PostgreSQL max_connections. ProductionMonitoringTests và SecurityReviewTests đóng context AFTER_CLASS; không thay pool size, tải >=100, PostgreSQL limits hoặc tắt tests.

## Bằng chứng đóng task

- Full BUILD SUCCESSFUL (15m 47s); đọc trực tiếp HTML và toàn bộ XML: 69 suites, 400 tests = 399 PASS / 1 SKIPPED có sẵn / 0 FAIL / 0 ERROR. HTML counters 400/0/1, test duration 15m39.79s.
- Existing skip duy nhất: SwaggerUiContextPathTests :: hold disposable browser sandbox until stop signal().
- E2eWorkflowTests 6/6 và ConcurrentLoadAndLatencyTests 3/3 PASS trên mã cuối; p95 tranh hộp 1790ms, normal 2740ms, search 2585ms (giới hạn 3000/3000/5000ms).
- JAR chứa dependency vá và config/OpenAPI đúng bytes; không devtools. Source snapshot 637 files giữ nguyên trong full build; không sửa mã để đóng báo cáo.
