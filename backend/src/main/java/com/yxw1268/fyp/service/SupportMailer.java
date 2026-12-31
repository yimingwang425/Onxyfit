package com.yxw1268.fyp.service;

import com.yxw1268.fyp.service.plan.Lang;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/** Says by email that a support message is waiting, never what it says: people write about their health there. */
@Component
public class SupportMailer {

    private final ResendMailClient mail;
    private final String staffEmail;
    private final String baseUrl;

    public SupportMailer(
        ResendMailClient mail,
        @Value("${app.support.email:}") String staffEmail,
        @Value("${jhipster.mail.base-url:https://onyx-fit.app}") String baseUrl
    ) {
        this.mail = mail;
        this.staffEmail = staffEmail;
        this.baseUrl = baseUrl;
    }

    @Async
    public void userWrote() {
        if (staffEmail.isBlank()) return;
        mail.send(staffEmail, "OnyxFit 客服：有新消息", "<p>有用户在等回复。</p><p><a href=\"" + baseUrl + "/admin\">打开管理后台</a></p>");
    }

    @Async
    public void staffReplied(String email, Lang lang) {
        String link = "<a href=\"" + baseUrl + "/support\">";
        mail.send(
            email,
            lang.pick("OnyxFit support replied", "OnyxFit 客服回复了你"),
            lang.pick(
                "<p>We've replied to your message.</p><p>" + link + "Read it in the app</a></p>",
                "<p>我们已回复你的消息。</p><p>" + link + "在应用里查看</a></p>"
            )
        );
    }
}
