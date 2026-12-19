package com.noraemoa.songrec.repository;

import com.noraemoa.songrec.domain.track.Track;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import org.springframework.data.jpa.repository.Query;

public interface TrackRepository extends JpaRepository<Track, Long>,
    JpaSpecificationExecutor<Track> {
    Optional<Track> findBySpotifyId(String spotifyId);

    @Query("""
select t.id
from Track t
where t.spotifyId in :spotifyIds
""")
    List<Long> findSearchTrackIds(List<String> spotifyIds);
    List<Track> findAllByIdIn(Collection<Long>ids);
}
