# W11-C · Kiểm thử đánh giá và bản nháp phần kiểm thử

Tài liệu gồm hai phần. Phần đầu là các ca kiểm thử đánh giá của W11-C. Phần sau là bản nháp chương kiểm thử để đưa vào báo cáo đồ án.

## 1. Ca kiểm thử đánh giá

Lớp `ReviewRulesFlowIntegrationTests` tạo giao dịch bằng chính API mà app Android gọi: đề nghị mua, chấp nhận, người bán xác nhận đã giao, người mua xác nhận đã nhận. Sau đó lớp này mới gọi API đánh giá, nên module giao dịch và module uy tín được kiểm thử cùng nhau.

| Nhóm | Ca kiểm thử | Kết quả mong đợi |
|---|---|---|
| Tự đánh giá | `noTradeWithOneself` — người bán gửi đề nghị mua tin của chính mình | `422 SELF_ACTION_NOT_ALLOWED`. Không có giao dịch nên không có gì để đánh giá. |
| Tự đánh giá | `revieweeIsThePartner` — hai bên cùng đánh giá | Người được đánh giá luôn là bên còn lại. Request không có trường chọn người nhận. |
| Tự đánh giá | `databaseRefusesSelfReview` — ghi thẳng một dòng có người đánh giá trùng người nhận | Ràng buộc `reviews_not_self_chk` của PostgreSQL từ chối. |
| Đánh giá lặp | `oneReviewPerSide` — mỗi bên gửi hai lần | Lần hai trả `409 REVIEW_EXISTS` kèm `reviewId` của lần đầu. Khi cả hai bên đã đánh giá, cả hai bài chuyển sang `PUBLISHED`. |
| Đánh giá lặp | `retryAfterLostResponse` — gửi lại với cùng `Idempotency-Key` khi mất phản hồi | Trả lại đúng bài đánh giá cũ. Chỉ có một dòng. |
| Đánh giá lặp | `noEditAfterPublishing` — sửa bài đã công khai | `409 INVALID_REVIEW_STATE`. |
| Sai trạng thái | `onlyAfterBothConfirm` — đánh giá ở `OFFERED`, `ACCEPTED` và sau khi mới một bên xác nhận | Cả ba lần đều trả `409 TX_STATE_CONFLICT`. Giao dịch chỉ `COMPLETED` khi người mua xác nhận đã nhận. Sau đó hai bên đánh giá được. |
| Sai trạng thái | `endedWithoutATrade` — giao dịch `CANCELLED` hoặc `REJECTED` | `409 TX_STATE_CONFLICT` cho cả người mua và người bán. |
| Sai trạng thái | `outsider` — người ngoài giao dịch | `404 TRANSACTION_NOT_FOUND`. Màn hình đánh giá cũng trả 404. |

Các ca theo quy tắc nghiệp vụ đã có sẵn trong `ReviewServiceIntegrationTests` và `ReviewApiIntegrationTests`: hạn 14 ngày (`REVIEW_WINDOW_CLOSED`), hai request gửi đồng thời, nhãn không hợp với số sao, hệ số c khi giao dịch tự xác nhận hoặc cùng một cặp người dùng trong 30 ngày, và việc ẩn nhãn tiêu cực khỏi API công khai.

### Chạy trên Windows

Chỉ cần Docker Desktop đang chạy. Từ thư mục backend:

```powershell
docker run --rm -v "${PWD}:/workspace" -v //var/run/docker.sock:/var/run/docker.sock -v se114-gradle-cache:/root/.gradle -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -w /workspace eclipse-temurin:25-jdk ./gradlew --no-daemon test --tests '*ReviewRulesFlowIntegrationTests' --tests '*Review*Tests'
```

### Trạng thái phía Android

Ngày 22/12/2026, repo Android [antss50/SE114-android](https://github.com/antss50/SE114-android) (nhánh `dev`) chưa có màn hình xác nhận giao nhận và đánh giá (W11-B). Khi Ân làm màn A26, app cần:

- Gọi `GET /transactions/{id}/review` để biết đã đánh giá hay chưa, rồi ẩn nút **Đánh giá** khi nhận `REVIEW_EXISTS`, khi giao dịch chưa `COMPLETED` hoặc khi đã quá 14 ngày.
- Tạo `Idempotency-Key` một lần cho mỗi lần bấm **Gửi**, và dùng lại key đó khi gửi lại vì mất mạng.
- Khi nhận `409 INVALID_REVIEW_STATE` lúc sửa bài, tải lại bài vì bài đã được công khai.

## 2. Bản nháp chương kiểm thử cho báo cáo

### 2.1 Phạm vi và cách kiểm thử

- **Kiểm thử đơn vị (domain).** Kiểm tra máy trạng thái giao dịch, lịch hẹn, cách tính điểm uy tín và các giá trị như số sao và nhãn. Phần này không cần cơ sở dữ liệu.
- **Kiểm thử tích hợp.** Dùng Spring Boot thật với PostgreSQL/PostGIS, Redis, MinIO và RabbitMQ chạy bằng Testcontainers. Request đi qua bộ lọc bảo mật, `Idempotency-Key`, validation và trả lỗi theo RFC 9457.
- **Kiểm thử API bằng Postman/Newman.** Bộ request của Hòa chạy luồng đề nghị mua, chấp nhận, hẹn gặp, hủy và hoàn tất trên Docker. Lượt chạy ngày 06/12 đạt 23 request với 38 kiểm tra.
- **CI.** GitHub Actions chạy kiểm tra định dạng (Spring JavaFormat), build và toàn bộ test cho mỗi lần push và pull request vào `main`.

### 2.2 Ca kiểm thử theo tuần

| Tuần | Nội dung | Lớp/tài liệu | Kết quả |
|---|---|---|---|
| W03-C | Migration, seed demo nạp hai lần không trùng | `ListingDemoIntegrationTests`, `db/demo/seed_demo.sql` | Đạt |
| W06-C | Tìm trong bán kính 1 km, hai tin sát ranh, không lộ tọa độ | `ListingDemoIntegrationTests` | Đạt |
| W07-C | Hai phiên cùng chấp nhận đề nghị trên một tin, chỉ một giao dịch giữ hàng | `TransactionReservationIntegrationTests` | Đạt |
| W08-A/C | Đổi lịch, xác nhận lại, quyền riêng tư điểm hẹn | [w08-appointments.md](w08-appointments.md) | Đạt |
| W09-A/C, W10-A | Nonce dùng một lần, lưu bản đo mới nhất, xóa sau 90 ngày, xác nhận hai bên ở gần | `TransactionApiIntegrationTests` (nhóm *GPS check-in*) | Đạt |
| W10-C | Check-in lặp, sai giờ, sai chỗ, mất mạng, không phạt vì thiếu GPS | [w10-check-in.md](w10-check-in.md) | Đạt |
| W11-C | Tự đánh giá, đánh giá lặp, sai trạng thái | Mục 1 ở trên | Đạt |
| W12-C | Luồng hai tài khoản: đăng tin → tìm gần → đề nghị → hẹn → check-in → hoàn tất → đánh giá → cập nhật uy tín, không mock module nào | `DemoFlowEndToEndTests`, [hướng dẫn demo](../demo/demo-guide.md) | Đạt (backend). Phần Android chờ W07-B–W12-B |

### 2.3 Lỗi phát hiện trong quá trình kiểm thử

| Lỗi | Phát hiện bởi | Cách sửa |
|---|---|---|
| Cursor phân trang chỉ giữ mili giây trong khi PostgreSQL lưu micro giây, nên trang sau có thể bỏ sót thông báo | Lượt CI đầu của nhánh đồng bộ backend (24/11) | Dùng `CursorInstant` lưu đủ micro giây. Bản mới vẫn đọc được cursor `v2:` và cursor mili giây cũ. |
| Không đổi lịch được sau khi lịch đã `CONFIRMED`, làm PR #12 của backend báo lỗi | Test W08 (13/12) | Cho phép đổi lịch đã xác nhận. Lịch cũ chuyển `SUPERSEDED`. |
| Test giữ hàng dùng schema giao dịch cũ sau khi lên V17 | Bộ test đầy đủ khi gộp W09 (14/12) | Cập nhật test theo schema V17. |
| File test lệch chuẩn Spring JavaFormat | CI bước `checkFormatTest` (25/11) | Chạy formatter trước khi push. |

### 2.4 Giới hạn

- Kiểm thử tự động không thay được thử nghiệm GPS trên hai điện thoại thật. Sai số GPS trong nhà có thể vượt 100 m. Kịch bản thủ công nằm trong [w10-check-in.md](w10-check-in.md).
- Thông báo đẩy và giao diện Android chưa được kiểm thử tự động ở phía backend.
- Luồng E2E đầy đủ từ đăng tin tới cập nhật uy tín thuộc W12-C. Luồng này cần các màn hình giao dịch trên Android.
