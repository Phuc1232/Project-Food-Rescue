// AC-01..26: RecordingAuthMailSender responsibility.
package com.foodrescue.backend.support

import com.foodrescue.backend.auth.TokenPurpose
import com.foodrescue.backend.auth.mail.AuthMailSender
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.*
import java.util.concurrent.CopyOnWriteArrayList
class RecordingAuthMailSender: AuthMailSender {
    /** [token] holds the mailed 6-digit code. */
    class Mail(val email: String,val purpose: TokenPurpose,val token: String)
    val messages=CopyOnWriteArrayList<Mail>()
    var fail=false
    override fun send(email: String,purpose: TokenPurpose,code: String) {
        if(fail) throw IllegalStateException("Simulated transport failure")
        messages.add(Mail(email,purpose,code))
        TestEvidenceCollector.recordMail(email,purpose.name)
    }
    fun token(email: String,purpose: TokenPurpose)=messages.last { it.email==email && it.purpose==purpose }.token
}
@TestConfiguration
class MailTestConfiguration {
    @Bean @Primary fun recordingMail()=RecordingAuthMailSender()
}
