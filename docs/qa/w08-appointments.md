# W08 · Hẹn gặp và đổi lịch

Áp dụng cho màn hình A19 và A22 khi backend có thay đổi C-15 trong [PR #12](https://github.com/TrinhHoa-23520508/hyperlocal-marketplace-backend/pull/12). Dùng một giao dịch `ACCEPTED` và hai tài khoản thử nghiệm. Đường dẫn bên dưới có tiền tố `/api/v1`.

## Kịch bản hai máy cho Ân

| Bước | Thao tác | Kết quả cần thấy |
|---|---|---|
| 1 | Máy người mua gửi `POST /transactions/{id}/appointments` với giờ hẹn ngày mai lúc 17 giờ tại cổng trường. | API trả 201 và mã lịch A ở trạng thái `PROPOSED`. Máy người bán nhận thông báo đề xuất lịch. |
| 2 | Người bán chọn **Đồng ý** qua `POST /appointments/{A}/confirm`. | Hai máy tải lại giao dịch và thấy A là `CONFIRMED`. |
| 3 | Người bán chọn **Đổi lịch** sang 19 giờ ở thư viện qua `POST /appointments/{A}/reschedule`. | API trả 201 kèm mã mới B. A chuyển thành `SUPERSEDED`. Người mua nhận thông báo và được chọn xác nhận B. |
| 4 | Người mua xác nhận B. Cả hai mở lại màn hình chi tiết. | Cả hai cùng thấy **Thư viện · 19 giờ**, trạng thái `CONFIRMED`. A chỉ còn trong lịch sử. |
| 5 | Mở tin công khai bằng chế độ khách. | Khách chỉ thấy vị trí công khai đã làm tròn theo ô lưới. Ứng dụng không hiển thị ghim riêng hoặc chi tiết cuộc hẹn. |

Lưu ảnh màn hình hai máy ở bước 3 và 4, kèm trạng thái thông báo khi ứng dụng ở nền. Kiểm thử API tự động không xác nhận được việc điện thoại hiển thị thông báo.

## Dữ liệu gửi và nhận

Mẫu cho bước 3 dùng giờ Việt Nam (UTC+7). Thay `YYYY-MM-DD` bằng ngày mai trước khi gửi. Tạo một UUID cho header `Idempotency-Key` của mỗi thao tác POST. Khi gửi lại cùng một thao tác vì mất mạng, dùng lại UUID đó.

```json
{
  "meetAt": "YYYY-MM-DDT12:00:00Z",
  "placeName": "Thư viện",
  "point": { "latitude": 10.78, "longitude": 106.7 }
}
```

- Khi gửi, dùng `point`. Khi đọc, dùng `place`. Cả hai trường đều có thể vắng mặt. Lúc đó chỉ hiện tên địa điểm.
- Khi nhận `APPOINTMENT_PROPOSED` hoặc `APPOINTMENT_CONFIRMED`, gọi `GET /transactions/{id}`. Trong `appointments`, chọn lịch có trạng thái `PROPOSED` hoặc `CONFIRMED`. Nếu không có, ẩn nút xác nhận.
- Chỉ hiện **Đồng ý** khi lịch đang là `PROPOSED` và `proposedBy` khác ID người đang dùng. Nếu gặp `409 INVALID_APPOINTMENT_STATE`, tải lại giao dịch để lấy lịch hiện tại. Giờ đã qua trả `400 VALIDATION_FAILED`.

## Chạy bộ kiểm thử W08 trên Windows

Từ thư mục backend, với JDK 25 và Docker đang chạy, dùng PowerShell.

```powershell
.\gradlew.bat test --tests '*AppointmentTests' --tests '*TradeJobsIntegrationTests' --tests '*TransactionApiIntegrationTests' --tests '*ListingApiIntegrationTests' --tests '*DiscoveryIntegrationTests' --tests '*ListingPublishingIntegrationTests'
```

Xem `build/reports/tests/test/index.html`. Đối chiếu [hợp đồng giao dịch](../api/transaction-api.md) và [OpenAPI](../api/openapi.yml).

| Mã | Ca kiểm thử tự động | Điều kiện đạt |
|---|---|---|
| W08-A | `proposeRescheduleConfirm`, `proposeAndConfirm` | Cả hai cách đổi lịch giữ lịch sử, người còn lại xác nhận lịch mới, hai bên đọc cùng giờ và tọa độ. |
| W08-A | `timeRules`, `rescheduleRules` | Từ chối giờ quá khứ và thao tác đổi lịch đã hủy. |
| W08-C | `meetingIsPrivate` | Người ngoài nhận 404 khi đọc giao dịch hoặc đổi lịch. Lịch gốc giữ nguyên. |
| W08-C | `onlyTheOwnerSeesThePin`, `cardsCarryNoLocation` | Khách không nhận ghim riêng. Thẻ kết quả tìm kiếm và bảng tin không chứa tọa độ. |
