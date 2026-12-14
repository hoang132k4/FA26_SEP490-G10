package com.jeps.modules.battle.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@Entity @Table(name = "battle_matches") @DynamicUpdate
public class BattleMatch {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name="match_id") private Long matchId;
    @Column(name="room_id") private Long roomId;
    @Column(name="battle_mode", nullable=false) private String battleMode;
    @Column(name="match_status", nullable=false) private String matchStatus;
    @Column(name="question_count", nullable=false) private Integer questionCount;
    @Column(name="duration_seconds", nullable=false) private Integer durationSeconds;
    @Column(name="started_at") private OffsetDateTime startedAt;
    @Column(name="ended_at") private OffsetDateTime endedAt;
    @Column(name="winner_user_id") private Long winnerUserId;
    @Column(name="winner_team_id") private Long winnerTeamId;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="match_config", nullable=false, columnDefinition="jsonb")
    private Map<String, Object> matchConfig;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="players_data", nullable=false, columnDefinition="jsonb")
    private List<BattleMatchPlayer> playersData = new ArrayList<>();
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="teams_data", nullable=false, columnDefinition="jsonb")
    private List<BattleTeam> teamsData = new ArrayList<>();
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="team_members_data", nullable=false, columnDefinition="jsonb")
    private List<BattleTeamMember> teamMembersData = new ArrayList<>();
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="questions_data", nullable=false, columnDefinition="jsonb")
    private List<BattleQuestion> questionsData = new ArrayList<>();
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="answers_data", nullable=false, columnDefinition="jsonb")
    private List<BattleAnswer> answersData = new ArrayList<>();
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="ai_participants_data", nullable=false, columnDefinition="jsonb")
    private List<BattleAiParticipant> aiParticipantsData = new ArrayList<>();
    @Builder.Default
    @JsonIgnore
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="ai_answers_data", nullable=false, columnDefinition="jsonb")
    private List<BattleAiAnswer> aiAnswersData = new ArrayList<>();
}
