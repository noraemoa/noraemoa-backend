import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * noraemoa 성능 측정용 더미 데이터 CSV 생성기 (데이터 규모는 docs/perf/results.md).
 *
 * 실행: java -Dfile.encoding=UTF-8 DummyDataGenerator.java <출력폴더> <BCrypt해시>
 *   예) java -Dfile.encoding=UTF-8 DummyDataGenerator.java D:\git-work\dummy-data "$2a$10$..."
 *   Windows의 Java 17은 기본 인코딩이 MS949라, 옵션 없이 실행하면 소스의 한글 문자열이 깨진 채 CSV에 들어간다.
 *
 * - 의존성 없는 단일 파일. 시드를 고정해서 몇 번을 실행해도 같은 데이터가 나온다.
 * - 기존 실제 데이터(사용자 21명, 곡 633곡)는 건드리지 않고, 더미 ID는 1,000,001부터 쓴다.
 * - 쏠림은 "S1 두 구간 방식": 80% 확률로 상위 20%에서, 20% 확률로 나머지 80%에서 고른다.
 * - 적재는 load-dummy.sql (LOAD DATA INFILE). 적재할 때 UNIQUE_CHECKS=0 이라
 *   유일 제약을 어기는 행이 없도록 여기서 보장한다.
 */
public class DummyDataGenerator {

  // ---- 고정값 (바꾸면 데이터가 달라지므로 측정 기간에는 바꾸지 않는다) ----
  static final long SEED = 20261126L;
  /** 3,000건을 넣는 기준일. 측정 전에 shift-dates.sql 로 실제 "어제"에 맞춘다 */
  static final LocalDate ANCHOR = LocalDate.of(2026, 11, 25);
  static final long ID_BASE = 1_000_000L;

  // ---- 규모 (docs/interview/design-decisions.md 2026-11-26) ----
  static final int USERS = 100_000;
  static final int REAL_TRACKS = 633;                    // 실제 곡 id 1..633
  static final int DUMMY_TRACKS = 50_000 - REAL_TRACKS;  // 합쳐서 5만 곡
  static final int PLAYLISTS = 50_000;
  static final int PLAYLIST_TRACKS = 50_000;
  static final int PLAYLIST_LIKES = 300_000;
  static final int TRACK_LIKES = 150_000;
  static final int DAILY_TOTAL = 500_000;
  static final int DAILY_ANCHOR = 3_000;
  static final int DAYS = 365;
  static final int TEMPLATES = 9;                        // playlist_templates id 1..9

  // ---- 분포 ----
  static final double HOT_RATIO = 0.2;     // 상위 20%가
  static final double HOT_SHARE = 0.8;     // 80%를 받는다
  static final double PUBLIC_RATIO = 0.3;  // 공개 플레이리스트 30%
  static final double DELETED_RATIO = 0.02;
  static final double CUSTOM_RATIO = 0.3;  // 템플릿 없는 개인 플레이리스트 비율
  static final String[] EMOTIONS =
      {"NONE", "HAPPY", "CALM", "SAD", "ENERGETIC", "LATE_NIGHT", "FOCUSED", "ROMANTIC"};

  static final String NULL = "\\N";        // LOAD DATA 의 NULL 표기
  static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

  public static void main(String[] args) throws IOException {
    if (!StandardCharsets.UTF_8.equals(java.nio.charset.Charset.defaultCharset())) {
      System.err.println("Run with -Dfile.encoding=UTF-8 (default charset is " + java.nio.charset.Charset.defaultCharset() + ")");
      System.exit(1);
    }
    if (args.length != 2) {
      System.err.println("사용법: java -Dfile.encoding=UTF-8 DummyDataGenerator.java <출력폴더> <BCrypt해시>");
      System.exit(1);
    }
    Path out = Paths.get(args[0]);
    String passwordHash = args[1];
    if (!passwordHash.startsWith("$2")) {
      System.err.println("두 번째 인자가 BCrypt 해시($2a$...)가 아닙니다.");
      System.exit(1);
    }
    Files.createDirectories(out);

    Random r = new Random(SEED);
    long start = System.nanoTime();

    long[] userIds = sequence(ID_BASE + 1, USERS);
    writeUsers(out, userIds, passwordHash, r);

    long[] trackIds = new long[REAL_TRACKS + DUMMY_TRACKS];
    for (int i = 0; i < REAL_TRACKS; i++) trackIds[i] = i + 1;
    long[] dummyTrackIds = sequence(ID_BASE + 1, DUMMY_TRACKS);
    System.arraycopy(dummyTrackIds, 0, trackIds, REAL_TRACKS, DUMMY_TRACKS);
    writeTracks(out, dummyTrackIds, r);

    SkewedPicker users = new SkewedPicker(userIds, r);   // 헤비 유저 20%가 활동의 80%
    SkewedPicker tracks = new SkewedPicker(trackIds, r); // 인기 곡 20%가 선택의 80%

    long[] publicPlaylistIds = writePlaylists(out, users, r);
    writePlaylistTracks(out, tracks, r);
    writePlaylistLikes(out, users, new SkewedPicker(publicPlaylistIds, r), r);
    writeTrackLikes(out, users, tracks, r);
    writeDailyTracks(out, users, tracks, r);

    System.out.printf("완료: %.1f초, 출력 폴더 %s%n", (System.nanoTime() - start) / 1e9, out.toAbsolutePath());
  }

  /** S1 두 구간 방식. 순위는 무작위로 섞어서 ID 순서와 인기가 상관없게 한다 */
  static final class SkewedPicker {
    final long[] ranked;
    final int hot;

    SkewedPicker(long[] ids, Random r) {
      ranked = ids.clone();
      shuffle(ranked, r);
      hot = Math.max(1, (int) (ranked.length * HOT_RATIO));
    }

    long pick(Random r) {
      if (r.nextDouble() < HOT_SHARE) {
        return ranked[r.nextInt(hot)];                       // 상위 20% 중에서
      }
      return ranked[hot + r.nextInt(ranked.length - hot)];   // 나머지 80% 중에서
    }
  }

  // ---------------- 테이블별 생성 ----------------

  /** users: id, created_at, password, role, email, username, profile_summary, profile_vector_ref */
  static void writeUsers(Path out, long[] ids, String hash, Random r) throws IOException {
    try (BufferedWriter w = open(out, "users.csv")) {
      for (int i = 0; i < ids.length; i++) {
        int n = i + 1;
        // 모든 활동(최근 1년)보다 먼저 가입한 것으로 만든다
        String createdAt = randomTime(ANCHOR.minusDays(730), ANCHOR.minusDays(DAYS), r);
        line(w, ids[i], createdAt, hash, "USER", "dummy" + n + "@noraemoa.local", "dummy" + n, NULL, NULL);
      }
    }
    report("users", ids.length);
  }

  /** tracks: id, album, artist, name, spotify_id, image_url, duration_ms, vector_indexed */
  static void writeTracks(Path out, long[] ids, Random r) throws IOException {
    try (BufferedWriter w = open(out, "tracks.csv")) {
      for (int i = 0; i < ids.length; i++) {
        int n = i + 1;
        int durationMs = 120_000 + r.nextInt(180_001); // 2~5분
        line(w, ids[i], NULL, "더미 아티스트 " + (n / 10 + 1), "더미 곡 " + n, "dummy-" + n, NULL, durationMs, 0);
      }
    }
    report("tracks(더미)", ids.length);
  }

  /**
   * playlists: id, deleted, title, template_id, user_id, thumbnail_key, thumbnail_url, visibility
   * (user_id, template_id) 유일 제약: 사용자별로 이미 쓴 템플릿을 비트로 기억해 두고 제외한다.
   * @return 공개 플레이리스트 id (좋아요 대상)
   */
  static long[] writePlaylists(Path out, SkewedPicker users, Random r) throws IOException {
    int[] usedTemplates = new int[USERS]; // 비트 t = 템플릿 t+1 사용함
    long[] publicIds = new long[PLAYLISTS];
    int publicCount = 0;
    try (BufferedWriter w = open(out, "playlists.csv")) {
      for (int i = 0; i < PLAYLISTS; i++) {
        long id = ID_BASE + 1 + i;
        long userId = users.pick(r);
        int u = (int) (userId - ID_BASE - 1);

        String templateId = NULL;
        int free = TEMPLATES - Integer.bitCount(usedTemplates[u]);
        if (r.nextDouble() >= CUSTOM_RATIO && free > 0) {
          int t = nthFreeBit(usedTemplates[u], r.nextInt(free));
          usedTemplates[u] |= 1 << t;
          templateId = String.valueOf(t + 1);
        } // 남은 템플릿이 없으면 템플릿 없는 개인 플레이리스트가 된다

        boolean isPublic = r.nextDouble() < PUBLIC_RATIO;
        int deleted = r.nextDouble() < DELETED_RATIO ? 1 : 0;
        if (isPublic) publicIds[publicCount++] = id; // 삭제된 공개 플레이리스트도 좋아요를 가진다 → deleted=false 조건이 실제로 걸러 낸다
        line(w, id, deleted, "더미 플레이리스트 " + (i + 1), templateId, userId, NULL, NULL, isPublic ? "PUBLIC" : "PRIVATE");
      }
    }
    report("playlists", PLAYLISTS);
    long[] result = new long[publicCount];
    System.arraycopy(publicIds, 0, result, 0, publicCount);
    System.out.printf("  - 공개 %d개 (%.1f%%)%n", publicCount, 100.0 * publicCount / PLAYLISTS);
    return result;
  }

  /** playlist_track: id, track_deleted, playlist_id, track_id. (playlist_id, track_id) 중복 없음 */
  static void writePlaylistTracks(Path out, SkewedPicker tracks, Random r) throws IOException {
    Set<Long> seen = new HashSet<>();
    try (BufferedWriter w = open(out, "playlist_track.csv")) {
      long id = ID_BASE + 1;
      while (seen.size() < PLAYLIST_TRACKS) {
        long playlistId = ID_BASE + 1 + r.nextInt(PLAYLISTS); // 플레이리스트는 고르게 → 곡 수 0~N개
        long trackId = tracks.pick(r);
        if (!seen.add(pairKey(playlistId, trackId))) continue; // 이미 있는 짝이면 다시
        line(w, id++, 0, playlistId, trackId);
      }
    }
    report("playlist_track", PLAYLIST_TRACKS);
  }

  /** playlist_likes: id, created_at, playlist_id, user_id. (user_id, playlist_id) 중복 없음 */
  static void writePlaylistLikes(Path out, SkewedPicker users, SkewedPicker playlists, Random r) throws IOException {
    Set<Long> seen = new HashSet<>();
    try (BufferedWriter w = open(out, "playlist_likes.csv")) {
      long id = ID_BASE + 1;
      while (seen.size() < PLAYLIST_LIKES) {
        long userId = users.pick(r);
        long playlistId = playlists.pick(r);
        if (!seen.add(pairKey(userId, playlistId))) continue;
        line(w, id++, randomTime(ANCHOR.minusDays(DAYS - 1), ANCHOR, r), playlistId, userId);
      }
    }
    report("playlist_likes", PLAYLIST_LIKES);
  }

  /** track_likes: id, created_at, track_id, user_id. (user_id, track_id) 중복 없음 */
  static void writeTrackLikes(Path out, SkewedPicker users, SkewedPicker tracks, Random r) throws IOException {
    Set<Long> seen = new HashSet<>();
    try (BufferedWriter w = open(out, "track_likes.csv")) {
      long id = ID_BASE + 1;
      while (seen.size() < TRACK_LIKES) {
        long userId = users.pick(r);
        long trackId = tracks.pick(r);
        if (!seen.add(pairKey(userId, trackId))) continue;
        line(w, id++, randomTime(ANCHOR.minusDays(DAYS - 1), ANCHOR, r), trackId, userId);
      }
    }
    report("track_likes", TRACK_LIKES);
  }

  /**
   * daily_track: id, created_at, selected_date, updatedat, track_id, user_id, emotion
   * ANCHOR 하루에 정확히 3,000건, 나머지 364일에 497,000건을 고르게 나눈다.
   * (user_id, selected_date) 유일 제약: 날짜마다 이미 뽑힌 사용자를 제외한다.
   */
  static void writeDailyTracks(Path out, SkewedPicker users, SkewedPicker tracks, Random r) throws IOException {
    int otherDays = DAYS - 1;
    int rest = DAILY_TOTAL - DAILY_ANCHOR;
    int base = rest / otherDays;
    int remainder = rest % otherDays;
    long id = ID_BASE + 1;
    int total = 0;
    try (BufferedWriter w = open(out, "daily_track.csv")) {
      for (int d = 0; d < DAYS; d++) {
        LocalDate date = ANCHOR.minusDays(d);
        int count = (d == 0) ? DAILY_ANCHOR : base + (d - 1 < remainder ? 1 : 0);
        Set<Long> usersOfDay = new HashSet<>();
        while (usersOfDay.size() < count) {
          long userId = users.pick(r);
          if (!usersOfDay.add(userId)) continue; // 같은 날 같은 사용자면 다시
          String time = randomTime(date, date, r);
          line(w, id++, time, date, time, tracks.pick(r), userId, EMOTIONS[r.nextInt(EMOTIONS.length)]);
          total++;
        }
      }
    }
    report("daily_track", total);
    System.out.printf("  - 기준일 %s: %d건, 나머지 하루 평균 %.1f건%n", ANCHOR, DAILY_ANCHOR, (double) rest / otherDays);
  }

  // ---------------- 도우미 ----------------

  static long[] sequence(long from, int count) {
    long[] a = new long[count];
    for (int i = 0; i < count; i++) a[i] = from + i;
    return a;
  }

  static void shuffle(long[] a, Random r) { // Fisher-Yates
    for (int i = a.length - 1; i > 0; i--) {
      int j = r.nextInt(i + 1);
      long tmp = a[i];
      a[i] = a[j];
      a[j] = tmp;
    }
  }

  /** 두 ID를 하나의 long으로 묶는다. 두 번째 ID는 2^21(약 209만) 미만이어야 한다 */
  static long pairKey(long a, long b) {
    return (a << 21) | b;
  }

  /** 비트가 0인(아직 안 쓴) 템플릿 중 k번째의 위치 */
  static int nthFreeBit(int mask, int k) {
    for (int t = 0; t < TEMPLATES; t++) {
      if ((mask & (1 << t)) == 0 && k-- == 0) return t;
    }
    throw new IllegalStateException("남은 템플릿 없음");
  }

  /** from 00:00:00 ~ to 23:59:59 사이의 무작위 시각 */
  static String randomTime(LocalDate from, LocalDate to, Random r) {
    long days = to.toEpochDay() - from.toEpochDay() + 1;
    long seconds = (long) (r.nextDouble() * days * 86_400);
    return LocalDateTime.of(from, java.time.LocalTime.MIDNIGHT).plusSeconds(seconds).format(DT);
  }

  static BufferedWriter open(Path out, String name) throws IOException {
    return Files.newBufferedWriter(out.resolve(name), StandardCharsets.UTF_8);
  }

  /** 값에 쉼표가 없으므로 따옴표 없이 쉼표로 잇고, 줄 끝은 \n */
  static void line(BufferedWriter w, Object... values) throws IOException {
    for (int i = 0; i < values.length; i++) {
      if (i > 0) w.write(',');
      w.write(String.valueOf(values[i]));
    }
    w.write('\n');
  }

  static void report(String table, int rows) {
    System.out.printf("%-16s %,d행%n", table, rows);
  }
}
