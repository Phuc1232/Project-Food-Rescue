# FoodRescue Web

Trang giới thiệu FoodRescue và danh mục phường, xã TP.HCM đều là trang tĩnh trong `dist/`.
Mở `dist/index.html` để xem bản ngoại tuyến, hoặc dùng `npm start` để xem qua HTTP.
Nút tải APK lấy thông tin phiên bản từ `dist/release.json`.

## Danh mục phường, xã

Từ cuối trang chủ, chọn **Tra cứu phường, xã TP.HCM**. Người xem có thể tìm bằng tên
không dấu, mã hành chính hoặc tên khu vực cũ. Liên kết riêng của mỗi khu vực có dạng
`khu-vuc/index.html#p-26737`.

Dữ liệu trong `dist/khu-vuc/wards.js` được sinh từ danh mục và ranh giới cùng phiên bản
với ứng dụng Android. Tọa độ được rút gọn để vẽ hình minh họa, giữ các phần rời và vòng lỗ.
Ứng dụng dùng dữ liệu đầy đủ khi kiểm tra vị trí nhận hàng.
[Nguồn và phiên bản dữ liệu](../CODE/backend/geography/BOUNDARIES.md)

Khi cập nhật nguồn trong repo, chạy `npm run areas:build` từ thư mục này.
`npm run areas:check` so sánh dữ liệu web với nguồn. `npm run check` kiểm tra các trang
và tài nguyên trong bản web tĩnh, kể cả khi chỉ có thư mục `CODE_WEB`.
