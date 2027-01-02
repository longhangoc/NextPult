# NextPult

[English](README.md) · **Tiếng Việt**

Chuyển thông báo từ máy Android này (máy gửi) sang máy Android khác (máy nhận), kể cả khi ở xa nhau, và trả lời tin nhắn từ máy nhận.
Nội dung được mã hoá đầu cuối. Mỗi người dùng máy chủ của riêng mình: một dự án Firebase và một Cloudflare Worker, đều miễn phí.

Cả hai máy cần Android 8 trở lên và Google Play Services. App có tiếng Anh và tiếng Việt, theo ngôn ngữ máy;
từ Android 13 chọn được trong **Cài đặt → Cài đặt ứng dụng → Ngôn ngữ**.
Có nút sao chép mã OTP, đồng bộ đã đọc, đổ chuông khi có cuộc gọi, tìm trong lịch sử và báo khi máy gửi mất liên lạc.

## Cài đặt
Tải file APK ở [Releases](https://github.com/longhangoc/NextPult/releases/latest) cho cả hai máy.
Bản mới về sau cài ngay trong app: **Cài đặt** → **Cập nhật ứng dụng**.

Máy nhận có trình hướng dẫn từng bước cho phần dưới: **Cài đặt → Hướng dẫn tạo máy chủ**.

Các hình dưới đây là minh hoạ, trang thật có thể hơi khác. Số trong hình khớp với số trong lời.

## 1. Tạo dự án Firebase

### Tạo dự án
Mở https://console.firebase.google.com và tạo dự án mới.
1. Đặt tên tuỳ ý.
2. Tắt Google Analytics.
3. Bấm **Create project** (Tạo dự án).

<img src="android/app/src/main/res/drawable-nodpi/guide_project.webp" width="380" alt="Tạo dự án Firebase: 1 tên dự án, 2 tắt Google Analytics, 3 Create project">

### Thêm app Android
Trong **Project settings** (Cài đặt dự án), chọn **Add app** (Thêm ứng dụng), rồi biểu tượng Android.
1. Dán tên gói `io.github.longhangoc.nextpult`.
2. Bấm **Register app** (Đăng ký ứng dụng).
3. Tải `google-services.json`. Bỏ qua các bước còn lại.

<img src="android/app/src/main/res/drawable-nodpi/guide_app.webp" width="380" alt="Thêm app Android: 1 tên gói, 2 Register app, 3 tải google-services.json">

### Tạo khoá
1. Trong **Project settings**, mở **Service accounts** (Tài khoản dịch vụ).
2. Bấm **Generate new private key** (Tạo khoá riêng tư mới).
3. Bấm **Generate key** (Tạo khoá) để tải file khoá.

<img src="android/app/src/main/res/drawable-nodpi/guide_key.webp" width="380" alt="Tạo khoá: 1 Service accounts, 2 Generate new private key, 3 Generate key">

File khoá là bí mật: không gửi cho ai, dán xong thì xoá.

## 2. Triển khai Worker

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/longhangoc/NextPult/tree/main/worker)

Bấm nút trên và đăng nhập Cloudflare.
1. Chọn tài khoản GitHub, hoặc kết nối nếu chưa có.
2. Dán toàn bộ nội dung `google-services.json` vào `GOOGLE_SERVICES`.
3. Dán toàn bộ nội dung file khoá vào `SERVICE_ACCOUNT`.
4. Bấm **Create and deploy**, đợi vài phút.

<img src="android/app/src/main/res/drawable-nodpi/guide_deploy.webp" width="380" alt="Triển khai: 1 Git account, 2 GOOGLE_SERVICES, 3 SERVICE_ACCOUNT, 4 Create and deploy">

Địa chỉ máy chủ (đuôi `workers.dev`) nằm ở Cloudflare → Workers & Pages → Worker của bạn.

Nếu cần sửa sau này: Cloudflare → Workers & Pages → Worker của bạn → Settings → Variables and Secrets.

Kiểm tra: mở `https://<worker>/config` thấy `projectId`, `appId`, `apiKey`, `senderId`.

Ai biết địa chỉ Worker đều có thể dùng nó, nên đừng đăng công khai.

Worker giữ một bản đã mã hoá của mỗi tin, tối đa khoảng một ngày. Khi Google ngừng chuyển tin tới máy nhận (một số máy hay bị), app sẽ lấy tin từ đó.

**Đã triển khai trước bản 1.1.2?** Hộp thư này và việc ít đánh thức máy nhận cần mã Worker mới. Trong kho mã mà nút triển khai đã tạo cho bạn, thay `src/index.js` và `wrangler.jsonc` bằng bản trong [`worker/`](worker) rồi commit; giữ nguyên `name` của bạn trong `wrangler.jsonc`. Các khoá bí mật vẫn còn. Chưa cập nhật thì mọi thứ khác vẫn chạy.

## 3. Ghép hai máy
1. **Máy nhận:** cài app, chọn **Nhận thông báo**, quét mã trên `https://<worker>/` hoặc gõ địa chỉ.
2. **Máy gửi:** cài app, chọn **Gửi thông báo đi**, quét mã đang hiện trên máy nhận.
3. Trên máy gửi: cấp quyền đọc thông báo, cho phép chạy nền, chọn ứng dụng được chuyển, bấm **Gửi thử**.

Trang `https://<worker>/` trông như sau. Mở ở màn hình khác thì quét mã (1), mở ngay trên máy nhận thì bấm dòng chữ (2).

<img src="android/app/src/main/res/drawable-nodpi/guide_connect.webp" width="380" alt="Trang máy chủ: 1 mã QR, 2 dòng chữ mở NextPult">

Nếu không bật được quyền đọc thông báo (Android 13+): Thông tin ứng dụng → ⋮ → **Cho phép cài đặt bị hạn chế**.

## Xiaomi, Oppo, Vivo
Các máy này hay tắt app chạy nền. Trong Thông tin ứng dụng, bật **Tự khởi chạy**, đặt pin thành **Không giới hạn**,
rồi khoá app trong màn hình đa nhiệm. ROM nội địa còn phải bật **Dịch vụ cơ bản của Google**.

## Giới hạn
- Không chuyển ảnh trong thông báo.
- Cuộc gọi đổ chuông trên máy nhận nhưng không nghe được ở đó.
- Trả lời được khi app gốc có nút trả lời và thông báo còn trên máy gửi.
- Android 15 trở lên có thể che mã OTP đối với app bên thứ ba.
- Máy nhận đổi mã thì máy gửi phải quét lại.

## Phát triển
```
cd worker && npm ci && npm test
cd android && ./gradlew testDebugUnitTest assembleDebug
```

## Giấy phép
[MIT](LICENSE)
