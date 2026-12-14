package world.chakchak.domain.auth.service;

import world.chakchak.domain.auth.entity.VerificationPurpose;

public interface VerificationMailSender {

    void sendVerificationCode(String toEmail, VerificationPurpose purpose, String code);
}
