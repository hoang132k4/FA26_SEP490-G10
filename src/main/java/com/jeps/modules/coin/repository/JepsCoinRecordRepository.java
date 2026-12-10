package com.jeps.modules.coin.repository;

import com.jeps.modules.coin.entity.JepsCoinRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface JepsCoinRecordRepository extends JpaRepository<JepsCoinRecord, Long> {
    Optional<JepsCoinRecord> findByRecordTypeAndLegacyId(String recordType, String legacyId);

    boolean existsByRecordTypeAndLegacyId(String recordType, String legacyId);

    @Query(value = """
            select * from jeps_coin
            where record_type = 'TRANSACTION'
              and payload ->> 'idempotency_key' = :idempotencyKey
            """, nativeQuery = true)
    Optional<JepsCoinRecord> findTransactionByIdempotencyKey(
            @Param("idempotencyKey") String idempotencyKey);

    List<JepsCoinRecord> findAllByRecordTypeOrderByRecordIdAsc(String recordType);

    List<JepsCoinRecord> findAllByRecordTypeAndUserIdOrderByRecordIdAsc(String recordType, Long userId);

    List<JepsCoinRecord> findAllByRecordTypeAndPaymentIdOrderByRecordIdAsc(
            String recordType, Long paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select record from JepsCoinRecord record
            where record.recordType = :recordType and record.legacyId = :legacyId
            """)
    Optional<JepsCoinRecord> findByRecordTypeAndLegacyIdForUpdate(
            @Param("recordType") String recordType, @Param("legacyId") String legacyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select record from JepsCoinRecord record
            where record.recordType = :recordType and record.userId = :userId
            order by record.recordId
            """)
    List<JepsCoinRecord> findByRecordTypeAndUserIdForUpdate(
            @Param("recordType") String recordType, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select record from JepsCoinRecord record
            where record.recordType = :recordType and record.paymentId = :paymentId
            order by record.recordId
            """)
    List<JepsCoinRecord> findByRecordTypeAndPaymentIdForUpdate(
            @Param("recordType") String recordType, @Param("paymentId") Long paymentId);
}
