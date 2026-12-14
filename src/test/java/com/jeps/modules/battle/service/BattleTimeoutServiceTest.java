package com.jeps.modules.battle.service;

import com.jeps.modules.battle.repository.BattleMatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

@ExtendWith(MockitoExtension.class)
class BattleTimeoutServiceTest {
    @Mock
    private BattleMatchRepository matchRepository;
    @Mock
    private BattleService battleService;
    @InjectMocks
    private BattleTimeoutService timeoutService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(timeoutService,"batchSize",100);
    }

    @Test
    void onlyRequestsAndProcessesOneBoundedBatchOfDatabaseSelectedExpiredMatches() {
        BattleMatchRepository.MatchDeadlineCandidate timedOutMatch=mock(
                BattleMatchRepository.MatchDeadlineCandidate.class);
        when(timedOutMatch.getMatchId()).thenReturn(32L);
        when(matchRepository.findDueMatchCandidatesByStatus(
                eq(BattleStatus.Match.IN_PROGRESS),any(OffsetDateTime.class),any(Pageable.class)))
                .thenReturn(List.of(timedOutMatch));

        timeoutService.finalizeTimedOutMatches();

        verify(battleService).finalizeTimedOutMatch(32L);
        org.mockito.ArgumentCaptor<Pageable> pageable =
                org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(matchRepository).findDueMatchCandidatesByStatus(
                eq(BattleStatus.Match.IN_PROGRESS),any(OffsetDateTime.class),pageable.capture());
        org.junit.jupiter.api.Assertions.assertEquals(100,pageable.getValue().getPageSize());
    }
}
