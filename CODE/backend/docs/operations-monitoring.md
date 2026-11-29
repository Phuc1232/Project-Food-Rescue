# Vận hành và tra cứu lỗi FoodRescue

**Ngày:** 2026-11-29. T9.2 đã kiểm chứng bằng full build ngày 2026-11-29; xem báo cáo triển khai và giới hạn bên dưới.

## 1. Từ Android tới log

Khi app báo lỗi, lấy `requestId`, HTTP status, mã `ApiError.code` và thời điểm UTC. Tìm trường `requestId` trong stdout JSON backend (prod/default); dev/test có format một dòng dễ đọc. `X-Request-ID` do server sinh, trùng field trong ApiError; header client gửi không được tin. Không yêu cầu người dùng gửi JWT, refresh token, STK hoặc mã nhận hàng để tra lỗi.

Request completion event có method, route template, status và duration. Không log body/query/full URL hoặc header Authorization. Lỗi 500/503 có exception type và stack frames/cause types, không ghi exception messages hoặc SQL values. Redaction là lớp dự phòng; code mới vẫn phải chọn trường log an toàn. File/JDBC/provider lỗi có thể cần tra thêm theo type/frame và thời điểm, không bật debug payload/SQL binds trên production để chữa thiếu thông tin.

Job có requestId riêng cho một lần chạy, không kế thừa ngẫu nhiên correlation của request trước. MDC được khôi phục/dọn sau mỗi request/job.

## 2. Health và metrics

- Public probes: `/actuator/health/liveness`, `/actuator/health/readiness`; không có components/details. Readiness có kiểm tra DB; liveness không dùng DB làm điều kiện.
- `GET /actuator/metrics` và `/actuator/metrics/{name}` dùng ADMIN Bearer token. Anonymous 401, Customer/Owner/Staff 403. Đây là công cụ vận hành; Android không polling metrics.
- `env/configprops/beans/heapdump/mappings` không được expose. Giữ Swagger khóa ở prod, kể cả khi nhầm bật thêm dev/test.

| Metric | Ý nghĩa |
|---|---|
| `foodrescue.payments.pending_requests` | PENDING/READY payment_request trên đơn PENDING_PAYMENT |
| `foodrescue.payments.requires_review` | Payment cần đối chiếu thủ công |
| `foodrescue.refund_requests.pending` | Nghĩa vụ hoàn PENDING/APPROVED chưa hoàn tất |
| `foodrescue.notifications.failed` | Notification đã FAILED |
| `foodrescue.jobs.executions` | Counter theo job và outcome success/error |
| `foodrescue.jobs.duration` | Timer thời gian một lần chạy gồm vòng drain |
| `http.server.requests` | HTTP latency/status theo route; số percentile cần cấu hình registry tương ứng |
| `jvm.memory.used`, `hikaricp.connections.active/pending` | Bộ nhớ và áp lực pool DB (tên thực tế xem metrics index) |

Gauges nghiệp vụ đọc COUNT từ DB tại lúc đo; lỗi DB có thể cho NaN/measurement không hợp lệ, **không coi là 0**. Chỉ đọc với tần suất phù hợp (gợi ý bắt đầu 30–60s), kiểm tra chi phí COUNT trên dữ liệu thật. Các replicas cùng DB thấy cùng gauge, không cộng các bản sao để thành tổng nghiệp vụ. Counters/timers thuộc process, reset khi restart.

`success` của job nghĩa là invocation không ném exception; không có nghĩa mọi item thành công. NotificationDispatchService và PaymentReconciliationService có lỗi từng item được xử lý bên trong; xem thêm notification/payment gauges và report nghiệp vụ. Wrapper ghi error và ném lại exception thay vì báo thành công; scheduler giữ lịch xử lý như trước.

## 3. Danh mục cảnh báo cần cấu hình ở hạ tầng

| Tín hiệu | Việc kiểm tra |
|---|---|
| Readiness DOWN hoặc 5xx tăng | DB/network/pool, log requestId; không tự reconcile tiền hàng loạt |
| Pending payment tăng liên tục | Provider/mail/webhook reachability, reconciliation job; đối chiếu đơn, không tự set CONFIRMED |
| REQUIRES_REVIEW >0 | Admin mở màn hình giao dịch để đối chiếu; metric không phải lệnh hoàn tiền |
| Refund pending tồn kéo dài | Quy trình hoàn thủ công và bằng chứng chuyển khoản; không tự đánh dấu SUCCEEDED |
| Notifications FAILED >0 | SMTP, retry attempts, inbox; no-show chưa có căn cứ nhận thông báo chưa mở hết hạn |
| Job error counter tăng hoặc không có lần chạy trong nhiều chu kỳ | Log theo job/requestId, cấu hình enabled, scheduler và DB locks |
| Latency/pool pending tăng | So với workload, connections và vCPU đã đo; không giảm strength password hash hoặc bỏ quota |

Ngưỡng cảnh báo nghiệp vụ phụ thuộc lưu lượng/SLA; chốt sau khi có baseline staging. T9.2 cung cấp telemetry/runbook, chưa tạo rule trong Prometheus/Grafana hay gửi cảnh báo đến bên thứ ba.

## 4. Kiểm tra dependency định kỳ

Chạy `./gradlew.bat securityDependencyManifest`, rồi `python scripts/security/audit_dependencies.py --manifest build/reports/security/dependencies.txt --output build/reports/security/osv.json`. Thêm `--gradle-user-home C:/Users/WIN-LOR/.gradle` nếu môi trường hiện tại cần cache đó. Script dùng Python standard library và gửi duy nhất tọa độ Maven công khai tới OSV. Exit 0: scan đủ, không có advisory được trả về; exit 1: có advisory; exit 2: scan lỗi/chưa đủ. Không coi output cũ hoặc scan lỗi là sạch.

Manifest gồm dependency runtime đã resolve (bỏ devtools) và Swagger UI đóng gói. Không bao gồm container/OS/JDK/Gradle plugins/test-only dependency. Chạy lại sau mỗi nâng cấp và trước release; CVE mới có thể được công bố sau thời điểm báo cáo. `python -m unittest discover -s scripts/security -p "test_*.py"` kiểm chứng utility fail-closed.
