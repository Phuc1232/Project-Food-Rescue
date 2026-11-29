// AC-13,17,24: SmtpAuthMailSender responsibility.
package com.foodrescue.backend.auth.mail

import com.foodrescue.backend.auth.*
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.stereotype.Component
import java.time.Duration
@Component
class SmtpAuthMailSender(private val sender: JavaMailSender,private val p: AuthProperties): AuthMailSender {
    override fun send(email: String,purpose: TokenPurpose,code: String) {
        val message=SimpleMailMessage()
        message.setFrom(p.mailFrom)
        message.setTo(email)
        val (subject, action, ttl) = when(purpose) {
            TokenPurpose.VERIFY_EMAIL -> Triple("Mã xác minh email FoodRescue", "xác minh email", p.verifyTtl)
            TokenPurpose.RESET_PASSWORD -> Triple("Mã đặt lại mật khẩu FoodRescue", "đặt lại mật khẩu", p.resetTtl)
            TokenPurpose.SET_PASSWORD -> Triple("Mã kích hoạt tài khoản nhân viên FoodRescue", "kích hoạt tài khoản nhân viên (Quên mật khẩu → nhập mã)", p.setupTtl)
        }
        message.subject=subject
        message.text="Mã $action của bạn: $code\nMã hết hạn sau ${describe(ttl)}. Không chia sẻ mã này với bất kỳ ai.\n"
        sender.send(message)
    }
    private fun describe(ttl: Duration) = if (ttl.toHours() >= 1 && ttl.toMinutesPart() == 0) "${ttl.toHours()} giờ" else "${ttl.toMinutes()} phút"
}
