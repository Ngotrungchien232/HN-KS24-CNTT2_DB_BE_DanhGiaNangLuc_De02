# Bài làm CinemaBox – Database + Backend

Họ tên: Ngô Trung Chiến
Mã sinh viên: HN-K24-040
Lớp: CNTT2

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [ ] I1  - [ ] I2  - [ ] I3  - [ ] Endpoint GET /api/bookings/{id}
- [ ] F1  - [ ] F2  - [x] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có): Ở Pha 1 đã viết xong truy vấn F3, dựng khung F1, F2, I1–I3 và DTO/Service ban đầu của khách hàng; sang Pha 2 đã rà soát sửa lỗi cú pháp/ràng buộc và hoàn thiện toàn bộ các mục còn lại.

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Mình sử dụng **khoá bi quan ở tầng cơ sở dữ liệu (`@Lock(LockModeType.PESSIMISTIC_WRITE)` – sinh câu lệnh `SELECT ... FOR UPDATE`)** khi đọc bản ghi `Showtime` trong phương thức `@Transactional` của `BookingService`, kết hợp thêm ràng buộc `CHECK (available_seats >= 0)` trực tiếp trên bảng `showtimes` trong `schema.sql`. Cách này buộc các request đặt cùng một suất chiếu phải xếp hàng tuần tự theo khoá dòng (trong khi các suất chiếu khác nhau khoá các dòng khác nhau nên vẫn chạy song song), đồng thời tránh được lỗi "từ chối nhầm" (`409 NOT_ENOUGH_SEATS`) khi có một request thanh toán lỗi chạy song song với request hợp lệ (vì giao dịch lỗi sẽ rollback ngay trước khi nhả khoá cho luồng kế tiếp đọc số ghế thực). Giải pháp tương thích tốt với thời gian gọi `FakePaymentGateway` (~80ms) và cấu hình `LOCK_TIMEOUT=10000` của H2. Mình đã kiểm chứng bằng các bài test đa luồng dùng `ExecutorService` + `CountDownLatch` (`datVeDongThoiCungMotSuat_khongBanVuotSoGhe`, `datVeDongThoiHaiSuatChieu_khongSuatNaoBanVuotGhe`, `datVeDongThoiLanThanhToanLoi_khongTuChoiNhamVaDuLieuDung`) và chạy `./gradlew test` xanh 100%.

### Cách bạn hoàn tác khi thanh toán lỗi

Toàn bộ các bước kiểm tra ghế trống, trừ `available_seats` (`showtimeRepository.saveAndFlush`), gọi `paymentGateway.charge(customerId, totalAmount)` và lưu `Booking` (`CONFIRMED`) đều nằm chung trong một phương thức `BookingService.create` có đánh dấu `@Transactional`. Khi cổng thanh toán từ chối giao dịch (ví dụ tổng tiền `> 1.000.000` đồng) và ném `PaymentFailedException` (kế thừa `RuntimeException`), Spring Transaction Manager tự động **rollback toàn bộ transaction**, hoàn tác câu lệnh cập nhật trừ ghế trên bảng `showtimes`, không lưu bản ghi `Booking` nào và giải phóng khoá dòng. Sau đó `GlobalExceptionHandler` bắt `PaymentFailedException` để trả về đúng mã HTTP `402` với mã lỗi `"PAYMENT_FAILED"` theo cấu trúc `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

1. Lớp **`BookingSafetyAndConcurrencyTest`** (`vn.rikkei.cinemabox`):
   - `datVeHopLe_khachStandardVaGoldGiam15PhanTram`: Kiểm tra đặt vé thành công trả `201`, sinh `paymentRef`, trừ đúng `available_seats`, tính nguyên giá cho khách `STANDARD` và giảm đúng 15% (làm tròn xuống đồng) cho khách `GOLD`.
   - `thanhToanBiTuChoi_tra402VaHoanTacSoGhe`: Kiểm tra khi tổng tiền vượt `1.000.000` đồng thì API trả `402 PAYMENT_FAILED`, số ghế trống của suất chiếu được hoàn tác giữ nguyên như ban đầu và không phát sinh vé `CONFIRMED`.
   - `khongDuGhe_tra409NotEnoughSeatsVaKhongDoiDuLieu`: Kiểm tra đặt vượt số ghế còn trống trả `409 NOT_ENOUGH_SEATS` không làm đổi dữ liệu, và đặt vừa khít số ghế còn lại vẫn thành công về `0` ghế.
   - `duLieuDauVaoVaKhongTonTai_tra400Va404`: Kiểm tra `quantity` ngoài khoảng `1..8` trả `400 VALIDATION_FAILED` (có `details`), khách hoặc suất chiếu không tồn tại trả `404 NOT_FOUND`.
   - `huyVe_chuyenCancelledVaHoanLaiGhe_huyLaiTra409InvalidState`: Kiểm tra `POST /api/bookings/{id}/cancel` chuyển vé `CONFIRMED` sang `CANCELLED`, cộng trả lại đúng số ghế cho suất chiếu; huỷ lại vé đã `CANCELLED` trả `409 INVALID_STATE`; vé không tồn tại trả `404 NOT_FOUND`.
   - `rangBuocCsdl_chanSoGheAm`: Kiểm tra ràng buộc `CHECK (available_seats >= 0)` trong CSDL tự động chặn câu lệnh SQL cập nhật số ghế âm.
   - `datVeDongThoiCungMotSuat_khongBanVuotSoGhe`: Dùng 15 luồng đồng thời cùng đặt vào suất chiếu chỉ còn 8 ghế; xác nhận đúng 8 luồng `201`, 7 luồng `409`, ghế cuối bằng `0` và khớp tổng vé bán ra.
   - `datVeDongThoiHaiSuatChieu_khongSuatNaoBanVuotGhe`: Gửi 16 luồng đồng thời chia vào 2 suất chiếu khác nhau (còn 5 ghế và 4 ghế); xác nhận cả hai suất đều bán đúng số ghế tối đa, không bán vượt.
   - `datVeDongThoiLanThanhToanLoi_khongTuChoiNhamVaDuLieuDung`: Gửi đồng thời các luồng khách `STANDARD` (vượt hạn mức thanh toán -> `402`) lẫn khách `GOLD` (được giảm 15% còn dưới hạn mức -> `201`); xác nhận các luồng hợp lệ mua được toàn bộ ghế mà không bị từ chối nhầm, số ghế và `payment_ref` bảo toàn bất biến, kèm kiểm tra `GET /api/bookings/{id}`.

2. Lớp **`SqlAndCustomerApiTest`** (`vn.rikkei.cinemabox`):
   - `kiemTraTatCaCauTruyVanSql_I1_I2_I3_F2_F3`: Đọc và thực thi trực tiếp các tệp SQL `I1`, `I2`, `I3`, `F2` (kể cả phòng chưa có suất chiếu/vé nào) và `F3` trên H2 để kiểm chứng đúng tên cột, tập dòng và thứ tự sắp xếp.
   - `kiemTraBangPromotions_F1_chanDuLieuSai`: Thực thi `f1_promotions.sql` và kiểm chứng CSDL cho phép `movie_id = NULL`, tự sinh `id`/`created_at`, đồng thời chặn trùng `code`, chặn `discount_percent` ngoài `1..50`, chặn `valid_to < valid_from` và chặn `movie_id` không tồn tại.
   - `kiemTraApiKhachHang_taoXemPhanTrangVaValidate`: Kiểm tra trọn bộ `POST /api/customers` (mặc định `STANDARD`, trùng email `409 CONFLICT`, lỗi validate `400 VALIDATION_FAILED`, JSON hỏng `400 BAD_REQUEST`), `GET /api/customers/{id}` và phân trang `GET /api/customers` (sắp xếp `createdAt` giảm dần, trang vượt quá, `page`/`size` sai trả `400 BAD_REQUEST`).
   - `kiemTraXemVeKhongTonTai_tra404`: Kiểm tra `GET /api/bookings/9999` trả `404 NOT_FOUND` đúng chuẩn `ApiError`.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Nhờ rà soát lại các câu SQL `I1`–`I3`, `F1`–`F3` và cấu hình dự án sau Pha 1 so với đề chi tiết | AI chỉ ra lỗi tên cột ở `I1`–`I3`, kiểu `DATE` và thiếu `CHECK (valid_to >= valid_from)` ở `F1`, cần dùng `COUNT(DISTINCT s.id)` ở `F2` để không đếm trùng suất chiếu có nhiều vé, và cần xoá dòng thêm dependency trong `build.gradle` để tuân thủ quy định đề | **Giữ toàn bộ**: vì đối chiếu với `schema.sql` và tiêu chí `DB-F1c`, `DB-F2a`, Mục 3.4 đều chính xác. Đã kiểm chứng bằng test `kiemTraTatCaCauTruyVanSql_I1_I2_I3_F2_F3` và `kiemTraBangPromotions_F1_chanDuLieuSai` chạy xanh trên H2. |
| 2 | Cách xử lý lỗi tập trung cho đầy đủ bảng mã lỗi ở Mục 3.3 và hoàn thiện API khách hàng có phân trang | AI gợi ý tạo các exception nghiệp vụ riêng (`BadRequestException`, `DuplicateResourceException`, `NotEnoughSeatsException`, `InvalidStateException`) và bắt thêm `MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `MethodArgumentTypeMismatchException` trong `GlobalExceptionHandler` | **Giữ và bổ sung**: giữ thiết kế handler tập trung và bổ sung thêm bắt `DataIntegrityViolationException` khi lưu khách hàng để phòng trường hợp hai request trùng email gửi đồng thời vẫn trả `409 CONFLICT` thay vì `500`. Đã kiểm chứng qua `SqlAndCustomerApiTest`. |
| 3 | Chọn cơ chế chống bán vượt số ghế cho `POST /api/bookings` khi cổng thanh toán mất 80ms và có thể ném lỗi | AI phân tích 2 cách: (1) tách giao dịch trừ ghế trước rồi gọi thanh toán ngoài transaction, lỗi thì cộng bù ghế; (2) dùng khoá bi quan `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) trong một `@Transactional` duy nhất | **Chọn cách (2), bỏ cách (1)**: vì cách (1) tạm trừ ghế và commit sớm trước khi thanh toán xong, nên nếu request lỗi thanh toán chạy cùng lúc với request hợp lệ sẽ làm request hợp lệ bị từ chối nhầm `409 NOT_ENOUGH_SEATS` (vi phạm Mục 4.3.2). Cách (2) vừa tự động rollback khi `PaymentFailedException` xảy ra, vừa không từ chối nhầm. |
| 4 | Sinh test kiểm chứng kịch bản đồng thời trộn lẫn request thanh toán lỗi (`402`) và request hợp lệ (`201`) | Bản nháp test đầu tiên cho 4 luồng đặt 5 vé (lỗi thanh toán) chạy cùng 4 luồng đặt 2 vé (hợp lệ) trên suất chiếu có 8 ghế và kỳ vọng cả 4 luồng lỗi đều trả `402` | **Sửa lại kịch bản test**: khi chạy `./gradlew test`, test báo `expected <4> but was <3>` ở số mã `402` vì sau khi 2 luồng hợp lệ mua trước 4 ghế (còn 4 ghế `< 5`), luồng đặt 5 vé đến sau bị chặn ngay ở bước kiểm tra ghế (`409`) trước khi tới cổng thanh toán. Đã sửa sang kịch bản khách `STANDARD` và `GOLD` cùng đặt 2 vé ở giá `550.000đ` (STANDARD `1.100.000đ` -> `402`, GOLD giảm 15% còn `935.000đ` -> `201`), chạy lại `./gradlew test` đạt 15/15 test xanh. |
