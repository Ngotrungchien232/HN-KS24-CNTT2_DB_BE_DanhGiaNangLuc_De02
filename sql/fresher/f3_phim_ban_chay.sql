-- F3. Phim bán chạy (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
# Liệt kê các phim có từ 2 lượt đặt vé CONFIRMED trở lên (mỗi dòng bookings
# CONFIRMED là một lượt).
# • Cột kết quả: title, so_luot_dat (số lượt đặt CONFIRMED), tong_ve (tổng
# quantity của các lượt đó).
# • Sắp xếp: tong_ve giảm dần; bằng nhau thì theo title tăng dần

SELECT m.title,
       COUNT(b.id) AS so_luot_dat,
       COALESCE(SUM(b.quantity), 0) AS tong_ve
FROM movies m
         JOIN showtimes s ON s.movie_id = m.id
         JOIN bookings b  ON b.showtime_id = s.id AND b.status = 'CONFIRMED'
GROUP BY m.id, m.title
HAVING COUNT(b.id) >= 2
ORDER BY tong_ve DESC, m.title ASC;

