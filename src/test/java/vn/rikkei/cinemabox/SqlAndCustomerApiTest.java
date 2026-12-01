package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = {"/schema.sql", "/data.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class SqlAndCustomerApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String readSqlFile(String relativePath) throws Exception {
        String raw = Files.readString(Path.of(relativePath), StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("\\R")) {
            if (!line.trim().startsWith("--")) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString().trim();
    }

    @Test
    void kiemTraTatCaCauTruyVanSql_I1_I2_I3_F2_F3() throws Exception {
        // I1
        List<Map<String, Object>> i1 = jdbc.queryForList(readSqlFile("sql/intern/i1_phim_dai.sql"));
        assertEquals(3, i1.size());
        assertEquals("Lời Hứa Năm Ấy", i1.get(0).get("title"));
        assertEquals("DRAMA", i1.get(0).get("genre"));
        assertEquals(115, ((Number) i1.get(0).get("duration_min")).intValue());

        // I2: khoảng giá 90.000..110.000 và available_seats >= 1 (suất 10 giá 95.000 nhưng 0 ghế phải bị loại)
        List<Map<String, Object>> i2 = jdbc.queryForList(readSqlFile("sql/intern/i2_suat_theo_gia.sql"));
        assertEquals(3, i2.size());
        assertEquals(110000L, ((Number) i2.get(0).get("price")).longValue());
        assertNotNull(i2.get(0).get("room_name"));
        assertNotNull(i2.get(0).get("start_time"));

        // I3: vé CANCELLED
        List<Map<String, Object>> i3 = jdbc.queryForList(readSqlFile("sql/intern/i3_ve_da_huy.sql"));
        assertEquals(2, i3.size());
        assertEquals(8L, ((Number) i3.get(0).get("booking_id")).longValue());
        assertEquals(3L, ((Number) i3.get(1).get("booking_id")).longValue());
        assertNotNull(i3.get(0).get("full_name"));
        assertNotNull(i3.get(0).get("email"));
        assertNotNull(i3.get(0).get("title"));
        assertNotNull(i3.get(0).get("created_at"));

        // F2: mọi phòng, đếm suất không trùng, doanh thu chỉ vé CONFIRMED
        // Thêm 1 phòng mới chưa có suất chiếu nào để kiểm tra LEFT JOIN trả 0, không NULL
        jdbc.update("INSERT INTO rooms (name, total_seats) VALUES ('Phòng VIP', 40)");
        List<Map<String, Object>> f2 = jdbc.queryForList(readSqlFile("sql/fresher/f2_doanh_thu_theo_phong.sql"));
        assertEquals(5, f2.size());
        Map<String, Object> lastRoom = f2.get(4);
        assertEquals("Phòng VIP", lastRoom.get("room_name"));
        assertEquals(0L, ((Number) lastRoom.get("so_suat")).longValue());
        assertEquals(0L, ((Number) lastRoom.get("doanh_thu")).longValue());
        // Phòng IMAX có 4 suất chiếu (id 1, 4, 11, 14) dù suất 1 có 2 booking CONFIRMED
        Map<String, Object> imax = f2.get(0);
        assertEquals("Phòng IMAX", imax.get("room_name"));
        assertEquals(4L, ((Number) imax.get("so_suat")).longValue());
        assertEquals(1254000L, ((Number) imax.get("doanh_thu")).longValue());

        // F3: phim có >= 2 lượt đặt CONFIRMED
        List<Map<String, Object>> f3 = jdbc.queryForList(readSqlFile("sql/fresher/f3_phim_ban_chay.sql"));
        assertEquals(3, f3.size());
        assertEquals("Biệt Đội Sấm Sét", f3.get(0).get("title"));
        assertEquals(3L, ((Number) f3.get(0).get("so_luot_dat")).longValue());
        assertEquals(9L, ((Number) f3.get(0).get("tong_ve")).longValue());
    }

    @Test
    void kiemTraBangPromotions_F1_chanDuLieuSai() throws Exception {
        jdbc.execute("DROP TABLE IF EXISTS promotions CASCADE");
        jdbc.execute(readSqlFile("sql/fresher/f1_promotions.sql"));

        // Chèn hợp lệ với movie_id = NULL và không truyền created_at
        jdbc.update("INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                + "VALUES ('TET2027', 20, NULL, '2027-01-01', '2027-01-01')");
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM promotions WHERE code = 'TET2027'");
        assertNotNull(row.get("id"));
        assertNotNull(row.get("created_at"));

        // Trùng code -> lỗi
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                        + "VALUES ('TET2027', 10, 1, '2027-01-01', '2027-01-10')"));

        // discount_percent ngoài 1..50 -> lỗi
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                        + "VALUES ('P0', 0, 1, '2027-01-01', '2027-01-10')"));
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                        + "VALUES ('P51', 51, 1, '2027-01-01', '2027-01-10')"));

        // valid_to trước valid_from -> lỗi
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                        + "VALUES ('BADDATE', 15, 1, '2027-02-10', '2027-02-09')"));

        // movie_id không tồn tại -> lỗi FK
        assertThrows(DataAccessException.class, () ->
                jdbc.update("INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) "
                        + "VALUES ('BADFK', 15, 9999, '2027-02-01', '2027-02-10')"));

        jdbc.execute("DROP TABLE IF EXISTS promotions CASCADE");
    }

    @Test
    void kiemTraApiKhachHang_taoXemPhanTrangVaValidate() throws Exception {
        // Tạo hợp lệ không gửi memberLevel -> mặc định STANDARD, trả 201
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Trần Thị Thu\",\"email\":\"thu.tran@example.com\",\"phone\":\"0912345678\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(9))
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        // Đọc lại khách vừa tạo
        mvc.perform(get("/api/customers/9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("thu.tran@example.com"));

        // Trùng email -> 409 CONFLICT
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Người Khác\",\"email\":\"thu.tran@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        // Validate lỗi -> 400 VALIDATION_FAILED kèm details
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"  \",\"email\":\"sai-email\",\"phone\":\"123\",\"memberLevel\":\"VIP\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.length()").value(4));

        // JSON hỏng -> 400 BAD_REQUEST (không trả 500)
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        // Phân trang mặc định page=0, size=5, createdAt giảm dần (khách id=9 mới nhất đứng đầu)
        mvc.perform(get("/api/customers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(9))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].id").value(9));

        // Trang vượt quá -> 200 content rỗng
        mvc.perform(get("/api/customers?page=10&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(9));

        // page/size sai -> 400 BAD_REQUEST
        mvc.perform(get("/api/customers?page=-1&size=5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(get("/api/customers?page=0&size=21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(get("/api/customers?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    @Test
    void kiemTraXemVeKhongTonTai_tra404() throws Exception {
        mvc.perform(get("/api/bookings/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }
}
