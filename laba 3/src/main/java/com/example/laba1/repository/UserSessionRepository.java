
package com.example.laba1.repository;

import com.example.laba1.model.UserSession;
import com.example.laba1.model.SessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {

    Optional<UserSession> findByRefreshToken(String refreshToken);

    Optional<UserSession> findByAccessToken(String accessToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM UserSession s WHERE s.refreshToken = :refreshToken")
    Optional<UserSession> findByRefreshTokenForUpdate(
            @Param("refreshToken") String refreshToken
    );

    @Modifying
    @Query("UPDATE UserSession s SET s.status = :status WHERE s.id = :id")
    int updateStatus(
            @Param("id") UUID id,
            @Param("status") SessionStatus status
    );
}
