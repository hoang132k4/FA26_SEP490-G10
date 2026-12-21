package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleRoom;
import com.jeps.modules.battle.entity.BattleRoomPlayer;
import com.jeps.modules.battle.entity.BattleTeam;
import com.jeps.modules.battle.entity.BattleTeamMember;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class BattleRoomDirtyCheckTest {
    @Autowired EntityManager entityManager;

    @Test
    @DisplayName("Reading a room must not write it back: a stale poll would reopen a room whose match has started")
    void readingRoomDoesNotUpdateIt() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        BattleRoom room = BattleRoom.builder().roomCode("DIRTY1").hostUserId(1L).battleMode("1V1")
                .roomStatus("WAITING").maxPlayers(2).isPrivate(false).createdAt(now)
                .settings(Map.of("matchmaking", true, "jlptLevel", "N5"))
                .participantsData(List.of(BattleRoomPlayer.builder().roomId(1L).userId(1L)
                        .playerStatus("READY").joinedAt(now).readyAt(now).build()))
                .build();
        entityManager.persist(room);
        entityManager.flush();
        entityManager.clear();

        var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        assertThat(entityManager.find(BattleRoom.class, room.getRoomId()).getParticipantsData()).hasSize(1);
        entityManager.flush();
        assertThat(statistics.getEntityUpdateCount()).isZero();
    }

    @Test
    @DisplayName("Reading a team match must not write its team data back")
    void readingMatchDoesNotUpdateIt() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        BattleMatch match = BattleMatch.builder().battleMode("TEAM").matchStatus("IN_PROGRESS").questionCount(10)
                .durationSeconds(300).createdAt(now).matchConfig(Map.of("stateVersion", 1))
                .teamsData(List.of(BattleTeam.builder().teamId(1L).teamName("A").createdAt(now).build()))
                .teamMembersData(List.of(BattleTeamMember.builder().teamId(1L).userId(1L).joinedAt(now).build()))
                .build();
        entityManager.persist(match);
        entityManager.flush();
        entityManager.clear();

        var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        assertThat(entityManager.find(BattleMatch.class, match.getMatchId()).getTeamsData()).hasSize(1);
        entityManager.flush();
        assertThat(statistics.getEntityUpdateCount()).isZero();
    }
}
