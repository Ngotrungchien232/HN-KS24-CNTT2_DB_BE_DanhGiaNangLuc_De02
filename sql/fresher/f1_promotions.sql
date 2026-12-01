-- F1. Lệnh CREATE TABLE promotions (xem đề). Chỉ tạo bảng promotions, không sửa bảng có sẵn.

CREATE TABLE promotions (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    code             VARCHAR(20) NOT NULL UNIQUE,
    discount_percent INT         NOT NULL CHECK (discount_percent BETWEEN 1 AND 50),
    movie_id         BIGINT,
    valid_from       DATETIME    NOT NULL,
    valid_to         DATETIME    NOT NULL,
    created_at       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_promotions_movie FOREIGN KEY (movie_id) REFERENCES movies (id)
);

