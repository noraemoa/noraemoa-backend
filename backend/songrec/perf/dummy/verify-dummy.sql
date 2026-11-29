-- 더미 데이터 적재 검증 (load-dummy.sql 실행 후)
-- 실행 (backend/songrec 에서):
--   docker compose exec -T db sh -c "exec mysql -uroot -p$MYSQL_ROOT_PASSWORD songrec" < perf\dummy\verify-dummy.sql
-- 더미 데이터는 id(또는 user_id) > 1000000 이다.

-- 1) 테이블별 건수 (기대값: 100,000 / 49,367 / 50,000 / 50,000 / 300,000 / 150,000 / 500,000)
SELECT 'users' AS t, COUNT(*) AS cnt FROM users WHERE id > 1000000
UNION ALL SELECT 'tracks(dummy)', COUNT(*) FROM tracks WHERE id > 1000000
UNION ALL SELECT 'playlists', COUNT(*) FROM playlists WHERE id > 1000000
UNION ALL SELECT 'playlist_track', COUNT(*) FROM playlist_track WHERE id > 1000000
UNION ALL SELECT 'playlist_likes', COUNT(*) FROM playlist_likes WHERE id > 1000000
UNION ALL SELECT 'track_likes', COUNT(*) FROM track_likes WHERE id > 1000000
UNION ALL SELECT 'daily_track', COUNT(*) FROM daily_track WHERE id > 1000000;

-- 2) 기준일(가장 최근 날짜) 건수 = 3,000, 그리고 실제 어제 건수 (shift-dates.sql 실행 후에는 둘이 같아야 한다)
SELECT MAX(selected_date) AS anchor,
       SUM(selected_date = (SELECT MAX(selected_date) FROM daily_track WHERE user_id > 1000000)) AS anchor_rows,
       SUM(selected_date = CURDATE() - INTERVAL 1 DAY) AS yesterday_rows
  FROM daily_track WHERE user_id > 1000000;

-- 3) 공개 30%, 삭제 2% 비율
SELECT ROUND(100 * AVG(visibility = 'PUBLIC'), 1) AS public_pct,
       ROUND(100 * AVG(deleted = 1), 1) AS deleted_pct
  FROM playlists WHERE id > 1000000;

-- 4) 쏠림: 상위 20%가 전체의 몇 %를 차지하나 (목표 약 80%)
--    분모(전체 대상 수)에는 좋아요를 하나도 못 받은 대상도 포함한다
WITH c AS (SELECT playlist_id AS k, COUNT(*) AS n FROM playlist_likes WHERE id > 1000000 GROUP BY playlist_id),
     r AS (SELECT n, ROW_NUMBER() OVER (ORDER BY n DESC) AS rn FROM c)
SELECT 'playlist_likes by playlist' AS what,
       ROUND(100 * SUM(CASE WHEN rn <= 0.2 * (SELECT COUNT(*) FROM playlists WHERE id > 1000000 AND visibility = 'PUBLIC') THEN n END) / SUM(n), 1) AS top20_pct
  FROM r;

WITH c AS (SELECT track_id AS k, COUNT(*) AS n FROM track_likes WHERE id > 1000000 GROUP BY track_id),
     r AS (SELECT n, ROW_NUMBER() OVER (ORDER BY n DESC) AS rn FROM c)
SELECT 'track_likes by track' AS what,
       ROUND(100 * SUM(CASE WHEN rn <= 0.2 * 50000 THEN n END) / SUM(n), 1) AS top20_pct
  FROM r;

WITH c AS (SELECT user_id AS k, COUNT(*) AS n FROM playlist_likes WHERE id > 1000000 GROUP BY user_id),
     r AS (SELECT n, ROW_NUMBER() OVER (ORDER BY n DESC) AS rn FROM c)
SELECT 'playlist_likes by user' AS what,
       ROUND(100 * SUM(CASE WHEN rn <= 0.2 * 100000 THEN n END) / SUM(n), 1) AS top20_pct
  FROM r;

-- 5) 유일 제약 위반(중복) = 모두 0 이어야 한다 (적재 때 UNIQUE_CHECKS=0 이었으므로 직접 확인)
SELECT 'users.email' AS uk, COUNT(*) AS dup FROM (SELECT email FROM users GROUP BY email HAVING COUNT(*) > 1) x
UNION ALL SELECT 'tracks.spotify_id', COUNT(*) FROM (SELECT spotify_id FROM tracks GROUP BY spotify_id HAVING COUNT(*) > 1) x
UNION ALL SELECT 'playlists(user,template)', COUNT(*) FROM (SELECT user_id, template_id FROM playlists WHERE template_id IS NOT NULL GROUP BY user_id, template_id HAVING COUNT(*) > 1) x
UNION ALL SELECT 'playlist_track(playlist,track)', COUNT(*) FROM (SELECT playlist_id, track_id FROM playlist_track GROUP BY playlist_id, track_id HAVING COUNT(*) > 1) x
UNION ALL SELECT 'playlist_likes(user,playlist)', COUNT(*) FROM (SELECT user_id, playlist_id FROM playlist_likes GROUP BY user_id, playlist_id HAVING COUNT(*) > 1) x
UNION ALL SELECT 'track_likes(user,track)', COUNT(*) FROM (SELECT user_id, track_id FROM track_likes GROUP BY user_id, track_id HAVING COUNT(*) > 1) x
UNION ALL SELECT 'daily_track(user,date)', COUNT(*) FROM (SELECT user_id, selected_date FROM daily_track GROUP BY user_id, selected_date HAVING COUNT(*) > 1) x;

-- 6) 참조 무결성(가리키는 행이 실제로 있나) = 모두 0 이어야 한다 (적재 때 FOREIGN_KEY_CHECKS=0 이었으므로)
SELECT 'playlists.user_id' AS fk, COUNT(*) AS orphan FROM playlists p LEFT JOIN users u ON u.id = p.user_id WHERE u.id IS NULL
UNION ALL SELECT 'playlist_track.track_id', COUNT(*) FROM playlist_track pt LEFT JOIN tracks t ON t.id = pt.track_id WHERE t.id IS NULL
UNION ALL SELECT 'playlist_track.playlist_id', COUNT(*) FROM playlist_track pt LEFT JOIN playlists p ON p.id = pt.playlist_id WHERE p.id IS NULL
UNION ALL SELECT 'playlist_likes.playlist_id', COUNT(*) FROM playlist_likes pl LEFT JOIN playlists p ON p.id = pl.playlist_id WHERE p.id IS NULL
UNION ALL SELECT 'playlist_likes.user_id', COUNT(*) FROM playlist_likes pl LEFT JOIN users u ON u.id = pl.user_id WHERE u.id IS NULL
UNION ALL SELECT 'track_likes.track_id', COUNT(*) FROM track_likes tl LEFT JOIN tracks t ON t.id = tl.track_id WHERE t.id IS NULL
UNION ALL SELECT 'daily_track.track_id', COUNT(*) FROM daily_track d LEFT JOIN tracks t ON t.id = d.track_id WHERE t.id IS NULL
UNION ALL SELECT 'daily_track.user_id', COUNT(*) FROM daily_track d LEFT JOIN users u ON u.id = d.user_id WHERE u.id IS NULL;
