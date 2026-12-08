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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final long REFRESH_EXPIRATION_MS = 2_592_000_000L; // 30 days

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtUtil jwtUtil;

    @InjectMocks
    private AuthService authService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(authService, "refreshTokenExpirationMs", REFRESH_EXPIRATION_MS);
    }

    private static String sha256Hex(String rawToken) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(rawToken.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }

    private User activeCustomer(Long id, String email, String name) {
        return User.builder()
                .id(id)
                .email(email)
                .password("$2a$10$encodedHash")
                .name(name)
                .role(Role.CUSTOMER)
                .deleted(false)
                .build();
    }

    private User activeAdmin(Long id, String email, String name) {
        return User.builder()
                .id(id)
                .email(email)
                .password("$2a$10$adminEncodedHash")
                .name(name)
                .role(Role.ADMIN)
                .deleted(false)
                .build();
    }

    // ==================== US1: Register ====================

    @Test
    @DisplayName("register normalizes email, trims name, encodes password with BCrypt, and saves active CUSTOMER")
    void register_validRequest_normalizesEmailTrimsNameEncodesPasswordAndAssignsCustomerRole() {
        RegisterRequest request = new RegisterRequest("  Alice.Smith@Example.COM  ", "Secret1!", "  Alice Smith  ");
        when(userRepository.existsByEmail("alice.smith@example.com")).thenReturn(false);
        when(passwordEncoder.encode("Secret1!")).thenReturn("$2a$10$bcryptHashValue");

        authService.register(request);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());

        User saved = userCaptor.getValue();
        assertEquals("alice.smith@example.com", saved.getEmail());
        assertEquals("Alice Smith", saved.getName());
        assertEquals("$2a$10$bcryptHashValue", saved.getPassword());
        assertEquals(Role.CUSTOMER, saved.getRole());
        assertFalse(saved.isDeleted());
    }

    @Test
    @DisplayName("register rejects duplicate active or permanently reserved soft-deleted email via existsByEmail")
    void register_existingOrDeactivatedEmail_throwsEmailAlreadyExistsException() {
        RegisterRequest request = new RegisterRequest("  RESERVED@Example.com ", "Secret1!", "Bob");
        when(userRepository.existsByEmail("reserved@example.com")).thenReturn(true);

        EmailAlreadyExistsException ex = assertThrows(EmailAlreadyExistsException.class,
                () -> authService.register(request));

        assertEquals("Email already registered", ex.getMessage());
        verify(userRepository).existsByEmail("reserved@example.com");
        verify(userRepository, never()).save(any());
        verifyNoInteractions(passwordEncoder, jwtUtil, refreshTokenRepository);
    }

    // ==================== US2: Login ====================

    @Test
    @DisplayName("login normalizes email, validates password, persists SHA-256 hashed refresh token, and issues JWT for CUSTOMER")
    void login_activeCustomer_returnsSessionWithJwtAndHashedRefreshToken() throws Exception {
        User customer = activeCustomer(10L, "buyer@example.com", "Buyer Name");
        when(userRepository.findByEmailAndDeletedFalse("buyer@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("Secret1!", customer.getPassword())).thenReturn(true);
        when(jwtUtil.generateAccessToken("buyer@example.com", "CUSTOMER")).thenReturn("jwt-customer-token");

        AuthSession session = authService.login(new LoginRequest("  BUYER@Example.COM ", "Secret1!"));

        assertEquals(10L, session.id());
        assertEquals("jwt-customer-token", session.token());
        assertEquals("buyer@example.com", session.email());
        assertEquals("Buyer Name", session.name());
        assertEquals(Role.CUSTOMER, session.role());
        assertNotNull(session.refreshToken());
        assertEquals(86, session.refreshToken().length(), "64-byte URL-safe Base64 without padding is 86 chars");

        ArgumentCaptor<RefreshToken> tokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(tokenCaptor.capture());

        RefreshToken persisted = tokenCaptor.getValue();
        assertEquals(sha256Hex(session.refreshToken()), persisted.getTokenHash());
        assertEquals(64, persisted.getTokenHash().length());
        assertSame(customer, persisted.getUser());
        assertFalse(persisted.isRevoked());
        assertTrue(persisted.getExpiresAt().isAfter(LocalDateTime.now().plusDays(29)));
    }

    @Test
    @DisplayName("login issues ADMIN session with ADMIN role claim")
    void login_activeAdmin_returnsAdminSession() {
        User admin = activeAdmin(1L, "admin@example.com", "Admin User");
        when(userRepository.findByEmailAndDeletedFalse("admin@example.com")).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("AdminPass1!", admin.getPassword())).thenReturn(true);
        when(jwtUtil.generateAccessToken("admin@example.com", "ADMIN")).thenReturn("jwt-admin-token");

        AuthSession session = authService.login(new LoginRequest("admin@example.com", "AdminPass1!"));

        assertEquals(Role.ADMIN, session.role());
        assertEquals("jwt-admin-token", session.token());
        verify(jwtUtil).generateAccessToken("admin@example.com", "ADMIN");
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    @DisplayName("login throws uniform InvalidCredentialsException for unknown email, wrong password, and soft-deleted account")
    void login_unknownWrongPasswordOrSoftDeleted_throwsUniformInvalidCredentials() {
        when(userRepository.findByEmailAndDeletedFalse("unknown@example.com")).thenReturn(Optional.empty());
        InvalidCredentialsException unknownEx = assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("unknown@example.com", "Secret1!")));

        User customer = activeCustomer(11L, "user@example.com", "User");
        when(userRepository.findByEmailAndDeletedFalse("user@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("WrongPass1!", customer.getPassword())).thenReturn(false);
        InvalidCredentialsException wrongPassEx = assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("user@example.com", "WrongPass1!")));

        when(userRepository.findByEmailAndDeletedFalse("deleted@example.com")).thenReturn(Optional.empty());
        InvalidCredentialsException deletedEx = assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("deleted@example.com", "Secret1!")));

        assertEquals("Invalid email or password", unknownEx.getMessage());
        assertEquals(unknownEx.getMessage(), wrongPassEx.getMessage());
        assertEquals(unknownEx.getMessage(), deletedEx.getMessage());
        verifyNoInteractions(refreshTokenRepository, jwtUtil);
    }

    // ==================== US3: Refresh & Logout ====================

    @Test
    @DisplayName("refresh rotates single-use token: revokes old token, persists new hash, and returns fresh JWT")
    void refresh_validToken_revokesOldAndPersistsRotatedToken() throws Exception {
        String rawOldToken = "valid-raw-refresh-token-12345";
        String oldHash = sha256Hex(rawOldToken);
        User customer = activeCustomer(20L, "alice@example.com", "Alice");

        RefreshToken existing = RefreshToken.builder()
                .id(100L)
                .tokenHash(oldHash)
                .user(customer)
                .expiresAt(LocalDateTime.now().plusDays(10))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHashAndRevokedFalse(oldHash)).thenReturn(Optional.of(existing));
        when(jwtUtil.generateAccessToken("alice@example.com", "CUSTOMER")).thenReturn("new-jwt-access");

        AuthSession rotated = authService.refresh(rawOldToken);

        assertTrue(existing.isRevoked(), "Old refresh token must be revoked on rotation");
        assertEquals("new-jwt-access", rotated.token());
        assertNotEquals(rawOldToken, rotated.refreshToken());

        ArgumentCaptor<RefreshToken> savedCaptor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(savedCaptor.capture());
        assertEquals(sha256Hex(rotated.refreshToken()), savedCaptor.getValue().getTokenHash());
        assertNotEquals(oldHash, savedCaptor.getValue().getTokenHash());
        assertFalse(savedCaptor.getValue().isRevoked());
    }

    @Test
    @DisplayName("refresh rejects unknown or already-revoked token with InvalidCredentialsException")
    void refresh_unknownOrRevokedToken_throwsInvalidCredentials() throws Exception {
        String rawToken = "replayed-or-unknown-token";
        when(refreshTokenRepository.findByTokenHashAndRevokedFalse(sha256Hex(rawToken)))
                .thenReturn(Optional.empty());

        assertThrows(InvalidCredentialsException.class, () -> authService.refresh(rawToken));
        verify(refreshTokenRepository, never()).save(any());
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("refresh revokes expired token and throws InvalidCredentialsException")
    void refresh_expiredToken_revokesAndThrowsInvalidCredentials() throws Exception {
        String rawToken = "expired-refresh-token";
        String hash = sha256Hex(rawToken);
        User customer = activeCustomer(21L, "expired@example.com", "Expired");

        RefreshToken expired = RefreshToken.builder()
                .id(101L)
                .tokenHash(hash)
                .user(customer)
                .expiresAt(LocalDateTime.now().minusMinutes(1))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHashAndRevokedFalse(hash)).thenReturn(Optional.of(expired));

        assertThrows(InvalidCredentialsException.class, () -> authService.refresh(rawToken));

        assertTrue(expired.isRevoked(), "Expired refresh token must be revoked");
        verify(refreshTokenRepository, never()).save(any());
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("refresh revokes token belonging to soft-deleted user and throws InvalidCredentialsException")
    void refresh_softDeletedUser_revokesTokenAndThrowsInvalidCredentials() throws Exception {
        String rawToken = "deleted-user-refresh-token";
        String hash = sha256Hex(rawToken);
        User deletedUser = User.builder()
                .id(22L)
                .email("deactivated@example.com")
                .password("$2a$10$hash")
                .name("Gone User")
                .role(Role.CUSTOMER)
                .deleted(true)
                .build();

        RefreshToken token = RefreshToken.builder()
                .id(102L)
                .tokenHash(hash)
                .user(deletedUser)
                .expiresAt(LocalDateTime.now().plusDays(15))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHashAndRevokedFalse(hash)).thenReturn(Optional.of(token));

        assertThrows(InvalidCredentialsException.class, () -> authService.refresh(rawToken));

        assertTrue(token.isRevoked(), "Refresh token for soft-deleted user must be revoked");
        verify(refreshTokenRepository, never()).save(any());
        verifyNoInteractions(jwtUtil);
    }

    @Test
    @DisplayName("refresh method declares @Transactional(noRollbackFor = InvalidCredentialsException.class)")
    void refresh_hasTransactionalNoRollbackForInvalidCredentials() throws Exception {
        Method method = AuthService.class.getMethod("refresh", String.class);
        Transactional transactional = method.getAnnotation(Transactional.class);
        assertNotNull(transactional, "AuthService.refresh must be annotated with @Transactional");
        assertTrue(Arrays.asList(transactional.noRollbackFor()).contains(InvalidCredentialsException.class),
                "AuthService.refresh must not roll back revocation on InvalidCredentialsException");
    }

    @Test
    @DisplayName("logout revokes active refresh token and is idempotent for null, blank, unknown, or already-revoked tokens")
    void logout_activeAndEdgeCases_revokesOrNoOpsIdempotently() throws Exception {
        String rawToken = "active-logout-token";
        String hash = sha256Hex(rawToken);
        RefreshToken activeToken = RefreshToken.builder()
                .id(103L)
                .tokenHash(hash)
                .expiresAt(LocalDateTime.now().plusDays(10))
                .revoked(false)
                .build();

        when(refreshTokenRepository.findByTokenHashAndRevokedFalse(hash)).thenReturn(Optional.of(activeToken));
        authService.logout(rawToken);
        assertTrue(activeToken.isRevoked());

        // Null and blank do not even hit repository
        assertDoesNotThrow(() -> authService.logout(null));
        assertDoesNotThrow(() -> authService.logout("   "));

        // Unknown / already-revoked token returns cleanly without throwing
        String unknownRaw = "unknown-or-revoked";
        when(refreshTokenRepository.findByTokenHashAndRevokedFalse(sha256Hex(unknownRaw)))
                .thenReturn(Optional.empty());
        assertDoesNotThrow(() -> authService.logout(unknownRaw));
    }

    // ==================== US4: Current User ====================

    @Test
    @DisplayName("getCurrentUser returns UserResponse without sensitive fields for active user")
    void getCurrentUser_activeUser_returnsUserResponse() {
        User customer = activeCustomer(30L, "me@example.com", "Current User");
        when(userRepository.findByEmailAndDeletedFalse("me@example.com")).thenReturn(Optional.of(customer));

        UserResponse response = authService.getCurrentUser("  ME@Example.COM ");

        assertEquals(new UserResponse(30L, "me@example.com", "Current User", Role.CUSTOMER), response);
    }

    @Test
    @DisplayName("getCurrentUser throws InvalidCredentialsException when user is missing or soft-deleted")
    void getCurrentUser_missingOrDeleted_throwsInvalidCredentials() {
        when(userRepository.findByEmailAndDeletedFalse("gone@example.com")).thenReturn(Optional.empty());

        InvalidCredentialsException ex = assertThrows(InvalidCredentialsException.class,
                () -> authService.getCurrentUser("gone@example.com"));

        assertEquals("Authentication required", ex.getMessage());
    }

    // ==================== US6: Delete User ====================

    @Test
    @DisplayName("deleteUser soft-deletes target customer and revokes all active refresh tokens")
    void deleteUser_validCustomerTarget_softDeletesAndRevokesAllTokens() {
        User target = activeCustomer(40L, "target@example.com", "Target Customer");
        User actingAdmin = activeAdmin(1L, "admin@example.com", "Admin");
        RefreshToken t1 = RefreshToken.builder().id(1L).user(target).revoked(false).build();
        RefreshToken t2 = RefreshToken.builder().id(2L).user(target).revoked(false).build();

        when(userRepository.findByIdAndDeletedFalse(40L)).thenReturn(Optional.of(target));
        when(userRepository.findByEmailAndDeletedFalse("admin@example.com")).thenReturn(Optional.of(actingAdmin));
        when(refreshTokenRepository.findAllByUserIdAndRevokedFalse(40L)).thenReturn(List.of(t1, t2));

        authService.deleteUser(40L, "admin@example.com");

        assertTrue(target.isDeleted());
        assertTrue(t1.isRevoked());
        assertTrue(t2.isRevoked());
        verify(userRepository).save(target);
        verify(refreshTokenRepository).findAllByUserIdAndRevokedFalse(40L);
    }

    @Test
    @DisplayName("deleteUser allows deactivating another ADMIN when at least two active ADMINs exist")
    void deleteUser_secondaryAdminWhenMultipleAdminsExist_succeeds() {
        User otherAdmin = activeAdmin(2L, "admin2@example.com", "Admin Two");
        User actingAdmin = activeAdmin(1L, "admin1@example.com", "Admin One");

        when(userRepository.findByIdAndDeletedFalse(2L)).thenReturn(Optional.of(otherAdmin));
        when(userRepository.findByEmailAndDeletedFalse("admin1@example.com")).thenReturn(Optional.of(actingAdmin));
        when(userRepository.countByRoleAndDeletedFalse(Role.ADMIN)).thenReturn(2L);
        when(refreshTokenRepository.findAllByUserIdAndRevokedFalse(2L)).thenReturn(List.of());

        authService.deleteUser(2L, "admin1@example.com");

        assertTrue(otherAdmin.isDeleted());
        verify(userRepository).save(otherAdmin);
    }

    @Test
    @DisplayName("deleteUser throws UserNotFoundException (404) when target is missing or already deleted")
    void deleteUser_missingOrAlreadyDeleted_throwsUserNotFoundException() {
        when(userRepository.findByIdAndDeletedFalse(999L)).thenReturn(Optional.empty());

        UserNotFoundException ex = assertThrows(UserNotFoundException.class,
                () -> authService.deleteUser(999L, "admin@example.com"));

        assertEquals("User not found", ex.getMessage());
        verifyNoInteractions(refreshTokenRepository);
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("deleteUser rejects self-deactivation with AdminDeactivationNotAllowedException (409)")
    void deleteUser_selfDeactivation_throwsAdminDeactivationNotAllowedException() {
        User actingAdmin = activeAdmin(1L, "admin@example.com", "Main Admin");
        when(userRepository.findByIdAndDeletedFalse(1L)).thenReturn(Optional.of(actingAdmin));

        AdminDeactivationNotAllowedException ex = assertThrows(AdminDeactivationNotAllowedException.class,
                () -> authService.deleteUser(1L, "  ADMIN@Example.COM "));

        assertEquals("Administrators cannot deactivate their own account", ex.getMessage());
        assertFalse(actingAdmin.isDeleted());
        verifyNoInteractions(refreshTokenRepository);
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("deleteUser rejects deactivating the last active ADMIN with AdminDeactivationNotAllowedException (409)")
    void deleteUser_lastActiveAdmin_throwsAdminDeactivationNotAllowedException() {
        User soleAdmin = activeAdmin(2L, "sole-admin@example.com", "Sole Admin");
        User actingCaller = activeAdmin(1L, "caller@example.com", "Caller");

        when(userRepository.findByIdAndDeletedFalse(2L)).thenReturn(Optional.of(soleAdmin));
        when(userRepository.findByEmailAndDeletedFalse("caller@example.com")).thenReturn(Optional.of(actingCaller));
        when(userRepository.countByRoleAndDeletedFalse(Role.ADMIN)).thenReturn(1L);

        AdminDeactivationNotAllowedException ex = assertThrows(AdminDeactivationNotAllowedException.class,
                () -> authService.deleteUser(2L, "caller@example.com"));

        assertEquals("Cannot deactivate the last active administrator", ex.getMessage());
        assertFalse(soleAdmin.isDeleted());
        verifyNoInteractions(refreshTokenRepository);
        verify(userRepository, never()).save(any());
    }
}
