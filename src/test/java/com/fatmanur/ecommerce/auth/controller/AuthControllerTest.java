package com.fatmanur.ecommerce.auth.controller;

import com.fatmanur.ecommerce.auth.dto.AuthSession;
import com.fatmanur.ecommerce.auth.dto.LoginRequest;
import com.fatmanur.ecommerce.auth.dto.RegisterRequest;
import com.fatmanur.ecommerce.auth.dto.UserResponse;
import com.fatmanur.ecommerce.auth.exception.AdminDeactivationNotAllowedException;
import com.fatmanur.ecommerce.auth.exception.EmailAlreadyExistsException;
import com.fatmanur.ecommerce.auth.exception.InvalidCredentialsException;
import com.fatmanur.ecommerce.auth.exception.UserNotFoundException;
import com.fatmanur.ecommerce.auth.security.CustomUserDetailsService;
import com.fatmanur.ecommerce.auth.security.JwtAuthenticationFilter;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.auth.security.RestAccessDeniedHandler;
import com.fatmanur.ecommerce.auth.security.RestAuthenticationEntryPoint;
import com.fatmanur.ecommerce.auth.security.SecurityConfig;
import com.fatmanur.ecommerce.auth.service.AuthService;
import com.fatmanur.ecommerce.auth.service.CookieService;
import com.fatmanur.ecommerce.handler.GlobalExceptionHandler;
import com.fatmanur.ecommerce.user.enums.Role;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.stream.Stream;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class,
        CookieService.class
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    // ==================== US1: POST /api/v1/auth/register ====================

    @Test
    @DisplayName("POST /api/v1/auth/register returns 200 OK and passes normalized email/trimmed name")
    void register_validPayload_returns200() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "  NewUser@Example.COM  ",
                                  "password": "Password1!",
                                  "name": "  Jane Doe  "
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(content().string("User registered successfully"));

        verify(authService).register(new RegisterRequest("newuser@example.com", "Password1!", "Jane Doe"));
    }

    static Stream<Arguments> invalidRegistrationPayloads() {
        String over72Password = "A1!" + "a".repeat(70); // 73 chars
        String over255Name = "N".repeat(256);
        String over255Email = "a".repeat(245) + "@example.com"; // 257 chars

        return Stream.of(
                Arguments.of("blank name", """
                        { "email": "user@example.com", "password": "Password1!", "name": "   " }
                        """),
                Arguments.of("name > 255 chars", """
                        { "email": "user@example.com", "password": "Password1!", "name": "%s" }
                        """.formatted(over255Name)),
                Arguments.of("invalid email format", """
                        { "email": "not-an-email", "password": "Password1!", "name": "Jane" }
                        """),
                Arguments.of("email > 255 chars", """
                        { "email": "%s", "password": "Password1!", "name": "Jane" }
                        """.formatted(over255Email)),
                Arguments.of("password < 6 chars", """
                        { "email": "user@example.com", "password": "Aa1!x", "name": "Jane" }
                        """),
                Arguments.of("password > 72 chars", """
                        { "email": "user@example.com", "password": "%s", "name": "Jane" }
                        """.formatted(over72Password)),
                Arguments.of("password missing uppercase", """
                        { "email": "user@example.com", "password": "password1!", "name": "Jane" }
                        """),
                Arguments.of("password missing digit", """
                        { "email": "user@example.com", "password": "Password!", "name": "Jane" }
                        """),
                Arguments.of("password missing special char", """
                        { "email": "user@example.com", "password": "Password1", "name": "Jane" }
                        """)
        );
    }

    @ParameterizedTest(name = "POST /api/v1/auth/register rejects {0} with 400")
    @MethodSource("invalidRegistrationPayloads")
    @DisplayName("POST /api/v1/auth/register rejects invalid payloads with 400 ErrorResponse")
    void register_invalidPayload_returns400(String scenario, String payload) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("POST /api/v1/auth/register returns 409 Conflict when email already exists")
    void register_duplicateEmail_returns409() throws Exception {
        doThrow(new EmailAlreadyExistsException("Email already registered"))
                .when(authService).register(any(RegisterRequest.class));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "dup@example.com", "password": "Password1!", "name": "Dup User" }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Email already registered"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    // ==================== US2: POST /api/v1/auth/login ====================

    @Test
    @DisplayName("POST /api/v1/auth/login returns 200 LoginResponse and HttpOnly SameSite=Strict refresh cookie")
    void login_validCredentials_returns200AndRefreshCookie() throws Exception {
        AuthSession session = new AuthSession(
                5L, "jwt-token-123", "raw-refresh-abc", "user@example.com", "Jane Doe", Role.CUSTOMER);
        when(authService.login(new LoginRequest("user@example.com", "Password1!"))).thenReturn(session);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "  USER@Example.com ", "password": "Password1!" }
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("refreshToken=raw-refresh-abc"),
                        containsString("HttpOnly"),
                        containsString("SameSite=Strict"),
                        containsString("Path=/api/v1/auth"),
                        containsString("Max-Age=2592000")
                )))
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.token").value("jwt-token-123"))
                .andExpect(jsonPath("$.email").value("user@example.com"))
                .andExpect(jsonPath("$.name").value("Jane Doe"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }

    @Test
    @DisplayName("POST /api/v1/auth/login rejects malformed email or blank password with 400")
    void login_invalidPayload_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "bad-email", "password": "" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("POST /api/v1/auth/login returns 401 ErrorResponse on invalid credentials")
    void login_invalidCredentials_returns401() throws Exception {
        when(authService.login(any(LoginRequest.class)))
                .thenThrow(new InvalidCredentialsException("Invalid email or password"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "user@example.com", "password": "WrongPassword1!" }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    // ==================== US3: POST /api/v1/auth/refresh & /logout ====================

    @Test
    @DisplayName("POST /api/v1/auth/refresh returns 200 RefreshResponse and rotated refresh Set-Cookie")
    void refresh_validCookie_returns200AndRotatedCookie() throws Exception {
        AuthSession rotated = new AuthSession(
                5L, "rotated-jwt", "rotated-refresh-xyz", "user@example.com", "Jane Doe", Role.CUSTOMER);
        when(authService.refresh("old-refresh-token")).thenReturn(rotated);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refreshToken", "old-refresh-token")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("refreshToken=rotated-refresh-xyz"),
                        containsString("HttpOnly"),
                        containsString("SameSite=Strict"),
                        containsString("Path=/api/v1/auth"),
                        containsString("Max-Age=2592000")
                )))
                .andExpect(jsonPath("$.token").value("rotated-jwt"));
    }

    @Test
    @DisplayName("POST /api/v1/auth/refresh returns 401 when cookie is missing or blank")
    void refresh_missingOrBlankCookie_returns401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Refresh token missing"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refreshToken", "   ")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Refresh token missing"));

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("POST /api/v1/auth/refresh returns 401 when refresh token is invalid/revoked/expired")
    void refresh_invalidToken_returns401() throws Exception {
        when(authService.refresh("revoked-token"))
                .thenThrow(new InvalidCredentialsException("Invalid refresh token"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(new Cookie("refreshToken", "revoked-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Invalid refresh token"));
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout clears refresh cookie (Max-Age=0) both with and without cookie")
    void logout_idempotent_clearsRefreshCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie("refreshToken", "active-token")))
                .andExpect(status().isOk())
                .andExpect(content().string("Logged out successfully"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("refreshToken="),
                        containsString("HttpOnly"),
                        containsString("SameSite=Strict"),
                        containsString("Path=/api/v1/auth"),
                        containsString("Max-Age=0")
                )));

        verify(authService).logout("active-token");

        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

        verify(authService).logout(null);
    }

    // ==================== US4: GET /api/v1/auth/me ====================

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("GET /api/v1/auth/me returns 200 UserResponse without password field for CUSTOMER")
    void me_customer_returns200WithoutPassword() throws Exception {
        when(authService.getCurrentUser("customer@example.com"))
                .thenReturn(new UserResponse(10L, "customer@example.com", "Customer", Role.CUSTOMER));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.email").value("customer@example.com"))
                .andExpect(jsonPath("$.name").value("Customer"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("GET /api/v1/auth/me returns 200 UserResponse without password field for ADMIN")
    void me_admin_returns200WithoutPassword() throws Exception {
        when(authService.getCurrentUser("admin@example.com"))
                .thenReturn(new UserResponse(1L, "admin@example.com", "Admin", Role.ADMIN));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    @DisplayName("GET /api/v1/auth/me returns 401 JSON ErrorResponse for unauthenticated guest")
    void me_guest_returns401Json() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @WithMockUser(username = "deactivated@example.com", roles = "CUSTOMER")
    @DisplayName("GET /api/v1/auth/me returns 401 JSON ErrorResponse when account was soft-deactivated")
    void me_deactivatedUser_returns401Json() throws Exception {
        when(authService.getCurrentUser("deactivated@example.com"))
                .thenThrow(new InvalidCredentialsException("Authentication required"));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));
    }

    // ==================== US6: DELETE /api/v1/auth/users/{id} & legacy /{id} ====================

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("DELETE /api/v1/auth/users/{id} and legacy /{id} return 204 No Content for ADMIN")
    void deleteUser_admin_returns204OnCanonicalAndLegacyPaths() throws Exception {
        mockMvc.perform(delete("/api/v1/auth/users/25"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(authService).deleteUser(25L, "admin@example.com");

        mockMvc.perform(delete("/api/v1/auth/26"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(authService).deleteUser(26L, "admin@example.com");
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("DELETE /api/v1/auth/users/abc returns 400 Bad Request")
    void deleteUser_invalidPathVariable_returns400() throws Exception {
        mockMvc.perform(delete("/api/v1/auth/users/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: id"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("DELETE /api/v1/auth/users/{id} returns 401 for unauthenticated guest")
    void deleteUser_guest_returns401() throws Exception {
        mockMvc.perform(delete("/api/v1/auth/users/25"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"));

        verifyNoInteractions(authService);
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("DELETE /api/v1/auth/users/{id} and legacy /{id} return 403 for CUSTOMER")
    void deleteUser_customer_returns403OnCanonicalAndLegacyPaths() throws Exception {
        mockMvc.perform(delete("/api/v1/auth/users/25"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        mockMvc.perform(delete("/api/v1/auth/25"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        verifyNoInteractions(authService);
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("DELETE /api/v1/auth/users/{id} returns 404 for missing or already-deleted user")
    void deleteUser_missingTarget_returns404() throws Exception {
        doThrow(new UserNotFoundException("User not found"))
                .when(authService).deleteUser(999L, "admin@example.com");

        mockMvc.perform(delete("/api/v1/auth/users/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("User not found"));
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("DELETE /api/v1/auth/users/{id} returns 409 Conflict on self-deactivation or last-admin conflict")
    void deleteUser_selfOrLastAdminConflict_returns409() throws Exception {
        doThrow(new AdminDeactivationNotAllowedException("Administrators cannot deactivate their own account"))
                .when(authService).deleteUser(1L, "admin@example.com");

        mockMvc.perform(delete("/api/v1/auth/users/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Administrators cannot deactivate their own account"))
                .andExpect(jsonPath("$.timestamp").exists());
    }
}
