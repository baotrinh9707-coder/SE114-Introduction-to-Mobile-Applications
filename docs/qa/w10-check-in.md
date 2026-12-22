# W10-C · Kiểm thử check-in GPS

Tài liệu này ghi lại các ca kiểm thử check-in khi người dùng bấm lặp, gửi sai giờ, đứng sai chỗ hoặc mất mạng. Phần kiểm thử API đã tự động hóa. Phần demo hai máy chờ màn hình W09-B và W10-B trên Android.

Quy tắc đang áp dụng, theo [hợp đồng giao dịch](../api/transaction-api.md):

- Cửa sổ check-in mở 30 phút trước giờ hẹn và đóng 30 phút sau giờ hẹn.
- Mỗi lần check-in cần một nonce mới. Nonce hết hạn sau 2 phút và không sống lâu hơn cửa sổ.
- Vị trí GPS phải được đo trong vòng 1 phút. Đồng hồ điện thoại được chạy nhanh hơn máy chủ tối đa 5 giây. Độ chính xác không quá 100 m.
- Hai người được tính là đã gặp nhau khi cả hai cách ghim điểm hẹn và cách nhau không quá 100 m.
- Thiếu GPS không tự sinh lỗi vắng mặt. Lỗi vắng mặt chỉ do một bên báo, bên kia có 48 giờ để khiếu nại.

## Ca kiểm thử tự động

Lớp `CheckInEdgeCaseIntegrationTests` dùng PostgreSQL/PostGIS thật qua Testcontainers. Ghim điểm hẹn đặt tại (10.77, 106.7). 0,001° vĩ độ xấp xỉ 111 m.

| Nhóm | Ca kiểm thử | Kết quả mong đợi |
|---|---|---|
| Lặp | `doubleTapAtTheSameTime` — hai request cùng nonce gửi đồng thời | Một request trả 200, request kia trả `409 CHECK_IN_NONCE_INVALID`. Chỉ lưu một bản ghi. |
| Lặp | `olderFixAfterNewerFix` — bản đo cũ đến sau bản đo mới | `422 CHECK_IN_FIX_STALE`. Vị trí đã lưu giữ nguyên. |
| Lặp | `checkingInAgainReplacesTheFix` — check-in lại sau khi đi tới gần hơn | Mỗi người vẫn chỉ có một bản ghi. Trạng thái chuyển từ `OUTSIDE_RANGE` sang `BOTH_NEAR_MEETING`. |
| Sai giờ | `tooLate` — quá 30 phút sau giờ hẹn | Cả lấy nonce và gửi check-in đều trả `409 CHECK_IN_WINDOW_CLOSED`. |
| Sai giờ | `fixCapturedBeforeTheWindowOpened` — vị trí đo trước khi cửa sổ mở | `422 CHECK_IN_FIX_STALE`. Đo lại thì thành công. |
| Sai giờ | `phoneClockAhead` — đồng hồ điện thoại nhanh 60 giây | `422 CHECK_IN_FIX_STALE`. |
| Sai giờ | `nonceNeverOutlivesTheWindow` — lấy nonce khi cửa sổ còn 1 phút | `expiresAt` không vượt quá giờ đóng cửa sổ. |
| Sai chỗ | `bothAtTheWrongPlace` — hai người đứng cạnh nhau nhưng cách ghim 1 km | `OUTSIDE_RANGE` cho cả hai. |
| Sai chỗ | `onePersonAway` — một người ở ghim, một người cách 1 km | `OUTSIDE_RANGE`. Phản hồi chỉ có `appointmentId` và `status`, không lộ tọa độ hay khoảng cách. |
| Sai chỗ | `impreciseOrInvalidFix` — độ chính xác 150 m hoặc vĩ độ 95° | `400 VALIDATION_FAILED`. Không lưu gì. |
| Mất mạng | `receiptLost` — mất phản hồi, gửi lại cùng `Idempotency-Key` | Trả lại đúng biên nhận cũ. Không lưu thêm. |
| Mất mạng | `nonceResponseLost` — mất phản hồi nonce, xin nonce lần hai | Nonce đầu bị thay thế và trả `409`. Nonce mới dùng được. |
| Mất mạng | `fixHeldOffline` — vị trí giữ offline 90 giây rồi mới gửi | `422 CHECK_IN_FIX_STALE`. Lần bị từ chối không tiêu nonce, nên app đo lại và gửi cùng nonce trong 2 phút là thành công. Gửi nonce đó thêm lần nữa thì trả `409`. |
| Không phạt vì thiếu GPS | `noCheckInIsNotANoShow` — không ai check-in, đã qua cửa sổ và chạy các job nền | Lịch vẫn `CONFIRMED`, giao dịch vẫn `ACCEPTED`, không có bản ghi phạt. |
| Không phạt vì thiếu GPS | `completesWithoutBothCheckIns` — chỉ một người có GPS | Hai bên xác nhận giao nhận thì giao dịch vẫn `COMPLETED`. |
| Không phạt vì thiếu GPS | `reportIsNotAPenaltyByItself` — một bên báo vắng mặt | Lịch ở `NO_SHOW_REPORTED`. Chưa có phạt trong thời hạn khiếu nại. |

Các ca nền tảng của W09/W10-A vẫn nằm trong `TransactionApiIntegrationTests` (nhóm *GPS check-in and meeting proximity*).

## Chạy bộ kiểm thử trên Windows

Máy không cần cài JDK. Chỉ cần Docker Desktop đang chạy. Từ thư mục backend, chạy trong PowerShell:

```powershell
docker run --rm -v "${PWD}:/workspace" -v //var/run/docker.sock:/var/run/docker.sock -v se114-gradle-cache:/root/.gradle -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -w /workspace eclipse-temurin:25-jdk ./gradlew --no-daemon test --tests '*CheckInEdgeCaseIntegrationTests' --tests '*TransactionApiIntegrationTests'
```

Nếu đã có JDK 25, dùng `.\gradlew.bat test --tests '*CheckInEdgeCaseIntegrationTests'`. Kết quả nằm trong `build/reports/tests/test/index.html`.

## Kịch bản demo hai máy (chờ W09-B, W10-B)

Ngày 22/12/2026, nhánh `dev` của repo Android [antss50/SE114-android](https://github.com/antss50/SE114-android) đã có đăng nhập, hồ sơ, xác minh khu vực (A27–A28) và đăng/tìm tin. App chưa có màn hình giao dịch, hẹn gặp, check-in hay đánh giá, nên chưa chạy được kịch bản dưới đây. Khi làm W09-B/W10-B, app gọi `POST /appointments/{id}/check-ins/nonce`, rồi `POST /appointments/{id}/check-ins`, sau đó đọc `GET /appointments/{id}/check-ins/status`. App có thể dùng lại `LocationTracker` và `IdempotencyKeyGenerator` sẵn có.

Dùng hai điện thoại thật đã cấp quyền vị trí, một tài khoản người mua và một tài khoản người bán, cùng một lịch hẹn `CONFIRMED` có ghim. Lưu ảnh màn hình hai máy ở mỗi bước để đưa vào báo cáo kiểm thử.

| Bước | Thao tác | Kết quả cần thấy |
|---|---|---|
| 1 | Hơn 30 phút trước giờ hẹn, bấm **Tôi đã đến**. | App báo chưa tới giờ check-in (`CHECK_IN_WINDOW_CLOSED`) và hiện giờ mở cửa sổ. |
| 2 | Trong cửa sổ, máy A đứng tại điểm hẹn và bấm **Tôi đã đến**. | Máy A hiện **Đã check-in, chờ người kia**. Máy B vẫn ở trạng thái chờ. |
| 3 | Máy B đứng cách điểm hẹn khoảng 300 m và check-in. | Cả hai máy hiện **Chưa ở gần điểm hẹn** (`OUTSIDE_RANGE`). |
| 4 | Máy B đi tới điểm hẹn và check-in lại. | Cả hai máy hiện **Đã gặp nhau** (`BOTH_NEAR_MEETING`). |
| 5 | Bật chế độ máy bay trên máy A, bấm **Tôi đã đến**, đợi khoảng 10 giây rồi tắt chế độ máy bay. | App tự gửi lại với cùng `Idempotency-Key`. Nếu nhận `CHECK_IN_FIX_STALE`, app đo lại vị trí và gửi lại (nonce còn hạn thì dùng lại, hết hạn thì xin nonce mới). Không hiện lỗi khó hiểu cho người dùng. |
| 6 | Bấm **Tôi đã đến** hai lần thật nhanh. | Chỉ một lần được ghi nhận. App bỏ qua lỗi `CHECK_IN_NONCE_INVALID` của lần bấm thừa. |

## Giới hạn của GPS cần ghi trong báo cáo

- Trong nhà hoặc giữa các tòa cao, sai số GPS có thể vượt 100 m. Khi đó API từ chối bản đo và người dùng cần ra chỗ thoáng.
- Hai người đứng cạnh nhau vẫn có thể bị tính `OUTSIDE_RANGE` nếu sai số của hai máy lệch nhau. Vì vậy trạng thái check-in chỉ dùng để tham khảo. Giao dịch vẫn hoàn tất bằng xác nhận giao và nhận hàng.
- Máy chủ chỉ giữ bản đo mới nhất của mỗi người và xóa sau 90 ngày (W09-C). Phản hồi API không trả tọa độ hay khoảng cách.
