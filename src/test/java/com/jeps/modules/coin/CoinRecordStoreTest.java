package com.jeps.modules.coin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.coin.entity.CoinWallet;
import com.jeps.modules.coin.entity.JepsCoinRecord;
import com.jeps.modules.coin.repository.JepsCoinRecordRepository;
import com.jeps.modules.coin.service.CoinRecordStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.sql.DataSource;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CoinRecordStoreTest {
    @Mock private JepsCoinRecordRepository repository;
    @Mock private DataSource dataSource;

    private CoinRecordStore store;

    @BeforeEach
    void setUp() {
        store = new CoinRecordStore(repository, new ObjectMapper(), dataSource);
    }

    @Test
    void persistsSnakeCasePayloadWithBusinessIdAsLegacyId() {
        when(repository.findByRecordTypeAndLegacyId("WALLET", "42"))
                .thenReturn(Optional.empty());
        when(repository.save(any(JepsCoinRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));
        CoinWallet wallet = CoinWallet.builder()
                .walletId(42L)
                .userId(7L)
                .availableBalance(100L)
                .reservedBalance(0L)
                .lifetimeEarned(100L)
                .lifetimeSpent(0L)
                .version(0L)
                .build();

        store.save("WALLET", 42L, 7L, null, wallet);

        ArgumentCaptor<JepsCoinRecord> recordCaptor = ArgumentCaptor.forClass(JepsCoinRecord.class);
        verify(repository).save(recordCaptor.capture());
        JepsCoinRecord record = recordCaptor.getValue();
        assertEquals("WALLET", record.getRecordType());
        assertEquals("42", record.getLegacyId());
        assertEquals(7L, record.getUserId());
        assertEquals(42L, record.getPayload().path("wallet_id").asLong());
        assertFalse(record.getPayload().has("walletId"));
    }

    @Test
    void rejectsLegacyIdThatDiffersFromPayloadBusinessId() {
        CoinWallet wallet = CoinWallet.builder().walletId(41L).build();

        assertThrows(IllegalArgumentException.class,
                () -> store.save("WALLET", 42L, 7L, null, wallet));
    }
}
