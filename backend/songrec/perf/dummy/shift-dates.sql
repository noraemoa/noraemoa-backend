-- "어제"를 측정 전날로 맞추기 (덤프 복원 직후, 측정 전에 실행)
-- 앱은 LocalDate.now().minusDays(1)로 어제를 구하므로, 3,000건짜리 기준일을 실제 어제로 옮긴다.
-- 실행 (backend/songrec 에서):
--   docker compose exec -T db sh -c "exec mysql -vvv -uroot -p$MYSQL_ROOT_PASSWORD songrec" < perf\dummy\shift-dates.sql
--
-- 더미 데이터(user_id > 1000000)의 모든 날짜를 같은 일수만큼 옮기므로 (user_id, selected_date) 유일 제약은 유지된다.
-- 단, 한 행씩 고치는 도중에 같은 사용자의 아직 안 옮긴 행과 잠깐 겹칠 수 있다.
--   예) k=2일 때 (u, 11/1)→(u, 11/3)으로 바꾸는 순간 기존 (u, 11/3)이 아직 남아 있으면 중복 키 오류
-- → 앞으로 옮길 때는 늦은 날짜부터, 뒤로 옮길 때는 이른 날짜부터 고친다.

SET @anchor = (SELECT MAX(selected_date) FROM daily_track WHERE user_id > 1000000);
SET @shift_days = DATEDIFF(CURDATE() - INTERVAL 1 DAY, @anchor);
SELECT @anchor AS anchor_before, @shift_days AS shift_days;

UPDATE daily_track
   SET selected_date = selected_date + INTERVAL @shift_days DAY
 WHERE user_id > 1000000
 ORDER BY CASE WHEN @shift_days >= 0 THEN -TO_DAYS(selected_date) ELSE TO_DAYS(selected_date) END;

SELECT MAX(selected_date) AS anchor_after,
       SUM(selected_date = CURDATE() - INTERVAL 1 DAY) AS yesterday_rows
  FROM daily_track
 WHERE user_id > 1000000;
