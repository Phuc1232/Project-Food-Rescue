# T9.3 — Inventory bề mặt API và bằng chứng review

Ngày 2026-11-29. Từ OpenAPI hiện tại: 143 paths, 159 operations; 157 application operations map được controller/handler, 2 health probes do Actuator cung cấp. Bảng là mapping static để rà soát, không tuyên bố mỗi operation đã có một ca IDOR động. Bằng chứng chạy HTTP/regression được ghi ở 03-implementation-control.txt; full build đã đạt 399 PASS/1 existing SKIPPED, 0 FAIL; xem báo cáo cuối.

## Ranh giới đã đối chiếu trong mã

- SecurityConfiguration deny mặc định, JWT converter kiểm session/account/roles hiện hành. Admin controllers hoặc services dùng PreAuthorize ADMIN.
- StoreAuthorizationService từ principal và assignment ACTIVE; MenuAccess/BoxTemplateAccess có chính sách admin-read và owner-write riêng. Không tin ownerId/client role.
- OrderPlacement/OrderQuery/PaymentRequest/PickupCode/OrderRefund và ComplaintService đối chiếu customerId; các query/list lọc scope trước trả dữ liệu.
- NotificationService kiểm recipient; SessionService kiểm account của session trước revoke; StaffSelfService kiểm account của assignment.
- FileAccessService/AttachmentAccessPolicy kiểm link đối tượng; payout evidence có ranh giới owner/admin riêng, file chưa gắn chỉ uploader. Download attachment + no-store + nosniff.
- ClientIpResolver chỉ dùng forwarded chain nếu peer nằm CIDR được tin; payOS base URL do cấu hình server, không nhận URL tùy ý từ request.
- DTO strict Jackson, profile parser whitelist; query sort qua whitelist, value SQL dùng bind params. Không bật default polymorphic typing cho DTO API.

## Từng operation

| Method/path | Controller#handler | Service tham chiếu từ controller | Ranh giới cần giữ |
|---|---|---|---|
| `POST /api/v1/auth/register` | RegistrationController.kt#register | RegistrationService | Public auth; validation/token/hash/quota |
| `POST /api/v1/auth/login` | LoginController.kt#login | LoginService | Public auth; validation/token/hash/quota |
| `POST /api/v1/auth/verify-email` | EmailVerificationController.kt#verify | EmailVerificationService | Public auth; validation/token/hash/quota |
| `POST /api/v1/auth/resend-verification` | EmailVerificationController.kt#resend | EmailVerificationService | Public auth; validation/token/hash/quota |
| `POST /api/v1/auth/refresh` | SessionController.kt#refresh | RefreshTokenService, SessionService | Public auth; validation/token/hash/quota |
| `POST /api/v1/auth/logout` | SessionController.kt#logout | RefreshTokenService, SessionService | Authenticated; principal/session ownership/strict DTO |
| `POST /api/v1/auth/logout-all` | SessionController.kt#logoutAll | RefreshTokenService, SessionService | Authenticated; principal/session ownership/strict DTO |
| `POST /api/v1/auth/change-password` | PasswordController.kt#change | PasswordChangeService, PasswordRecoveryService | Authenticated; principal/session ownership/strict DTO |
| `POST /api/v1/auth/forgot-password` | PasswordController.kt#forgot | PasswordChangeService, PasswordRecoveryService | Public auth; validation/token/hash/quota |
| `POST /api/v1/auth/reset-password` | PasswordController.kt#reset | PasswordChangeService, PasswordRecoveryService | Public auth; validation/token/hash/quota |
| `GET /api/v1/auth/sessions` | SessionController.kt#list | RefreshTokenService, SessionService | Authenticated; principal/session ownership/strict DTO |
| `DELETE /api/v1/auth/sessions/{id}` | SessionController.kt#revoke | RefreshTokenService, SessionService | Authenticated; principal/session ownership/strict DTO |
| `GET /api/v1/accounts/me` | AccountController.kt#me | AccountProfileService | Authenticated; principal/session ownership/strict DTO |
| `PATCH /api/v1/accounts/me` | AccountController.kt#updateMe | AccountProfileService | Authenticated; principal/session ownership/strict DTO |
| `GET /actuator/health/liveness` | Spring Boot Actuator | Health endpoint groups | Public probe; health details disabled |
| `GET /actuator/health/readiness` | Spring Boot Actuator | Health endpoint groups | Public probe; health details disabled |
| `POST /api/v1/files` | FileController.kt#upload | FileService | Authenticated; uploader/AttachmentAccessPolicy, không lấy disk path từ client |
| `GET /api/v1/files/{id}` | FileController.kt#metadata | FileService | Authenticated; uploader/AttachmentAccessPolicy, không lấy disk path từ client |
| `GET /api/v1/files/{id}/content` | FileController.kt#content | FileService | Authenticated; uploader/AttachmentAccessPolicy, không lấy disk path từ client |
| `POST /api/v1/partner-applications` | PartnerApplicationController.kt#submit | PartnerApplicationService | Authenticated; applicant ownership |
| `GET /api/v1/partner-applications/me` | PartnerApplicationController.kt#mine | PartnerApplicationService | Authenticated; applicant ownership |
| `GET /api/v1/admin/partner-applications` | AdminPartnerApplicationController.kt#list | PartnerApplicationReviewService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/partner-applications/{id}` | AdminPartnerApplicationController.kt#detail | PartnerApplicationReviewService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/partner-applications/{id}/decision` | AdminPartnerApplicationController.kt#decide | PartnerApplicationReviewService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/stores/{storeId}` | PublicStoreController.kt#store | StoreProfileService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/stores/{storeId}/profile` | StoreProfileController.kt#profile | StoreChangeRequestService, StoreProfileService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `PATCH /api/v1/stores/{storeId}/profile` | StoreProfileController.kt#update | StoreChangeRequestService, StoreProfileService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/change-requests` | StoreProfileController.kt#requestChange | StoreChangeRequestService, StoreProfileService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/change-requests` | StoreProfileController.kt#changeRequests | StoreChangeRequestService, StoreProfileService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/change-requests/{requestId}/cancel` | StoreProfileController.kt#cancel | StoreChangeRequestService, StoreProfileService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/history` | StoreProfileController.kt#history | StoreChangeRequestService, StoreProfileService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/admin/stores` | AdminStoreController.kt#list | StoreAdminQueryService, StoreStatusService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/stores/{storeId}` | AdminStoreController.kt#detail | StoreAdminQueryService, StoreStatusService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/stores/{storeId}/status` | AdminStoreController.kt#changeStatus | StoreAdminQueryService, StoreStatusService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/store-change-requests` | AdminStoreChangeRequestController.kt#list | StoreChangeReviewService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/store-change-requests/{id}` | AdminStoreChangeRequestController.kt#detail | StoreChangeReviewService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/store-change-requests/{id}/decision` | AdminStoreChangeRequestController.kt#decide | StoreChangeReviewService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/stores/{storeId}/staff` | StoreStaffController.kt#list | StaffManagementService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/staff` | StoreStaffController.kt#invite | StaffManagementService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `PUT /api/v1/stores/{storeId}/staff/{assignmentId}/permissions` | StoreStaffController.kt#permissions | StaffManagementService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/staff/{assignmentId}/revoke` | StoreStaffController.kt#revoke | StaffManagementService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/staff/assignments` | MyStaffAssignmentController.kt#mine | StaffSelfService | Authenticated; assignment.account = principal |
| `POST /api/v1/staff/assignments/{assignmentId}/accept` | MyStaffAssignmentController.kt#accept | StaffSelfService | Authenticated; assignment.account = principal |
| `POST /api/v1/staff/assignments/{assignmentId}/decline` | MyStaffAssignmentController.kt#decline | StaffSelfService | Authenticated; assignment.account = principal |
| `GET /api/v1/admin/accounts` | AdminAccountController.kt#search | AdminAccountQueryService, AdminAccountStatusService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/accounts/{id}` | AdminAccountController.kt#detail | AdminAccountQueryService, AdminAccountStatusService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/accounts/{id}/status` | AdminAccountController.kt#changeStatus | AdminAccountQueryService, AdminAccountStatusService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/food-categories` | FoodCategoryController.kt#categories | MenuQueryService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/stores/{storeId}/menu-items` | MenuItemController.kt#list | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/menu-items` | MenuItemController.kt#create | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/menu-items/{itemId}` | MenuItemController.kt#detail | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `PATCH /api/v1/stores/{storeId}/menu-items/{itemId}` | MenuItemController.kt#update | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/menu-items/{itemId}/status` | MenuItemController.kt#status | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/price-documents` | MenuItemController.kt#documents | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/price-documents` | MenuItemController.kt#addDocument | MenuItemService, MenuQueryService, PriceDocumentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/box-templates` | BoxTemplateController.kt#list | BoxTemplateService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/box-templates` | BoxTemplateController.kt#create | BoxTemplateService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/box-templates/{templateId}` | BoxTemplateController.kt#get | BoxTemplateService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `PATCH /api/v1/stores/{storeId}/box-templates/{templateId}` | BoxTemplateController.kt#update | BoxTemplateService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/box-templates/{templateId}/status` | BoxTemplateController.kt#status | BoxTemplateService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/sale-batches` | SaleBatchController.kt#list | SaleBatchLifecycleService, SaleBatchService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/sale-batches` | SaleBatchController.kt#create | SaleBatchLifecycleService, SaleBatchService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/sale-batches/{batchId}` | SaleBatchController.kt#get | SaleBatchLifecycleService, SaleBatchService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `PATCH /api/v1/stores/{storeId}/sale-batches/{batchId}` | SaleBatchController.kt#update | SaleBatchLifecycleService, SaleBatchService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/sale-batches/{batchId}/status` | SaleBatchController.kt#status | SaleBatchLifecycleService, SaleBatchService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/sale-batches/{batchId}/box-counts` | SaleBatchController.kt#counts | SaleBatchLifecycleService, SaleBatchService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/admin/sale-batches/{batchId}/block` | AdminSaleBatchController.kt#block | SaleBatchLifecycleService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/stores/{storeId}/sale-batches/{batchId}/boxes` | BoxController.kt#list | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/sale-batches/{batchId}/boxes` | BoxController.kt#pack | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/boxes/{boxId}` | BoxController.kt#detail | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/boxes/{boxId}/prefill` | BoxController.kt#prefill | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/financial-policies/current` | FinancialPolicyController.kt#current | FinancialPolicyService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/admin/financial-policies` | AdminFinancialPolicyController.kt#all | FinancialPolicyService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/financial-policies` | AdminFinancialPolicyController.kt#create | FinancialPolicyService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/surprise-boxes` | OfferController.kt#search | OfferQueryService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/surprise-boxes/{batchId}` | OfferController.kt#detail | OfferQueryService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/surprise-boxes/{batchId}/cover` | OfferController.kt#cover | OfferQueryService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/store-search` | StoreSearchController.kt#search | StoreSearchService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `GET /api/v1/store-map` | StoreSearchController.kt#map | StoreSearchService | Authenticated discovery; active/public projection, không xuất menu nội bộ |
| `POST /api/v1/orders/preview` | OrderController.kt#preview | OrderCancellationService, OrderPlacementService, OrderQueryService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/orders` | OrderController.kt#place | OrderCancellationService, OrderPlacementService, OrderQueryService | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/orders` | OrderController.kt#mine | OrderCancellationService, OrderPlacementService, OrderQueryService | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/orders/{orderId}` | OrderController.kt#get | OrderCancellationService, OrderPlacementService, OrderQueryService | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/orders/{orderId}/money` | OrderController.kt#money | OrderCancellationService, OrderPlacementService, OrderQueryService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/orders/{orderId}/cancel` | OrderController.kt#cancel | OrderCancellationService, OrderPlacementService, OrderQueryService | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/stores/{storeId}/orders` | StoreOrderController.kt#list | OrderQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/orders/{orderId}` | StoreOrderController.kt#detail | OrderQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/orders/{orderId}/payment` | OrderPaymentController.kt#getOrCreate | PaymentRequestService | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/orders/{orderId}/payment` | OrderPaymentController.kt#current | PaymentRequestService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/payments/webhooks/payos` | PaymentWebhookController.kt#payos | PaymentConfirmationService | Public HTTP; HMAC + financial idempotency |
| `GET /api/v1/admin/payments` | AdminPaymentController.kt#search | AdminPaymentService, PaymentReconciliationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/payments/{paymentId}` | AdminPaymentController.kt#detail | AdminPaymentService, PaymentReconciliationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/payments/{paymentId}/assign` | AdminPaymentController.kt#assign | AdminPaymentService, PaymentReconciliationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/orders/{orderId}/money` | AdminPaymentController.kt#orderMoney | AdminPaymentService, PaymentReconciliationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/payment-reconciliation/run` | AdminPaymentController.kt#run | AdminPaymentService, PaymentReconciliationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/refund-requests` | AdminRefundController.kt#list | ManualRefundService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/refund-requests/{id}` | AdminRefundController.kt#detail | ManualRefundService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/refund-requests/{id}/approve` | AdminRefundController.kt#approve | ManualRefundService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/refund-requests/{id}/confirm` | AdminRefundController.kt#confirm | ManualRefundService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/refund-requests/{id}/fail` | AdminRefundController.kt#fail | ManualRefundService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/orders/{orderId}/refunds` | OrderRefundController.kt#refunds | RefundViews | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/orders/{orderId}/pickup-code` | OrderPickupCodeController.kt#mine | PickupCodeService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/stores/{storeId}/pickup-codes/verify` | StorePickupCodeController.kt#verify | PickupCodeService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/pickup-orders` | StorePickupOrderController.kt#list | PickupOrderService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/orders/{orderId}/pickup-sessions/start` | StorePickupSessionController.kt#start | PickupSessionService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/pickup-sessions/{sessionId}/complete` | StorePickupSessionController.kt#complete | PickupSessionService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/orders/{orderId}/pickup-incidents` | StorePickupIncidentController.kt#record | PickupIncidentService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/orders/{orderId}/cancellation-preview` | OrderCancellationController.kt#preview | OrderCancellationService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/orders/{orderId}/cancellation-requests` | OrderCancellationController.kt#submit | OrderCancellationService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/orders/{orderId}/cancellation-requests/{requestId}/supplement` | OrderCancellationController.kt#supplement | OrderCancellationService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/orders/{orderId}/cancellation-requests/{requestId}/withdraw` | OrderCancellationController.kt#withdraw | OrderCancellationService | Authenticated; customer ownership với id; tạo mới theo principal |
| `GET /api/v1/orders/{orderId}/cancellation` | OrderCancellationController.kt#result | OrderCancellationService | Authenticated; customer ownership với id; tạo mới theo principal |
| `POST /api/v1/stores/{storeId}/orders/{orderId}/cancel` | StoreOrderCancellationController.kt#cancel | StoreOrderCancellationService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/admin/cancellation-requests` | AdminCancellationController.kt#list | AdminCancellationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/cancellation-requests/{id}` | AdminCancellationController.kt#detail | AdminCancellationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/cancellation-requests/{id}/decision` | AdminCancellationController.kt#decide | AdminCancellationService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/stores/{storeId}/no-shows/overdue` | StoreNoShowController.kt#overdue | NoShowService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/no-shows/{caseId}` | StoreNoShowController.kt#detail | NoShowService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/orders/{orderId}/no-show` | StoreNoShowController.kt#confirm | NoShowService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/boxes/awaiting-inspection` | BoxController.kt#awaiting | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/boxes/{boxId}/recheck` | BoxController.kt#recheck | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/stores/{storeId}/boxes/{boxId}/unfit` | BoxController.kt#unfit | BoxPackingService, BoxQueryService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `POST /api/v1/admin/boxes/{boxId}/block` | AdminBoxController.kt#block | BoxUnfitService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/complaints` | ComplaintController.kt#submit | ComplaintService | Authenticated; complaint/order ownership + evidence uploader |
| `GET /api/v1/complaints` | ComplaintController.kt#list | ComplaintService | Authenticated; complaint/order ownership + evidence uploader |
| `GET /api/v1/complaints/{complaintId}` | ComplaintController.kt#detail | ComplaintService | Authenticated; complaint/order ownership + evidence uploader |
| `POST /api/v1/complaints/{complaintId}/supplement` | ComplaintController.kt#supplement | ComplaintService | Authenticated; complaint/order ownership + evidence uploader |
| `GET /api/v1/admin/complaints` | AdminComplaintController.kt#list | AdminComplaintService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/complaints/{complaintId}` | AdminComplaintController.kt#detail | AdminComplaintService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/complaints/{complaintId}/request-info` | AdminComplaintController.kt#requestInfo | AdminComplaintService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/complaints/{complaintId}/decide` | AdminComplaintController.kt#decide | AdminComplaintService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/complaints/{complaintId}/close` | AdminComplaintController.kt#close | AdminComplaintService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/notifications` | NotificationController.kt#list | NotificationService | Authenticated; notification recipient = principal |
| `GET /api/v1/notifications/unread-count` | NotificationController.kt#unreadCount | NotificationService | Authenticated; notification recipient = principal |
| `GET /api/v1/notifications/{notificationId}` | NotificationController.kt#detail | NotificationService | Authenticated; notification recipient = principal |
| `POST /api/v1/notifications/{notificationId}/read` | NotificationController.kt#read | NotificationService | Authenticated; notification recipient = principal |
| `POST /api/v1/notifications/read-all` | NotificationController.kt#readAll | NotificationService | Authenticated; notification recipient = principal |
| `GET /api/v1/stores/{storeId}/finance/revenue` | StoreFinanceController.kt#revenue | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/finance/entitlements` | StoreFinanceController.kt#entitlements | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/finance/orders/{orderId}/ledger` | StoreFinanceController.kt#order | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/admin/finance/orders/{orderId}/ledger` | AdminFinanceLedgerController.kt#order | LedgerPostingService, OrderLedgerService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/ledger/reconcile` | AdminFinanceLedgerController.kt#reconcile | LedgerPostingService, OrderLedgerService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/stores/{storeId}/finance/payout-accounts` | StoreFinanceController.kt#payoutAccounts | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `PUT /api/v1/stores/{storeId}/finance/payout-account` | StoreFinanceController.kt#payoutAccount | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/finance/settlements` | StoreFinanceController.kt#settlements | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/stores/{storeId}/finance/settlements/{settlementId}` | StoreFinanceController.kt#settlement | StoreFinanceService | Store-scoped permission + nested resource/store match; xem service/access policy |
| `GET /api/v1/admin/finance/stores/{storeId}/payout-accounts` | AdminSettlementController.kt#accounts | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/finance/stores/{storeId}/payout-accounts/active-for-payout` | AdminSettlementController.kt#recipient | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/stores/{storeId}/payout-accounts/{accountId}/verify` | AdminSettlementController.kt#verifyAccount | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/settlements/draft` | AdminSettlementController.kt#draft | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/settlements/{settlementId}/confirm` | AdminSettlementController.kt#confirm | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/settlements/{settlementId}/payouts` | AdminSettlementController.kt#payout | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/payouts/{payoutId}/verify` | AdminSettlementController.kt#verifyPayout | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `POST /api/v1/admin/finance/payouts/{payoutId}/fail` | AdminSettlementController.kt#failPayout | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/finance/settlements` | AdminSettlementController.kt#list | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/finance/settlements/{settlementId}` | AdminSettlementController.kt#detail | PayoutAccountService, SettlementQueryService, SettlementService, StorePayoutService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/stores/{storeId}/menu-price-audit` | AdminMenuAuditController.kt#inspect | MenuPriceInspectionService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/audit-logs` | AdminAuditLogController.kt#list | AdminActivityLogService | ADMIN method security; regression toàn bộ admin surface PASS |
| `GET /api/v1/admin/finance/statistics` | AdminFinanceStatsController.kt#statistics | AdminFinanceStatsService | ADMIN method security; regression toàn bộ admin surface PASS |

## OWASP coverage và giới hạn

| Nhóm | Bằng chứng kiểm chứng / nguồn |
|---|---|
| API1/3/5 | Inventory bên trên; SecurityReviewTests cross-store, mass assignment và mọi admin operation × non-admin roles; các suite Menu/Store/Staff/Order/Complaint/File/Settlement hiện có |
| API2 | JwtSecurityTests, AuthFlowTests, RefreshTokenConcurrencyTests, PasswordRecoveryTests; giữ Argon2id và token rotation |
| API4/6 | RateLimitTests, FileUploadTests, bound pagination, ConcurrentLoadAndLatencyTests; không coi CORS là anti-abuse |
| API7/10 | Provider URL server config; PayOsSignatureTests/PayOsPaymentGatewayTests/WebhookTests; rà lỗi provider/không log payload; không kiểm thử SSRF vào hạ tầng cloud thật |
| API8/9 | ProductionApiContract/Swagger profile suites; header/CORS tests; dependency OSV scan và inventory 159 operations |

Scope review ở application/source và HTTP local; không phải pentest độc lập, không xác nhận cloud TLS/firewall/container/OS/Android APK đã được kiểm thử. Các route GET discovery cho authenticated users được phép theo D10 không phải IDOR. Mọi phát hiện/fix và ca test thực sự chạy được ghi riêng ở báo cáo cuối.
