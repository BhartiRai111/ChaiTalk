package com.chaitalk.auth;

import com.chaitalk.config.AppProps;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class OtpMailer {
    private static final Logger log = LoggerFactory.getLogger(OtpMailer.class);
    private final JavaMailSender mail;
    private final AppProps props;

    public OtpMailer(JavaMailSender mail, AppProps props) {
        this.mail = mail;
        this.props = props;
    }

    public void send(String to, String subject, String code) {
        try {
            SimpleMailMessage m = new SimpleMailMessage();
            m.setFrom(props.mailFrom());
            m.setTo(to);
            m.setSubject(subject);
            m.setText("Your ChaiTalk code is " + code + "\n\nIt expires in " + props.otp().ttlMinutes()
                    + " minutes. If you did not ask for it, ignore this email.");
            mail.send(m);
        } catch (Exception e) {
            // Do not leak whether mail delivery works to the caller; the user can request a new code.
            log.error("Could not send OTP mail to {}: {}", to, e.getMessage());
        }
    }
}
