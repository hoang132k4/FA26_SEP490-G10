package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiParticipant;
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
public class BattleAiParticipantRepository {
    private final BattleMatchRepository matchRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public Optional<BattleAiParticipant> findByMatchId(Long matchId) {
        return entityManager.createQuery("""
                select p from BattleAiParticipant p
                where p.matchId = :matchId
                order by p.id
                """, BattleAiParticipant.class)
                .setParameter("matchId", matchId)
                .setMaxResults(1)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<BattleAiParticipant> findByMatchIdAndLegacyAiParticipantId(
            Long matchId, Long legacyAiParticipantId) {
        return entityManager.createQuery("""
                select p from BattleAiParticipant p
                where p.matchId = :matchId and p.aiParticipantId = :legacyAiParticipantId
                """, BattleAiParticipant.class)
                .setParameter("matchId", matchId)
                .setParameter("legacyAiParticipantId", legacyAiParticipantId)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleAiParticipant> findAllByMatchId(Long matchId) {
        return entityManager.createQuery("""
                select p from BattleAiParticipant p
                where p.matchId = :matchId
                order by p.id
                """, BattleAiParticipant.class)
                .setParameter("matchId", matchId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleAiParticipant> findAllByMatchIdIn(Collection<Long> matchIds) {
        if (matchIds.isEmpty()) return List.of();
        return entityManager.createQuery("""
                select p from BattleAiParticipant p
                where p.matchId in :matchIds
                order by p.matchId, p.id
                """, BattleAiParticipant.class)
                .setParameter("matchIds", matchIds)
                .getResultList();
    }

    @Transactional
    public BattleAiParticipant save(BattleAiParticipant participant, BattleMatch match) {
        return saveParticipant(participant, match);
    }

    @Transactional
    public BattleAiParticipant saveAnswerProgress(
            BattleAiParticipant participant, BattleMatch match) {
        return saveParticipant(participant, match);
    }

    private BattleAiParticipant saveParticipant(BattleAiParticipant participant, BattleMatch match) {
        if (!Objects.equals(participant.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("AI participant and Battle match IDs must match.");
        }
        matchRepository.findForUpdateByMatchId(match.getMatchId())
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));
        if (participant.getAiParticipantId() == null) {
            throw new IllegalArgumentException("Legacy AI participant ID is required.");
        }
        BattleAiParticipant existing = findByMatchIdAndLegacyAiParticipantId(
                match.getMatchId(), participant.getAiParticipantId()).orElse(null);
        if (existing == null) {
            entityManager.persist(participant);
        } else {
            participant.setId(existing.getId());
            entityManager.merge(participant);
        }
        entityManager.flush();
        return participant;
    }
}
