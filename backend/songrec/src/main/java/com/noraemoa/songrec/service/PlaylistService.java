package com.noraemoa.songrec.service;

import com.noraemoa.songrec.domain.playlist.Playlist;
import com.noraemoa.songrec.domain.playlist.PlaylistTemplate;
import com.noraemoa.songrec.domain.user.User;
import com.noraemoa.songrec.domain.playlist.PlaylistVisibility;
import com.noraemoa.songrec.dto.request.PlaylistCreateRequestDto;
import com.noraemoa.songrec.dto.response.playlist.PlaylistWithLikedResponseDto;
import com.noraemoa.songrec.dto.response.playlist.PopularPlaylistResponseDto;
import com.noraemoa.songrec.global.exception.NotFoundException;
import com.noraemoa.songrec.repository.PlaylistLikeRepository;
import com.noraemoa.songrec.repository.PlaylistRepository;
import com.noraemoa.songrec.repository.projection.PopularPlaylistRow;
import com.noraemoa.songrec.service.fileStorage.FileStorageService;
import com.noraemoa.songrec.service.fileStorage.S3FileStorageService.StoredFile;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PlaylistService {

  private final PlaylistRepository playlistRepository;
  private final PlaylistTemplateService playlistTemplateService;
  private final EntityManager entityManager;
  private final FileStorageService fileStorageService;
  private final PlaylistLikeRepository playlistLikeRepository;

  @Transactional
  public void createBasicPlaylists(Long userId) {
    User userRef = entityManager.getReference(User.class, userId);
    List<PlaylistTemplate> playlistTemplates = playlistTemplateService.getBasicPlaylistTemplates();
    for (PlaylistTemplate t : playlistTemplates) {
      if (!playlistRepository.existsByUser_IdAndTemplate_Id(userId, t.getId())) {
        playlistRepository.save(Playlist.builder()
            .user(userRef)
            .template(t)
            .title(t.getDisplayName())
            .deleted(false)
            .build()
        );
      }
    }
  }

  @Transactional(readOnly = true)
  public List<PlaylistWithLikedResponseDto> getPlaylistsByUserId(Long userId) {
    Set<Long> likedPlaylistIds = new HashSet<>(playlistLikeRepository.findLikedPlaylistIds(userId));
    List<Playlist> playlists= playlistRepository.findAllByUserIdAndDeletedFalse(userId);
    return playlists.stream().map(p->PlaylistWithLikedResponseDto.from(p,likedPlaylistIds.contains(p.getId()))).toList();
  }

  @Transactional
  public Playlist createPlaylist(Long userId, PlaylistCreateRequestDto playlistDto) {
    User userRef = entityManager.getReference(User.class, userId);
    Playlist playlist = Playlist.builder()
        .user(userRef)
        .title(playlistDto.getTitle())
        .visibility(PlaylistVisibility.PUBLIC)
        .deleted(false)
        .build();

    return playlistRepository.save(playlist);
  }

  // 공개 플레이리스트이거나 본인 플레이리스트만 조회할 수 있다. 비공개인 남의 플레이리스트는 404.
  @Transactional(readOnly = true)
  public Playlist getAccessiblePlaylist(Long userId, Long playlistId) {
    return playlistRepository.findAccessiblePlaylist(playlistId, userId)
        .orElseThrow(() -> new NotFoundException("해당 플레이리스트를 찾을 수 없습니다."));
  }

  @Transactional(readOnly = true)
  public PlaylistWithLikedResponseDto getAccessiblePlaylistDetails(Long userId,Long playlistId) {
    Playlist playlist = getAccessiblePlaylist(userId, playlistId);
    boolean liked = playlistLikeRepository.existsByUser_IdAndPlaylist_Id(userId, playlistId);
    return PlaylistWithLikedResponseDto.from(playlist,liked);
  }

  @Transactional(readOnly = true)
  public Playlist getOwnedPlaylist(Long userId, Long playlistId) {
    return playlistRepository.findByIdAndUserIdAndDeletedFalse(playlistId, userId)
        .orElseThrow(() -> new NotFoundException("해당 플레이리스트를 찾을 수 없습니다."));
  }

  @Transactional
  public Playlist updatePlaylist(PlaylistCreateRequestDto playlistDto, Long userId,
      Long playlistId) {
    Playlist playlist = getOwnedPlaylist(userId, playlistId);
    playlist.setTitle(playlistDto.getTitle());
    return playlist;
  }

  @Transactional
  public void deletePlaylist(Long userId, Long playlistId) {
    Playlist playlist = getOwnedPlaylist(userId, playlistId);
    playlist.setDeleted(true);
  }

  @Transactional
  public Playlist uploadThumbnail(Long userId, Long playlistId, MultipartFile file)
      throws IOException {
    Playlist playlist = getOwnedPlaylist(userId, playlistId);

    StoredFile stored =
        fileStorageService.storePlaylistThumbnail(playlistId, file);

    playlist.setThumbnailKey(stored.key());
    playlist.setThumbnailUrl(stored.url());
    return playlist;
  }

  @Transactional
  public Playlist updateVisibility(Long userId, Long playlistId,
      PlaylistVisibility playlistVisibility) {
    Playlist playlist = getOwnedPlaylist(userId, playlistId);
    playlist.setVisibility(playlistVisibility);
    return playlist;
  }

  @Transactional(readOnly = true)
  public Page<Playlist> getPublicPlaylists(Pageable pageable) {
    return playlistRepository.findAllByVisibilityAndDeletedFalse(PlaylistVisibility.PUBLIC,
        pageable);

  }

  @Transactional(readOnly = true)
  public List<PlaylistWithLikedResponseDto> getAuthPublicPlaylists(Pageable pageable, Long userId) {
    Page<Playlist> playlists = playlistRepository.findAllByVisibilityAndDeletedFalse(
        PlaylistVisibility.PUBLIC, pageable);
    List<Long> likedPlaylistIds = playlistLikeRepository.findLikedPlaylistIds(userId);

    return playlists.map(p-> PlaylistWithLikedResponseDto.from(p, likedPlaylistIds.contains(p.getId()))).stream().toList();
  }

  /**
   * 인기 플레이리스트 (개선 ②: Redis 캐시, TTL 60초).
   * - 키: popularPlaylists::{page}:{size}
   * - sync = true + 잠금 캐시 쓰기 도구(CacheConfig): 캐시가 비었을 때 한 요청만 DB를 조회하고 나머지는 Redis 잠금이 풀릴 때까지 기다린다
   *   (sync = true 만으로는 기본 쓰기 도구에 잠금이 없어 동시 요청이 모두 DB로 갔다)
   * - 프로젝션(PopularPlaylistRow)은 그대로 저장할 수 없어 DTO로 바꿔서 저장한다.
   *   JSON 저장 시 타입 정보가 남으므로, 읽어 올 수 있는 ArrayList 로 담는다 (Stream.toList()의 불변 리스트는 복원 불가)
   */
  @Cacheable(cacheNames = "popularPlaylists", key = "#page + ':' + #size", sync = true)
  @Transactional(readOnly = true)
  public List<PopularPlaylistResponseDto> getPopularPlaylists(int page, int size) {
    Page<PopularPlaylistRow> rows = playlistRepository.findPopularPlaylists(PageRequest.of(page, size));
    return rows.map(PopularPlaylistResponseDto::from).stream()
        .collect(Collectors.toCollection(ArrayList::new));
  }
}
