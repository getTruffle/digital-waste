package app.gettruffle.domain.user.repository

import app.gettruffle.domain.user.entity.WithdrawalLog
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface WithdrawalLogRepository : JpaRepository<WithdrawalLog, UUID> {
    @Modifying
    @Query("delete from WithdrawalLog w where w.deletedAt < :cutoff")
    fun deleteDeletedBefore(cutoff: Instant): Int
}
