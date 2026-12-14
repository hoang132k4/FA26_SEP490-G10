package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAnswer;
import com.jeps.modules.battle.entity.BattleMatch;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Collection;

@Repository
@RequiredArgsConstructor
public class BattleAnswerRepository {
    private final BattleMatchRepository matchRepository;
    private final BattleMatchPlayerRepository playerRepository;
    private final BattleQuestionRepository questionRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public Optional<BattleAnswer> findByMatchIdAndBattleQuestionIdAndUserId(
            Long matchId, Long questionId, Long userId) {
        return entityManager.createQuery("""
                select a from BattleAnswer a
                where a.matchId = :matchId and a.battleQuestionId = :questionId
                  and a.userId = :userId
                """, BattleAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("questionId", questionId)
                .setParameter("userId", userId)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<BattleAnswer> findByMatchIdAndLegacyAnswerId(Long matchId, Long legacyAnswerId) {
        return entityManager.createQuery("""
                select a from BattleAnswer a
                where a.matchId = :matchId and a.answerId = :legacyAnswerId
                """, BattleAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("legacyAnswerId", legacyAnswerId)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchIdAndBattleQuestionId(Long matchId, Long questionId) {
        return entityManager.createQuery("""
                select a from BattleAnswer a
                where a.matchId = :matchId and a.battleQuestionId = :questionId
                order by a.submittedAt, a.id
                """, BattleAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("questionId", questionId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchIdAndUserId(Long matchId, Long userId) {
        return entityManager.createQuery("""
                select a from BattleAnswer a
                where a.matchId = :matchId and a.userId = :userId
                order by a.submittedAt, a.id
                """, BattleAnswer.class)
                .setParameter("matchId", matchId)
                .setParameter("userId", userId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchId(Long matchId) {
        return entityManager.createQuery("""
                select a from BattleAnswer a
                where a.matchId = :matchId
                order by a.submittedAt, a.id
                """, BattleAnswer.class)
                .setParameter("matchId", matchId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleAnswer> findByMatchIdIn(Collection<Long> matchIds) {
        if (matchIds.isEmpty()) return List.of();
        return entityManager.createQuery("""
                select a from BattleAnswer a
                where a.matchId in :matchIds
                order by a.matchId, a.submittedAt, a.id
                """, BattleAnswer.class)
                .setParameter("matchIds", matchIds)
                .getResultList();
    }

    @Transactional
    public BattleAnswer save(BattleAnswer answer, BattleMatch match) {
        if (!Objects.equals(answer.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("Answer and Battle match IDs must match.");
        }
        matchRepository.findForUpdateByMatchId(match.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        if (playerRepository.findByMatchIdAndUserId(match.getMatchId(), answer.getUserId()).isEmpty()) {
            throw new IllegalArgumentException("Battle answer user is not a player in this match.");
        }
        if (questionRepository.findByMatchIdAndBattleQuestionId(
                match.getMatchId(), answer.getBattleQuestionId()).isEmpty()) {
            throw new IllegalArgumentException("Battle answer question is not part of this match.");
        }

        BattleAnswer existing = findByMatchIdAndBattleQuestionIdAndUserId(
                match.getMatchId(), answer.getBattleQuestionId(), answer.getUserId()).orElse(null);
        if (existing == null && answer.getAnswerId() != null) {
            existing = findByMatchIdAndLegacyAnswerId(match.getMatchId(), answer.getAnswerId()).orElse(null);
        }
        if (existing != null && (!Objects.equals(existing.getUserId(), answer.getUserId())
                || !Objects.equals(existing.getBattleQuestionId(), answer.getBattleQuestionId()))) {
            throw new IllegalArgumentException("Legacy answer ID already belongs to another answer.");
        }
        if (existing != null && answer.getAnswerId() != null
                && existing.getAnswerId() != null
                && !Objects.equals(existing.getAnswerId(), answer.getAnswerId())) {
            throw new IllegalArgumentException("Battle answer cannot change its legacy ID.");
        }
        if (existing == null) {
            if (answer.getAnswerId() == null) {
                Long latestLegacyId = entityManager.createQuery("""
                        select max(a.answerId) from BattleAnswer a where a.matchId = :matchId
                        """, Long.class)
                        .setParameter("matchId", match.getMatchId())
                        .getSingleResult();
                answer.setAnswerId(latestLegacyId == null ? 1L : latestLegacyId + 1L);
            }
            entityManager.persist(answer);
        } else {
            if (answer.getAnswerId() == null) answer.setAnswerId(existing.getAnswerId());
            answer.setId(existing.getId());
            entityManager.merge(answer);
        }
        entityManager.flush();
        return answer;
    }
}
