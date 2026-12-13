package app.gettruffle.domain.user.repository

import app.gettruffle.domain.user.entity.UserInterest
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.util.UUID

interface UserInterestRepository : JpaRepository<UserInterest, UUID> {
    fun findAllByUserIdOrderByCreatedAtAsc(userId: UUID): List<UserInterest>

    @Modifying
    @Query("delete from UserInterest i where i.userId = :userId")
    fun deleteAllOf(userId: UUID): Int
}
