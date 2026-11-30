# Kế Hoạch Đồng Bộ & Hoàn Thiện Hệ Thống FoodRescue (FE ↔ BE ↔ DOCX)

> **Tài liệu tham chiếu:** `DOCX/BaoCaoFoodRescue.pdf` (FR, NFR, BR-01..BR-56, UC-01..UC-87), `DOCX/FoodRescue_ERD_Updated.jpg`  
> **Phạm vi mã nguồn:** `android/` (Android Kotlin + Jetpack Compose, `USE_REMOTE_API = true`) & `backend/` (Spring Boot + Kotlin + PostgreSQL/Flyway `V1..V27`)

---

## Tiến độ triển khai 2026-11-30

- Đã hoàn thiện mã của Phase 1–3 và README (4.1) theo phương án A giữ schema tài chính/ERD. Các nhánh migration/phát sinh trường DB của phương án B không áp dụng.
- P0: đồng bộ điều khoản tài chính, dữ liệu khiếu nại/hồ sơ đối tác, phương án khóa tài khoản/cửa hàng, hủy đơn Owner ngay lập tức, preview/thay tài liệu giá, nhãn payOS.
- P1: Owner mở khu vận hành đúng cửa hàng; Staff có ngữ cảnh riêng khi cùng tài khoản mang hai vai trò; prefill hộp; hoàn tiền No-show; INVITED phân biệt ACTIVE và thu hồi lời mời được; nêu rõ phạm vi lưu PASSED; bằng chứng hủy đơn được upload/gửi, bản nháp giữ URI và retry tái dùng file đã upload.
- Trường ERD phương án A: ẩn ảnh/đơn vị món và SĐT nhân viên chưa được API hỗ trợ; hồ sơ khách ghi rõ SĐT chỉ lưu thiết bị; form cửa hàng ghi rõ loại hình/người đại diện/email chưa đồng bộ, khu vực được gộp trong địa chỉ.
- 3.1: tìm kiếm/lọc gửi q, tọa độ/bán kính, mã nhóm, khoảng giá, sort và page lên server; bỏ giới hạn 4 trang; store-map theo biên camera thật. Backend q giới hạn 100 ký tự và escape wildcard; OpenAPI đã cập nhật.
- 3.2: Owner có tab Sổ cái & đối soát với chi tiết kỳ, dòng phát sinh, khoản giữ, lệnh chi và sổ cái từng đơn; Cửa hàng có lịch sử từ server. Admin tải chi tiết thanh toán, dòng tiền đơn, sổ cái, đối chiếu bút toán; chi tiết yêu cầu đổi thông tin được tải lại trước quyết định.
- 3.3: danh sách/thu hồi từng phiên đăng nhập; preview giá, tồn, giờ nhận, điều khoản trước xác nhận đặt hộp. Dữ liệu preview được giữ khi xác nhận và đổi chính sách yêu cầu xác nhận lại.
- Kiểm thử ngày 2026-11-30: backend full suite 407 bài, 0 lỗi, 1 bỏ qua; Android unit 312 bài, 0 lỗi, 12 opt-in được bỏ qua trong lượt unit. Toàn bộ 12 live repository E2E đã chạy riêng thành công trên PostgreSQL/Mailpit/backend tạm, không có bài live bị bỏ qua; đã kiểm tra khóa tài khoản có đơn mở cần outstandingPlan, Owner đóng hộp/prefill/No-show, hoàn 15.000đ theo chính sách 50%, sổ cái/đối soát/chi trả và tải lại quyết định đổi thông tin.
- Runner tái lập: `python android/scripts/e2e/run_suite.py`; tài nguyên test tách biệt, khóa/fixture tạm và container do runner tạo đã được dọn. Báo cáo tổng hợp: `tmp/foodrescue-acceptance.json`; unit XML được giữ ở `tmp/android-unit-final/`.
- APK debug đã build thành công từ mã cuối cùng tại `android/app/build/outputs/apk/debug/app-debug.apk`.
- Phần duy nhất chưa nghiệm thu: UI trực quan trong 4.2. ADB không có thiết bị, không có AVD hoặc system image cài sẵn; không đánh dấu kiểm tra UI là đã đạt. Cần chạy trên thiết bị/emulator để kiểm tra bố cục, bàn phím, bản đồ và preview PDF/ảnh thực tế.

## 1. Tóm tắt hiện trạng trước khi triển khai

* **Phần đã khớp tốt:** 100% endpoint FE gọi đều tồn tại trên BE (136 lượt mapping phía FE khớp trên tổng 158 endpoint / 53 controller của BE); xác thực Argon2id, chính sách mật khẩu 12–128 code points, JWT refresh + thu hồi phiên, `Idempotency-Key`, optimistic locking (`version`), upload/tải file `/api/v1/files`, chuẩn tiền tệ (`MoneySerializer` ↔ `BigDecimal`) và bộ 12 `Remote*E2ETest` hoạt động bài bản.
* **Vấn đề cần xử lý:**
  * **7 lỗi lệch/mất dữ liệu FE ↔ BE (P0):** Chính sách tài chính bị mất 3/5 tham số sửa và hiển thị 0 phút ở Customer; Admin Complaint Detail rơi `boxes/handover/noShowCase/refundRequests/history`; Admin Application Detail rơi `documents`; Khóa tài khoản lỗi `409 OUTSTANDING_WORK` do thiếu `outstandingPlan`; Tạm khóa cửa hàng hardcode `CONTINUE_IF_SAFE`; Owner hủy đơn hiểu nhầm là chờ duyệt thay vì hủy ngay; Menu Price Documents hỏng preview & nút gỡ luôn báo `409`; nhãn `VNPAY` lệch với `payOS`.
  * **Thiếu sót so với nghiệp vụ DOCX & ERD (P1):** BR-03 (Owner không thao tác được màn Staff), UC-26 (thiếu Prefill đóng hộp), BR-42 (đơn `NO_SHOW` không hiện thông tin hoàn tiền), UC-44 (gộp trạng thái `INVITED` thành `ACTIVE`, thu nhập SĐT nhân viên nhưng không gửi), kiểm tra hộp đạt chuẩn (`PASSED`) chỉ lưu local, thiếu trường `phone` / `store.category` / `menuItem.unit & photo` / `attachmentIds` khi hủy đơn.
  * **19 endpoint nghiệp vụ trên BE chưa được FE nối (P2):** Search/Filter server-side, `/api/v1/store-map`, chi tiết sổ cái/đối soát cho Owner & Admin, quản lý từng phiên đăng nhập, `/orders/preview`, `/orders/{id}/refunds`, v.v.

---

## 2. Quyết định kiến trúc cần chốt trước khi làm (Architecture Decisions)

| Chủ đề | Phương án A (Ưu tiên giữ schema BE hiện tại) | Phương án B (Mở rộng DB + BE theo đúng UI/ERD) |
| :--- | :--- | :--- |
| **Chính sách tài chính** (`FinancialPolicy` — UC-84..87) | Giữ nguyên cột hiện tại (`commissionRate`, `noShowRetentionRate`, `disputeWindowHours = 48`, `cancellationTerms`, `refundTerms`). Sửa màn hình Admin cho phép sửa trực tiếp 2 text `cancellationTerms` & `refundTerms`; Customer hiển thị nguyên văn từ BE. | Tạo migration `V28` bổ sung `cancellationMinutes`, `cancellationRefundRate`, `noShowGraceMinutes` vào [`FinancialPolicy.kt`](backend/src/main/kotlin/com/foodrescue/backend/finance/entity/FinancialPolicy.kt) để Admin cấu hình số trực tiếp và BE tự tính hạn hủy/hoàn. |
| **Các trường ERD thiếu** (`Account.phone`, `Store.category/contact/area`, `MenuItem.unit/photo`) | Giữ nguyên schema BE hiện tại; ẩn hoặc đánh dấu bỏ các input cục bộ trên FE để tránh gây hiểu nhầm cho người dùng. | Tạo migration `V28`/`V29` bổ sung cột vào DB, cập nhật DTO/Service/Controller tương ứng trên BE và nối lên FE. |

> **Khuyến nghị:** Có thể thực hiện **Phase 1 (P0)** ngay lập tức vì không phụ thuộc thay đổi DB (trừ quyết định phương án cho Chính sách tài chính).

---

## 3. Lộ trình thực hiện chi tiết

### Phase 1 (P0): Vá toàn bộ lỗi gãy nghiệp vụ giữa FE ↔ BE
**Mục tiêu:** Mọi màn hình hiện có chạy đúng dữ liệu thật từ BE, không rơi field, không gặp lỗi `409` giả hoặc thông báo sai ngữ nghĩa.

- [x] **1.1. Sửa đồng bộ Chính sách Tài chính (Admin & Customer — UC-84..87, UC-13)**
  - **BE (nếu chọn Phương án B):** Thêm migration `V28` và cập nhật [`FinancialPolicy.kt`](backend/src/main/kotlin/com/foodrescue/backend/finance/entity/FinancialPolicy.kt), [`FinancialPolicyService.kt`](backend/src/main/kotlin/com/foodrescue/backend/finance/service/FinancialPolicyService.kt), [`FinancialPolicyRequest.kt`](backend/src/main/kotlin/com/foodrescue/backend/finance/dto/FinancialPolicyRequest.kt), [`FinancialPolicyView.kt`](backend/src/main/kotlin/com/foodrescue/backend/finance/dto/FinancialPolicyView.kt).
  - **FE Admin:** Sửa [`PolicyDto`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/AdminApi.kt), [`RemoteFinancialPolicyRepository`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/RemoteAdminRepositories.kt) và [`FinancialPolicyEditorScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/finance/presentation/FinancialPolicyEditorScreen.kt) để đọc/ghi đầy đủ, bỏ đoạn `latest.cancellationTerms.ifBlank { ... }` làm mất dữ liệu Admin nhập.
  - **FE Customer:** Sửa [`RemoteCatalogRepository.kt`](android/app/src/main/java/com/foodrescue/app/feature/discovery/data/remote/RemoteCatalogRepository.kt), [`RemoteCustomerOrderGateway.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/data/remote/RemoteCustomerOrderGateway.kt) và `BookingPolicySheet` trong [`BookingScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/presentation/BookingScreen.kt) để không hiển thị sai *"Hủy trước 0 phút / chờ thêm 0 phút"*.

- [x] **1.2. Nối đủ dữ liệu Chi tiết Khiếu nại cho Admin (UC-64)**
  - Bổ sung `boxes`, `refundRequests`, `handover`, `noShowCase`, `history` vào `AdminComplaintDetailDto` trong [`AdminApi.kt`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/AdminApi.kt) khớp với [`AdminComplaintDetail.kt`](backend/src/main/kotlin/com/foodrescue/backend/complaint/dto/AdminComplaintDetail.kt).
  - Map các trường mới vào `ComplaintReviewCase` trong [`RemoteAdminRepositories.kt`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/RemoteAdminRepositories.kt) để [`AdminComplaintDetailScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/complaint/presentation/AdminComplaintDetailScreen.kt) hiển thị được hộp thực tế và nhật ký bàn giao.

- [x] **1.3. Hiển thị tài liệu đính kèm khi Admin duyệt Hồ sơ Đối tác (UC-66, UC-67)**
  - Thêm `documents` và `history` vào `AdminApplicationDetailDto` trong [`AdminApi.kt`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/AdminApi.kt) khớp với [`AdminApplicationDetail.kt`](backend/src/main/kotlin/com/foodrescue/backend/store/dto/AdminApplicationDetail.kt).
  - Cập nhật [`StoreApplicationDetailScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/store/presentation/StoreApplicationDetailScreen.kt) tải ảnh/PDF bằng HTTP client có JWT qua `/api/v1/files/{id}/content`.

- [x] **1.4. Bổ sung input xử lý đơn tồn khi Khóa tài khoản (UC-70) & Tạm khóa cửa hàng (BR-55)**
  - **Khóa tài khoản:** Thêm trường nhập `outstandingPlan` trên [`AdminUserDecisionScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/account/presentation/AdminUserDecisionScreen.kt) (hiển thị bắt buộc khi `pendingOrders > 0`) và truyền qua `AccountStatusDto` trong [`RemoteAdminRepositories.kt`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/RemoteAdminRepositories.kt), khớp [`AdminAccountStatusService.kt`](backend/src/main/kotlin/com/foodrescue/backend/account/service/AdminAccountStatusService.kt).
  - **Tạm khóa cửa hàng:** Thêm lựa chọn `existingOrderHandling` (`CONTINUE_IF_SAFE` / `CANCEL_AND_REFUND`) trên [`StoreRestrictionDecisionScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/store/presentation/StoreRestrictionDecisionScreen.kt) thay vì hardcode ở [`RemoteAdminRepositories.kt`](android/app/src/main/java/com/foodrescue/app/feature/account/data/remote/RemoteAdminRepositories.kt).

- [x] **1.5. Sửa luồng Hủy đơn của Chủ cửa hàng (UC-56) & Tài liệu giá Menu (UC-53)**
  - **Hủy đơn Owner:** Sửa `RemoteOwnerOrderRepository` trong [`RemoteOwnerRepositories.kt`](android/app/src/main/java/com/foodrescue/app/feature/store/data/remote/RemoteOwnerRepositories.kt) và [`OwnerOrdersScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/presentation/OwnerOrdersScreen.kt): bỏ map `requested` giả lập chờ Admin duyệt; cập nhật copy UI đúng nghiệp vụ **hủy đơn ngay lập tức và tạo yêu cầu hoàn tiền** như [`StoreOrderCancellationService.kt`](backend/src/main/kotlin/com/foodrescue/backend/order/service/StoreOrderCancellationService.kt).
  - **Tài liệu giá Menu:** Thay `ImageView.setImageURI("server:...")` ở [`MenuComponents.kt`](android/app/src/main/java/com/foodrescue/app/feature/menu/presentation/component/MenuComponents.kt) bằng `ApiImage`/tải PDF tạm từ `/api/v1/files/{id}/content` trong [`MenuAssetPreview.kt`](android/app/src/main/java/com/foodrescue/app/feature/menu/presentation/component/MenuAssetPreview.kt); sửa nút *"Gỡ tài liệu"* trong [`MenuDocumentsScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/menu/presentation/MenuDocumentsScreen.kt) thành *"Thay bằng tài liệu mới"* (do tài liệu giá trên BE là bất biến).

- [x] **1.6. Chuẩn hóa nhãn cổng thanh toán (`payOS`)**
  - Thay chuỗi cứng `"VNPAY"` / `"QR VNPAY"` trong [`PaymentScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/payment/presentation/PaymentScreen.kt), [`CancelOrderScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/presentation/CancelOrderScreen.kt), [`BookingScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/presentation/BookingScreen.kt), [`AdminComplaintDetailScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/complaint/presentation/AdminComplaintDetailScreen.kt) (và các màn hình liên quan) thành **"payOS"** hoặc đọc động từ `provider`.

- [x] **1.7. Kiểm thử Phase 1 (Definition of Done)**
  - Chạy `./gradlew test` ở `backend` và `android`.
  - Bổ sung unit test cho `AdminComplaintDetailDto`, `AdminApplicationDetailDto`, `RemoteFinancialPolicyRepository` và test E2E khóa user có đơn mở.

---

### Phase 2 (P1): Đóng các khoảng trống nghiệp vụ bắt buộc theo DOCX & ERD
**Mục tiêu:** Đảm bảo đầy đủ Business Rules (BR-01..BR-56) và trường dữ liệu cốt lõi xuyên suốt FE ↔ BE.

- [x] **2.1. Cho phép Chủ cửa hàng thao tác nghiệp vụ Nhân viên trên FE (BR-03)**
  - Cập nhật [`AppNavHost.kt`](android/app/src/main/java/com/foodrescue/app/app/navigation/AppNavHost.kt) và [`OwnerRoute.kt`](android/app/src/main/java/com/foodrescue/app/dashboard/owner/OwnerRoute.kt) (kết nối sang [`StaffRoute.kt`](android/app/src/main/java/com/foodrescue/app/dashboard/staff/StaffRoute.kt)) để Owner có thể vào khu vực đóng gói, bàn giao, kiểm tra hộp và xác nhận No-show (BE [`StoreAuthorizationService.kt`](backend/src/main/kotlin/com/foodrescue/backend/staff/service/StoreAuthorizationService.kt) đã cho phép sẵn).

- [x] **2.2. Nối Prefill đóng hộp (UC-26) & Hiển thị hoàn tiền No-show (BR-42)**
  - **UC-26:** Thêm endpoint `GET /api/v1/stores/{storeId}/boxes/{boxId}/prefill` vào [`StoreOpsApi.kt`](android/app/src/main/java/com/foodrescue/app/feature/staff/data/remote/StoreOpsApi.kt) (khớp [`BoxController.kt`](backend/src/main/kotlin/com/foodrescue/backend/surprisebox/controller/BoxController.kt)) và thêm thao tác *"Sao chép từ hộp trước"* trên màn đóng gói.
  - **BR-42:** Sửa [`RemoteCustomerOrderGateway.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/data/remote/RemoteCustomerOrderGateway.kt) để map `OrderReservation.refund` cho cả đơn `NO_SHOW` (không chỉ `CANCELLED`); nối `GET /api/v1/orders/{orderId}/refunds` vào [`OrderApi.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/data/remote/OrderApi.kt) để xem chi tiết lịch sử hoàn tiền.

- [x] **2.3. Chuẩn hóa luồng Nhân viên (UC-44) & Kiểm tra hộp định kỳ (UC-34)**
  - Tách riêng `EmployeeStatus.INVITED` vs `EmployeeStatus.ACTIVE` trong `RemoteEmployeeRepository` ([`RemoteOwnerRepositories.kt`](android/app/src/main/java/com/foodrescue/app/feature/store/data/remote/RemoteOwnerRepositories.kt)) và hiển thị badge trạng thái lời mời rõ ràng trên danh sách nhân viên.
  - Xử lý rõ luồng kiểm tra hộp thường (`PASSED` trong [`RemoteStaffRepositories.kt`](android/app/src/main/java/com/foodrescue/app/feature/staff/data/remote/RemoteStaffRepositories.kt)): thêm endpoint ghi log kiểm tra đạt trên BE hoặc làm rõ UI chỉ ghi nhận sự cố (`unfit`) và kiểm tra lại sau No-show (`recheck`).

- [x] **2.4. Đồng bộ các trường dữ liệu ERD & Bằng chứng hủy đơn (nếu chốt Phương án B ở mục 2)**
  - **DB Migration (`V28`/`V29`):** Bổ sung `phone` (`account`), `category_code`/`contact_name`/`contact_email`/`area` (`store`), `unit`/`photo_file_id` (`menu_item`).
  - **BE & FE:** Cập nhật [`AccountController.kt`](backend/src/main/kotlin/com/foodrescue/backend/account/controller/AccountController.kt), [`StoreProfileController.kt`](backend/src/main/kotlin/com/foodrescue/backend/store/controller/StoreProfileController.kt), [`MenuItemController.kt`](backend/src/main/kotlin/com/foodrescue/backend/catalog/controller/MenuItemController.kt), [`StoreStaffController.kt`](backend/src/main/kotlin/com/foodrescue/backend/staff/controller/StoreStaffController.kt) và các DTO/Repository tương ứng trên Android.
  - Bổ sung chọn & upload `attachmentIds` khi khách gửi yêu cầu hủy đơn cần xét duyệt (UC-17) trên [`CancellationReviewScreen.kt`](android/app/src/main/java/com/foodrescue/app/feature/order/presentation/CancellationReviewScreen.kt).

- [x] **2.5. Kiểm thử Phase 2**
  - Mở rộng [`RemoteMissingUseCasesE2ETest.kt`](android/app/src/test/java/com/foodrescue/app/e2e/RemoteMissingUseCasesE2ETest.kt) kiểm tra Owner thao tác Staff, Prefill hộp, hoàn tiền `NO_SHOW` và cập nhật `phone`/`unit`/`category`.

---

### Phase 3 (P2): Nối nốt 19 endpoint nghiệp vụ & Tối ưu hiệu năng/bảo mật
**Mục tiêu:** Khai thác tối đa khả năng BE, bỏ lọc/phân trang giới hạn phía client.

- [x] **3.1. Tìm kiếm, Lọc & Bản đồ Server-side (UC-07, UC-08, UC-11)**
  - Truyền query params (`q`, `lat`, `lng`, `radiusKm`, `categoryCode`, `sort`, `page`) lên `GET /api/v1/surprise-boxes` và `GET /api/v1/store-search` trong [`RemoteCatalogRepository.kt`](android/app/src/main/java/com/foodrescue/app/feature/discovery/data/remote/RemoteCatalogRepository.kt) thay vì tải tối đa 4 trang rồi lọc client-side.
  - Nối `GET /api/v1/store-map` ([`StoreSearchController.kt`](backend/src/main/kotlin/com/foodrescue/backend/search/controller/StoreSearchController.kt)) theo tọa độ viewport bản đồ (`minLat`, `maxLat`, `minLng`, `maxLng`).

- [x] **3.2. Tài chính chi tiết, Sổ cái & Lịch sử cửa hàng (Owner & Admin)**
  - **Owner:** Nối `GET /api/v1/stores/{storeId}/finance/settlements/{settlementId}`, `GET /api/v1/stores/{storeId}/finance/orders/{orderId}/ledger` ([`StoreFinanceController.kt`](backend/src/main/kotlin/com/foodrescue/backend/finance/controller/StoreFinanceController.kt)) và `GET /api/v1/stores/{storeId}/history` ([`StoreProfileController.kt`](backend/src/main/kotlin/com/foodrescue/backend/store/controller/StoreProfileController.kt)) vào [`OwnerRevenueTabs.kt`](android/app/src/main/java/com/foodrescue/app/dashboard/owner/OwnerRevenueTabs.kt) và [`OwnerStoreHubScreen.kt`](android/app/src/main/java/com/foodrescue/app/dashboard/owner/OwnerStoreHubScreen.kt).
  - **Admin:** Nối `GET /api/v1/admin/finance/orders/{orderId}/ledger`, `POST /api/v1/admin/finance/ledger/reconcile`, `GET /api/v1/admin/payments/{paymentId}`, `GET /api/v1/admin/orders/{orderId}/money`, `GET /api/v1/admin/store-change-requests/{id}`.

- [x] **3.3. Quản lý phiên thiết bị & Order Preview**
  - Nối `GET /api/v1/auth/sessions` và `DELETE /api/v1/auth/sessions/{id}` ([`SessionController.kt`](backend/src/main/kotlin/com/foodrescue/backend/auth/controller/SessionController.kt)) vào màn hình Tài khoản (xem & thu hồi phiên trên từng thiết bị).
  - Gọi `POST /api/v1/orders/preview` ([`OrderController.kt`](backend/src/main/kotlin/com/foodrescue/backend/order/controller/OrderController.kt)) trước bước xác nhận đặt hộp.

---

### Phase 4 (P3): Hoàn thiện tài liệu & Kiểm thử hồi quy toàn trình

- [x] **4.1. Cập nhật tài liệu dự án**
  - Viết lại [readme.md](readme.md) đúng thực tế kiến trúc hiện tại (hướng dẫn chạy PostgreSQL/Docker, Flyway migrations, cấu hình payOS webhook/keys, build & chạy test Android/Backend).

- [ ] **4.2. Bộ kiểm thử nghiệm thu cuối (Full Regression)**
  - **Backend:** Chạy toàn bộ unit, contract tests (`ApiContractTests`) và E2E tests (`E2eWorkflowTests`): `./gradlew test` tại thư mục `backend/`.
  - **Android:** Chạy unit tests `./gradlew testDebugUnitTest` và toàn bộ 12 kịch bản `Remote*E2ETest` đối với backend live; kiểm tra thủ công các màn hình đã sửa UI ở Phase 1–3.
