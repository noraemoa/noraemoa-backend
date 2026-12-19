package com.noraemoa.songrec.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.noraemoa.songrec.config.QdrantInitializer;
import com.noraemoa.songrec.domain.track.Track;
import com.noraemoa.songrec.integration.spotify.dto.SpotifyTrackResponseDto;
import com.noraemoa.songrec.repository.TrackRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TrackSearchTest {

  private static final Long USER_ID = 1L;

  // 기동 시 Qdrant 에 컬렉션 생성 요청을 보내므로 외부 서버 없이 뜨도록 대체한다.
  @MockBean
  private QdrantInitializer qdrantInitializer;

  @Autowired
  private TrackService trackService;
  @Autowired
  private TrackRepository trackRepository;

  @BeforeEach
  void setUp() {
    save("s1", "Love poem", "IU", "Love poem");
    save("s2", "Blueming", "IU", "Love poem");
    save("s3", "Love", "Keyshia Cole", null);
    save("s4", "100% Real", "Someone", "Album");
    save("dummy-1", "Love 더미 곡", "더미", "더미");
  }

  @Test
  @DisplayName("대소문자 구분 없이 제목·아티스트·앨범에서 찾고 제목이 정확히 맞는 곡을 먼저 준다")
  void search_ranksExactTitleFirst_andExcludesDummy() {
    assertThat(search("love")).containsExactly("s3", "s1", "s2");
  }

  @Test
  @DisplayName("여러 단어는 서로 다른 항목에 걸쳐 있어도 찾는다")
  void search_matchesWordsAcrossFields() {
    assertThat(search("  iu   blueming ")).containsExactly("s2");
  }

  @Test
  @DisplayName("%는 와일드카드가 아닌 글자로 취급한다")
  void search_escapesWildcards() {
    assertThat(search("%")).containsExactly("s4");
  }

  @Test
  @DisplayName("빈 검색어는 빈 결과를 준다")
  void search_blank_returnsEmpty() {
    assertThat(search("   ")).isEmpty();
  }

  private List<String> search(String query) {
    return trackService.search(USER_ID, query).getTracks().stream()
        .map(SpotifyTrackResponseDto.TrackDetails::getTrack)
        .map(SpotifyTrackResponseDto.SpotifyTrack::getSpotifyId)
        .toList();
  }

  private void save(String spotifyId, String name, String artist, String album) {
    trackRepository.save(Track.builder()
        .spotifyId(spotifyId).name(name).artist(artist).album(album).build());
  }
}
