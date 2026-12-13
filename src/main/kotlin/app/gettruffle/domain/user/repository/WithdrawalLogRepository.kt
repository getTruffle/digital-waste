package app.gettruffle.domain.user.repository

import app.gettruffle.domain.user.entity.WithdrawalLog
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface WithdrawalLogRepository : JpaRepository<WithdrawalLog, UUID> {
    @Modifying
    @Query(
        value = """
            delete from withdrawal_log
            where id in (select id from withdrawal_log where deleted_at < :cutoff limit :limit)
        """,
        nativeQuery = true,
    )
    fun deleteDeletedBefore(
        cutoff: Instant,
        limit: Int,
    ): Int
}
