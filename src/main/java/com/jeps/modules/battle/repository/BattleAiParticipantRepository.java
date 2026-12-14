package com.jeps.modules.battle.repository;

import com.jeps.modules.battle.entity.BattleAiParticipant;
import com.jeps.modules.battle.entity.BattleMatch;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class BattleAiParticipantRepository {
    private final BattleMatchRepository matchRepository;

    @Transactional(readOnly = true)
    public Optional<BattleAiParticipant> findByMatchId(Long matchId) {
        return matchRepository.findById(matchId)
                .stream()
                .flatMap(match -> participants(match).stream())
                .findFirst();
    }

    @Transactional
    public BattleAiParticipant save(BattleAiParticipant participant, BattleMatch match) {
        if (!java.util.Objects.equals(participant.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("AI participant and Battle match IDs must match.");
        }
        if (participant.getAiParticipantId() == null) {
            participant.setAiParticipantId(1L);
        }
        List<BattleAiParticipant> participants = new ArrayList<>(participants(match));
        participants.removeIf(existing ->
                participant.getAiParticipantId().equals(existing.getAiParticipantId()));
        participants.add(participant);
        match.setAiParticipantsData(participants);
        matchRepository.saveAndFlush(match);
        return participant;
    }

    @Transactional
    public BattleAiParticipant saveAnswerProgress(
            BattleAiParticipant participant, BattleMatch match) {
        if (!java.util.Objects.equals(participant.getMatchId(), match.getMatchId())) {
            throw new IllegalArgumentException("AI participant and Battle match IDs must match.");
        }
        if(participant.getAiParticipantId()==null) {
            participant.setAiParticipantId(1L);
        }
        List<BattleAiParticipant> participants=new ArrayList<>(participants(match));
        participants.removeIf(existing->participant.getAiParticipantId()
                .equals(existing.getAiParticipantId()));
        participants.add(participant);
        match.setAiParticipantsData(participants);
        matchRepository.saveAndFlush(match);
        return participant;
    }

    private static List<BattleAiParticipant> participants(BattleMatch match) {
        return match.getAiParticipantsData() == null ? List.of() : match.getAiParticipantsData();
    }
}
