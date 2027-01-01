# NextPult: thiết kế bản đầu

## Mục đích
Chuyển thông báo từ máy Android A (gửi) sang máy Android B (nhận), kể cả khi hai máy ở xa nhau.

## Phạm vi
Có:
- Một app Kotlin, khi mở lần đầu chọn vai trò "Gửi" hoặc "Nhận"
- Một Cloudflare Worker chuyển tiếp tới FCM
- Người dùng tự dựng máy chủ (Firebase và Worker) rồi nhập vào app; app không cấp sẵn máy chủ nào
- Ghép đôi bằng QR (một A với một B), mã hoá đầu cuối
- Chọn app nào được chuyển (mặc định: không app nào)

Chưa làm: hai chiều, xoá đồng bộ, trả lời từ xa, ảnh và icon, lịch sử thông báo, iOS.

Không được xảy ra: máy chủ đọc được nội dung; khoá service account nằm trong app.

## Cách tiếp cận
| Cách | Được | Mất |
|---|---|---|
| **FCM + Cloudflare Worker (đã chọn)** | Dùng ở xa, không cần thẻ, dễ tự triển khai | Cần Internet và Google Play Services |
| FCM + Firebase Cloud Functions | Chung hệ sinh thái | Bắt buộc gói Blaze và thẻ, khó tự triển khai |
| Wi-Fi nội bộ hoặc Bluetooth | Không cần máy chủ | Chỉ dùng ở gần, kết nối nền dễ rớt |

## Luồng dữ liệu
1. B quét QR trên trang của Worker (hoặc gõ địa chỉ), gọi `GET /config`, khởi tạo Firebase, lấy FCM token, sinh khoá AES-256-GCM, hiện QR gồm: địa chỉ Worker, token, khoá.
2. A quét QR và lưu lại.
3. A đọc thông báo bằng `NotificationListenerService`, lọc, mã hoá (nonce mới mỗi tin), gửi `POST /send {token, payload}`.
4. Worker ký JWT bằng service account, lấy access token (lưu tạm đến gần hết hạn), gọi FCM HTTP v1 với data message, priority high, TTL 24 giờ.
5. B giải mã và hiện thông báo gồm tên app, tiêu đề, nội dung.

## App
- Bên gửi bỏ qua: thông báo của chính NextPult, thông báo thường trực (ongoing), tóm tắt nhóm, nội dung y hệt lần gửi trước của cùng thông báo.
- Bản mã trước khi base64 tối đa 2500 byte (FCM giới hạn khoảng 4 KB); cắt phần nội dung, không cắt giữa ký tự.
- Mất mạng hoặc lỗi 5xx/429: WorkManager gửi lại, chỉ lưu dữ liệu đã mã hoá, bỏ sau 24 giờ.
- Bên nhận: cùng một thông báo nguồn thì cập nhật, không tạo cái mới.
- Khoá và token lưu trong bộ nhớ riêng của app, loại khỏi sao lưu.
- Màn hình chính hiện trạng thái: quyền còn thiếu, lần gửi/nhận gần nhất, lỗi gần nhất, nút gửi thử.
- Quyền: A cần quyền truy cập thông báo và bỏ tối ưu pin; B cần quyền hiện thông báo.
- Quét QR bằng Google code scanner (không cần quyền camera); tạo QR bằng ZXing.
- minSdk 26.

## Máy chủ
- Firebase được khởi tạo lúc chạy trong `Application.onCreate` từ cấu hình đã lưu, không dùng `google-services.json`.
- Người dùng chỉ đưa cho app một thứ là địa chỉ Worker (bắt buộc https). Project ID, App ID, API key, Sender ID lấy từ `GET /config`. APK và mã nguồn không chứa cấu hình nào.
- A nhận địa chỉ Worker từ QR của B và hiện địa chỉ đó để người dùng xác nhận.
- Đổi máy chủ: app khởi động lại và phải ghép đôi lại.

## Worker
- `POST /send`: kiểm tra kiểu và độ dài của `token`, `payload`.
- `GET /config`: trả bốn giá trị Firebase phía client. Không cần mật khẩu vì đây là các giá trị vốn nằm sẵn trong mọi APK dùng Firebase.
- `GET /`: trang hiện QR chứa địa chỉ Worker.
- Hai secret dán vào form Deploy: JSON service account và file `google-services.json`. Endpoint không bao giờ trả về nội dung service account.
- Giới hạn tần suất theo IP và theo token. Không ghi log nội dung hay token. Không có cơ sở dữ liệu.
- Token hết hiệu lực (FCM `UNREGISTERED`): trả 410, A dừng gửi và yêu cầu ghép đôi lại.
- Kèm nút "Deploy to Cloudflare" và hướng dẫn từng bước có ảnh (tạo dự án Firebase, triển khai Worker, nhập vào app). Đây là phần bắt buộc vì không có nó thì không dùng được app.

## Rủi ro, thử trước khi làm phần còn lại
1. Khởi tạo Firebase bằng cấu hình nhập tay: khi app đã bị tắt, B có còn nhận được tin không. Nếu không, phải đổi cách làm: người dùng tự build APK của mình.
2. Android 15 trở lên có thể che mã OTP đối với app bên thứ ba.
3. Xiaomi, Oppo, Vivo có thể tắt dịch vụ nền của A.

Giới hạn chấp nhận ở bản đầu: token của B đổi thì phải ghép đôi lại.

## Kiểm thử
- Unit test: mã hoá và giải mã, cắt nội dung, bộ lọc thông báo.
- Worker: test kiểm tra đầu vào, ánh xạ lỗi FCM với `fetch` giả, và `/config` không lộ service account.
- Máy thật: ghép đôi, gửi khi B tắt app, A mất mạng rồi có lại.

## Để người code quyết định
Giao diện, cấu trúc package, thư viện test, định dạng JSON của QR và payload.

## Chủ dự án cần cung cấp
Một dự án Firebase và tài khoản Cloudflare chỉ để thử trên máy thật.
