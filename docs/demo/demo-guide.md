# Hướng dẫn chạy demo Nearby (W12-C, W13-C1)

Hướng dẫn này dựng backend trên một máy Windows chỉ có Docker Desktop, nạp dữ liệu cố định cho hai tài khoản, cài APK lên máy ảo, rồi chạy kịch bản demo hai tài khoản. Nếu dữ liệu hỏng trong lúc tập, có thể khôi phục về bản sao lưu trong một lệnh.

Kịch bản demo cũng là kịch bản của test tự động `DemoFlowEndToEndTests`. Test này chạy trên CI ở mỗi lần push. Lệnh `flow` ở mục 5 chạy lại đúng kịch bản đó trên chính bản backend sẽ dùng khi trình bày.

## 1. Bộ demo gồm những gì

| Thành phần | Ở đâu |
|---|---|
| Cách dựng backend và DB | `compose.yaml` + `compose.demo.yaml` (dự án Docker `nearby-demo`, dữ liệu tách khỏi môi trường dev) |
| Dữ liệu hai tài khoản | `python scripts/demo/nearby_demo.py seed`: tạo qua đúng API mà app gọi |
| Bản sao lưu | `demo/backup/`: `nearby.dump` (PostgreSQL), `minio.tar` (ảnh), `manifest.json` |
| Khôi phục | `python scripts/demo/nearby_demo.py restore` |
| Kiểm tra luồng E2E | `python scripts/demo/nearby_demo.py flow` |
| APK | `nearby-demo-emulator.apk` (máy ảo) và `nearby-demo-usb.apk` (điện thoại thật cắm USB), tải ở [GitHub Release](https://github.com/baotrinh9707-coder/SE114-Introduction-to-Mobile-Applications/releases/tag/demo-w13-2026-12-23) (mục 4) |

## 2. Chuẩn bị

| Cần có | Ghi chú |
|---|---|
| Docker Desktop đang chạy | Compose 2.24 trở lên. Không cần cài JDK, backend được build bên trong Docker. |
| Python 3.10 trở lên | Script chỉ dùng thư viện chuẩn, không cần `pip install`. |
| Mã nguồn backend | `git clone https://github.com/baotrinh9707-coder/SE114-Introduction-to-Mobile-Applications` |
| Android Studio và máy ảo, hoặc điện thoại thật | Cài APK bằng `adb install`, hoặc kéo thả file APK vào cửa sổ máy ảo. |
| Postman (tùy chọn) | Thử API khi app chưa có màn hình tương ứng. |

## 3. Bật backend và nạp dữ liệu

Chạy trong PowerShell, tại thư mục backend:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
docker compose -f compose.yaml -f compose.demo.yaml up -d --build --wait
python scripts/demo/nearby_demo.py restore
```

- Lần đầu mất khoảng 5 phút để tải image và build backend. `--wait` chờ đến khi cả năm container báo `healthy`.
- `restore` nạp bản sao lưu trong `demo/backup/`: hai tài khoản đã xác minh khu vực ở UIT và 3 tin có ảnh. Chưa có giao dịch nào.
- Kiểm tra bằng tay: http://localhost:8080/actuator/health trả `UP`. Swagger UI nằm ở http://localhost:8080/swagger-ui.html.

### Tài khoản demo

| Vai trò | Số điện thoại | Mật khẩu | Khu vực đã xác minh | Tin sẵn có |
|---|---|---|---|---|
| Người bán | `0900000001` | `Demo2026a` | "Nhà", tại UIT (10.8700, 106.8031) | Nồi cơm điện 1,8 L (350.000 đ), Ghế xoay văn phòng (600.000 đ) |
| Người mua | `0900000002` | `Demo2026b` | "Nhà", cách UIT khoảng 220 m về phía bắc (10.8720, 106.8031) | Cây monstera chậu nhỏ (150.000 đ) |

Đây là tài khoản thử, chỉ có trong DB demo. Người bán mới được đăng 3 tin mỗi ngày nên còn đúng 1 lượt cho tin "Xe đạp mini Nhật" khi demo.

Khu vực xác minh có hạn 30 ngày. Bản sao lưu được tạo ngày 23/12/2026, nên khu vực còn hạn đến khoảng 21/01/2027. Sau ngày đó, tạo lại dữ liệu theo mục 6.

## 4. Cài APK

APK là bản debug của app Android ([antss50/SE114-android](https://github.com/antss50/SE114-android), nhánh `dev`, commit `d1d0829`).

Tải hai file APK ở bản phát hành [demo-w13-2026-12-23](https://github.com/baotrinh9707-coder/SE114-Introduction-to-Mobile-Applications/releases/tag/demo-w13-2026-12-23). Trang đó có kèm mã SHA-256 để kiểm tra file.

| File | Dùng cho | Backend mà app gọi |
|---|---|---|
| `nearby-demo-emulator.apk` | Máy ảo Android Studio | `http://10.0.2.2:8080/` (máy ảo gọi về máy tính) |
| `nearby-demo-usb.apk` | Điện thoại thật cắm USB | `http://localhost:8080/`, chuyển về máy tính bằng `adb reverse` |

Trên máy ảo:

```powershell
adb install -r nearby-demo-emulator.apk
adb emu geo fix 106.8031 10.8720
```

Lệnh thứ hai đặt vị trí máy ảo gần UIT (kinh độ trước, vĩ độ sau). Có thể đặt trong **Extended controls → Location**.

Trên điện thoại thật cắm USB, bật **Gỡ lỗi USB**, thêm dòng `DEMO_MINIO_PUBLIC_ENDPOINT=http://localhost:9000` vào `.env`, rồi chạy:

```powershell
docker compose -f compose.yaml -f compose.demo.yaml up -d --wait
adb reverse tcp:8080 tcp:8080
adb reverse tcp:9000 tcp:9000
adb install -r nearby-demo-usb.apk
```

Tự build lại APK (cần Android Studio). Trong thư mục repo Android:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:assembleDebug                                   # máy ảo
.\gradlew.bat :app:assembleDebug "-PAPI_BASE_URL=http://localhost:8080/"   # điện thoại qua USB
```

File nằm ở `app/build/outputs/apk/debug/app-debug.apk`.

Ngày 23/12/2026 đã thử `nearby-demo-emulator.apk` trên máy ảo API 37 với dữ liệu đã khôi phục. Đăng nhập người mua thành công, màn Khám phá hiện khu vực "Nhà" và 3 tin có ảnh:

![Màn Khám phá của người mua trên máy ảo](images/apk-feed-demo.png)

## 5. Kịch bản demo (khoảng 7 phút)

Trước buổi demo, kiểm tra luồng chính trên bản backend sẽ dùng rồi đưa dữ liệu về trạng thái sạch:

```powershell
python scripts/demo/nearby_demo.py flow
python scripts/demo/nearby_demo.py restore
```

`flow` chạy 9 bước dưới đây qua API với hai tài khoản demo và dừng ngay ở bước đầu tiên bị lỗi. `restore` xóa giao dịch vừa tạo và trả số đếm uy tín về 0.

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

Ngày 23/12/2026, app Android (nhánh `dev`) đã làm được bước 1–2 (W04-B, W05-B). Bước 3–9 cần các màn W07-B đến W12-B. Khi chưa có màn hình, thực hiện các bước đó trong Swagger UI hoặc Postman ([nearby-transaction](../postman/nearby-transaction.postman_collection.json), [nearby-reputation](../postman/nearby-reputation.postman_collection.json)) với token của từng tài khoản. Mỗi request POST cần header `Idempotency-Key` là một UUID mới.

Lưu ảnh màn hình hai máy ở các bước 2, 4, 6, 7 và 9 để đưa vào báo cáo và slide.

## 6. Sao lưu và khôi phục

| Việc | Lệnh | Ghi chú |
|---|---|---|
| Khôi phục bản trong repo | `python scripts/demo/nearby_demo.py restore` | Dừng backend, nạp lại DB và ảnh, xóa Redis, tạo lại RabbitMQ, bật backend và thử đăng nhập hai tài khoản. Khoảng 1 phút. |
| Sao lưu trạng thái hiện tại | `python scripts/demo/nearby_demo.py backup --dir D:\nearby-backup` | Bỏ `--dir` sẽ ghi đè `demo/backup/` |
| Khôi phục từ thư mục khác | `python scripts/demo/nearby_demo.py restore --dir D:\nearby-backup` | |
| Tạo lại dữ liệu từ đầu | Xem bên dưới | Khi khu vực hết hạn hoặc đổi migration |

Tạo lại dữ liệu từ đầu. Lệnh `down -v` **xóa toàn bộ dữ liệu demo**:

```powershell
docker compose -f compose.yaml -f compose.demo.yaml down -v
docker compose -f compose.yaml -f compose.demo.yaml up -d --build --wait
python scripts/demo/nearby_demo.py seed
python scripts/demo/nearby_demo.py backup
```

`seed` lấy mã OTP từ log backend (`SMS_PROVIDER=log`, không gửi SMS thật), đồng ý chia sẻ vị trí, xác minh khu vực rồi đăng 3 tin. Ảnh minh họa nằm ở `scripts/demo/photos/`. Nếu hai tài khoản đã có, `seed` dừng lại và không sửa gì.

`manifest.json` ghi commit backend và phiên bản Flyway lúc sao lưu. Chỉ khôi phục bản sao lưu vào backend cùng phiên bản Flyway hoặc mới hơn. Flyway tự chạy các migration mới khi backend khởi động.

Ngày 23/12/2026 đã chạy: `seed` → `backup` → `flow` (đạt 9/9) → `restore` → `flow` (đạt 9/9, uy tín tăng từ 0 lên 1) → `restore`. Ảnh của 3 tin tải được sau khi khôi phục.

## 7. Kiểm tra bằng test tự động

Chạy test E2E và các bộ test liên quan. Lệnh này chỉ cần Docker:

```powershell
docker run --rm -v "${PWD}:/workspace" -v //var/run/docker.sock:/var/run/docker.sock -v se114-gradle-cache:/root/.gradle -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -w /workspace eclipse-temurin:25-jdk ./gradlew --no-daemon test --tests '*DemoFlowEndToEndTests' --tests '*CheckInEdgeCaseIntegrationTests' --tests '*ReviewRulesFlowIntegrationTests'
```

Báo cáo nằm ở `build/reports/tests/test/index.html`. Bản nháp chương kiểm thử nằm trong [w11-reviews.md](../qa/w11-reviews.md), mục 2.

## 8. Sự cố thường gặp

| Hiện tượng | Cách xử lý |
|---|---|
| `docker compose` báo lỗi `!reset` hoặc `!override` | Cập nhật Docker Desktop (cần Compose 2.24 trở lên). |
| RabbitMQ thoát với lỗi `.erlang.cookie: eacces` | Lấy bản `compose.yaml` mới nhất, đã sửa quyền file cookie. |
| `restore` hoặc `flow` báo không gọi được backend | Chạy lại lệnh `up -d --wait` ở mục 3, rồi chờ `/actuator/health` trả `UP`. |
| `seed` báo tài khoản đã có | Dữ liệu đã nạp rồi. Dùng `restore` để về trạng thái sạch. |
| App không đăng nhập được | Máy ảo cần `nearby-demo-emulator.apk`. Điện thoại USB cần `nearby-demo-usb.apk` và hai lệnh `adb reverse`. |
| App không tải được ảnh | `DEMO_MINIO_PUBLIC_ENDPOINT` phải khớp với địa chỉ mà máy đang gọi: `http://10.0.2.2:9000` cho máy ảo, `http://localhost:9000` cho USB. Sửa xong, chạy lại lệnh `up -d`. |
| Không đăng thêm tin được (`LISTING_DAILY_LIMIT`) | Tài khoản mới chỉ được đăng 3 tin mỗi ngày. Chạy `restore` để trả lại lượt. |
| Check-in báo `CHECK_IN_WINDOW_CLOSED` | Chỉ check-in được từ 30 phút trước tới 30 phút sau giờ hẹn. |
| Check-in báo `OUTSIDE_RANGE` | Đặt vị trí của hai máy cách ghim điểm hẹn dưới 100 m. |
| Không đánh giá được (`TX_STATE_CONFLICT`) | Cả hai bên phải xác nhận giao và nhận hàng trước. |
| Tắt backend | `docker compose -f compose.yaml -f compose.demo.yaml down`. Dữ liệu vẫn được giữ. Thêm `-v` sẽ xóa hết dữ liệu. |
