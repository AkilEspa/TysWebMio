package edu.uclm.esi.tysweb.beusu.service;

import java.time.LocalDateTime;

import com.stripe.model.PaymentIntent;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.beusu.dao.UserDao;
import edu.uclm.esi.tysweb.beusu.model.AccountRole;
import edu.uclm.esi.tysweb.beusu.model.User;

@Service
public class RentalAccessService {
    public record Access(boolean paid, long amountInCents, String clientSecret) {}

    private final UserDao users;
    private final PaymentService payments;
    private final UsersService accounts;

    public RentalAccessService(UserDao users, PaymentService payments, UsersService accounts) {
        this.users = users;
        this.payments = payments;
        this.accounts = accounts;
    }

    @Transactional
    public Access prepare(String email) {
        return this.prepareFor(this.citizenForUpdate(email));
    }

    @Transactional
    public Access prepareRegistration(String token) {
        User user = this.pendingCitizen(token);
        Access access = this.prepareFor(user);
        if (access.paid()) this.accounts.activate(user);
        return access;
    }

    private Access prepareFor(User user) {
        if (user.hasPaidRentalAccess()) return status(true);

        String previous = user.getRentalAccessPaymentId();
        PaymentIntent payment = previous == null ? this.payments.prepareRentalAccess(user.getId(), null)
                : this.payments.retrieveRentalAccess(user.getId(), previous);
        if ("canceled".equals(payment.getStatus())) {
            payment = this.payments.prepareRentalAccess(user.getId(), payment.getId());
        }
        user.setRentalAccessPaymentId(payment.getId());

        if ("succeeded".equals(payment.getStatus())) {
            user.confirmRentalAccess(LocalDateTime.now());
            return status(true);
        }
        if ("processing".equals(payment.getStatus())) {
            return status(false);
        }
        return new Access(false, PaymentService.RENTAL_ACCESS_CENTS, payment.getClientSecret());
    }

    @Transactional
    public Access confirm(String email) {
        return this.confirmFor(this.citizenForUpdate(email));
    }

    @Transactional
    public Access confirmRegistration(String token) {
        User user = this.pendingCitizen(token);
        Access access = this.confirmFor(user);
        this.accounts.activate(user);
        return access;
    }

    private Access confirmFor(User user) {
        if (user.hasPaidRentalAccess()) return status(true);
        if (user.getRentalAccessPaymentId() == null || !"succeeded".equals(this.payments
                .retrieveRentalAccess(user.getId(), user.getRentalAccessPaymentId()).getStatus())) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Stripe todavía no ha confirmado la cuota de alta.");
        }
        user.confirmRentalAccess(LocalDateTime.now());
        return status(true);
    }

    private User pendingCitizen(String token) {
        User user = this.accounts.requirePendingConfirmation(token);
        if (user.getRole() != AccountRole.CITIZEN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La cuota de alta corresponde a cuentas ciudadanas.");
        }
        return user;
    }

    public static Access status(boolean paid) {
        return new Access(paid, PaymentService.RENTAL_ACCESS_CENTS, null);
    }

    private User citizenForUpdate(String email) {
        User user = this.users.findByEmailForUpdate(email);
        if (user == null || !user.getActivo() || user.getRole() != AccountRole.CITIZEN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La cuota de alta corresponde a cuentas ciudadanas.");
        }
        return user;
    }
}
