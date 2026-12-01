package com.noraemoa.songrec.repository;

import com.noraemoa.songrec.domain.dailyTrack.DailyTrack;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DailyTrackRepository extends JpaRepository<DailyTrack, Long> {

  Optional<DailyTrack> findByUser_idAndSelectedDate(Long userId, LocalDate selectedDate);

  List<DailyTrack> findByUser_idOrderBySelectedDateDesc(Long userId);

  @Query("""
      select dt.selectedDate
      from DailyTrack dt
      where dt.user.id = :userId
      order by dt.selectedDate desc
      """)
  List<LocalDate> findSelectedDateByUser_idOrderBySelectedDateDesc(Long userId);

  @Query("""
      select dt
      from DailyTrack dt
      where dt.user.id = :userId
      and dt.selectedDate between :start and :end
      """)
  List<DailyTrack> findByMonth(Long userId, LocalDate start, LocalDate end);
  // 응답 DTO가 사용자 이름과 곡 정보를 쓰므로 한 쿼리로 함께 가져온다 (N+1 방지)
  @Query("""
      select dt
      from DailyTrack dt
      join fetch dt.user
      join fetch dt.track
      where dt.selectedDate = :date
      """)
  List<DailyTrack> findAllByDate(LocalDate date);
}
