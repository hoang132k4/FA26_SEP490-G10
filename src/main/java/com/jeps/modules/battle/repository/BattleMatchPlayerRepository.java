package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleMatch;
import com.jeps.modules.battle.entity.BattleMatchPlayer;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleMatchPlayerRepository {
    private final BattleMatchRepository matchRepository;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findByMatchId(Long matchId) {
        return entityManager.createQuery("""
                select p from BattleMatchPlayer p
                where p.matchId = :matchId
                order by p.joinedAt, p.userId
                """, BattleMatchPlayer.class)
                .setParameter("matchId", matchId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findByMatchIdIn(Collection<Long> matchIds) {
        if (matchIds.isEmpty()) return List.of();
        return entityManager.createQuery("""
                select p from BattleMatchPlayer p
                where p.matchId in :matchIds
                order by p.matchId, p.joinedAt, p.userId
                """, BattleMatchPlayer.class)
                .setParameter("matchIds", matchIds)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public Optional<BattleMatchPlayer> findByMatchIdAndUserId(Long matchId, Long userId) {
        return entityManager.createQuery("""
                select p from BattleMatchPlayer p
                where p.matchId = :matchId and p.userId = :userId
                """, BattleMatchPlayer.class)
                .setParameter("matchId", matchId)
                .setParameter("userId", userId)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findByUserId(Long userId) {
        return entityManager.createQuery("""
                select p from BattleMatchPlayer p
                where p.userId = :userId
                order by p.joinedAt desc, p.matchId desc
                """, BattleMatchPlayer.class)
                .setParameter("userId", userId)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<BattleMatchPlayer> findRecentFinishedByUserId(Long userId, Pageable pageable) {
        return entityManager.createQuery("""
                select p from BattleMatchPlayer p
                join BattleMatch m on m.matchId = p.matchId
                where p.userId = :userId
                  and m.matchStatus = 'FINISHED'
                  and m.endedAt is not null
                order by m.endedAt desc, m.matchId desc
                """, BattleMatchPlayer.class)
                .setParameter("userId", userId)
                .setFirstResult(Math.toIntExact(pageable.getOffset()))
                .setMaxResults(pageable.getPageSize())
                .getResultList();
    }

    @Transactional
    public BattleMatchPlayer save(BattleMatchPlayer player) {
        saveAll(List.of(player));
        return player;
    }

    @Transactional
    public BattleMatchPlayer saveAnswerStats(BattleMatchPlayer player) {
        return save(player);
    }

    @Transactional
    public List<BattleMatchPlayer> saveAll(List<BattleMatchPlayer> playersToSave) {
        if (playersToSave.isEmpty()) return List.of();
        Long matchId = playersToSave.get(0).getMatchId();
        matchRepository.findForUpdateByMatchId(matchId)
                .orElseThrow(() -> new IllegalStateException("Battle match does not exist."));

        for (BattleMatchPlayer player : playersToSave) {
            if (!Objects.equals(matchId, player.getMatchId())) {
                throw new IllegalArgumentException("All Battle players must belong to the same match.");
            }
            BattleMatchPlayer existing = findByMatchIdAndUserId(matchId, player.getUserId()).orElse(null);
            if (existing == null) {
                entityManager.persist(player);
            } else {
                player.setId(existing.getId());
                entityManager.merge(player);
            }
        }
        entityManager.flush();
        return playersToSave;
    }
}
