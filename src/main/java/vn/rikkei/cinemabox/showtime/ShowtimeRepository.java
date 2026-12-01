package vn.rikkei.cinemabox.showtime;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {
      Optional<Showtime> findById(Long id);
}
