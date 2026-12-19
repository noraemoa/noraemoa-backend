package com.noraemoa.songrec.repository;

import com.noraemoa.songrec.domain.track.Track;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/**
 * 곡 검색 조건. 검색어를 공백으로 나눠 모든 단어가 제목·아티스트·앨범 중 어딘가에 있으면 찾는다.
 * 정렬은 제목 일치 → 제목 시작 → 아티스트 일치 → 나머지 순이다.
 */
public final class TrackSearchSpecification {

  private static final char ESCAPE = '!';
  /** 성능 테스트용으로 넣어 둔 더미 곡 */
  private static final String DUMMY_ID_PATTERN = "dummy-%";

  private TrackSearchSpecification() {
  }

  public static Specification<Track> matches(String query) {
    String keyword = query.strip().toLowerCase(Locale.ROOT);

    return (root, criteriaQuery, cb) -> {
      Expression<String> name = lower(root, cb, "name");
      Expression<String> artist = lower(root, cb, "artist");
      Expression<String> album = lower(root, cb, "album");

      List<Predicate> conditions = new ArrayList<>();
      conditions.add(cb.notLike(root.get("spotifyId"), DUMMY_ID_PATTERN));
      for (String word : keyword.split("\\s+")) {
        String pattern = "%" + escape(word) + "%";
        conditions.add(cb.or(
            cb.like(name, pattern, ESCAPE),
            cb.like(artist, pattern, ESCAPE),
            cb.like(album, pattern, ESCAPE)));
      }

      Expression<Integer> rank = cb.<Integer>selectCase()
          .when(cb.equal(name, keyword), 0)
          .when(cb.like(name, escape(keyword) + "%", ESCAPE), 1)
          .when(cb.equal(artist, keyword), 2)
          .otherwise(3);
      criteriaQuery.orderBy(cb.asc(rank), cb.asc(root.get("id")));

      return cb.and(conditions.toArray(Predicate[]::new));
    };
  }

  private static Expression<String> lower(Root<Track> root, CriteriaBuilder cb, String field) {
    return cb.lower(cb.coalesce(root.get(field), ""));
  }

  /** 사용자가 입력한 %, _ 를 와일드카드가 아닌 글자로 취급한다. */
  private static String escape(String value) {
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }
}
