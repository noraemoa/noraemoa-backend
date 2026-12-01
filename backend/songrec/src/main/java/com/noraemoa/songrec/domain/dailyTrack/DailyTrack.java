package com.noraemoa.songrec.domain.dailyTrack;

import com.noraemoa.songrec.domain.track.Track;
import com.noraemoa.songrec.domain.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(
    name = "daily_track",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"user_id", "selected_date"})
    },
    // 날짜로만 찾는 조회(어제의 한 곡)용. 위 유니크 키는 user_id가 앞이라 날짜만으로는 쓸 수 없다
    indexes = {
        @Index(name = "idx_daily_track_selected_date", columnList = "selected_date")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DailyTrack {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false)
  private User user;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "track_id", nullable = false)
  private Track track;

  @Column(name = "selected_date")
  private LocalDate selectedDate;

  @Builder.Default
  @Enumerated(EnumType.STRING)
  private DailyTrackEmotion emotion=DailyTrackEmotion.NONE;

  //생성 시각
  @CreationTimestamp
  private LocalDateTime createdAt;

  //수정 시각
  @UpdateTimestamp
  private LocalDateTime updatedAT;
}
