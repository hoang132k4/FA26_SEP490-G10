package com.jeps.modules.coin.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jeps.modules.coin.entity.JepsCoinRecord;
import com.jeps.modules.coin.repository.JepsCoinRecordRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class CoinRecordStore {
    private static final java.util.Map<String, String> ID_FIELDS = java.util.Map.of(
            "SYSTEM_CONFIG", "config_id",
            "WALLET", "wallet_id",
            "TRANSACTION", "transaction_id",
            "REWARD_RULE", "rule_id",
            "REWARD_EVENT", "reward_event_id",
            "RESERVATION", "reservation_id",
            "REDEMPTION", "redemption_id"
    );

    private final JepsCoinRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final DataSource dataSource;
    private boolean postgresDatabase;

    @PostConstruct
    void detectDatabaseProduct() {
        try (var connection = dataSource.getConnection()) {
            postgresDatabase = connection.getMetaData().getDatabaseProductName()
                    .toLowerCase(java.util.Locale.ROOT).contains("postgresql");
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not determine the JEPS Coin database product.", exception);
        }
    }

    public <T> Optional<T> find(String recordType, Long businessId, Class<T> payloadType) {
        return repository.findByRecordTypeAndLegacyId(recordType, legacyId(businessId))
                .map(record -> read(record.getPayload(), payloadType));
    }

    public <T> Optional<T> findForUpdate(String recordType, Long businessId, Class<T> payloadType) {
        return repository.findByRecordTypeAndLegacyIdForUpdate(recordType, legacyId(businessId))
                .map(record -> read(record.getPayload(), payloadType));
    }

    public <T> List<T> findAll(String recordType, Class<T> payloadType) {
        return repository.findAllByRecordTypeOrderByRecordIdAsc(recordType).stream()
                .map(record -> read(record.getPayload(), payloadType))
                .toList();
    }

    public <T> List<T> findAllByUser(String recordType, Long userId, Class<T> payloadType) {
        return repository.findAllByRecordTypeAndUserIdOrderByRecordIdAsc(recordType, userId).stream()
                .map(record -> read(record.getPayload(), payloadType))
                .toList();
    }

    public <T> Optional<T> findByUserForUpdate(String recordType, Long userId, Class<T> payloadType) {
        List<JepsCoinRecord> records =
                repository.findByRecordTypeAndUserIdForUpdate(recordType, userId);
        if (records.size() > 1) {
            throw new IllegalStateException("More than one " + recordType + " record exists for a user.");
        }
        return records.stream().findFirst()
                .map(record -> read(record.getPayload(), payloadType));
    }

    public <T> List<T> findAllByPayment(String recordType, Long paymentId, Class<T> payloadType) {
        return repository.findAllByRecordTypeAndPaymentIdOrderByRecordIdAsc(recordType, paymentId).stream()
                .map(record -> read(record.getPayload(), payloadType))
                .toList();
    }

    public <T> Optional<T> findByPaymentForUpdate(
            String recordType, Long paymentId, Class<T> payloadType) {
        List<JepsCoinRecord> records =
                repository.findByRecordTypeAndPaymentIdForUpdate(recordType, paymentId);
        if (records.size() > 1) {
            throw new IllegalStateException("More than one " + recordType + " record exists for a payment.");
        }
        return records.stream().findFirst()
                .map(record -> read(record.getPayload(), payloadType));
    }

    public Optional<com.jeps.modules.coin.entity.CoinTransaction> findTransactionByIdempotencyKey(
            String idempotencyKey) {
        if (postgresDatabase) {
            return repository.findTransactionByIdempotencyKey(idempotencyKey)
                    .map(record -> read(record.getPayload(),
                            com.jeps.modules.coin.entity.CoinTransaction.class));
        }
        return repository.findAllByRecordTypeOrderByRecordIdAsc("TRANSACTION").stream()
                .filter(record -> idempotencyKey.equals(
                        record.getPayload().path("idempotency_key").asText()))
                .findFirst()
                .map(record -> read(record.getPayload(),
                        com.jeps.modules.coin.entity.CoinTransaction.class));
    }

    public Long nextBusinessId(String recordType) {
        if (!ID_FIELDS.containsKey(recordType)) {
            throw new IllegalArgumentException("Unsupported JEPS Coin record type: " + recordType);
        }
        for (int attempt = 0; attempt < 16; attempt++) {
            long candidate = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
            if (!repository.existsByRecordTypeAndLegacyId(recordType, Long.toString(candidate))) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not allocate a unique JEPS Coin business ID.");
    }

    public <T> T save(
            String recordType, Long businessId, Long userId, Long paymentId, T payload) {
        String idField = ID_FIELDS.get(recordType);
        if (idField == null || businessId == null || payload == null) {
            throw new IllegalArgumentException("JEPS Coin records require a supported type, ID and payload.");
        }
        JsonNode payloadJson = objectMapper.valueToTree(payload);
        JsonNode payloadId = payloadJson.get(idField);
        if (payloadId == null || !Long.toString(businessId).equals(payloadId.asText())) {
            throw new IllegalArgumentException(
                    "JEPS Coin legacy_id must match payload " + idField + ".");
        }

        String legacyId = legacyId(businessId);
        JepsCoinRecord record = repository.findByRecordTypeAndLegacyId(recordType, legacyId)
                .orElseGet(JepsCoinRecord::new);
        if (record.getCreatedAt() == null) {
            record.setCreatedAt(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        }
        record.setRecordType(recordType);
        record.setLegacyId(legacyId);
        record.setUserId(userId);
        record.setPaymentId(paymentId);
        record.setPayload(payloadJson);
        record.setUpdatedAt(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        repository.save(record);
        return payload;
    }

    public <T> T saveAndFlush(
            String recordType, Long businessId, Long userId, Long paymentId, T payload) {
        T saved = save(recordType, businessId, userId, paymentId, payload);
        repository.flush();
        return saved;
    }

    private <T> T read(JsonNode payload, Class<T> payloadType) {
        return objectMapper.convertValue(payload, payloadType);
    }

    private String legacyId(Long businessId) {
        if (businessId == null) {
            throw new IllegalArgumentException("JEPS Coin business ID cannot be null.");
        }
        return Long.toString(businessId);
    }
}
