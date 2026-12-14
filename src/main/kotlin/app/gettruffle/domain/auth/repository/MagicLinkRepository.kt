package app.gettruffle.domain.auth.repository

import app.gettruffle.domain.auth.entity.MagicLink
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface MagicLinkRepository : JpaRepository<MagicLink, UUID> {
    fun findByTokenHash(tokenHash: ByteArray): MagicLink?

    fun findFirstByEmailOrderByCreatedAtDesc(email: String): MagicLink?

    fun countByEmailAndCreatedAtAfter(
        email: String,
        after: Instant,
    ): Long

    // Serialises link requests for one address, so the wait, the daily cap and "one open link" hold under races.
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtext(:email))) locked", nativeQuery = true)
    fun lockAddress(email: String): Long

    // Links issued up to the one just sent, that one aside; a newer one from a later request stays open.
    @Modifying
    @Query(
        "update MagicLink l set l.closedAt = :now where l.email = :email and l.id <> :sent " +
            "and l.createdAt <= :sentAt and l.usedAt is null and l.closedAt is null",
    )
    fun closeOpenBefore(
        email: String,
        sent: UUID,
        sentAt: Instant,
        now: Instant,
    ): Int

    // One conditional update, so two requests with the same token cannot both sign in.
    @Modifying
    @Query(
        "update MagicLink l set l.usedAt = :now " +
            "where l.tokenHash = :tokenHash and l.usedAt is null and l.closedAt is null and l.expiresAt > :now",
    )
    fun consume(
        tokenHash: ByteArray,
        now: Instant,
    ): Int

    @Modifying
    @Query(
        value = """
            delete from magic_link
            where id in (select id from magic_link where expires_at < :cutoff limit :limit)
        """,
        nativeQuery = true,
    )
    fun deleteExpiredBefore(
        cutoff: Instant,
        limit: Int,
    ): Int

    @Modifying
    @Query("delete from MagicLink l where l.email = :email")
    fun deleteAllOf(email: String): Int
}
