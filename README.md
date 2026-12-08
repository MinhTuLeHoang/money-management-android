# money-management-android

Ứng dụng Android siêu nhẹ (mục tiêu **1.5–3 MB**, `arm64-v8a`) giúp đọc thông báo biến động số dư (MSB, ZaloPay, MoMo), ghi nhận tọa độ GPS, đồng bộ offline-first lên Backend và mở Web Dashboard qua WebView có xác thực sinh trắc học.

## Build APK bằng GitHub Actions (chỉ chạy khi gắn tag `v*`)

Workflow nằm tại [`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml):
- **Tự động build & tạo GitHub Release** khi đẩy tag dạng `v*` (VD: `v0.1.0`):
  ```bash
  git tag v0.1.0
  git push origin v0.1.0
  ```
- Có thể chạy thủ công trong tab **Actions -> Build Android APK -> Run workflow** khi cần.
- Nếu chưa cấu hình Keystore Secrets, workflow tự build bản `debug` để bạn cài test nhanh qua cáp USB (`adb install -r <file>.apk`).

## Secrets cần thêm trên GitHub (khi build bản Release có ký)

Vào **Settings -> Secrets and variables -> Actions** của repo và thêm:
- `KEYSTORE_BASE64`: nội dung file `.keystore` đã mã hóa base64
- `KEYSTORE_PASSWORD`: mật khẩu keystore
- `KEY_ALIAS`: alias key
- `KEY_PASSWORD`: mật khẩu key
