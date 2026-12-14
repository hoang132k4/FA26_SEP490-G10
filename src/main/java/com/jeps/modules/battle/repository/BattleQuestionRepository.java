package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleQuestion;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class BattleQuestionRepository {
    private final BattleMatchRepository matchRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public List<BattleQuestion> findByMatchIdOrderByQuestionOrderAsc(Long matchId) {
        return entityManager.createQuery("""
                select q from BattleQuestion q
                where q.matchId = :matchId
                order by q.questionOrder asc, q.battleQuestionId asc
                """, BattleQuestion.class)
                .setParameter("matchId", matchId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleQuestion> findByMatchIdIn(Collection<Long> matchIds) {
        if (matchIds.isEmpty()) return List.of();
        return entityManager.createQuery("""
                select q from BattleQuestion q
                where q.matchId in :matchIds
                order by q.matchId, q.questionOrder asc, q.battleQuestionId asc
                """, BattleQuestion.class)
                .setParameter("matchIds", matchIds)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public Optional<BattleQuestion> findByMatchIdAndBattleQuestionId(Long matchId, Long questionId) {
        return entityManager.createQuery("""
                select q from BattleQuestion q
                where q.matchId = :matchId and q.battleQuestionId = :questionId
                """, BattleQuestion.class)
                .setParameter("matchId", matchId)
                .setParameter("questionId", questionId)
                .getResultStream()
                .findFirst();
    }

    @Transactional
    public BattleQuestion save(BattleQuestion question) {
        return saveAll(List.of(question)).get(0);
    }

    @Transactional
    public List<BattleQuestion> saveAll(List<BattleQuestion> questions) {
        if (questions.isEmpty()) return List.of();
        Long matchId = questions.get(0).getMatchId();
        matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));

        Set<Long> batchQuestionIds = new HashSet<>();
        for (BattleQuestion question : questions) {
            if (!Objects.equals(matchId, question.getMatchId())) {
                throw new IllegalArgumentException("All Battle questions must belong to the same match.");
            }
            if (question.getBattleQuestionId() == null) {
                if (question.getQuestionOrder() == null) {
                    throw new IllegalArgumentException("Battle question order is required.");
                }
                question.setBattleQuestionId(question.getQuestionOrder().longValue());
            }
            if (!batchQuestionIds.add(question.getBattleQuestionId())) {
                throw new IllegalArgumentException("Duplicate Battle question ID in the same match.");
            }
            BattleQuestion existing = findByMatchIdAndBattleQuestionId(matchId,
                    question.getBattleQuestionId()).orElse(null);
            if (existing == null) {
                entityManager.persist(question);
            } else {
                question.setId(existing.getId());
                entityManager.merge(question);
            }
        }
        entityManager.flush();
        return questions;
    }
}
