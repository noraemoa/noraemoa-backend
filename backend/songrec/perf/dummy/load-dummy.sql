-- 더미 CSV 적재 (DummyDataGenerator.java 가 만든 파일)
-- CSV 폴더는 docker-compose.yml 에서 db 컨테이너의 /dummy-data 로 읽기 전용 연결된다.
-- 실행 (backend/songrec 에서, -vvv 는 문장별 실행 시간을 출력):
--   docker compose exec -T db sh -c "exec mysql -vvv -uroot -p$MYSQL_ROOT_PASSWORD songrec" < perf\dummy\load-dummy.sql
--
-- 적재 속도를 위해 이 세션에서만 외래키·유일 검사를 끈다.
-- → 참조가 맞는지, 중복이 없는지는 생성기가 보장하고 verify-dummy.sql 로 다시 확인한다.

SELECT NOW(6) AS load_started;

SET SESSION FOREIGN_KEY_CHECKS = 0;
SET SESSION UNIQUE_CHECKS = 0;

-- 참조되는 테이블부터: users → tracks → playlists → playlist_track → 좋아요 → daily_track

LOAD DATA INFILE '/dummy-data/users.csv' INTO TABLE users
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, created_at, password, role, email, username, profile_summary, profile_vector_ref);
SHOW WARNINGS LIMIT 5;

-- BIT(1) 컬럼은 문자 '0'을 그대로 넣으면 0x30이 되므로 변수로 받아 숫자로 바꾼다
LOAD DATA INFILE '/dummy-data/tracks.csv' INTO TABLE tracks
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, album, artist, name, spotify_id, image_url, duration_ms, @vector_indexed)
  SET vector_indexed = CAST(@vector_indexed AS UNSIGNED);
SHOW WARNINGS LIMIT 5;

LOAD DATA INFILE '/dummy-data/playlists.csv' INTO TABLE playlists
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, @deleted, title, template_id, user_id, thumbnail_key, thumbnail_url, visibility)
  SET deleted = CAST(@deleted AS UNSIGNED);
SHOW WARNINGS LIMIT 5;

LOAD DATA INFILE '/dummy-data/playlist_track.csv' INTO TABLE playlist_track
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, @track_deleted, playlist_id, track_id)
  SET track_deleted = CAST(@track_deleted AS UNSIGNED);
SHOW WARNINGS LIMIT 5;

LOAD DATA INFILE '/dummy-data/playlist_likes.csv' INTO TABLE playlist_likes
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, created_at, playlist_id, user_id);
SHOW WARNINGS LIMIT 5;

LOAD DATA INFILE '/dummy-data/track_likes.csv' INTO TABLE track_likes
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, created_at, track_id, user_id);
SHOW WARNINGS LIMIT 5;

LOAD DATA INFILE '/dummy-data/daily_track.csv' INTO TABLE daily_track
  CHARACTER SET utf8mb4 FIELDS TERMINATED BY ',' LINES TERMINATED BY '\n'
  (id, created_at, selected_date, updatedat, track_id, user_id, emotion);
SHOW WARNINGS LIMIT 5;

SET SESSION UNIQUE_CHECKS = 1;
SET SESSION FOREIGN_KEY_CHECKS = 1;

-- 옵티마이저가 쓰는 통계(행 수 추정)를 새 데이터 기준으로 갱신
ANALYZE TABLE users, tracks, playlists, playlist_track, playlist_likes, track_likes, daily_track;

SELECT NOW(6) AS load_finished;
