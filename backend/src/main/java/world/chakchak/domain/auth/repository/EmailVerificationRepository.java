package world.chakchak.domain.auth.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import world.chakchak.domain.auth.entity.EmailVerification;
import world.chakchak.domain.auth.entity.VerificationPurpose;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, Long> {

    Optional<EmailVerification> findTopByEmailAndPurposeOrderByCreatedAtDescIdDesc(
            String email, VerificationPurpose purpose);
}
