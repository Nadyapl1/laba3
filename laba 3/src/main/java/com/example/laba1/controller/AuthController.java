
package com.example.laba1.controller;

import com.example.laba1.dto.LoginRequest;
import com.example.laba1.dto.RegisterRequest;
import com.example.laba1.dto.TokenPairResponse;
import com.example.laba1.model.User;
import com.example.laba1.service.AuthService;
import com.example.laba1.service.TokenPairService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final TokenPairService tokenPairService;

    public AuthController(
            AuthService authService,
            TokenPairService tokenPairService) {
        this.authService = authService;
        this.tokenPairService = tokenPairService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(
            @Valid @RequestBody RegisterRequest request) {

        User user = authService.register(request);

        TokenPairResponse tokens =
                tokenPairService.issueTokenPair(user.getEmail(), null);

        return ResponseEntity.status(HttpStatus.CREATED).body(tokens);
    }

    @PostMapping("/login")
    public ResponseEntity<TokenPairResponse> login(
            @Valid @RequestBody LoginRequest request) {

        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(
            @RequestBody Map<String, String> request) {

        String refreshToken = request.get("refreshToken");

        // Проверяем, что Refresh-токен передан
        if (refreshToken == null || refreshToken.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Refresh-токен обязателен"));
        }

        TokenPairResponse tokens =
                tokenPairService.refreshTokenPair(refreshToken);

        // Если токен недействителен или уже использован
        if (tokens == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "error",
                            "Refresh-токен недействителен или уже использован"
                    ));
        }

        return ResponseEntity.ok(tokens);
    }

    @GetMapping("/csrf")
    public CsrfToken getCsrfToken(CsrfToken csrfToken) {
        return csrfToken;
    }
}
