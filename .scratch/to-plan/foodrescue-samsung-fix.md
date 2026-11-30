<!-- to-plan:conversation-plan:v1 id=770a7ed4-8a9d-4cfc-8310-1583c80f6ff2 -->

# Phương án sửa lỗi FoodRescue trên Samsung SM-G990E

**Mốc đối chiếu:** `master`, commit `111f37e960bc79197fc08f7a6937c474aff3f3e9`, cùng bản Android và các bài test cục bộ trong đợt QA ngày 30/11/2026. Một số bài test chỉ có trong thư mục làm việc. Khi triển khai cần giữ các thay đổi cục bộ, gồm cả callback đã cập nhật trong `AdminUsersUiTest.kt`.

## Mục tiêu và điều kiện nghiệm thu

Sửa 6 vấn đề quan sát được trên điện thoại, xử lý đủ 9 ca AndroidJUnitRunner đang thất bại và theo dõi lỗi tải danh mục xuất hiện thoáng qua. Mốc hiện tại là 248 đạt trên 257 ca. Nghiệm thu bằng bản APK mới trên Samsung kết nối backend LAN, dùng dữ liệu demo. Giao dịch thật dành cho lượt thủ công. [Báo cáo Samsung](../../../artifacts/samsung-ui-20261130/Bao-cao.md) · [Kết quả từng ca](../../../artifacts/samsung-ui-20261130/instrumentation-results.tsv)

## Sáu thay đổi và cách kiểm tra

| ID | Thay đổi trong ứng dụng | Điều kiện đạt |
|---|---|---|
| T1 · Cao | Trong `StaffHandoverViewModel.verifyCode()`, chuyển bước xác minh sang repository. Bản kết nối LAN dùng `StoreOpsApi.verify` đang có. Chỉ mở chọn hộp khi kết quả thuộc đúng đơn đang xem và người dùng vẫn ở đúng lượt nhập. Vô hiệu hóa tiếp tục khi đang chờ. Xóa trạng thái xác minh và lựa chọn hộp cũ khi sửa mã hoặc đổi đơn. Giữ kiểm tra phía backend khi hoàn tất bàn giao. | Kiểm thử trạng thái với phản hồi từ chối, mất mạng, trả về chậm sau khi đã đổi đơn, và thành công. Chỉ trường hợp thành công hiện “Mã đã xác minh”. Trên Samsung, bàn giao một đơn demo hợp lệ đúng một lần và đối chiếu lịch sử, tồn hộp. |
| T2 · Cao | Hàng đợi nhân viên hiện chỉ đọc `pickupOrders`. Cho bộ lọc Quá giờ dùng `StoreOpsApi.overdue` và logic của `RemoteStaffNoShowRepository` để lấy cả đơn tồn từ ngày trước. Tách trạng thái chờ xác minh khỏi đã xác nhận no-show. Với Đã bàn giao, dùng nguồn lịch sử của cửa hàng trả được `COMPLETED` theo quyền nhân viên. Nếu cần mở rộng backend, bổ sung truy vấn lịch sử chỉ đọc trong phạm vi cửa hàng. Gộp theo ID để tránh lặp đơn. | Bộ dữ liệu gồm đơn quá giờ hôm trước, đơn đã giao hôm nay và đơn cửa hàng khác. Nhân viên tìm được đơn tương đương 009, mở được màn xác minh. Đơn tương đương 003 chỉ xuất hiện trong lịch sử và không có thao tác giao lần hai. Tải lại giữ kết quả, đơn cửa hàng khác không xuất hiện. |
| T3 · Vừa | `AdminComplaintDetailScreen.kt` đếm `complaint.evidence`, trong khi `ComplaintServerDetails.kt` vẽ ảnh từ `attachmentFileIds`. Với hồ sơ đã gửi, dùng danh sách tệp backend làm nguồn chung cho bộ đếm, thông báo trống và phần hiển thị ảnh. Giữ nguồn ảnh cục bộ cho bản nháp, loại trùng theo ID khi dữ liệu giao nhau. | Với 0, 1 và nhiều ảnh, số đếm bằng số tệp duy nhất. Một ảnh lỗi tải vẫn được tính là tệp đính kèm và có trạng thái lỗi tải. Mở lại hồ sơ demo đã có một ảnh để kiểm tra tương thích. |
| T4 · Vừa | `RemoteComplaintReviewRepository` đang ánh xạ thao tác tiếp nhận sang `requestInfo`. Thêm thao tác Admin tiếp nhận ở backend để chuyển nguyên tử `OPEN → INVESTIGATING` và ghi người xử lý. Chạm lại hoặc có hai Admin thao tác phải cho kết quả nhất quán và chỉ ghi một lần tiếp nhận. Chỉ hành động “Yêu cầu bổ sung” có nội dung cụ thể mới dùng `request-info` và chuyển sang `AWAITING_EVIDENCE`. | Chạy hai hồ sơ demo. Hồ sơ A được tiếp nhận, khách thấy đang xem xét và không nhận yêu cầu bổ sung. Hồ sơ B được yêu cầu bổ sung, khách nhận đúng lý do. Kiểm tra lại luồng giải quyết 0đ, lịch sử và số yêu cầu hoàn bằng 0. |
| T5 · Vừa | Sửa hàng tiêu đề trong `AdminRoute.kt / AdminShell`. Chừa vùng cố định cho nút tài khoản và chuông thông báo, cho tên vai trò và thương hiệu co theo chiều rộng. Khi thiếu chỗ có thể rút gọn phần chữ. | Trên Samsung ở cỡ chữ 100%, 150% và 200%, khi chuông có thông báo, Admin vẫn mở được tài khoản và đăng xuất bằng chạm. Giữ mô tả trợ năng và vùng chạm tối thiểu 48 dp. Khôi phục 150% sau thử nghiệm. |
| T6 · Thấp | `EmployeeListScreen.kt` đang tính số thu hồi bằng tổng số người trừ số hoạt động. Tính trực tiếp theo `EmployeeStatus.REVOKED` và dùng cùng tiêu chí với bộ lọc. | Với 1 nhân viên hoạt động, 1 lời mời và 1 đã thu hồi, chỉ số “Đã thu hồi” là 1 và bộ lọc trả về đúng 1 người. Sau tải lại vẫn khớp. |

T1 và T2 cùng chạm `feature/staff/data/remote/RemoteStaffRepositories.kt`, nên tích hợp lần lượt. T3 và T4 có thể kiểm tra độc lập bằng cùng một bộ hồ sơ demo. Chạy lại bài test liên quan sau từng thay đổi.

## Xử lý 9 bài test thất bại

| Nhóm | Số ca | Cách phân xử và sửa |
|---|---:|---|
| `AdminUsersUiTest` | 4 | Cả bốn dừng ở bước chạm “Xác nhận lưu”. Kiểm tra trạng thái xác nhận, cây giao diện trong dialog và khả năng chạm khi bàn phím đang mở. Nếu thao tác tay cũng bị kẹt, sửa màn quyết định. Nếu dialog đúng, chờ đúng cửa sổ và dùng nút trong dialog. Giữ kiểm tra lý do bắt buộc, một bản ghi nhật ký, thử lại sau lỗi và dữ liệu đã thay đổi. |
| `OrderScreenTest`, `PaymentScreenTest` | 2 | Thay kỳ vọng VNPAY đã lỗi thời. Màn giữ hộp hiện ghi “Thanh toán bằng QR payOS”. Màn QR có hai nhánh ảnh, cần thống nhất mô tả trợ năng hoặc chọn phần tử theo vai trò. Vẫn kiểm tra số tiền, trạng thái chưa trả, mã nhận hộp và hành động kiểm tra thanh toán. Dùng dữ liệu thử. |
| `OwnerOrdersUiTest` | 1 | Đặc tả T7.3 và `StoreOrderCancellationService.cancelByStore` quy định chủ hủy trực tiếp sau xác nhận. Đồng bộ lời nút, dữ liệu giả và kỳ vọng đang chờ duyệt trong bài test với hành vi đó. Kiểm tra quay lại trước xác nhận giữ nguyên đơn, xác nhận một lần hủy một đơn và chỉ tạo nghĩa vụ hoàn tương ứng với tiền đã xác minh. |
| `ComplaintReviewUiTest` | 1 | Log mất cây Compose ở bước nhập số tiền và đóng bàn phím. Chạy riêng rồi chạy trong suite, xác định Activity, dialog hoặc bàn phím đang giữ focus. Sửa vòng đời hoặc đồng bộ ở đúng chỗ. Bài test vẫn phải kiểm tra số tiền vượt mức, hoàn một phần, xác nhận và lịch sử. |
| `StoreApplicationsUiTest` | 1 | Bài test đăng nhập rồi mặc định luôn có nút “Tiếp tục”. Cấp tài khoản và trạng thái xác thực xác định cho bài test, chờ đích điều hướng phù hợp, rồi kiểm tra vào được dashboard Admin và đăng xuất. Kiểm tra nhánh màn trung gian riêng nếu luồng yêu cầu. |

**Lỗi tải danh mục thoáng qua.** Đăng xuất rồi đổi tài khoản và lưu nháp đối tác rồi quay lại là hai tình huống cần kiểm tra khi mạng bình thường. Đối chiếu thời điểm tải, kết thúc phiên và phản hồi backend. Nếu tái hiện được, sửa nguyên nhân ghi nhận được và thêm ca hồi quy. Khi cố tình ngắt mạng, ứng dụng vẫn phải báo lỗi và phục hồi khi thử lại.

## Chạy kiểm tra khi triển khai

1. Từ `CODE/backend`, chạy các lớp kiểm thử nghiệp vụ liên quan bằng `.\gradlew.bat test --tests "*PickupCodeTests" --tests "*PickupHandoverTests" --tests "*NoShowTests" --tests "*ComplaintTests"`. Bổ sung ca cho hành động tiếp nhận và truy vấn lịch sử khi thay đổi backend.
2. Từ `CODE/android`, chạy `.\gradlew.bat :app:testDebugUnitTest`, sau đó `.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest` với cấu hình URL LAN của lần QA. Cài đúng cặp APK ứng dụng và APK kiểm thử của cùng bản build lên Samsung.
3. Dùng `adb devices -l` xác định lại serial của SM-G990E. Tìm runner đã cài bằng `adb -s SERIAL shell pm list instrumentation com.example.foodrescue`. Chạy riêng từng lớp thất bại bằng `adb -s SERIAL shell am instrument -w -e class TEN_LOP RUNNER`, sau đó chạy cả suite bằng `adb -s SERIAL shell am instrument -w RUNNER`. Thay SERIAL, TEN_LOP và RUNNER bằng giá trị đã xác nhận. Ghi tổng số chạy, đạt, lỗi và bỏ qua. Cả 257 ca gốc và các ca hồi quy mới đều phải đạt.
4. Chạy lại sáu kịch bản T1–T6 qua APK thật, lưu ảnh và đối chiếu các bản ghi demo. Dùng đơn/hồ sơ mới cho chuyển trạng thái. Các đơn mẫu đã hoàn tất tiếp tục dùng để kiểm tra lịch sử. Thử lại khi mạng phục hồi. Giao dịch payOS thực tế vẫn do người dùng kiểm thử thủ công.
