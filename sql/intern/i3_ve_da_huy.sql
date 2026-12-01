-- I3. Danh sách vé đã huỷ (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
-- SELECT b.id AS booking_id, full name, email, title, create_at,
--        quantity, total_amount, status
FROM bookings b
         JOIN customers c ON c.id = b.customer_id
         JOIN showtimes s ON s.id = b.showtime_id
         JOIN movies m    ON m.id = s.movie_id
WHERE b.status = 'CANCELLED'
ORDER BY create_at DESC, b.id ASC;