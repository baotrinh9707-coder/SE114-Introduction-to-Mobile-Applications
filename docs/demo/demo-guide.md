# Hướng dẫn chạy demo Nearby (bản nháp W12-C)

Hướng dẫn này dựng backend trên một máy Windows chỉ có Docker Desktop, rồi chạy kịch bản demo hai tài khoản. Bản đóng gói cuối, có APK và bản sao lưu dữ liệu, thuộc W13-C1.

Kịch bản demo cũng là kịch bản của test tự động `DemoFlowEndToEndTests`. Test này chạy trên CI ở mỗi lần push. Nếu CI xanh thì luồng chính của backend vẫn chạy đúng.

## 1. Chuẩn bị

| Cần có | Ghi chú |
|---|---|
| Docker Desktop đang chạy | Không cần cài JDK. Backend được build bên trong Docker. |
| Mã nguồn backend | `git clone https://github.com/baotrinh9707-coder/SE114-Introduction-to-Mobile-Applications` |
| Android Studio và một máy ảo (hoặc điện thoại thật) | App Android ở repo [antss50/SE114-android](https://github.com/antss50/SE114-android), nhánh `dev`. |
| Postman (tùy chọn) | Thử API khi app chưa có màn hình tương ứng. |

## 2. Bật backend

Chạy trong PowerShell, tại thư mục backend:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose -f compose.yaml -f compose.demo.yaml up -d --build
```

Lần đầu mất vài phút để tải image và build. Kiểm tra backend đã sẵn sàng:

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

Kết quả cần có `status : UP`. Swagger UI nằm ở http://localhost:8080/swagger-ui.html.

- `compose.demo.yaml` chạy backend trong container, cạnh PostgreSQL/PostGIS, Redis, RabbitMQ và MinIO.
- Ảnh trả về cho app dùng địa chỉ `http://10.0.2.2:9000`, là địa chỉ máy ảo Android dùng để gọi về máy tính. Khi demo bằng điện thoại thật qua USB, đặt `DEMO_MINIO_PUBLIC_ENDPOINT=http://localhost:9000` trong `.env` và chạy `adb reverse tcp:8080 tcp:8080` và `adb reverse tcp:9000 tcp:9000`.
- Tắt backend: `docker compose -f compose.yaml -f compose.demo.yaml down`. Thêm `-v` sẽ **xóa toàn bộ dữ liệu**.

## 3. Chuẩn bị hai tài khoản

1. Trên app, đăng ký hai tài khoản bằng hai số điện thoại khác nhau: **Người bán** và **Người mua**.
2. Demo không gửi SMS thật (`SMS_PROVIDER=log`). Lấy mã OTP trong log backend:

   ```powershell
   docker compose -f compose.yaml -f compose.demo.yaml logs backend | Select-String "sms disabled"
   ```

3. Đồng ý chia sẻ vị trí, rồi **xác minh khu vực** cho từng tài khoản. Trên máy ảo, mở **Extended controls → Location**, đặt tọa độ UIT `10.8700, 106.8031` rồi bấm **Set location**. Hai tài khoản nên ở cách nhau dưới 1 km.

Có thể nạp thêm 20 tin mẫu cho màn tin gần. Xem mục *Load sample listings* trong [setup-local.md](../setup-local.md).

## 4. Kịch bản demo (khoảng 7 phút)

| Bước | Ai làm | Thao tác | Cần thấy | API |
|---|---|---|---|---|
| 1 | Người bán | Đăng tin "Xe đạp mini Nhật", 900.000 đ, một ảnh | Tin `ACTIVE`, có ghim riêng chỉ người bán thấy | `POST /listings` |
| 2 | Người mua | Mở **Tin gần**, bấm vào tin | Tin xuất hiện kèm khoảng cách làm tròn. Không lộ ghim riêng. | `GET /feed`, `GET /listings/{id}` |
| 3 | Người mua | Đề nghị mua 850.000 đ | Giao dịch `OFFERED`. Người bán nhận thông báo. | `POST /transactions` |
| 4 | Người bán | Chấp nhận | Giao dịch `ACCEPTED`, tin chuyển `RESERVED` | `POST /transactions/{id}/accept` |
| 5 | Người mua → Người bán | Đề xuất hẹn ở cổng trường sau 10 phút, người bán xác nhận | Hai máy cùng thấy địa điểm và giờ hẹn `CONFIRMED` | `POST /transactions/{id}/appointments`, `POST /appointments/{id}/confirm` |
| 6 | Cả hai | Bấm **Tôi đã đến** tại điểm hẹn | Trạng thái `BOTH_NEAR_MEETING` | `POST /appointments/{id}/check-ins/nonce`, `.../check-ins`, `GET .../check-ins/status` |
| 7 | Người bán → Người mua | Xác nhận đã giao, rồi xác nhận đã nhận | Giao dịch `COMPLETED`, tin `SOLD` | `.../confirm-handover`, `.../confirm-receipt` |
| 8 | Cả hai | Đánh giá 5 sao | Khi đủ hai bài, cả hai chuyển `PUBLISHED` | `POST /transactions/{id}/reviews` |
| 9 | Cả hai | Mở hồ sơ uy tín | Số giao dịch hoàn tất và số đánh giá tăng lên 1 | `GET /users/me/reputation` |

Ngày 22/12/2026, app Android đã làm được bước 1–2 (W04-B, W05-B). Bước 3–9 cần các màn W07-B đến W12-B. Khi chưa có màn hình, thực hiện các bước đó trong Swagger UI hoặc Postman ([nearby-transaction](../postman/nearby-transaction.postman_collection.json), [nearby-reputation](../postman/nearby-reputation.postman_collection.json)) với token của từng tài khoản. Mỗi request POST cần header `Idempotency-Key` là một UUID mới.

Lưu ảnh màn hình hai máy ở các bước 2, 4, 6, 7 và 9 để đưa vào báo cáo và slide.

## 5. Kiểm tra trước buổi demo

Chạy test E2E và các bộ test liên quan. Lệnh này chỉ cần Docker:

```powershell
docker run --rm -v "${PWD}:/workspace" -v //var/run/docker.sock:/var/run/docker.sock -v se114-gradle-cache:/root/.gradle -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -w /workspace eclipse-temurin:25-jdk ./gradlew --no-daemon test --tests '*DemoFlowEndToEndTests' --tests '*CheckInEdgeCaseIntegrationTests' --tests '*ReviewRulesFlowIntegrationTests'
```

Báo cáo nằm ở `build/reports/tests/test/index.html`. Bản nháp chương kiểm thử nằm trong [w11-reviews.md](../qa/w11-reviews.md), mục 2.

## 6. Sự cố thường gặp

| Hiện tượng | Cách xử lý |
|---|---|
| `docker compose` báo lỗi `!reset` hoặc `!override` | Cập nhật Docker Desktop (cần Compose 2.24 trở lên). |
| App không tải được ảnh | Kiểm tra `DEMO_MINIO_PUBLIC_ENDPOINT` khớp đúng địa chỉ mà máy ảo hay điện thoại đang gọi, rồi chạy lại lệnh `up -d`. |
| Check-in báo `CHECK_IN_WINDOW_CLOSED` | Chỉ check-in được từ 30 phút trước tới 30 phút sau giờ hẹn. |
| Check-in báo `OUTSIDE_RANGE` | Đặt vị trí của hai máy cách ghim điểm hẹn dưới 100 m. |
| Không đánh giá được (`TX_STATE_CONFLICT`) | Cả hai bên phải xác nhận giao và nhận hàng trước. |
