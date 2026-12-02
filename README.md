![FoodRescue — Hộp thực phẩm cuối ngày. Ứng dụng Android tích hợp payOS và AWS EC2.](docs/assets/foodrescue-cover.jpg)

[**↓ Tải APK Android · v1.0**](https://github.com/Baon5824/foodrescue-web/releases/download/android-v1.0-debug/food-rescue.apk) · [Website giới thiệu](https://baon5824.github.io/foodrescue/) · [Báo cáo PDF](DOCX/BaoCaoFoodRescue.pdf) · [Công nghệ sử dụng](#cong-nghe) · [Sinh viên thực hiện](#thanh-vien)

# Từ tiệm bánh đến tay người nhận

Cuối buổi, một tiệm bánh vẫn còn vài phần bánh ngon trên kệ. Với **FoodRescue**, chủ tiệm có thể gom bánh thành **Surprise Box**, đặt giá ưu đãi và hẹn khung giờ nhận. Khách tìm hộp gần mình trên Android, giữ chỗ, thanh toán qua **payOS** rồi đến lấy tại cửa hàng.

| Khám phá hộp gần bạn | Xem giá và giờ nhận | Tìm đường đến cửa hàng |
| :---: | :---: | :---: |
| [<img src="CODE_WEB/dist/assets/app-discover.png" width="174" alt="Hộp bánh của Tiệm bánh Ban Mai trong danh sách khám phá">](CODE_WEB/dist/assets/app-discover.png) | [<img src="CODE_WEB/dist/assets/app-detail.png" width="174" alt="Chi tiết Surprise Box bánh với giá bán 39.000 đồng">](CODE_WEB/dist/assets/app-detail.png) | [<img src="CODE_WEB/dist/assets/app-store.png" width="174" alt="Địa điểm nhận hộp, chỉ đường và giờ mở cửa">](CODE_WEB/dist/assets/app-store.png) |

*Trong dữ liệu minh họa, Tiệm bánh Ban Mai có hộp giá 39.000 đồng, nhận từ 17:00 đến 19:00. Chọn từng ảnh để xem ở kích thước đầy đủ.*

## Một đơn hàng đi qua bốn vai trò

| Người dùng | Công việc trong ứng dụng |
| --- | --- |
| **Chủ cửa hàng** | Tạo mẫu hộp, định giá và mở đợt bán theo số lượng, địa điểm, khung giờ nhận. Theo dõi doanh thu và số tiền được chi trả theo kỳ. |
| **Khách hàng** | Tìm hộp trên danh sách hoặc bản đồ, xem giá trước khi đặt, thanh toán và xuất trình mã nhận hộp tại quầy. Có thể gửi khiếu nại kèm minh chứng. |
| **Nhân viên cửa hàng** | Đóng gói hộp cho đợt bán, kiểm tra mã nhận và ghi nhận bàn giao. |
| **Quản trị viên** | Duyệt hồ sơ đối tác, xử lý khiếu nại và hoàn tiền, đối chiếu giao dịch và lập kỳ đối soát cho từng cửa hàng. |

## Thanh toán qua payOS

1. **Giữ hộp.** Khi khách đặt, backend giữ số hộp tương ứng trong thời hạn thanh toán và tạo liên kết payOS cho đơn.
2. **Xác nhận tiền về.** Khi payOS gửi webhook, backend kiểm tra chữ ký, đối chiếu giao dịch với đơn và số tiền cần trả. Nếu khớp và còn hạn, hệ thống xác nhận đơn, ghi nhận khoản thu và cho khách dùng mã nhận hộp. Webhook gửi lại cùng một giao dịch chỉ được ghi nhận một lần.
3. **Xử lý chênh lệch.** Khoản chuyển sai số tiền hoặc đến sau khi hết hạn giữ hộp được đưa vào đối chiếu. Quản trị viên có thể tra sổ cái của đơn và ghi nhận kết quả hoàn tiền sau khi kiểm tra chuyển khoản.

[Mã tích hợp payOS](CODE/backend/src/main/kotlin/com/foodrescue/backend/payment/gateway/PayOsPaymentGateway.kt) · [Kiểm thử webhook](CODE/backend/src/test/kotlin/com/foodrescue/backend/PaymentWebhookTests.kt)

<a name="cong-nghe"></a>

## Công nghệ sử dụng

| Hạng mục | Công nghệ | Ứng dụng trong FoodRescue |
| --- | --- | --- |
| **Frontend Android** | Kotlin, Jetpack Compose, Material 3, MapLibre | Xây dựng giao diện cho bốn vai trò và hiển thị điểm nhận hộp trên bản đồ. |
| **Backend & API** | Kotlin, Spring Boot, Spring Security, JWT | Cung cấp REST API cho đặt hộp, bàn giao và khiếu nại. Backend kiểm tra quyền của người dùng cho từng thao tác. |
| **Cơ sở dữ liệu** | PostgreSQL, Spring Data JPA, Flyway | Lưu tồn hộp, đơn hàng và sổ cái. Flyway cập nhật lược đồ khi phát hành phiên bản mới. |
| **Thanh toán** | payOS, webhook | Tạo liên kết thanh toán, xác minh chữ ký và đối chiếu số tiền trước khi xác nhận đơn. |
| **Frontend web** | HTML, CSS, JavaScript, GitHub Pages | Giới thiệu cách nhận hộp, trình bày giao diện Android và cung cấp APK để tải. |
| **Kiểm thử (QA)** | JUnit, Compose UI Test, Testcontainers | Kiểm thử giao diện theo vai trò trên Android và kiểm tra nghiệp vụ backend với PostgreSQL trong container riêng. |
| **Hạ tầng & CI/CD** | AWS EC2, RDS, EBS, ECR, Systems Manager, Docker, GitHub Actions | Chạy API trên EC2, lưu dữ liệu PostgreSQL trên RDS và triển khai image đã qua kiểm thử. |

## Kiến trúc và triển khai AWS

Ứng dụng Android và payOS gửi yêu cầu HTTPS đến **Caddy** trên EC2. Caddy chuyển yêu cầu vào container Spring Boot. Backend ghi đơn hàng và giao dịch vào **RDS PostgreSQL**, còn tệp minh chứng và bộ đếm mã thanh toán được lưu trên **EBS**.

**Từ commit đến EC2.** GitHub Actions build và test các thay đổi backend. Khi phát hành tag `backend-v*` hoặc chạy workflow thủ công từ `master`, pipeline đẩy Docker image lên **Amazon ECR** rồi dùng **AWS Systems Manager (SSM)** để triển khai đúng phiên bản lên EC2. Script kiểm tra backend đã sẵn sàng nhận yêu cầu và quay lại image trước nếu bản mới khởi động lỗi.

[Workflow GitHub Actions](.github/workflows/backend.yml)

<a name="thanh-vien"></a>

## Sinh viên thực hiện

**Trường Đại học Giao thông vận tải TP.HCM** · Đồ án thực tế Công nghệ phần mềm · Lớp `012012213905`

| Họ và tên | MSSV | Vai trò | Đóng góp chính |
| --- | --- | --- | --- |
| **Mai Vũ Đại Vũ** | `075206002454` | **Android Frontend & DevOps** | Kết nối giao diện Android với API, từ hộp thư thông báo đến màn hình duyệt hoàn tiền. Xây dựng pipeline GitHub Actions để phát hành backend lên AWS EC2. |
| **Hồ Thiên Phúc** | `080206013420` | **Backend & QA Automation** | Phát triển API bàn giao hộp, xử lý khiếu nại và đối soát doanh thu. Viết kiểm thử đầu cuối (E2E) và kiểm thử tải cho backend. |
| **Nguyễn Ngọc Gia Bảo** | `079206008279` | **Full-stack Developer · Thanh toán** | Tích hợp thanh toán trên Android và backend, hoàn thiện bản đồ điểm nhận hộp và màn hình tài chính. Bổ sung kiểm thử cho các luồng nhân viên và quản trị. |
| **Nguyễn Minh Phú** | `084205002407` | **Web Frontend & Documentation** | Cùng xây dựng website giới thiệu FoodRescue và biên soạn báo cáo đồ án. |
| **Nguyễn Trọng Phú** | `083206006355` | **Web Frontend & Documentation** | Cùng xây dựng website giới thiệu FoodRescue và biên soạn báo cáo đồ án. |

## Cấu trúc repository

```text
Project-Food-Rescue/
├── CODE/
│   ├── android/           Ứng dụng Android và kiểm thử
│   └── backend/           REST API, migration, kiểm thử và cấu hình AWS
├── CODE_WEB/dist/         Website giới thiệu và ảnh giao diện
├── DOCX/                  Báo cáo PDF, bản Word và sơ đồ dữ liệu
├── PPTX/                  Thư mục dành cho bài thuyết trình
├── EXTRA/                 Thư mục tài liệu bổ sung
├── .github/workflows/     Workflow build, test và triển khai backend
└── docs/assets/           Ảnh bìa README
```

[Báo cáo Word](DOCX/Bao_cao_FOODRESCUE.docx) · [Sơ đồ dữ liệu ERD](DOCX/FoodRescue_ERD_Updated.jpg) · [Đặc tả OpenAPI](CODE/backend/docs/api/openapi.yaml)
