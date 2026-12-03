package com.noraemoa.songrec.dto.response.playlist;

import com.noraemoa.songrec.domain.playlist.PlaylistVisibility;
import com.noraemoa.songrec.repository.projection.PopularPlaylistRow;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

// Redis 캐시(JSON)에서 객체로 되돌릴 때 기본 생성자가 필요하다. @Builder 는 전체 인자 생성자를 쓴다
@Builder @Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class PopularPlaylistResponseDto {
  private Long id;
  private Long userId;
  private String username;
  private String title;
  private String thumbnailUrl;
  private PlaylistVisibility visibility;
  private Integer likeCount;

  public static PopularPlaylistResponseDto from(PopularPlaylistRow playlistRow){
    return PopularPlaylistResponseDto.builder()
        .id(playlistRow.getPlaylistId())
        .userId(playlistRow.getUserId())
        .username(playlistRow.getUsername())
        .title(playlistRow.getTitle())
        .thumbnailUrl(playlistRow.getThumbnailUrl())
        .visibility(playlistRow.getVisibility())
        .likeCount(playlistRow.getLikeCount()).build();
  }

}
