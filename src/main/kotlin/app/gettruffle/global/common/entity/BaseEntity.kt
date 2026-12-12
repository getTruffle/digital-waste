package app.gettruffle.global.common.entity

import jakarta.persistence.Column
import jakarta.persistence.Id
import jakarta.persistence.MappedSuperclass
import jakarta.persistence.PostLoad
import jakarta.persistence.PrePersist
import jakarta.persistence.Transient
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.springframework.data.domain.Persistable
import java.util.UUID

// Ids are assigned up front (UUIDv7), so "new" is tracked explicitly instead of by a null id.
@MappedSuperclass
abstract class BaseEntity :
    BaseTimeEntity(),
    Persistable<UUID> {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private val identifier: UUID = UuidVersion7Strategy.INSTANCE.generateUuid(null)

    @Transient
    private var persisted: Boolean = false

    override fun getId(): UUID = identifier

    override fun isNew(): Boolean = !persisted

    // PrePersist rather than PostPersist: isNew must flip inside persist(), or a delete before the flush is skipped.
    @PrePersist
    @PostLoad
    protected fun markPersisted() {
        persisted = true
    }
}
