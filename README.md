# VietHub by HuyArs 1.3 – Hộp thư thông báo hợp nhất (kiểu BlackBerry Hub)

Mở bằng Android Studio (Koala trở lên, JDK 17) -> Sync -> Run, hoặc đẩy lên GitHub để Actions tự build APK.

- Gom mọi thông báo (Zalo, Messenger, Telegram, SMS, email...) vào một danh sách duy nhất, lưu trên máy, không gửi đi đâu.
- Chọn ứng dụng nào được gom: gom tất cả (trừ ứng dụng tắt) hoặc chỉ các ứng dụng đã chọn, liệt kê mọi ứng dụng đã cài, có ô tìm kiếm.
- Cập nhật OTA ngay trong app (Cài đặt > Cập nhật), lấy bản mới từ GitHub Releases của loveuhp/VietHub.
- Lọc theo ứng dụng, Chưa đọc, Ghim. Tìm kiếm không phân biệt dấu tiếng Việt.
- Trả lời nhanh ngay trong VietHub cho các ứng dụng có nút "Trả lời" trên thông báo (dùng RemoteInput).
- Chạm để đọc, giữ để ghim / xoá / ngừng gom một ứng dụng. Gạt thông báo gốc = đánh dấu đã đọc (tắt được).
- Giao diện kiểu iOS, sáng / tối / tự động. Sao lưu và khôi phục bằng file zip.
- Chỉ Android: iOS không cho ứng dụng đọc thông báo của ứng dụng khác.

Lần đầu: mở VietHub -> chạm khung cam -> bật "VietHub" trong "Truy cập thông báo". Nếu Android 13+ chặn
(cài ngoài CH Play): Cài đặt > Ứng dụng > VietHub > ⋮ > Cho phép cài đặt bị hạn chế.

## Mới trong 1.3
- Đổi logo ứng dụng sang phong cách hiện đại: nền chuyển màu chàm - xanh dương - xanh ngọc, chồng thẻ thông báo trắng kèm chấm đỏ; có bản biểu tượng đơn sắc (themed icon) cho Android 13+.

## Mới trong 1.2
- Chọn ứng dụng để gom thông báo: màn mới liệt kê mọi ứng dụng đã cài (có biểu tượng, ô tìm kiếm, Bật / Tắt tất cả), hai chế độ “Tất cả ứng dụng” và “Chỉ ứng dụng chọn”.
- Cập nhật OTA từ GitHub Releases (loveuhp/VietHub): Cài đặt > Cập nhật có Kiểm tra cập nhật, tải kèm tiến độ, cài đè bằng trình cài đặt của Android; tự kiểm tra nền khi mở app (tắt được).
- Thêm quyền INTERNET và REQUEST_INSTALL_PACKAGES, chỉ dùng cho cập nhật OTA.

## Mới trong 1.1
- Bản đầu tiên: gom thông báo, lọc, tìm kiếm, ghim, trả lời nhanh, sao lưu / khôi phục.
