-- F2. Doanh thu theo phòng chiếu (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
-- roomname, so_suat, doanh_thu
SELECT r.name AS roomname,
       COALESCE(COUNT(DISTINCT s.id), 0) AS so_suat,
       COALESCE(SUM(b.total_amount), 0)   AS doanh_thu
FROM rooms r
         LEFT JOIN showtimes s ON s.room_id = r.id
         LEFT JOIN bookings b  ON b.showtime_id = s.id AND b.status = 'CONFIRMED'
GROUP BY r.id, r.name
ORDER BY doanh_thu DESC, r.name ASC;

