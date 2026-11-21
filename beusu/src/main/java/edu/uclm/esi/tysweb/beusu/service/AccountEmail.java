package edu.uclm.esi.tysweb.beusu.service;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;

import jakarta.mail.MessagingException;

@Service
public class AccountEmail {
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountEmail.class);

    public record Delivery(String recipient, String subject, String text, String html) {}

    private final JavaMailSender sender;
    private final String from;

    public AccountEmail(JavaMailSender sender, @Value("${app.mail.from}") String from) {
        this.sender = sender;
        this.from = from;
    }

    @Async
    @TransactionalEventListener
    public void sendAfterCommit(Delivery delivery) {
        try {
            this.send(delivery);
        } catch (ResponseStatusException exception) {
            LOGGER.warn("No se pudo enviar un correo de cuenta ({})", exception.getCause().getClass().getSimpleName());
        }
    }

    public void send(Delivery delivery) {
        try {
            var message = this.sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, delivery.html() != null, StandardCharsets.UTF_8.name());
            helper.setFrom(this.from);
            helper.setTo(delivery.recipient());
            helper.setSubject(delivery.subject());
            if (delivery.html() == null) {
                helper.setText(delivery.text());
            } else {
                helper.setText(delivery.text(), delivery.html());
            }
            this.sender.send(message);
        } catch (MailException | MessagingException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo enviar el correo de confirmación. Vuelve a intentar el registro.", exception);
        }
    }
}
