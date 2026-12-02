# Ranh giới phường, xã và đặc khu TP.HCM

`hcm-wards.txt` là danh mục mã hành chính dùng trong hồ sơ. `hcm-ward-polygons.txt.gz` ghép các mã này với 201 polygon của 168 đơn vị. Tọa độ dùng WGS84. Mỗi dòng dữ liệu gồm mã, vòng ngoài và các vòng lỗ nếu có, phân cách bằng dấu `|`. Các cặp số trong vòng có thứ tự kinh độ, vĩ độ, tính theo phần triệu độ.

Dữ liệu hình học lấy từ bản chụp tháng 3/2026 của `sapnhap.bando.com.vn/pread_json`. Khi đối chiếu lại với nguồn, mã nội bộ trong GeoJSON khác với mã hành chính trong hồ sơ. Xã Thanh An của Dầu Tiếng có mã 25807, còn xã Thạnh An của Cần Giờ có mã 27676. [Bản chụp GeoJSON theo phiên bản](https://github.com/thanglequoc/vietnamese-provinces-database/tree/8b78ba5118715e1fa81769286724db79346abf52/dataset-generation-scripts/resources/gis/geojson_11Mar2026/29_ho_chi_minh/wards)

API kiểm tra ở độ chính xác bảy chữ số thập phân. Điểm nằm trên ranh chung được chấp nhận cho mỗi phường tiếp giáp. Nếu không xác định được phường, API trả `UNKNOWN` và yêu cầu gửi hồ sơ bị chặn.
