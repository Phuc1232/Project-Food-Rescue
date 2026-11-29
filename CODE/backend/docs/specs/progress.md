# Tiến độ backend FoodRescue (giai đoạn 3–9)

**Cập nhật:** 2026-11-29 (bổ sung tiến độ Android ↔ backend bên dưới; bảng task backend giữ snapshot lịch sử 2026-11-16).
**Nguồn chi tiết:** [roadmap-3-9.md](roadmap-3-9.md) (card từng task), thư mục `docs/specs/<task>/` (Gate A, Gate B, báo cáo).

## Kết nối Android ↔ backend — 2026-11-29

Nhánh `feature/fe-be-integration`, worktree `.claude/worktrees/fe-be-integration`; chưa push/PR/merge. Hướng dẫn cấu hình và kịch bản E2E: [FE-BE-INTEGRATION.md](../../../android/FE-BE-INTEGRATION.md).

| Việc theo bàn giao | Kết quả | Commit |
|---|---|---|
| 1. Xác nhận/báo thất bại chuyển khoản hoàn tiền | ✅ Admin ghi mã giao dịch, thời gian, chứng từ; ánh xạ FULFILLED và khoản PENDING đúng | `aa34408` |
| 2. Tạo bảng đối soát | ✅ Draft/rebuild theo cửa hàng/kỳ; payout PENDING và verify có thời gian/chứng từ; danh sách che số tài khoản | `e039d89` |
| 3. Thông báo | ✅ Inbox, phân trang, badge, đọc từng mục/đọc tất cả, điều hướng theo vai trò; poll khi foreground | `bae9fe5` |
| 4. Ảnh bìa hộp | ✅ Coil dùng HTTP client có Bearer/refresh; upload ảnh mẫu hộp và giữ fileId khi sửa; ảnh mặc định khi thiếu/lỗi | `625a0b2` |
| 5. Khiếu nại xuyên suốt | ✅ Chờ UUID server; giữ draft khi lỗi; bổ sung ảnh; PARTIAL và xác nhận hoàn tiền; hiển thị số được duyệt/số đã hoàn | `e0ea97e` |
| 6. Hồ sơ owner | ✅ NEEDS_INFO và nộp lại; hiển thị PENDING/APPROVED/REJECTED/CANCELLED của yêu cầu sửa, đề nghị trước/sau, lý do và hủy yêu cầu | `050d7cd` |
| 7. Tài liệu | ✅ Cập nhật hướng dẫn tích hợp và tiến độ; ghi rõ không có VOID đối soát và danh sách suite E2E | Commit tài liệu nối tiếp |

Kiểm chứng trong phiên tiếp tục:

- `sh ./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest` xanh. Tổng 281 ca JVM: 272 pass, 9 E2E opt-in skip, 0 failure/error; `ArchitectureBoundaryTest` xanh.
- Chạy riêng với backend thật ở `:8081`, Postgres tạm ở `:5441`, `PAYMENT_GATEWAY=fake`: `RemoteNotificationE2ETest`, `RemoteCoverE2ETest`, `RemoteComplaintE2ETest`, `RemoteOwnerE2ETest` đều 1/1 pass, không skip. Mỗi suite dùng dữ liệu mới.
- `RemoteComplaintTest` kiểm khóa/payload/file upload khi mất phản hồi, bổ sung kiểm tra trạng thái trước khi gửi lại và mô tả server dài hơn giới hạn draft. `ComplaintSubmissionStateTest` kiểm không chuyển trang/xóa draft trước khi server xác nhận.
- E2E owner bắt được lỗi tên/địa chỉ đề nghị bị biến cục bộ của mapper che khuất; đã sửa receiver rõ ràng và chạy lại xanh.
- Có `RemoteSettlementE2ETest` cho draft/rebuild/chốt/chi trả; đã xanh ở phiên trước theo bản bàn giao, không chạy lại trong phiên này.
- Không có emulator: chỉ biên dịch APK instrumentation, chưa chạy UI/kiểm tay trên thiết bị. Các ca E2E trên là JVM/API, không phải thao tác UI.
- Không đổi `.env`, không chạy `gradlew --stop`, không dùng payOS thật và không sửa repo chính. Thêm dependency Coil 3.3.0. Backend `:8081` và container `fr-fe-e2e-db` được dọn sau kiểm thử; dữ liệu DB dev giữ nguyên.

## Lịch sử backend (snapshot 2026-11-16)

Ký hiệu: ✅ xong (build xanh, đã commit) · 🔄 đang làm · ⬜ chưa làm · ⏸️ tạm dừng / cần người dùng quyết.

Từ T3.4 trở đi, người dùng cho phép agent tự quyết Gate A/Gate B trong phiên 2026-11-15 (ghi rõ quyết định trong từng
`01-business-definition.md` / `02-plan.md`). **Không push, không tạo PR**: các nhánh nối tiếp nhau (mỗi nhánh tách từ nhánh của
task trước) vì task trước chưa được merge vào `master`.

| Task | Nội dung | Trạng thái | Nhánh | Commit | Test (tổng / pass / skip / fail) | Spec |
|---|---|---|---|---|---|---|
| T0 | Baseline | ✅ | (đã merge, PR #11) | — | — | [t0-baseline](t0-baseline/) |
| T2.1 | Cập nhật hồ sơ cá nhân | ✅ | (đã merge, PR #10) | — | — | [t2-1-profile-update](t2-1-profile-update/) |
| T3.1 | Lưu trữ file | ✅ | (đã merge, PR #12) | — | 83 / 82 / 1 / 0 | [t3-1-file-storage](t3-1-file-storage/) |
| T3.2 | Đăng ký đối tác và xét duyệt | ✅ | (đã merge, PR #13) | — | 97 / 96 / 1 / 0 | [t3-2-partner-application](t3-2-partner-application/) |
| T3.3 | Thông tin cửa hàng, giờ, khóa/mở | ✅ | `feature/t3-3-store-profile` | c8f6955, a6a3d66 | 113 / 112 / 1 / 0 | [t3-3-store-profile](t3-3-store-profile/) |
| T3.4 | Quản lý nhân viên và phân quyền | ✅ | `feature/t3-4-staff-management` | 986d1d1, 6ebb8c7 | 122 / 121 / 1 / 0 | [t3-4-staff-management](t3-4-staff-management/) |
| T3.5 | Quản trị tài khoản người dùng | ✅ | `feature/t3-5-account-admin` | afff2a2, b2125e8 | 128 / 127 / 1 / 0 | [t3-5-account-admin](t3-5-account-admin/) |
| T4.1 | Menu nội bộ và lịch sử giá | ✅ | `feature/t4-1-menu` | 87265ba, 523d093 | 136 / 135 / 1 / 0 | [t4-1-menu](t4-1-menu/) |
| T4.2 | Mẫu Surprise Box | ✅ | `feature/t4-2-box-template` | 467a724, 7debb84 | 141 / 140 / 1 / 0 | [t4-2-box-template](t4-2-box-template/) |
| T4.3 | Đợt mở bán | ✅ | `feature/t4-3-sale-batch` | 2be0955, 3796e4f | 149 / 148 / 1 / 0 | [t4-3-sale-batch](t4-3-sale-batch/) |
| T4.4 | Đóng gói hộp thực tế | ✅ | `feature/t4-4-box-packing` | 4d4e892, e76dd84 | 158 / 157 / 1 / 0 | [t4-4-box-packing](t4-4-box-packing/) |
| T4.5 | Chính sách tài chính theo phiên bản | ✅ | `feature/t4-5-financial-policy` | 75705c6, 6d8170a | 164 / 163 / 1 / 0 | [t4-5-financial-policy](t4-5-financial-policy/) |
| T5.1 | Tìm kiếm Surprise Box và cửa hàng | ✅ | `feature/t5-1-search` | dcc2773, 2bfd3d6 | 170 / 169 / 1 / 0 | [t5-1-search](t5-1-search/) |
| T5.2 | Tạo đơn và giữ hộp | ✅ | `feature/t5-2-order-hold` | b38a791, 7e1c26c | 178 / 177 / 1 / 0 | [t5-2-order-hold](t5-2-order-hold/) |
| T5.3 | Hết hạn giữ hộp và theo dõi đơn | ✅ | `feature/t5-3-order-expiry` | 0ebd64b, ae38956 | 184 / 183 / 1 / 0 | [t5-3-order-expiry](t5-3-order-expiry/) |
| T6.1 | Port thanh toán và adapter payOS | ✅ | `feature/t6-1-payment-gateway` | a771a49, 1d7fb44 | 192 / 191 / 1 / 0 | [t6-1-payment-gateway](t6-1-payment-gateway/) |
| T6.2 | Tạo yêu cầu thanh toán | ✅ | `feature/t6-2-payment-request` | 5964b72, 123622f | 198 / 197 / 1 / 0 | [t6-2-payment-request](t6-2-payment-request/) |
| T6.3 | Webhook xác nhận thanh toán | ✅ | `feature/t6-3-payment-webhook` | 293491e, 3be9a49 | 204 / 203 / 1 / 0 | [t6-3-payment-webhook](t6-3-payment-webhook/) |
| T6.4 | Tiền đến muộn, sai số tiền, đối chiếu | ✅ | `feature/t6-4-payment-reconciliation` | 6d017b6, 6d1a199 | 208 / 207 / 1 / 0 | [t6-4-payment-reconciliation](t6-4-payment-reconciliation/) |
| T6.5 | Hoàn tiền có kiểm soát | ✅ | `feature/t6-5-manual-refund` | 807d2f7, 91cafcb | 214 / 213 / 1 / 0 | [t6-5-manual-refund](t6-5-manual-refund/) |
| T7.1 | Mã nhận hàng | ⬜ | | | | |
| T7.2 | Phiên bàn giao và sự cố | ⬜ | | | | |
| T7.3 | Hủy đơn | ⬜ | | | | |
| T7.4 | No-show và kiểm tra lại hộp | ⬜ | | | | |
| T7.5 | Hộp không đạt, ngừng bán, khóa cửa hàng có đơn tồn | ⬜ | | | | |
| T8.1 | Khiếu nại | ⬜ | | | | |
| T8.2 | Thông báo | ⬜ | | | | |
| T8.3 | Hoa hồng, quyền lợi cửa hàng, doanh thu | ⬜ | | | | |
| T8.4 | Đối soát và chi trả | ⬜ | | | | |
| T8.5 | Giám sát và thống kê quản trị | ⬜ | | | | |
| T9.1 | Test xuyên suốt và tải đồng thời | ⬜ | | | | |
| T9.2 | Giám sát | ⬜ | | | | |
| T9.3 | Rà soát bảo mật | ⬜ | | | | |
| T9.4 | Backup và phục hồi | ⬜ | | | | |
| T9.5 | CI/CD và staging | ⬜ | | | | |

## Quyết định agent tự chốt (tóm tắt, chi tiết trong spec từng task)

- T3.3: duyệt nguyên Q1–Q13 (người dùng "ok").
- T3.4: D01 = lời mời (tài khoản có sẵn) + link SET_PASSWORD 72h (tài khoản mới); 6 mã quyền staff; sửa nhỏ auth.
- T3.5: Khóa = LOCKED (có mở khóa), thu hồi mọi phiên; còn đơn tồn đọng thì bắt buộc outstandingPlan (409 OUTSTANDING_WORK).
- T4.1: 9 nhóm thực phẩm seed; giá nguyên đồng 1..100tr; tài liệu giá có phiên bản (bảng mới); đọc menu: owner/staff MENU_VIEW/admin.
- T4.2: Không xóa mẫu (chỉ ngừng); giá trị tối thiểu mặc định ≥ giá bán; ảnh bìa cho khách để T5.1.
- T4.3: saleDate suy ra từ giờ nhận; khung nhận trong giờ mở cửa ≤ 24h; sửa chỉ khi DRAFT/PAUSED; admin BLOCKED vĩnh viễn; BatchAvailability là định nghĩa tồn khả dụng.
- T4.4: Đóng hộp 1 lệnh với requestKey; không đạt giá trị/an toàn → 400 không tạo; kiểm tra thực phẩm không đạt → hộp BLOCKED; giá đổi → 409 PRICE_CHANGED.
- T4.5: Seed hoa hồng 10%, giữ lại no-show 50% (giả định, tài liệu không nêu số); hiệu lực = effective_from mới nhất ≤ t; giờ phản ánh cố định 48.
- T5.1: Khu vực = vị trí + bán kính hoặc khung bản đồ; chi tiết đợt PAUSED/ENDED vẫn xem được (orderable=false); ảnh bìa cho khách qua /surprise-boxes/{id}/cover.
- T5.2: Giữ hộp: khóa account → store/batch FOR SHARE → hộp FOR UPDATE SKIP LOCKED; tối đa 5 hộp/đơn; chủ cửa hàng không tự đặt; acceptedPolicyVersion bắt buộc.
- T5.3: Job hết hạn 30 s (FOR UPDATE SKIP LOCKED); hủy đơn đã thanh toán để T7.3; cửa hàng thấy tên hiển thị khách, không email; V14 thay trigger để thêm status_reason.
- T6.1: payment.gateway=fake mặc định (dev/test), prod bắt buộc payos + 3 khóa; expiredAt gửi epoch giây; chữ ký webhook khớp vector tài liệu payOS.
- T6.2: Mã số provider từ sequence (từ 100000), nội dung FR+mã; ghi ý định → gọi payOS ngoài transaction → ghi kết quả; lỗi không rõ tra cứu theo mã trước khi tạo lại.
- T6.3: Webhook công khai (sửa SecurityConfiguration đúng 1 route); sai chữ ký 400, hợp lệ luôn 200; số tiền phải bằng đúng tổng; tiền sau hạn giữ → đơn hết hạn, payment REQUIRES_REVIEW.
- T6.4: Tiền không dùng được → nghĩa vụ hoàn toàn bộ (1 nghĩa vụ/1 payment); đối chiếu không tự tạo payment (chỉ ghi chú MISSING_WEBHOOK); thừa tiền cũng không xác nhận đơn.
- T6.5: Hai bước duyệt → xác nhận (mã giao dịch ngân hàng + bằng chứng); sổ cửa hàng chỉ đảo khoản từng là doanh thu đơn; không có từ chối nghĩa vụ.

## Việc cần người dùng làm / xem lại

- Push các nhánh và mở PR theo thứ tự (T3.3 → T3.4 → … → T6.5; mỗi nhánh tách từ nhánh trước), hoặc cho phép agent làm.
- Thử thanh toán thật payOS (hướng dẫn ở `t6-3-payment-webhook/03-implementation-control.txt` mục 4B): cần khóa kênh thanh toán trong `.env` + đường hầm công khai.
- Chạy build khi máy cắm sạc / mở nắp: máy ngủ giữa test gây lỗi 401 ngẫu nhiên.
