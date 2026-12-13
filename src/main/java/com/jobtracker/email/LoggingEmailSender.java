package com.jobtracker.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    @Override
    public void send(EmailMessage message) {
        log.info("No RESEND_API_KEY set, so this email was logged instead of sent:\nTo: {}\nSubject: {}\n\n{}",
                message.to(), message.subject(), message.text());
    }
}
