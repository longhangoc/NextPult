# NextPult v2: giao diện Material 3, icon và lịch sử, trả lời từ máy nhận

Bổ sung cho `2027-01-01-nextpult-design.md`. Worker không đổi. Hai máy phải ghép đôi lại.

## Cách tiếp cận
- Giao diện: Jetpack Compose + Material 3 (đã chọn) thay cho View của nền tảng hay Material Components XML: màu động và chế độ tối có sẵn, ít code hơn.
- Kênh trả lời: dùng lại `/send` theo chiều ngược (đã chọn) thay vì thêm endpoint hay lưu trữ trên Worker.

## Tin nhắn (đều mã hoá bằng khoá ghép đôi)
| type | chiều | nội dung |
|---|---|---|
| note | A→B | id, pkg, app, title, text, canReply |
| icon | A→B | pkg, ảnh WebP nhỏ; một lần cho mỗi app và mỗi lần ghép |
| hello | A→B | FCM token của A, để B gửi trả lời |
| reply | B→A | id thông báo, rid, câu trả lời, thời điểm |
| result | A→B | rid, thành công hay không |

Máy nhận bỏ qua `reply`, máy gửi chỉ nhận `reply`.

## Trả lời
- A cũng lấy `/config` và khởi tạo Firebase để nhận được tin.
- A điền câu trả lời vào action có `RemoteInput` của thông báo còn đang hiện.
- A bỏ qua `rid` đã xử lý và trả lời cũ hơn 10 phút.
- Trả lời trên thông báo không đòi mở khoá (chủ dự án chọn): ai cầm máy nhận cũng trả lời được.

## Lịch sử (chỉ trên B)
500 mục mới nhất trong bộ nhớ riêng của app, loại khỏi sao lưu, có nút xoá.

## Giao diện
Material 3, màu động, chế độ tối. Icon app tự vẽ, có lớp monochrome.

## Rủi ro
HyperOS có thể không đánh thức A để nhận trả lời.
