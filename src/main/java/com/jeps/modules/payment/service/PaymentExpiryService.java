package com.jeps.modules.payment.service;

import com.jeps.modules.payment.repository.PaymentRepository;
import com.jeps.modules.coin.service.CoinService;
import com.jeps.modules.payment.entity.Payment;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PaymentExpiryService {

    private final PaymentRepository paymentRepository;
    private final CoinService coinService;

    @Scheduled(fixedDelayString = "${payment.expiry-sweep-interval-ms:30000}")
    @Transactional
    public void expirePendingPayments() {
        expirePendingPaymentsBefore(LocalDateTime.now());
    }

    @Transactional
    public int expirePendingPaymentsBefore(LocalDateTime cutoff) {
        List<Payment> expired = new ArrayList<>();
        expired.addAll(paymentRepository.findByStatusAndExpiresAtLessThanEqual("PENDING", cutoff));
        expired.addAll(paymentRepository.findByStatusAndExpiresAtIsNull("PENDING"));

        int count = paymentRepository.expirePendingPaymentsBefore(cutoff);
        for (Payment candidate : expired) {
            paymentRepository.findById(candidate.getId()).ifPresent(payment -> {
                if ("EXPIRED".equalsIgnoreCase(payment.getStatus())) {
                    coinService.expirePaymentReservation(payment.getId());
                }
            });
        }
        return count;
    }
}
