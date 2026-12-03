package com.project.razorpay.operations_service.repository;

import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.Settlement;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SettlementRepository extends JpaRepository<Settlement, UUID> {
    @Query("""
            select s.id from Settlement s
            where s.status = :status and s.nextTransferRetryAt <= :now
            order by s.nextTransferRetryAt, s.id
            """)
    List<UUID> findTransferRetryIds(@Param("status") SettlementStatus status, @Param("now") LocalDateTime now,
                                    Pageable batch);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Settlement s where s.id = :settlementId")
    Optional<Settlement> findByIdForUpdate(@Param("settlementId") UUID settlementId);
}
