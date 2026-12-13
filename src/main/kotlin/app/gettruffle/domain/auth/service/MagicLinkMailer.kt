package app.gettruffle.domain.auth.service

import app.gettruffle.domain.auth.config.AuthProperties
import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.global.mail.MailMessage
import app.gettruffle.global.mail.Mailer
import org.springframework.stereotype.Component

@Component
class MagicLinkMailer(
    private val mailer: Mailer,
    private val properties: AuthProperties,
) {
    fun send(
        to: String,
        link: String,
    ) {
        val minutes = properties.magicLink.ttl.toMinutes()
        mailer.send(
            MailMessage(
                to = to,
                subject = "Truffle 로그인 링크",
                text =
                    """
                    |아래 링크를 누르면 Truffle에 로그인합니다. 처음이라면 가입을 이어서 진행합니다.
                    |
                    |$link
                    |
                    |이 링크는 ${minutes}분 동안 한 번만 쓸 수 있습니다. 직접 요청하지 않았다면 이 메일을 무시하셔도 됩니다.
                    |
                    |${LegalNotices.UNOFFICIAL}
                    |${LegalNotices.AI_DISCLAIMER}
                    """.trimMargin(),
            ),
        )
    }
}
