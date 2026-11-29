# Business Definition: T9.3 — Rà soát bảo mật và bàn giao tích hợp

**Ngày:** 2026-11-29. **Trạng thái:** Hoàn tất triển khai và kiểm chứng; phạm vi được người dùng chấp thuận trong đợt T9.1–T9.3.

## 1. Bối cảnh và nguồn sự thật

T9.1 đã có 6 E2E tests, 3 load tests; T9.2 có kế hoạch instrumentation. Người dùng yêu cầu triển khai chung để kết nối Android và chuẩn bị cloud. Nguồn nghiệp vụ: card T9.3, Chương 3 PDF `../../DOCX/BaoCaoFoodRescue.pdf`, trang PDF 20–21 (NFR-9..15), báo cáo T9.1 mục 5–6 và API OpenAPI hiện tại.

| Nguồn | Yêu cầu | AC |
|---|---|---|
| NFR-9 | HTTPS/TLS app/web/server; hướng dẫn edge/proxy và Android debug/release | 05,07 |
| NFR-10 | Hash mật khẩu an toàn | 02,06 |
| NFR-11..12 | 4 vai trò; kiểm quyền và sở hữu phía server | 01,02 |
| NFR-13 | Bảo vệ cá nhân, giao dịch và tài khoản ngân hàng | 01,03,05 |
| NFR-14 | Chống lạm dụng login/pickup và truy cập bất thường | 02,03 |
| NFR-15 | Qua payment provider, không lưu thẻ | 03,07 |
| T9.3 card / OWASP API Top 10 | IDOR, mass assignment, rate limit, upload, webhook, CVE, headers, CORS | 01–07 |

## 2. Vai trò và luồng

Khách chỉ thấy đơn/phiên/file được phép; Owner/Staff giới hạn store, assignment và permission hiện tại; ADMIN có chức năng quản trị theo chính sách hiện hành. Monitoring có ACL riêng. Anonymous chỉ được routes công khai, webhook xác thực HMAC độc lập. Không dựa vào ẩn nút trên Android hay CORS để phân quyền.

Luồng rà: inventory toàn bộ method/path trong OpenAPI → map controller/service/policy và tests → kiểm tra static → bổ sung HTTP tests ở ranh giới chưa được phủ → sửa lỗi có căn cứ → test regression → công bố findings, phạm vi kiểm thử và giới hạn.

## 3. Acceptance criteria

| AC | Given / When / Then |
|---|---|
| 01 | Với endpoint nhận id, khi người ngoài scope thử đọc/ghi, trả 403/404 đúng contract và không thay đổi dữ liệu. Có inventory từng operation với enforcement/test evidence; không tuyên bố dynamic coverage nếu chưa thực thi. |
| 02 | Khi gửi field nâng quyền/owner/status/tiền không được phép, token sai/hết hạn/replay, hoặc giả proxy headers, server từ chối; cơ chế hash/rate limit/session không bị nới lỏng. |
| 03 | Với upload giả MIME/traversal/quá cỡ, webhook sai chữ ký/trùng hoặc dữ liệu nhạy cảm, không lộ file/secret, không ghi tiền trùng. |
| 04 | Origin allowlist được preflight PUT với Authorization/Content-Type/Idempotency-Key; origin lạ/header lạ bị từ chối. Response cho web expose X-Request-ID/Retry-After. Native Android không phụ thuộc CORS. |
| 05 | Header chống sniff/frame/cache phù hợp, HTTPS/HSTS ở ranh giới triển khai đúng; Swagger và Actuator nhạy cảm không mở ở prod. Không tin forwarded headers từ peer không được phép. |
| 06 | Dependency versions được thu thập, quét OSV có timestamp/phạm vi/lỗi; findings được đánh giá và vá có regression. Scan lỗi hoặc dữ liệu không đầy đủ không được báo sạch. |
| 07 | Tài liệu Android/cloud hướng dẫn token rotation single-flight, retry idempotency, payment return không tự xác nhận, API errors, UTC/VND/upload, cấu hình secrets/persistent storage/proxy/TLS; toàn bộ suites được kiểm chứng và có báo cáo rõ giới hạn. |

## 4. Trong/ngoài phạm vi và quyết định

Cho phép sửa auth/common/middleware/payment/file/dependency khi review chứng minh cần thiết, kèm test. Không thay nghiệp vụ thu/hoàn/chi hoặc nới crypto/quota để test xanh. Giữ API ứng dụng và schema nếu không có finding bắt buộc thay; mọi lệch contract phải được ghi rõ.

Không triển khai UI Android, push notification FCM, backup/restore (T9.4), Dockerfile/CI/staging/HTTPS thực tế (T9.5), không chọn nhà cung cấp cloud hoặc tạo tài nguyên tính phí. Không dùng key thật hay gọi payment thật; không commit/push. Tài liệu kết nối Android/cloud là deliverable của đợt này.

Người dùng đã duyệt đề xuất triển khai trong hội thoại; agent tự chốt lựa chọn kỹ thuật trong phạm vi trên và ghi ở plan, không hỏi lại các Gate cùng phạm vi.

## 5. Phát hiện tại thời điểm khảo sát (trạng thái xử lý xem báo cáo cuối)

- CORS thiếu PUT và Idempotency-Key.
- Docker Engine chưa chạy được: backend báo `mkdir D:\DockerDesktopWSL: The system cannot find the path specified`; baseline failed ở Testcontainers initialization, chưa có bằng chứng lỗi nghiệp vụ.
- OSV baseline 2026-11-29: 118 package versions trong runtimeClasspath (bao gồm developmentOnly) có 13 advisory IDs trên 4 package coordinates: Tomcat core 11.0.24, bcprov 1.84, Jackson core/databind 3.1.5. Đây là match phiên bản; tính khai thác được cần đánh giá riêng. Chi tiết được lưu scratch để lập báo cáo.

- Docker đã được người dùng sửa; baseline retry BUILD SUCCESSFUL (13m29s), 385 PASS/1 existing SKIPPED. Phát hiện phiên bản dependency đã được vá và scan lại; chi tiết trong report, không còn là blocker.
