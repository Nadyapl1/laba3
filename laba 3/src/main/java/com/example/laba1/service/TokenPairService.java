package com.example.laba1.service;

import com.example.laba1.dto.TokenPairResponse;
import com.example.laba1.model.SessionStatus;
import com.example.laba1.model.User;
import com.example.laba1.model.UserSession;
import com.example.laba1.repository.UserRepository;
import com.example.laba1.repository.UserSessionRepository;
import com.example.laba1.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

@Service
public class TokenPairService {

    private final JwtService jwtService;
    private final UserSessionRepository sessionRepository;
    private final UserRepository userRepository;

    public TokenPairService(
            JwtService jwtService,
            UserSessionRepository sessionRepository,
            UserRepository userRepository) {
        this.jwtService = jwtService;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
    }

    // Создание и сохранение пары токенов
    @Transactional
    public TokenPairResponse issueTokenPair(
            String username,
            String deviceId) {

        return createAndSaveTokenPair(username, deviceId);
    }

    // Обновление пары токенов
    @Transactional
    public TokenPairResponse refreshTokenPair(String refreshToken) {

        // Проверяем подпись, срок действия и тип токена
        if (refreshToken == null
                || refreshToken.isBlank()
                || !jwtService.validateRefreshToken(refreshToken)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Недействительный refresh-токен"
            );
        }

        String username = jwtService.extractUsername(refreshToken);

        // Блокируем запись сессии от параллельного обновления
        UserSession session = sessionRepository
                .findByRefreshTokenForUpdate(refreshToken)
                .orElse(null);

        if (session == null) {
            return null;
        }

        // Повторное использование уже использованного токена
        if (session.getStatus() == SessionStatus.USED) {
            session.setStatus(SessionStatus.REVOKED);
            sessionRepository.save(session);
            return null;
        }

        // Отозванная сессия не может обновляться
        if (session.getStatus() == SessionStatus.REVOKED) {
            return null;
        }

        // Дополнительные проверки сессии
        if (!session.getUsername().equals(username)
                || !session.getRefreshToken().equals(refreshToken)
                || session.getRefreshTokenExpiry().isBefore(Instant.now())) {
            return null;
        }

        // Пользователь должен существовать и быть активным
        User user = userRepository.findByEmail(username).orElse(null);

        if (user == null || !user.isEnabled()) {
            return null;
        }

        // Старую пару помечаем использованной
        session.setStatus(SessionStatus.USED);
        sessionRepository.save(session);

        // Выдаём новую пару с сохранением deviceId
        return createAndSaveTokenPair(
                username,
                session.getDeviceId()
        );
    }

    // Создание токенов и новой записи в БД
    private TokenPairResponse createAndSaveTokenPair(
            String username,
            String deviceId) {

        String accessToken = jwtService.generateAccessToken(username);
        String refreshToken = jwtService.generateRefreshToken(username);

        Instant accessExpiry = jwtService.extractExpiration(accessToken);
        Instant refreshExpiry = jwtService.extractExpiration(refreshToken);

        UserSession session = new UserSession();
        session.setUsername(username);
        session.setDeviceId(deviceId);
        session.setAccessToken(accessToken);
        session.setRefreshToken(refreshToken);
        session.setAccessTokenExpiry(accessExpiry);
        session.setRefreshTokenExpiry(refreshExpiry);
        session.setStatus(SessionStatus.ACTIVE);

        sessionRepository.save(session);

        return new TokenPairResponse(accessToken, refreshToken);
    }
}
