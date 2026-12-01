package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = {"/schema.sql", "/data.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class BookingSafetyAndConcurrencyTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void datVeHopLe_khachStandardVaGoldGiam15PhanTram() throws Exception {
        // Khách 2 (STANDARD), suất 9 (giá 80.000, 100 ghế), đặt 2 vé -> 160.000
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":9,\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(9))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(160000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        Integer seatsAfterStandard = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 9", Integer.class);
        assertEquals(98, seatsAfterStandard);

        // Khách 1 (GOLD), suất 3 (giá 75.000, 42 ghế), đặt 3 vé -> 225.000 * 85 / 100 = 191.250
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":3,\"quantity\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(191250))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        Integer seatsAfterGold = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 3", Integer.class);
        assertEquals(39, seatsAfterGold);
    }

    @Test
    void thanhToanBiTuChoi_tra402VaHoanTacSoGhe() throws Exception {
        Integer initialSeats = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 14", Integer.class);
        Integer initialConfirmedCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = 14 AND status = 'CONFIRMED'", Integer.class);

        // Khách 2 (STANDARD), suất 14 (giá 250.000, 40 ghế), đặt 5 vé -> 1.250.000 > 1.000.000 -> bị từ chối
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":14,\"quantity\":5}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Integer afterSeats = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 14", Integer.class);
        Integer afterConfirmedCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = 14 AND status = 'CONFIRMED'", Integer.class);

        assertEquals(initialSeats, afterSeats);
        assertEquals(initialConfirmedCount, afterConfirmedCount);
    }

    @Test
    void khongDuGhe_tra409NotEnoughSeatsVaKhongDoiDuLieu() throws Exception {
        // Suất 7 có 8 ghế trống, đặt 8 vé vừa đủ -> thành công
        // Trước đó thử đặt 8 vé vào suất có 5 ghế trống: cập nhật suất 7 còn 5 ghế để test vượt ghế
        jdbc.update("UPDATE showtimes SET available_seats = 5 WHERE id = 7");

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":7,\"quantity\":6}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        Integer seats = jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        assertEquals(5, seats);

        // Đặt đúng bằng 5 ghế còn lại -> thành công, còn 0 ghế
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":7,\"quantity\":5}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        Integer remaining = jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        assertEquals(0, remaining);
    }

    @Test
    void duLieuDauVaoVaKhongTonTai_tra400Va404() throws Exception {
        // quantity = 9 (> 8) -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":1,\"quantity\":9}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("quantity"));

        // Khách không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":9999,\"showtimeId\":1,\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Suất chiếu không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":9999,\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void huyVe_chuyenCancelledVaHoanLaiGhe_huyLaiTra409InvalidState() throws Exception {
        // Booking 1: CONFIRMED, showtime 1 (đang 35 ghế), quantity = 2
        mvc.perform(post("/api/bookings/1/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.quantity").value(2));

        Integer seatsAfterCancel = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 1", Integer.class);
        assertEquals(37, seatsAfterCancel);

        // Huỷ lại lần nữa trên vé đã CANCELLED -> 409 INVALID_STATE, số ghế không cộng thêm
        mvc.perform(post("/api/bookings/1/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        assertEquals(37, jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 1", Integer.class));

        // Vé không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings/9999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void rangBuocCsdl_chanSoGheAm() {
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE showtimes SET available_seats = -1 WHERE id = 1"));
    }

    @Test
    void datVeDongThoiCungMotSuat_khongBanVuotSoGhe() throws Exception {
        // Suất 7 có đúng 8 ghế trống, giá 90.000đ. Cho 15 luồng đồng thời cùng đặt mỗi luồng 1 vé.
        int threadCount = 15;
        Integer initialSeats = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        Integer initialConfirmedQty = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = 7 AND status = 'CONFIRMED'",
                Integer.class);
        assertEquals(8, initialSeats);

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger count201 = new AtomicInteger();
        AtomicInteger count409 = new AtomicInteger();
        List<Future<Void>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            Callable<Void> task = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":7,\"quantity\":1}"))
                        .andReturn();
                int sc = res.getResponse().getStatus();
                if (sc == 201) {
                    JsonNode body = objectMapper.readTree(res.getResponse().getContentAsString());
                    assertNotNull(body.get("paymentRef").asText());
                    assertTrue(body.get("paymentRef").asText().startsWith("PAY-"));
                    count201.incrementAndGet();
                } else if (sc == 409) {
                    JsonNode body = objectMapper.readTree(res.getResponse().getContentAsString());
                    assertEquals("NOT_ENOUGH_SEATS", body.get("error").asText());
                    count409.incrementAndGet();
                }
                return null;
            };
            futures.add(pool.submit(task));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<Void> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(8, count201.get());
        assertEquals(7, count409.get());

        Integer finalSeats = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 7", Integer.class);
        Integer finalConfirmedQty = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = 7 AND status = 'CONFIRMED'",
                Integer.class);

        assertEquals(0, finalSeats);
        assertEquals(initialSeats, finalSeats + (finalConfirmedQty - initialConfirmedQty));
    }

    @Test
    void datVeDongThoiHaiSuatChieu_khongSuatNaoBanVuotGhe() throws Exception {
        // Suất 6 còn 20 ghế (cập nhật về 5 ghế), suất 7 còn 8 ghế (cập nhật về 4 ghế)
        jdbc.update("UPDATE showtimes SET available_seats = 5 WHERE id = 6");
        jdbc.update("UPDATE showtimes SET available_seats = 4 WHERE id = 7");

        int threadsPerShowtime = 8;
        int totalThreads = threadsPerShowtime * 2;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger s6Success = new AtomicInteger();
        AtomicInteger s7Success = new AtomicInteger();
        List<Future<Void>> futures = new ArrayList<>();

        for (int i = 0; i < totalThreads; i++) {
            final long showtimeId = (i % 2 == 0) ? 6L : 7L;
            Callable<Void> task = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + showtimeId + ",\"quantity\":1}"))
                        .andReturn();
                int sc = res.getResponse().getStatus();
                assertTrue(sc == 201 || sc == 409);
                if (sc == 201) {
                    if (showtimeId == 6L) {
                        s6Success.incrementAndGet();
                    } else {
                        s7Success.incrementAndGet();
                    }
                }
                return null;
            };
            futures.add(pool.submit(task));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<Void> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(5, s6Success.get());
        assertEquals(4, s7Success.get());
        assertEquals(0, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = 6", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = 7", Integer.class));
    }

    @Test
    void datVeDongThoiLanThanhToanLoi_khongTuChoiNhamVaDuLieuDung() throws Exception {
        // Suất 14: cập nhật giá 550.000đ và 4 ghế trống.
        // - 3 luồng khách STANDARD (id=2) đặt 2 vé -> 1.100.000đ > 1.000.000đ -> bị cổng thanh toán từ chối (402)
        //   nếu chạy khi còn ghế, hoặc 409 nếu 2 luồng GOLD đã mua hết 4 ghế trước đó.
        // - 3 luồng khách GOLD (id=1) đặt 2 vé -> 1.100.000đ * 85% = 935.000đ <= 1.000.000đ:
        //   đúng 2 luồng GOLD phải đặt thành công (201, mua hết 4 ghế, không bị từ chối nhầm bởi các luồng lỗi thanh toán)
        //   và 1 luồng GOLD còn lại nhận 409 NOT_ENOUGH_SEATS.
        jdbc.update("UPDATE showtimes SET price = 550000, available_seats = 4 WHERE id = 14");

        int totalThreads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);

        AtomicInteger count201 = new AtomicInteger();
        AtomicInteger count402 = new AtomicInteger();
        AtomicInteger count409 = new AtomicInteger();
        List<Future<Void>> futures = new ArrayList<>();

        for (int i = 0; i < totalThreads; i++) {
            final long customerId = (i % 2 == 0) ? 2L : 1L; // 2=STANDARD (sẽ lỗi TT), 1=GOLD (hợp lệ)
            Callable<Void> task = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":" + customerId + ",\"showtimeId\":14,\"quantity\":2}"))
                        .andReturn();
                int sc = res.getResponse().getStatus();
                JsonNode body = objectMapper.readTree(res.getResponse().getContentAsString());
                if (sc == 201) {
                    assertEquals(1L, body.get("customerId").asLong());
                    assertEquals("CONFIRMED", body.get("status").asText());
                    assertTrue(body.get("paymentRef").asText().startsWith("PAY-"));
                    count201.incrementAndGet();
                } else if (sc == 402) {
                    assertEquals(2L, body.get("status").asLong() == 402 ? 2L : 0L);
                    assertEquals("PAYMENT_FAILED", body.get("error").asText());
                    count402.incrementAndGet();
                } else if (sc == 409) {
                    assertEquals("NOT_ENOUGH_SEATS", body.get("error").asText());
                    count409.incrementAndGet();
                }
                return null;
            };
            futures.add(pool.submit(task));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<Void> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(2, count201.get(), "Đúng 2 luồng GOLD hợp lệ phải mua hết 4 ghế, không bị từ chối nhầm");
        assertEquals(4, count402.get() + count409.get(), "4 luồng còn lại chỉ nhận 402 hoặc 409, không phát sinh 500");

        Integer finalSeats = jdbc.queryForObject(
                "SELECT available_seats FROM showtimes WHERE id = 14", Integer.class);
        Integer soldSeats = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = 14 AND status = 'CONFIRMED'",
                Integer.class);
        Integer missingPaymentRef = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE status = 'CONFIRMED' AND payment_ref IS NULL",
                Integer.class);

        assertEquals(0, finalSeats);
        assertEquals(4, soldSeats);
        assertEquals(0, missingPaymentRef);

        // Kịch bản bổ sung khi luôn đủ ghế (10 ghế): mọi luồng vượt hạn mức chắc chắn chạm cổng TT và trả 402
        jdbc.update("UPDATE showtimes SET available_seats = 10 WHERE id = 14");
        ExecutorService pool2 = Executors.newFixedThreadPool(4);
        CountDownLatch start2 = new CountDownLatch(1);
        AtomicInteger sub201 = new AtomicInteger();
        AtomicInteger sub402 = new AtomicInteger();
        List<Future<Void>> futures2 = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            final long cid = (i < 2) ? 2L : 1L;
            futures2.add(pool2.submit(() -> {
                start2.await(5, TimeUnit.SECONDS);
                int sc = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":" + cid + ",\"showtimeId\":14,\"quantity\":2}"))
                        .andReturn().getResponse().getStatus();
                if (sc == 201) {
                    sub201.incrementAndGet();
                } else if (sc == 402) {
                    sub402.incrementAndGet();
                }
                return null;
            }));
        }
        start2.countDown();
        for (Future<Void> f : futures2) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool2.shutdown();
        assertEquals(2, sub201.get());
        assertEquals(2, sub402.get());
        assertEquals(6, jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = 14", Integer.class));

        // Kiểm tra thêm GET /api/bookings/3 vẫn đúng định dạng chi tiết vé
        mvc.perform(get("/api/bookings/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.customerName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.movieTitle").value("Hành Tinh Cát Đỏ"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T20:30:00"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(180000))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}
