-- I1. Phim chính kịch, hài dài từ 100 phút (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
SELECT title, release_date
FROM movies
WHERE genre = 'ACTION' AND duration >= 100
ORDER BY release_date DESC, title ASC;