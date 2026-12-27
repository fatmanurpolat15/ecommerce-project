package com.fatmanur.ecommerce.auth.service;

import com.fatmanur.ecommerce.auth.dto.AuthSession;
import com.fatmanur.ecommerce.auth.dto.LoginRequest;
import com.fatmanur.ecommerce.auth.dto.RegisterRequest;
import com.fatmanur.ecommerce.auth.dto.UserResponse;
import com.fatmanur.ecommerce.auth.entity.RefreshToken;
import com.fatmanur.ecommerce.auth.exception.AdminDeactivationNotAllowedException;
import com.fatmanur.ecommerce.auth.exception.EmailAlreadyExistsException;
import com.fatmanur.ecommerce.auth.exception.InvalidCredentialsException;
import com.fatmanur.ecommerce.auth.exception.UserNotFoundException;
import com.fatmanur.ecommerce.auth.repository.RefreshTokenRepository;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.user.entity.User;
import com.fatmanur.ecommerce.user.enums.Role;
import com.fatmanur.ecommerce.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    @Value("${app.refresh-token-expiration-ms}")
    private long refreshTokenExpirationMs;

    public void register(RegisterRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        String trimmedName = request.name() == null ? null : request.name().trim();

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyExistsException("Email already registered");
        }

        User user = User.builder()
                .email(normalizedEmail)
                .password(passwordEncoder.encode(request.password()))
                .name(trimmedName)
                .build();

        userRepository.save(user);
    }

    @Transactional
    public AuthSession login(LoginRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmailAndDeletedFalse(normalizedEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        return createSession(user);
    }

    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public AuthSession refresh(String rawRefreshToken) {
        RefreshToken refreshToken = refreshTokenRepository
                .findByTokenHashAndRevokedFalse(hashToken(rawRefreshToken))
                .orElseThrow(() -> new InvalidCredentialsException("Invalid refresh token"));

        if (refreshToken.getExpiresAt().isBefore(LocalDateTime.now())) {
            refreshToken.setRevoked(true);
            throw new InvalidCredentialsException("Refresh token expired");
        }

        User user = refreshToken.getUser();
        if (user.isDeleted()) {
            refreshToken.setRevoked(true);
            throw new InvalidCredentialsException("Invalid or expired refresh token");
        }

        // Token rotation: eski token tekrar kullanılamaz.
        refreshToken.setRevoked(true);

        return createSession(user);
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(String email) {
        String normalizedEmail = normalizeEmail(email);
        User user = userRepository.findByEmailAndDeletedFalse(normalizedEmail)
                .orElseThrow(() -> new InvalidCredentialsException("Authentication required"));

        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.getRole()
        );
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }

        refreshTokenRepository
                .findByTokenHashAndRevokedFalse(hashToken(rawRefreshToken))
                .ifPresent(token -> token.setRevoked(true));
    }

    @Transactional
    public void deleteUser(Long targetUserId, String actingAdminEmail) {
        User target = userRepository.findByIdAndDeletedFalse(targetUserId)
                .orElseThrow(() -> new UserNotFoundException("User not found"));

        String normalizedActingEmail = normalizeEmail(actingAdminEmail);
        boolean isSelf = normalizedActingEmail != null
                && target.getEmail() != null
                && target.getEmail().equalsIgnoreCase(normalizedActingEmail);

        if (!isSelf && normalizedActingEmail != null) {
            isSelf = userRepository.findByEmailAndDeletedFalse(normalizedActingEmail)
                    .map(actingAdmin -> target.getId() != null && target.getId().equals(actingAdmin.getId()))
                    .orElse(false);
        }

        if (isSelf) {
            throw new AdminDeactivationNotAllowedException("Administrators cannot deactivate their own account");
        }

        if (target.getRole() == Role.ADMIN && userRepository.countByRoleAndDeletedFalse(Role.ADMIN) <= 1) {
            throw new AdminDeactivationNotAllowedException("Cannot deactivate the last active administrator");
        }

        refreshTokenRepository.findAllByUserIdAndRevokedFalse(target.getId())
                .forEach(token -> token.setRevoked(true));

        target.setDeleted(true);
        userRepository.save(target);
    }

    private String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private AuthSession createSession(User user) {
        String rawRefreshToken = generateRefreshToken();

        RefreshToken refreshToken = RefreshToken.builder()
                .tokenHash(hashToken(rawRefreshToken))
                .user(user)
                .expiresAt(LocalDateTime.now()
                        .plusSeconds(refreshTokenExpirationMs / 1000))
                .build();

        refreshTokenRepository.save(refreshToken);

        String accessToken = jwtUtil.generateAccessToken(
                user.getEmail(),
                user.getRole().name()
        );

        return new AuthSession(
                user.getId(),
                accessToken,
                rawRefreshToken,
                user.getEmail(),
                user.getName(),
                user.getRole()
        );
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[64];
        SECURE_RANDOM.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private String hashToken(String rawToken) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));

            return java.util.HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", exception);
        }
    }
}