# Technical Plan: T9.3 — Rà soát bảo mật

**Ngày:** 2026-11-29. **Trạng thái:** Hoàn tất triển khai và kiểm chứng ngày 2026-11-29.

## 1. Quyết định đã được ủy quyền

Thực hiện ngay sau instrumentation T9.2 trong cùng đợt người dùng đã chấp thuận. Giữ tests/migration/invariants cũ. T9.1 là bộ kiểm chứng liên hoàn và tải cuối đợt; không viết lại chức năng đã có. Không deploy/commit/backup infrastructure.

## 2. Thiết kế và truy vết

| Nhóm/file | Thiết kế | AC |
|---|---|---|
| `SecurityConfiguration.kt` | thêm PUT, Idempotency-Key vào CORS allowlist; giữ origins tường minh, no credentials; bảo vệ Actuator, deny mặc định; headers an toàn; ADMIN filter trước MVC; CORS từ chối toàn bộ preflight có header lạ | 04,05 |
| controllers/services/policies hiện có | inventory tất cả 143 paths/methods; review UUID scopes, DTO strict, kiểm quyền server, file links; chỉ sửa finding có căn cứ | 01–03 |
| `SecurityReviewTests.kt` và tests hiện hành | cross-account/store tests thật, mass assignment, headers/CORS, spoof forwarding, upload/webhook/session | 01–05 |
| `build.gradle.kts` | dependency patch có chọn lọc: khảo sát Tomcat >=11.0.25; bcprov >=1.85; Jackson 3.1.x BOM >=3.1.7, giữ family đồng bộ; xác minh version có phát hành, tương thích và scan lại | 06 |
| script audit + Gradle manifest task | xuất tọa độ resolved chính xác; query OSV theo batch, report timestamp/count/advisories; lỗi network/scan phải trả failure, không báo sạch giả | 06 |
| `04-security-inventory.md` | method/path → enforcement/test + static/dynamic evidence; OWASP finding/status/giới hạn | 01–06 |
| `docs/android-integration.md`, `docs/cloud-readiness.md` | checklist và request examples theo contract, TLS/edge/keys/storage/health | 07 |
| report riêng T9.2/T9.3 + bổ sung report T9.1 | kết quả tests từng suite, load thật, hashes, thao tác Swagger | 07 |

Production hiện `forward-headers-strategy: none`: giữ không tin X-Forwarded-Proto từ public peer; HTTPS/HSTS ở TLS termination proxy phải cấu hình ở T9.5. Kiểm chứng app phát HSTS trên secure request và không dựa vào header giả để nhận secure. Android native OkHttp không chịu CORS; không mở `*` để chữa lỗi kết nối.

Ghi nhận patch version trong plan là candidate từ advisory, chưa áp dụng khi baseline chưa xanh. Xác minh primary Maven metadata và OSV range; nếu cần upgrade vượt patch, ghi lý do và regression tương thích. Không quét/chia sẻ source, secrets, .env; OSV chỉ nhận tên/version công khai. Runtime scan không thay thế audit container/OS/build tooling ở T9.5.

## 3. Quy trình TDD/kiểm chứng

- [x] Baseline khôi phục và xanh; XML/HTML đã đọc và lưu snapshot (64 suites, 386 tests, 385 PASS/1 SKIPPED).
- [x] Inventory static và scan dependency (lượt đầu 118 versions, findings đã ghi nhận).
- [x] RED CORS PUT/Idempotency-Key và test security regressions cần thêm.
- [x] Áp dụng fix có phạm vi, cập nhật findings/test evidence.
- [x] Quét dependency lại và kiểm chứng headers/ACL/privacy.
- [x] Chạy lại 6 E2E + 3 load; đo p95 <=3s thường / <=5s search, >=100 concurrent users.
- [x] Full build; đọc HTML/XML từng suite, báo rõ existing skip; nếu cần batch do tool timeout thì ghi đúng giới hạn và evidence không chồng/bỏ sót.
- [x] Đóng report/roadmap và tài liệu Android/cloud.

Rollback chỉ code/config/dependency; không có migration mới dự kiến. Không giảm strength hash, quota, timeout/assertion hay bỏ test để che lỗi.

## 4. Nguồn kỹ thuật

- https://api-security.owasp.org/editions/2023/en/0x00-header/
- https://google.github.io/osv.dev/api/
- https://developer.android.com/privacy-and-security/security-config
- https://docs.spring.io/spring-security/reference/servlet/exploits/headers.html

## Ghi nhận triển khai

- Bản vá đã xác minh có trên Maven Central: Tomcat 11.0.25, Jackson BOM 3.1.7, bcprov 1.85. Không đổi Spring Boot 4.1.1/Kotlin/JDK hoặc giảm Argon2id.
- Thêm ADMIN guard ở filter để bao phủ cả validation trước method security. CORS strict kiểm tra tất cả requested headers, tránh trả preflight 200 với danh sách cho phép chỉ là giao của tập headers.
- Bỏ provider response code/exception message không đáng tin khỏi log, giữ HTTP status và exception kind.

## Bằng chứng đóng task

- Full BUILD SUCCESSFUL (15m 47s); đọc trực tiếp HTML và toàn bộ XML: 69 suites, 400 tests = 399 PASS / 1 SKIPPED có sẵn / 0 FAIL / 0 ERROR. HTML counters 400/0/1, test duration 15m39.79s.
- Existing skip duy nhất: SwaggerUiContextPathTests :: hold disposable browser sandbox until stop signal().
- E2eWorkflowTests 6/6 và ConcurrentLoadAndLatencyTests 3/3 PASS trên mã cuối; p95 tranh hộp 1790ms, normal 2740ms, search 2585ms (giới hạn 3000/3000/5000ms).
- JAR chứa dependency vá và config/OpenAPI đúng bytes; không devtools. Source snapshot 637 files giữ nguyên trong full build; không sửa mã để đóng báo cáo.
