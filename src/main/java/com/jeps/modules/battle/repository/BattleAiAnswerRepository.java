package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiAnswer;
import com.jeps.modules.battle.entity.BattleMatch;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleAiAnswerRepository {
    private final BattleMatchRepository matchRepository;
    private final BattleAiParticipantRepository participantRepository;
    private final BattleQuestionRepository questionRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public Optional<BattleAiAnswer> findByMatchIdAndBattleQuestionIdAndAiParticipantId(
            Long matchId, Long questionId, Long aiParticipantId) {
        return entityManager.createQuery("""
                select a from BattleAiAnswer a
                where a.matchId = :matchId and a.battleQuestionId = :questionId
                  and a.aiParticipantId = :aiParticipantId
                """, BattleAiAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("questionId", questionId)
                .setParameter("aiParticipantId", aiParticipantId)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<BattleAiAnswer> findByMatchIdAndLegacyAiAnswerId(
            Long matchId, Long legacyAiAnswerId) {
        return entityManager.createQuery("""
                select a from BattleAiAnswer a
                where a.matchId = :matchId and a.aiAnswerId = :legacyAiAnswerId
                """, BattleAiAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("legacyAiAnswerId", legacyAiAnswerId)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleAiAnswer> findByMatchIdAndAiParticipantId(Long matchId, Long aiParticipantId) {
        return entityManager.createQuery("""
                select a from BattleAiAnswer a
                where a.matchId = :matchId and a.aiParticipantId = :aiParticipantId
                order by a.submittedAt, a.id
                """, BattleAiAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("aiParticipantId", aiParticipantId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleAiAnswer> findByMatchId(Long matchId) {
        return entityManager.createQuery("""
                select a from BattleAiAnswer a
                where a.matchId = :matchId
                order by a.submittedAt, a.id
                """, BattleAiAnswer.class)
                .setParameter("matchId", matchId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleAiAnswer> findByMatchIdIn(Collection<Long> matchIds) {
        if (matchIds.isEmpty()) return List.of();
        return entityManager.createQuery("""
                select a from BattleAiAnswer a
                where a.matchId in :matchIds
                order by a.matchId, a.submittedAt, a.id
                """, BattleAiAnswer.class)
                .setParameter("matchIds", matchIds)
                .getResultList();
    }

    @Transactional
    public BattleAiAnswer save(BattleAiAnswer answer, BattleMatch match) {
        if (!Objects.equals(answer.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("AI answer and Battle match IDs must match.");
        }
        matchRepository.findForUpdateByMatchId(match.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        if (participantRepository.findByMatchIdAndLegacyAiParticipantId(
                match.getMatchId(), answer.getAiParticipantId()).isEmpty()) {
            throw new IllegalArgumentException("AI answer participant is not part of this match.");
        }
        if (questionRepository.findByMatchIdAndBattleQuestionId(
                match.getMatchId(), answer.getBattleQuestionId()).isEmpty()) {
            throw new IllegalArgumentException("AI answer question is not part of this match.");
        }

        BattleAiAnswer existing = findByMatchIdAndBattleQuestionIdAndAiParticipantId(
                match.getMatchId(), answer.getBattleQuestionId(), answer.getAiParticipantId()).orElse(null);
        if (existing == null && answer.getAiAnswerId() != null) {
            existing = findByMatchIdAndLegacyAiAnswerId(
                    match.getMatchId(), answer.getAiAnswerId()).orElse(null);
        }
        if (existing != null && (!Objects.equals(existing.getAiParticipantId(), answer.getAiParticipantId())
                || !Objects.equals(existing.getBattleQuestionId(), answer.getBattleQuestionId()))) {
            throw new IllegalArgumentException("Legacy AI answer ID already belongs to another answer.");
        }
        if (existing != null) return existing;

        if (answer.getAiAnswerId() == null) {
            Long latestLegacyId = entityManager.createQuery("""
                    select max(a.aiAnswerId) from BattleAiAnswer a where a.matchId = :matchId
                    """, Long.class)
                    .setParameter("matchId", match.getMatchId())
                    .getSingleResult();
            answer.setAiAnswerId(latestLegacyId == null ? 1L : latestLegacyId + 1L);
        }
        entityManager.persist(answer);
        entityManager.flush();
        return answer;
    }
}
