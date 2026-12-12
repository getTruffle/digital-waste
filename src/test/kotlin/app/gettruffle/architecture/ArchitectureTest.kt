package app.gettruffle.architecture

import app.gettruffle.global.common.entity.BaseEntity
import app.gettruffle.global.error.ErrorCode
import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.JavaField
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.ResponseEntity
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class ArchitectureTest {
    private val classes: JavaClasses =
        ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .importPackages(ROOT)

    @Test
    fun `A-01 global은 domain에 의존하지 않는다`() {
        noClasses()
            .that()
            .resideInAPackage("$ROOT.global..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("$ROOT.domain..")
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-02 도메인 간 순환 의존이 없다`() {
        slices()
            .matching("$ROOT.domain.(*)..")
            .should()
            .beFreeOfCycles()
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-03 다른 도메인은 service와 dto로만 쓴다`() {
        slices()
            .matching("$ROOT.domain.(*)..")
            .should()
            .notDependOnEachOther()
            .ignoreDependency(
                DescribedPredicate.alwaysTrue(),
                DescribedPredicate.describe("service or dto") { target: JavaClass ->
                    target.packageName.endsWith(".service") || target.packageName.endsWith(".dto")
                },
            ).allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-04 controller는 repository와 client에 접근하지 않는다`() {
        noClasses()
            .that()
            .resideInAPackage("$ROOT.domain..controller..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("$ROOT.domain..repository..", "$ROOT.domain..client..")
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-05 controller는 엔티티를 다루지 않는다`() {
        noClasses()
            .that()
            .resideInAPackage("$ROOT.domain..controller..")
            .should()
            .dependOnClassesThat()
            .areAnnotatedWith(Entity::class.java)
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-06 역할별 클래스는 정해진 패키지에 둔다`() {
        classes()
            .that()
            .areAnnotatedWith(RestController::class.java)
            .should()
            .resideInAPackage("$ROOT.domain..controller..")
            .allowEmptyShould(true)
            .check(classes)
        classes()
            .that()
            .areAnnotatedWith(Entity::class.java)
            .should()
            .resideInAPackage("$ROOT.domain..entity..")
            .allowEmptyShould(true)
            .check(classes)
        classes()
            .that()
            .areAnnotatedWith(RestControllerAdvice::class.java)
            .should()
            .resideInAPackage("$ROOT.global.error..")
            .check(classes)
        classes()
            .that()
            .areAnnotatedWith(ConfigurationProperties::class.java)
            .should()
            .resideInAPackage("$ROOT..config..")
            .check(classes)
    }

    @Test
    fun `A-07 eligibility는 Spring과 JPA에 의존하지 않는다`() {
        noClasses()
            .that()
            .resideInAPackage("$ROOT.domain.eligibility..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework..", "jakarta.persistence..")
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-08 LLM SDK는 analysis client에서만 쓴다`() {
        noClasses()
            .that()
            .resideOutsideOfPackage("$ROOT.domain.analysis.client..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(*LLM_SDK_PACKAGES)
            .check(classes)
    }

    @Test
    fun `A-09 RestClient는 도메인 client에서만 쓴다`() {
        noClasses()
            .that()
            .resideOutsideOfPackage("$ROOT.domain..client..")
            .should()
            .dependOnClassesThat()
            .haveNameMatching("org\\.springframework\\.web\\.client\\.RestClient(\\$.*)?")
            .check(classes)
    }

    @Test
    fun `A-10 JavaMailSender는 global mail에서만 쓴다`() {
        noClasses()
            .that()
            .resideOutsideOfPackage("$ROOT.global.mail..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("org.springframework.mail.javamail..")
            .check(classes)
    }

    @Test
    fun `A-11 스케줄과 트랜잭션은 도메인 service에만 둔다`() {
        methods()
            .that()
            .areAnnotatedWith(Scheduled::class.java)
            .should()
            .beDeclaredInClassesThat()
            .resideInAPackage("$ROOT.domain..service..")
            .allowEmptyShould(true)
            .check(classes)
        methods()
            .that()
            .areAnnotatedWith(Transactional::class.java)
            .should()
            .beDeclaredInClassesThat()
            .resideInAPackage("$ROOT.domain..service..")
            .allowEmptyShould(true)
            .check(classes)
        classes()
            .that()
            .areAnnotatedWith(Transactional::class.java)
            .should()
            .resideInAPackage("$ROOT.domain..service..")
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-12 현재 시각은 Clock으로만 얻는다`() {
        noClasses()
            .should()
            .callMethod(Instant::class.java, "now")
            .orShould()
            .callMethod(LocalDate::class.java, "now")
            .orShould()
            .callMethod(LocalDateTime::class.java, "now")
            .check(classes)
    }

    @Test
    fun `A-13 service는 웹 타입을 쓰지 않는다`() {
        noClasses()
            .that()
            .resideInAPackage("$ROOT.domain..service..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("jakarta.servlet..")
            .orShould()
            .dependOnClassesThat()
            .belongToAnyOf(ResponseEntity::class.java)
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-14 역할별 이름 규칙을 지킨다`() {
        classes()
            .that()
            .areAnnotatedWith(RestController::class.java)
            .should()
            .haveSimpleNameEndingWith("Controller")
            .allowEmptyShould(true)
            .check(classes)
        classes()
            .that()
            .resideInAPackage("$ROOT.domain..repository..")
            .and()
            .areInterfaces()
            .should()
            .haveSimpleNameEndingWith("Repository")
            .orShould()
            .haveSimpleNameEndingWith("Totals")
            .allowEmptyShould(true)
            .check(classes)
        classes()
            .that()
            .areAnnotatedWith(ConfigurationProperties::class.java)
            .should()
            .haveSimpleNameEndingWith("Properties")
            .check(classes)
        classes()
            .that()
            .implement(ErrorCode::class.java)
            .and()
            .resideInAPackage("$ROOT.domain..")
            .should()
            .resideInAPackage("$ROOT.domain..exception..")
            .andShould()
            .haveSimpleNameEndingWith("ErrorCode")
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-15 뜻 없는 접미사를 클래스 이름에 쓰지 않는다`() {
        noClasses()
            .that()
            .areTopLevelClasses()
            .should()
            .haveSimpleNameEndingWith("Manager")
            .orShould()
            .haveSimpleNameEndingWith("Helper")
            .orShould()
            .haveSimpleNameEndingWith("Util")
            .orShould()
            .haveSimpleNameEndingWith("Utils")
            .orShould()
            .haveSimpleNameEndingWith("Impl")
            .orShould()
            .haveSimpleNameEndingWith("Info")
            .orShould()
            .haveSimpleNameEndingWith("Data")
            .check(classes)
    }

    @Test
    fun `A-16 엔티티는 BaseEntity를 상속하고 data class가 아니다`() {
        classes()
            .that()
            .areAnnotatedWith(Entity::class.java)
            .should()
            .beAssignableTo(BaseEntity::class.java)
            .andShould(notBeDataClass)
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-17 dto는 엔티티에 의존하지 않는다`() {
        noClasses()
            .that()
            .resideInAPackage("$ROOT.domain..dto..")
            .should()
            .dependOnClassesThat()
            .resideInAPackage("$ROOT.domain..entity..")
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `A-18 엔티티의 enum 필드는 이름으로 저장한다`() {
        fields()
            .that()
            .areDeclaredInClassesThat()
            .areAnnotatedWith(Entity::class.java)
            .and(enumTyped)
            .should(beStoredAsString)
            .allowEmptyShould(true)
            .check(classes)
    }

    private companion object {
        const val ROOT = "app.gettruffle"
        val LLM_SDK_PACKAGES =
            arrayOf(
                "com.anthropic..",
                "com.openai..",
                "dev.langchain4j..",
                "com.google.genai..",
                "org.springframework.ai..",
            )

        val notBeDataClass =
            object : ArchCondition<JavaClass>("not be a Kotlin data class") {
                override fun check(
                    item: JavaClass,
                    events: ConditionEvents,
                ) {
                    if (item.methods.any { it.name == "component1" }) {
                        events.add(SimpleConditionEvent.violated(item, "${item.name} is a data class"))
                    }
                }
            }

        val enumTyped: DescribedPredicate<JavaField> =
            DescribedPredicate.describe("enum typed") { field: JavaField -> field.rawType.isEnum }

        // An enum field without @Enumerated is stored as ORDINAL by JPA, so the annotation is required, not optional.
        val beStoredAsString =
            object : ArchCondition<JavaField>("be annotated with @Enumerated(EnumType.STRING)") {
                override fun check(
                    item: JavaField,
                    events: ConditionEvents,
                ) {
                    val stored =
                        item
                            .tryGetAnnotationOfType(Enumerated::class.java)
                            .map { it.value == EnumType.STRING }
                            .orElse(false)
                    if (!stored) {
                        events.add(
                            SimpleConditionEvent.violated(item, "${item.fullName} is not stored by name"),
                        )
                    }
                }
            }
    }
}
