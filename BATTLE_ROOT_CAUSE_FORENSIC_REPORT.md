# JEPS Battle Arena — Báo cáo điều tra nguyên nhân gốc

## Kết luận tóm tắt

**Chưa có root cause nào được xác nhận bằng một trận tái hiện có đối chiếu đủ backend, PostgreSQL sau commit, WebSocket và giao diện.** Trong lượt điều tra này không có câu trả lời Battle được gửi, không có match/player record cụ thể được đọc, và không có trạng thái UI đã đăng nhập để đối chiếu. Vì vậy không điền số liệu giả cho bất kỳ mốc T0–T8 nào.

Các sự kiện đã xác nhận:

- Backend local đang chạy một tiến trình `com.jeps.JepsApplication` tại `http://localhost:8081`; tiến trình có kết nối tới Supabase pooler ở cổng PostgreSQL `5432`.
- Một kết nối JDBC **chỉ đọc** tới cùng hostname/cổng xác nhận PostgreSQL `17.11`, database `postgres`, schema `public`, role `postgres`. Đây là kết nối thăm dò riêng, không phải lấy metadata trực tiếp từ connection đang nằm trong Hikari pool của ứng dụng.
- Schema đang quan sát có đúng ba bảng `battle_rooms`, `battle_matches`, `battle_leaderboards`; dữ liệu Battle quan trọng nằm trong các cột JSONB của ba bảng này.
- Code hiện tại tách sự kiện animation `ANSWER_RESULT` khỏi snapshot HP `SCORE_UPDATE`. Đây là **cơ chế có thể tạo biểu hiện animation chạy nhưng HP chưa đổi nếu client không nhận/áp dụng snapshot**, nhưng chưa có bằng chứng sự kiện đó đã bị mất trong lần tái hiện của người dùng.
- Trạng thái source hiện tại và phiên bản class đã nạp vào JVM **chưa thể xác nhận là trùng nhau**: JVM khởi động trước thời điểm sửa source/class; Spring Boot DevTools có trong dependency nên có thể đã restart nội bộ, nhưng không có log runtime để chứng minh.

Không có file source/config/SQL nào được sửa trong quá trình điều tra; không có lệnh ghi dữ liệu DB nào được chạy. Deliverable duy nhất của lượt này là báo cáo này.

## 1. Runtime local và phiên bản đang chạy

| Thuộc tính | Quan sát |
|---|---|
| Workspace/repository | `C:\Users\tripl\Downloads\JEPS\FA26_SEP490-G10` |
| Git branch / commit | `develop` / `3af38f52310b7cb77e5b74bfd21086d4b9fcbba4` |
| Backend main class | `com.jeps.JepsApplication` |
| Tiến trình ứng dụng | PID `25328`; tiến trình Maven cha PID `6056` có goal `spring-boot:run` |
| JVM start | `2026-12-14T08:24:14.644+07:00` |
| Port / URL local | `8081` / `http://localhost:8081` |
| Profile Spring thực tế | **NOT OBSERVED**. Không có profile trong process arguments hoặc `sun.java.command`; JVM system properties không có `spring.profiles.active`. User trước đó yêu cầu chạy `supabase`; socket/config phù hợp với profile đó nhưng không chứng minh profile thực tế. |
| Database socket của JVM | 7 kết nối TCP established tới `65.0.195.55:5432`; DNS của hostname cấu hình `aws-0-ap-south-1.pooler.supabase.com` trỏ cùng địa chỉ. Không thấy socket backend tới PostgreSQL local. |
| Database metadata | PostgreSQL `17.11`, database `postgres`, `current_schema()=public`, `current_user=session_user=postgres`, server port `5432`. Được đọc bằng SELECT/JDBC riêng tới hostname/cổng trên, không phải bằng connection object của tiến trình Java. |
| URL trong `.env` | Host Supabase, cổng `6543`; khác cổng socket JVM (`5432`). `.env.local` không có biến datasource/profile. `application.yml` có document `supabase` với default cổng `5432` và document `local`; profile không thể xác nhận trực tiếp. Không ghi lại username/password/URL có credential. |
| Tiến trình backend cùng máy | Có một PID `JepsApplication` được xác nhận. Đây không chứng minh Railway chỉ chạy một replica. |
| Browser/WebSocket session | Các probe HTTP không có cookie tới `/battle`, `/actuator/health` và API state đều nhận `302` tới `/auth/login`. Không có phiên đăng nhập để tái hiện. Có hai loopback TCP peer tới cổng 8081 và nhiều tiến trình Edge, nhưng không thể suy ra số tab, user, STOMP session hoặc match từ các con số đó. **NOT OBSERVED**. |
| Phiên bản class thực sự được JVM nạp | JVM start lúc 08:24; `BattleServiceImpl.java` sửa lúc 08:39, class trong `target\classes` compile lúc 08:39; AI service tương tự. `spring-boot-devtools` là runtime dependency (`pom.xml:89–90`), nhưng không có log restart DevTools. Vì vậy chưa thể kết luận JVM đang chạy class cũ hay đã reload class mới. |

Thông tin cấu hình tham chiếu: [application.yml](./src/main/resources/application.yml#L2), các profile tại [application.yml](./src/main/resources/application.yml#L133) và [application.yml](./src/main/resources/application.yml#L150); main class tại [JepsApplication.java](./src/main/java/com/jeps/JepsApplication.java#L6).

### Git/worktree tại thời điểm bắt đầu điều tra

- `develop` đang behind `origin/develop` 6 commit.
- `git diff --stat`: 41 tracked files, 2,936 insertions và 3,616 deletions.
- `git status --porcelain`: 65 entry có sẵn: 34 tracked modified/added, 7 tracked deleted, 24 untracked.
- Báo cáo này chưa tồn tại trước lượt điều tra. Danh sách dưới đây là snapshot **trước khi tạo báo cáo**; các thay đổi này được giữ nguyên.

```text
D  README.md
M  pom.xml
M  src/main/java/com/jeps/modules/battle/config/BattleWebSocketAuthorizationInterceptor.java
D  src/main/java/com/jeps/modules/battle/config/BattleWebSocketSecurityConfig.java
M  src/main/java/com/jeps/modules/battle/controller/AiBattleController.java
M  src/main/java/com/jeps/modules/battle/controller/BattleController.java
M  src/main/java/com/jeps/modules/battle/dto/BattleAnswerResult.java
M  src/main/java/com/jeps/modules/battle/entity/BattleMatch.java
M  src/main/java/com/jeps/modules/battle/repository/BattleAiAnswerRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleAiParticipantRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleAnswerRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleLeaderboardRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleMatchPlayerRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleMatchRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleQuestionRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleRoomPlayerRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleRoomRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleTeamMemberRepository.java
M  src/main/java/com/jeps/modules/battle/repository/BattleTeamRepository.java
M  src/main/java/com/jeps/modules/battle/service/AiBattleService.java
M  src/main/java/com/jeps/modules/battle/service/AiOpponentStrategy.java
M  src/main/java/com/jeps/modules/battle/service/BattleConnectionService.java
M  src/main/java/com/jeps/modules/battle/service/BattleService.java
M  src/main/java/com/jeps/modules/battle/service/BattleTimeoutService.java
M  src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java
M  src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java
M  src/main/java/com/jeps/modules/coin/service/impl/CoinServiceImpl.java
M  src/main/java/com/jeps/modules/notification/service/NotificationService.java
M  src/main/java/com/jeps/modules/notification/service/impl/NotificationServiceImpl.java
M  src/main/java/com/jeps/modules/question/repository/QuestionRepository.java
M  src/main/resources/templates/pages/battle/arena.html
M  src/test/java/com/jeps/modules/battle/BattleConsolidatedPersistenceTest.java
M  src/test/java/com/jeps/modules/battle/repository/BattleAnswerRepositoryTest.java
M  src/test/java/com/jeps/modules/battle/service/impl/AiBattleServiceImplTest.java
M  src/test/java/com/jeps/modules/battle/service/impl/BattleServiceImplMatchmakingTest.java
M  src/test/java/com/jeps/modules/coin/CoinServiceImplTest.java
D  src/test/java/com/jeps/modules/flashcard/FlashcardServiceAndControllerUnitTest.java
D  src/test/java/com/jeps/modules/manager/lesson/ManagerLessonServiceUnitTest.java
D  src/test/java/com/jeps/modules/manager/lessons/ManagerLessonControllerTest.java
D  src/test/java/com/jeps/modules/quiz/ManagerQuizServiceTest.java
D  src/test/java/com/jeps/modules/quiz/QuizControllerTest.java
?? BATTLE_API_COMPATIBILITY.md
?? BATTLE_ARENA_AUDIT_AND_FIX_REPORT.md
?? BATTLE_BACKEND_ARCHITECTURE.md
?? BATTLE_BACKEND_REENGINEERING_REPORT.md
?? BATTLE_DATABASE_COMPATIBILITY.md
?? BATTLE_DATABASE_COMPATIBILITY_REPORT.md
?? BATTLE_DEPLOYMENT_AND_ROLLBACK.md
?? BATTLE_DEPLOYMENT_GUIDE.md
?? BATTLE_GAMEPLAY_SPECIFICATION.md
?? BATTLE_ROLLBACK_GUIDE.md
?? BATTLE_ROOT_CAUSE_REPORT.md
?? BATTLE_TEST_REPORT.md
?? database/
?? src/main/java/com/jeps/modules/battle/domain/
?? src/main/java/com/jeps/modules/battle/service/BattleQuestionOptionResolver.java
?? src/main/java/com/jeps/modules/battle/service/BattleRoundState.java
?? src/test/java/com/jeps/modules/battle/BattlePostgresIntegrationTest.java
?? src/test/java/com/jeps/modules/battle/config/
?? src/test/java/com/jeps/modules/battle/domain/
?? src/test/java/com/jeps/modules/battle/service/BattleQuestionOptionResolverTest.java
?? src/test/java/com/jeps/modules/battle/service/BattleRoundStateTest.java
?? src/test/java/com/jeps/modules/battle/service/BattleTimeoutServiceTest.java
?? src/test/java/com/jeps/modules/notification/NotificationServiceImplTest.java
?? src/test/resources/application-postgres-test.yml
```

## 2. Call graph thực tế

### PvP 1v1 và TEAM — người thật gửi đáp án

```text
arena.html option button
  -> submitAnswer(questionId, label)
  -> POST /api/battle/matches/{matchId}/answers
     application/x-www-form-urlencoded:
     battleQuestionId, answer, requestId
  -> BattleController.submitAnswer
  -> BattleServiceImpl.submitAnswer (@Transactional)
  -> lock battle_matches row, refresh aggregate
  -> validate match/member/status/current question/answer option
  -> BattleEngine.resolveAnswer / applyAnswer
  -> BattleAnswerRepository.save(..., match)
  -> BattleMatchPlayerRepository.saveAnswerStats(...)
  -> update team score; derive PvP/TEAM health from correct answers
  -> increment stateVersion, saveAndFlush
  -> transaction commit
  -> afterCommit publishes ANSWER_RESULT and SCORE_UPDATE
  -> REST result returned to submitter; browser updates own score/HP
  -> REST state refresh reloads question, scores and health
```

- UI và API: [arena.html](./src/main/resources/templates/pages/battle/arena.html#L1326), [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2392), [arena.html](./src/main/resources/templates/pages/battle/arena.html#L3146).
- Request/controller: [BattleController.java](./src/main/java/com/jeps/modules/battle/controller/BattleController.java#L121).
- Service transaction và validation: [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L581).
- Match-row lock: [BattleMatchRepository.java](./src/main/java/com/jeps/modules/battle/repository/BattleMatchRepository.java#L45).
- Answer, player JSONB write, score/health và event: [BattleAnswerRepository.java](./src/main/java/com/jeps/modules/battle/repository/BattleAnswerRepository.java#L20), [BattleMatchPlayerRepository.java](./src/main/java/com/jeps/modules/battle/repository/BattleMatchPlayerRepository.java#L61), [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L665).
- REST state/scores: [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L381), [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L450).

TEAM dùng cùng answer endpoint/service; khác biệt nằm ở map team member, cộng team score và quy tắc sức khỏe theo team. PvP/TEAM đều xác định câu hiện tại bằng các answer đã lưu cho player, không dựa vào counter client.

`requestId` nằm trong `answers_data` JSONB tại `answerSnapshot`; không phải cột riêng. Cặp `(matchId, battleQuestionId, userId)` được kiểm tra dưới khóa match. Cùng `requestId` trả lại kết quả đã lưu; answer đã có nhưng request ID khác hoặc không khớp bị trả `409`. Cơ chế này được thấy trong code, chưa được tái hiện qua HTTP trong lượt này.

### Battle với AI

```text
Human: cùng REST answer path ở trên
AI: @Scheduled processAiAnswers (fixed delay)
  -> lấy batch match ID theo keyset
  -> kiểm tra candidate
  -> TransactionTemplate cho từng match
  -> lock + refresh battle_matches
  -> kiểm tra lại IN_PROGRESS, lượt AI và answer đã tồn tại chưa
  -> tính đáp án / tiến độ AI
  -> ghi ai_answers_data + ai_participants_data JSONB
  -> clear persistence context, reload row đang khóa, tăng stateVersion
  -> commit -> afterCommit publish AI_ANSWER_RESULT
State: GET /api/battle/ai/matches/{id}/state
  -> clear persistence context, đọc JSONB, tính combat/HP/events từ answer records
  -> frontend áp dụng snapshot và combat events
```

Các điểm chính: [AiBattleController.java](./src/main/java/com/jeps/modules/battle/controller/AiBattleController.java#L40), [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L124), [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L428), [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L453), [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L527).

AI là scheduler/backend xử lý, không có browser request gửi đáp án AI. `BattleEngine` chỉ là rules helper cho chấm điểm, progress, combat và winner; controller/service vẫn giữ validation, lifecycle, persistence, transaction, reward và publish.

### Timeout, forfeit và finalization

- Timeout scheduler chạy mỗi 5 giây, lấy tối đa 100 match đã đến deadline bằng query có `Pageable`; từng match được đưa qua service kiểm tra lại dưới row lock. Browser cũng có thể gọi endpoint timeout khi đồng hồ hết hạn. [BattleTimeoutService.java](./src/main/java/com/jeps/modules/battle/service/BattleTimeoutService.java#L23), [BattleMatchRepository.java](./src/main/java/com/jeps/modules/battle/repository/BattleMatchRepository.java#L30), [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L763).
- AI scheduler chạy mỗi 1 giây, xử lý batch keyset; `synchronized` chỉ đồng bộ trong một JVM. Mỗi match vẫn được khóa và kiểm tra lại trong transaction riêng. [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L428).
- Leave/forfeit và disconnect grace gọi service trong các transaction có khóa match; lock và trạng thái `IN_PROGRESS` được kiểm tra trước khi finalize. [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L1160), [BattleConnectionService.java](./src/main/java/com/jeps/modules/battle/service/BattleConnectionService.java#L64).
- Finalize thường, timeout, forfeit và AI có các entry point riêng; các đường chính đều kiểm tra match status và cập nhật trạng thái cuối trước khi publish. [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L884), [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L1317), [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L618).
- Không thấy `Thread.sleep` hoặc tạo thread vô hạn trong các scheduler path đã truy vết.

## 3. JSONB và database

### Schema PostgreSQL quan sát được

`information_schema` xác nhận chỉ có ba bảng `battle_%` trong schema `public`:

| Bảng | JSONB columns liên quan |
|---|---|
| `battle_rooms` | `settings`, `participants_data` |
| `battle_matches` | `match_config`, `players_data`, `teams_data`, `team_members_data`, `questions_data`, `answers_data`, `ai_participants_data`, `ai_answers_data` |
| `battle_leaderboards` | Không có JSONB column |

Ba bảng hiện có và các kiểu JSONB được ánh xạ trong [BattleMatch.java](./src/main/java/com/jeps/modules/battle/entity/BattleMatch.java#L16). Không thấy bảng `battle_answers` riêng trong database đang quan sát. Không truy vấn các row gameplay hoặc thông tin cá nhân.

`battle_matches` JSONB payload theo entity hiện tại:

| Cột | Nội dung quan sát từ model/code |
|---|---|
| `match_config` | `roundLifecycle`, `currentQuestionIndex`, `questionStartedAt`, `stateVersion`, `playerQuestionIds` |
| `players_data` | user, score, đúng/sai/chưa trả lời, rank, player status và timestamp |
| `teams_data`, `team_members_data` | team aggregate và quan hệ player/team |
| `questions_data` | question ID/order, prompt/options/correct-answer snapshots, points |
| `answers_data` | user/question, `answerSnapshot` (label/requestId), isCorrect, points, response time, submittedAt |
| `ai_participants_data` | AI profile, score/counters/status/seed/timestamps |
| `ai_answers_data` | AI/question, label, isCorrect, points, response time, submittedAt |

HP **không được lưu thành field HP trong `BattleMatchPlayer`**. PvP/TEAM health được tính lại từ tập câu trả lời đúng; AI health/combat events được tính từ answer records có thứ tự thời gian. [BattleEngine.java](./src/main/java/com/jeps/modules/battle/domain/engine/BattleEngine.java#L36), [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L538), [AiBattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/AiBattleServiceImpl.java#L705).

`match_config.currentQuestionIndex` được initialize ở 0. Không có lời gọi production nào tới `BattleRoundState.advance`; endpoint state tính index từ answer records. Do đó giá trị cursor trong config không phải nguồn index authoritative hiện tại. [BattleRoundState.java](./src/main/java/com/jeps/modules/battle/service/BattleRoundState.java#L14), [BattleServiceImpl.java](./src/main/java/com/jeps/modules/battle/service/impl/BattleServiceImpl.java#L780).

### Kiểm tra hành vi persistence

| Câu hỏi | Bằng chứng code/schema | Kết quả điều tra |
|---|---|---|
| Hibernate ghi đè JSONB từ snapshot cũ? | Service khóa `BattleMatch` bằng `PESSIMISTIC_WRITE`, gọi refresh trước khi cập nhật; repository thay list JSONB trên aggregate đó và `saveAndFlush`. | Không thấy đường ghi JSONB native riêng trong các path đã truy. Cách làm này giảm stale write trong cùng match; chưa kiểm chứng bằng concurrent PostgreSQL answer test trong lượt này. |
| Native SQL cập nhật JSONB trong khi entity còn managed? | Native query thấy được là chọn candidate scheduler và advisory lock leaderboard; không thấy native JSONB `UPDATE` trong path answer/AI. | Không có bằng chứng hiện tại về native JSONB update làm stale persistence context. |
| Flush nhưng chưa commit? | `saveAndFlush` xảy ra trong service `@Transactional`; transaction kết thúc sau khi service return. | Flush không được xem là commit. Publisher dùng `afterCommit`. |
| `clear/refresh` có thể mất thay đổi chưa flush? | Human answer/player writes flush aggregate. AI answer/progress repository flush; sau đó AI path `clear()` và reload match trước khi increment version. | Trình tự code hiện tại đã flush trước reload ở các path đọc được; không quan sát live transaction để xác nhận. |
| Có khóa row thật không? | `@Lock(PESSIMISTIC_WRITE)` trên query match ID; service gọi trong transaction. | Có khóa JPA row theo khai báo. Không chạy trace lock/concurrency trên DB thật ở lượt này. |
| Có publish trước commit không? | `BattleServiceImpl.publish` và AI publisher đăng ký `TransactionSynchronization.afterCommit`. | Publish sau commit khi Spring transaction synchronization đang hoạt động. |
| Có zero-row native update được báo thành công không? | Không có native JSONB update trong path trả lời đã truy. | Không áp dụng cho đường này. |
| Fresh connection đọc lại answer sau commit? | State endpoints dùng transaction mới/GET; code state đọc aggregate JSONB. | **NOT OBSERVED** với câu trả lời thực tế; đây là một trong các kiểm chứng còn thiếu. |

Live indexes lấy từ `pg_indexes` (chỉ SELECT):

- `battle_matches`: primary key `match_id`; `idx_battle_match_status(match_status, created_at DESC)`; `idx_battle_matches_room(room_id)`; các GIN index cho JSONB.
- `battle_rooms`: primary key `room_id`, unique `room_code`, status/host/participants indexes.
- `battle_leaderboards`: primary key; `idx_battle_leaderboard_rank`; `idx_battle_leaderboards_user`; unique index period gồm `uq_battle_leaderboard_period` và `uq_battle_leaderboard_period_safe`.
- **Không thấy index theo biểu thức deadline** (`started_at + duration_seconds`) trong index list đã đọc. Timeout query trả tối đa một page 100 record, nhưng `LIMIT`/`Pageable` không tự bảo đảm lượng row PostgreSQL phải scan/order cũng bị giới hạn. Đây là performance risk cần `EXPLAIN` trên staging; không phải root cause đã chứng minh cho symptom.
- AI query keyset dùng `match_status`, `room_id IS NULL`, `match_id > cursor`; có primary-key index và index status/room riêng nhưng không thấy index composite cho toàn predicate. Batch output bị giới hạn; chi phí scan ở quy mô lớn chưa đo.

Chỉ chạy metadata SELECT và count tổng hợp (`1` match IN_PROGRESS, `140` match tổng tại thời điểm probe). Không đọc ID/player của match đang chạy; không chạy INSERT/UPDATE/DELETE/ALTER/DROP/TRUNCATE hoặc migration.

## 4. WebSocket và frontend

### Contract và authorization

- SockJS endpoint: `/ws/battle`; simple broker local process cho `/topic` và `/queue`; application prefix `/app`. [BattleWebSocketConfig.java](./src/main/java/com/jeps/modules/battle/config/BattleWebSocketConfig.java#L17).
- Không có client-to-server Battle STOMP answer handler trong luồng đã truy; inbound `SEND` bị từ chối. Answer/timeout commands đi qua REST.
- CONNECT/SUBSCRIBE yêu cầu principal xác thực; room/match destination phải khớp membership. [BattleWebSocketAuthorizationInterceptor.java](./src/main/java/com/jeps/modules/battle/config/BattleWebSocketAuthorizationInterceptor.java#L27).
- Match event publisher phát sau commit tới `/topic/battle/match.{id}.event` và `/topic/battle/match.{id}.scores`. Cả hai answer events mang cùng `stateVersion` trong một lần xử lý.
- `acceptStateVersion` chỉ bỏ version **nhỏ hơn** version đã thấy, không loại version bằng nhau; vì vậy hai event cùng version không bị frontend loại chỉ vì cùng version. [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2352).

### Animation và HP là hai đường dữ liệu

1. Với đáp án đúng PvP, `ANSWER_RESULT` handler gọi `animatePvpSamuraiAttack`; payload này có `isCorrect`, question/user IDs và version nhưng không có `healthByUser`.
2. `SCORE_UPDATE` handler mới đọc `healthByUser` và gọi `updateDuelHealth`.
3. Riêng người gửi answer, HTTP result có `human_health`/`ai_health`, nên client đó cập nhật HP trực tiếp.
4. Một REST state snapshot cũng trả `scores[].health`; `renderScoreboard` -> `updatePvpSamuraiStage` áp dụng HP từ snapshot.
5. `JepsSamuraiScene.attack()` chỉ phát animation visual và dedupe theo event ID; HP được sửa bởi `updateDuelHealth`, không phải bởi animation. [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2101), [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2163), [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2917), [samurai-battle-scene.js](./src/main/resources/static/js/samurai-battle-scene.js#L152).

Điều kiện cần để biểu hiện “có animation nhưng HP chưa giảm” ở client PvP: client nhận/hiển thị event `ANSWER_RESULT` nhưng không nhận/áp dụng `SCORE_UPDATE` và chưa tải snapshot REST mới. `SCORE_UPDATE` được phát riêng; khi realtime hoạt động, PVP polling chỉ được bật định kỳ khi player hiện tại đã trả lời và đang đợi người khác. Nếu broker message bị mất trong khi connection vẫn được xem là sống, client đối thủ có thể không tự tải snapshot ngay. Đây là **cơ chế có thể có**, chưa quan sát được việc mất event. Nếu WebSocket reconnect thành công, callback tải lại REST snapshot; refresh browser cũng khôi phục từ state endpoint.

Có một đường có thể phát **animation trùng**: REST success gọi animation bằng ID `matchId:questionId:userId`; snapshot catch-up trong `updatePvpSamuraiStage` tạo ID `matchId:userId:correct:number`, khác ID nên `rememberEventId` không dedupe chéo hai đường. Trường hợp này phụ thuộc thứ tự subscribe/event/snapshot; không được tái hiện trong lượt này.

Reconnect/recovery theo code: connection thành công thì subscribe match và gọi lại REST state; lỗi kết nối bật polling fallback; `initializeBattle` đọc match ID từ URL và tải state khi mở/refresh. [arena.html](./src/main/resources/templates/pages/battle/arena.html#L1690), [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2725), [arena.html](./src/main/resources/templates/pages/battle/arena.html#L2961). State endpoint trả `Cache-Control: no-store`; JS cũng dùng `cache: no-store`.

`BattleConnectionService.activeSessions`, disconnect grace tokens và scheduled grace tasks là in-memory theo process. Reconnect và forfeit coordination không được chia sẻ qua nhiều replica; simple broker cũng không chia sẻ topic message qua instance. Trong local chỉ xác nhận một PID app; không tìm thấy Railway manifest/workflow hoặc replica configuration trong workspace. **Số replica Railway NOT OBSERVED**, không kết luận single-instance hay multi-instance deployment.

## 5. Timeline tái hiện và bảng đối chiếu

Không có user session đăng nhập trong probe HTTP nên không thể bắt đầu trận hai người thật. Không xác định/đọc match ID, user ID, question ID hoặc answer payload nào. Dòng active-match count trong DB không được dùng làm test vì không xác nhận đó là trận kiểm soát của người dùng.

| Mốc | Question index | Score A | Score B | HP A | HP B | DB committed | WS event | UI |
|---|---:|---:|---:|---:|---:|---|---|---|
| Không có lượt answer được kiểm soát; T0–T8 | NOT OBSERVED | NOT OBSERVED | NOT OBSERVED | NOT OBSERVED | NOT OBSERVED | NOT OBSERVED | NOT OBSERVED | NOT OBSERVED |

| Tình huống yêu cầu | Trạng thái |
|---|---|
| 1. Trả lời đúng | NOT PERFORMED |
| 2. Trả lời sai | NOT PERFORMED |
| 3. Gửi lại cùng requestId | NOT PERFORMED |
| 4. Hai người gửi gần đồng thời | NOT PERFORMED |
| 5. Refresh sau khi có điểm | NOT PERFORMED |
| 6. Reconnect WebSocket | NOT PERFORMED |
| 7. Đối thủ nhận đòn | NOT PERFORMED |
| 8. Kết thúc trận và tải lại kết quả | NOT PERFORMED |

### Quy trình tái hiện có kiểm soát cho lượt xác minh tiếp theo

1. Khởi chạy đúng một backend local; ghi PID, thời gian start, profile lấy từ log Spring (`The following 1 profile is active`) và port. Xác nhận source/class đã build trước khi bắt đầu trận.
2. Đăng nhập hai tài khoản thật trong hai browser profile độc lập; bắt đầu PvP 1v1. Không dùng match đang có sẵn hoặc ghi dữ liệu trực tiếp vào DB.
3. Trước mỗi answer, ghi T0: timezone timestamp, match ID đã mask, player A/B, question index/ID, score, HP, `stateVersion`.
4. T1 ghi DevTools Network request (URL, status, question ID, requestId đã mask); T2 breakpoint/log tại `BattleController.submitAnswer`; T3 sau validation/engine tính xong; T4 sau `saveAndFlush`; T5 sau commit; T6 trước/sau từng `convertAndSend`; T7 tại cả hai STOMP callbacks; T8 sau refresh.
5. Sau T5, dùng **read-only SELECT** ở staging/test DB hoặc state endpoint qua một request mới để so sánh `answers_data`, `players_data`, version, score và health; không in prompt/correct answer hoặc thông tin cá nhân.
6. Ghi chính xác lần đầu ba nguồn lệch nhau: REST response/event, committed DB snapshot, UI. Nếu chỉ event `ANSWER_RESULT` đến mà `.scores` không tới, giữ STOMP frame/network log đã loại session cookie/token.

Vị trí đề xuất breakpoint/log (không được thêm log trong lượt forensic): `BattleServiceImpl.submitAnswer` trước/sau `answerRepository.save` và `saveAnswerStats`; callback `publish` sau commit; `BattleServiceImpl.getMatchState`; hai handler `.event`/`.scores` và `loadServerQuestion`; `BattleConnectionService.onSubscribe/onDisconnect`. Chỉ ghi timestamp, IDs đã che, version, question index, score/HP và status; không ghi session cookie, credential, prompt hoặc đáp án.

## 6. Phát hiện và phân loại

| ID | Phát hiện | Mức độ | Bằng chứng / giới hạn |
|---|---|---|---|
| F1 | Đường animation và đường cập nhật HP của PvP tách biệt; mất/không áp dụng score snapshot có thể để animation hiển thị trong khi HP cũ. | **HIGH CONFIDENCE — suspected mechanism; chưa xác nhận root cause** | `ANSWER_RESULT` kích hoạt animation; `SCORE_UPDATE`/REST state cập nhật HP. Không có T6/T7 frame của trận lỗi để chứng minh event bị mất hoặc trễ. |
| F2 | Có khả năng animation đánh trùng khi REST fallback và snapshot catch-up dùng event ID khác nhau. | **HIGH CONFIDENCE — code path; chưa quan sát runtime** | Các key cụ thể khác nhau như mô tả ở mục 4; phụ thuộc thứ tự thực tế của WS và REST. |
| F3 | Backend source hiện tại có đường khôi phục question index/score/HP từ JSONB answer records; không thấy bằng chứng code hiện tại tự đặt score về 0 sau commit. | **CONFIRMED về code path; symptom NOT CONFIRMED** | PvP state derive index/scores/health từ answers; AI state clear context rồi đọc aggregate. Chưa có fresh-connection read của answer lỗi. |
| F4 | Runtime source/class version chưa khớp được xác nhận. | **CONFIRMED ambiguity; impact UNCONFIRMED** | JVM khởi động trước timestamp source/class; DevTools tồn tại nhưng không có log xác nhận reload. Có thể các lần test đã dùng runtime khác source đang xem, nhưng không đủ bằng chứng khẳng định. |
| F5 | Timeout selection có bounded result page nhưng không thấy deadline-expression index trong live schema. | **HIGH CONFIDENCE performance risk; không phải root cause symptom** | `PageRequest` 100; live match indexes không có deadline index. Chưa đo `EXPLAIN`/scan cost ở tải thực. |
| F6 | Multi-instance deployment có thể làm simple broker và in-memory session tracking không nhất quán. | **UNCONFIRMED deployment risk** | Local có một PID app; Railway replica count không có trong workspace/không truy cập được. Không áp nguyên nhân này cho lần tái hiện LOCAL. |
| F7 | PostgreSQL metadata/schema được đọc thật, nhưng hành vi answer JSONB/commit/lock chưa được kiểm chứng bằng trận thật hoặc integration test ở lượt này. | **CONFIRMED evidence boundary** | Chỉ thực hiện read-only metadata/schema/count query; không query answer/match rows. |

### Vì sao các lần sửa trước chưa đủ bằng chứng để loại trừ lỗi

- Các báo cáo trước ghi nhận aggregate JSONB refactor, row lock, requestId, after-commit publishing và H2 regressions. Điều đó kiểm tra logic/persistence ở test, nhưng không chứng minh một client đã nhận cả hai STOMP topic hoặc nhận đúng snapshot trong browser.
- Báo cáo trước cũng ghi PostgreSQL Testcontainers bị skip do Docker Engine không sẵn sàng; full suite có 1,998 tests với 56 failures, 54 errors và 6 skipped. Các số này được trích từ báo cáo cũ, **không chạy lại trong lượt forensic này**; đây không phải bằng chứng PostgreSQL answer commit đang đúng/sai.
- Chưa có một lần chạy cùng lúc với dữ liệu T1 request, T5 commit, T6/T7 event và T8 refresh. Do đó các lần sửa trước chưa loại trừ lỗi realtime/UI hoặc sai lệch giữa code đang chạy và source đang kiểm tra.

## 7. Những điểm chưa thể xác minh

1. Profile thực tế của JVM; chỉ biết profile `supabase` được người dùng yêu cầu và database socket phù hợp cổng Supabase `5432`.
2. Chính xác bytecode/classloader hiện tại đang dùng; cần log DevTools restart hoặc khởi động lại có kiểm soát sau khi người dùng cho phép.
3. Mốc đầu tiên mà question index, score hoặc HP sai trong một trận lỗi thật.
4. PostgreSQL committed answer/state sau một request answer thật, bao gồm read-after-commit trên connection/request mới.
5. Có hay không browser tab/session thứ hai trong trận; process count không thay thế STOMP session evidence.
6. WebSocket có miss, duplicate, delay hoặc reorder frame trong lần lỗi cụ thể.
7. Server restart/reconnect thực tế và trạng thái disconnect grace sau restart.
8. Railway replica count/deployment topology.
9. Timeout/AI query plan và performance dưới số lượng match lớn.

## 8. Thứ tự sửa đề xuất và acceptance tests

1. **Khóa phiên bản tái hiện:** xác nhận active profile và class runtime từ startup/DevTools log; tránh test nhầm process/artifact.
2. **Tái hiện đúng một PvP lỗi:** dùng hai tài khoản thật, thu thập T0–T8 ở bảng trên. Chưa sửa code trước khi xác định nguồn sai đầu tiên.
3. **Nếu lệch ở realtime:** kiểm tra delivery của cả `.event` và `.scores`; cân nhắc một cơ chế state snapshot/resync thống nhất cho event đúng, nhưng chỉ sau khi log chứng minh event nào bị thiếu. Giữ nguyên contract nếu chưa cần thay.
4. **Nếu lệch ở DB:** chạy integration test PostgreSQL/Testcontainers trên disposable DB cho answer + stats JSONB, concurrent answers, fresh transaction read-after-commit; không dùng H2 thay cho PostgreSQL evidence.
5. **Nếu chỉ lệch UI:** so sánh REST state version với event version và health snapshot; kiểm tra duplicate animation ID, refresh/reconnect, không suy ra HP từ animation.
6. **Sau khi xác định root cause:** chạy focused Battle tests, PostgreSQL tests, reconnect/state recovery tests, rồi full regression suite; phân loại failure ngoài Battle, không tắt test.

Acceptance tests bắt buộc sau khi sửa:

- PvP đúng/sai: mỗi answer chỉ được ghi một lần; question index tiến đúng một bước; score/counters và derived HP khớp `answers_data`.
- Cùng requestId được retry tuần tự và đồng thời: không tăng score/damage hai lần; response trả lại cùng kết quả; request ID khác cho cùng question bị từ chối.
- Hai player answer gần đồng thời: không mất JSONB update; state sau commit có cả hai answer và HP chính xác.
- Hai client nhận cùng authoritative HP; event answer có thể animate nhưng snapshot/event mất vẫn được resync; refresh/reconnect không đưa question/score/HP lùi.
- AI answer chạy cùng human answer: một AI turn/question; combat event, score và HP khớp committed JSONB.
- Timeout/answer race và forfeit/finalize race: match chỉ kết thúc một lần; finished match không bị xử lý lại.
- PostgreSQL test chạy thật và được ghi riêng khỏi H2; test reconnect/server restart; tải kết quả sau finalization khớp DB.

## Kết luận cuối

- **Root cause nào đã xác định?** Chưa xác định root cause của symptom bằng bằng chứng tái hiện. Đã xác nhận code có đường animation tách khỏi HP snapshot, và có đường fallback có thể phát animation trùng.
- **Root cause nào chưa xác định?** Lý do thực tế khiến question không chuyển, score/HP không đồng bộ, event mất/trễ, và trạng thái class/profile đang chạy.
- **Cần thêm dữ liệu gì?** Một trận PvP local có hai người đăng nhập, frame Network/STOMP hai topic, response REST, fresh committed DB state sau commit, version/question/score/HP ở T0–T8; thêm log xác nhận active profile và classloader runtime.
- **Đủ bằng chứng để bắt đầu sửa chưa?** **Chưa đủ để sửa source một cách có căn cứ.** Đủ để ưu tiên tái hiện/đo đường `ANSWER_RESULT`–`SCORE_UPDATE` và kiểm tra đúng phiên bản runtime; không được tuyên bố lỗi đã sửa hoặc PostgreSQL gameplay đã được xác minh.
