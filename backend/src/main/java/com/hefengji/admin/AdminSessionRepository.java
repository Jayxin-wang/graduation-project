package com.hefengji.admin;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
public interface AdminSessionRepository extends JpaRepository<AdminSession, String> {
    void deleteByExpiresAtBefore(Instant now);
}

