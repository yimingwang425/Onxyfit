package com.yxw1268.fyp.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.repository.OtpRecordRepository;
import com.yxw1268.fyp.service.OtpService.Purpose;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class OtpServiceIT {

    @Autowired
    private OtpService otpService;

    @Autowired
    private OtpRecordRepository records;

    @Test
    void anAddressIsForgottenOnceItsCodeExpired() {
        otpService.issueToken("gone@example.com", Purpose.REGISTER_TOKEN, Duration.ofMinutes(-1));
        String valid = otpService.issueToken("here@example.com", Purpose.REGISTER_TOKEN, Duration.ofMinutes(30));
        records.flush();
        otpService.deleteExpired();
        assertThat(records.findFirstByEmailAndPurposeOrderByExpiryTimeDesc("gone@example.com", "REGISTER_TOKEN")).isEmpty();
        assertThat(otpService.isTokenValid("here@example.com", Purpose.REGISTER_TOKEN, valid)).isTrue();
    }
}
