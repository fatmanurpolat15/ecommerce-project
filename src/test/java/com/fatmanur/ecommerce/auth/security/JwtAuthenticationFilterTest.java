package com.fatmanur.ecommerce.auth.security;

import com.fatmanur.ecommerce.auth.controller.AuthController;
import com.fatmanur.ecommerce.auth.dto.UserResponse;
import com.fatmanur.ecommerce.auth.service.AuthService;
import com.fatmanur.ecommerce.auth.service.CookieService;
import com.fatmanur.ecommerce.handler.GlobalExceptionHandler;
import com.fatmanur.ecommerce.product.controller.ProductController;
import com.fatmanur.ecommerce.product.service.ProductService;
import com.fatmanur.ecommerce.user.enums.Role;
import com.fatmanur.ecommerce.user.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {AuthController.class, ProductController.class})
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        JwtUtil.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
class JwtAuthenticationFilterTest {

    // Matches default jwt.secret in application.properties
    private static final String TEST_SECRET =
            "Y2hpdG1lYXRoZXNlY3JldGtleWZvcmp3dHNnZW5lcmF0aW9uMTIzNDU2Nzg5MDEyMzQ1Njc4OTA=";
    private static final String OTHER_SECRET =
            "b3RoZXJzZWNyZXRrZXlmb3Jqd3RzaWduYXR1cmVtaXNtYXRjaDEyMzQ1Njc4OTAxMjM0NTY3ODkw";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private CookieService cookieService;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private CacheManager cacheManager;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private String expiredJwtFor(String email) {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(TEST_SECRET));
        return Jwts.builder()
                .subject(email)
                .claim("role", "CUSTOMER")
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(key)
                .compact();
    }

    private String wrongSignatureJwtFor(String email) {
        SecretKey otherKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(OTHER_SECRET));
        return Jwts.builder()
                .subject(email)
                .claim("role", "CUSTOMER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(otherKey)
                .compact();
    }

    // ==================== Direct Filter & CustomUserDetailsService Unit Checks ====================

    @Test
    @DisplayName("Valid active-user JWT sets SecurityContextHolder authentication with authorities")
    void doFilterInternal_validJwt_setsSecurityContext() throws Exception {
        String token = jwtUtil.generateAccessToken("alice@example.com", "CUSTOMER");
        var userDetails = new User("alice@example.com", "encoded", List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        when(customUserDetailsService.loadUserByUsername("alice@example.com")).thenReturn(userDetails);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        jwtAuthenticationFilter.doFilterInternal(request, response, chain);

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals("alice@example.com", SecurityContextHolder.getContext().getAuthentication().getName());
        assertTrue(SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_CUSTOMER")));
        verify(chain).doFilter(request, response);
    }

    @Test
    @DisplayName("Expired JWT clears SecurityContextHolder without throwing")
    void doFilterInternal_expiredJwt_clearsContextAndContinues() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("stale@example.com", null, List.of()));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwtFor("alice@example.com"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        assertDoesNotThrow(() -> jwtAuthenticationFilter.doFilterInternal(request, response, chain));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(customUserDetailsService);
        verify(chain).doFilter(request, response);
    }

    @Test
    @DisplayName("Malformed JWT clears SecurityContextHolder without throwing")
    void doFilterInternal_malformedJwt_clearsContextAndContinues() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("stale@example.com", null, List.of()));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer not.a.valid.jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        assertDoesNotThrow(() -> jwtAuthenticationFilter.doFilterInternal(request, response, chain));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(customUserDetailsService);
        verify(chain).doFilter(request, response);
    }

    @Test
    @DisplayName("Soft-deleted user UsernameNotFoundException clears SecurityContextHolder without throwing")
    void doFilterInternal_softDeletedUser_clearsContextAndContinues() throws Exception {
        String token = jwtUtil.generateAccessToken("deleted@example.com", "CUSTOMER");
        when(customUserDetailsService.loadUserByUsername("deleted@example.com"))
                .thenThrow(new UsernameNotFoundException("User not found"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        assertDoesNotThrow(() -> jwtAuthenticationFilter.doFilterInternal(request, response, chain));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain).doFilter(request, response);
    }

    @Test
    @DisplayName("CustomUserDetailsService throws PII-free UsernameNotFoundException for missing/soft-deleted user")
    void customUserDetailsService_softDeletedUser_throwsZeroPiiException() {
        UserRepository userRepository = mock(UserRepository.class);
        CustomUserDetailsService realService = new CustomUserDetailsService(userRepository);
        String sensitiveEmail = "deleted.customer@example.com";
        when(userRepository.findByEmailAndDeletedFalse(sensitiveEmail)).thenReturn(Optional.empty());

        UsernameNotFoundException ex = assertThrows(UsernameNotFoundException.class,
                () -> realService.loadUserByUsername("  DELETED.Customer@Example.COM "));

        assertEquals("User not found", ex.getMessage());
        assertFalse(ex.getMessage().contains(sensitiveEmail));
        assertFalse(ex.getMessage().contains("@"));
    }

    // ==================== Full Security Filter Chain Integration (MockMvc) ====================

    @Test
    @DisplayName("Valid JWT authenticates protected GET /api/v1/auth/me with 200 OK")
    void protectedRoute_validJwt_returns200() throws Exception {
        String token = jwtUtil.generateAccessToken("alice@example.com", "CUSTOMER");
        var userDetails = new User("alice@example.com", "encoded", List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")));
        when(customUserDetailsService.loadUserByUsername("alice@example.com")).thenReturn(userDetails);
        when(authService.getCurrentUser("alice@example.com"))
                .thenReturn(new UserResponse(1L, "alice@example.com", "Alice", Role.CUSTOMER));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    @DisplayName("Expired JWT on protected route yields 401 JSON ErrorResponse (never 500 or 403)")
    void protectedRoute_expiredJwt_returns401JsonErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwtFor("alice@example.com")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Malformed JWT on protected route yields 401 JSON ErrorResponse")
    void protectedRoute_malformedJwt_returns401JsonErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer corrupt-jwt-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Invalid-signature JWT on protected route yields 401 JSON ErrorResponse")
    void protectedRoute_invalidSignatureJwt_returns401JsonErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + wrongSignatureJwtFor("alice@example.com")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Deactivated-user JWT on protected route yields 401 JSON ErrorResponse without email PII")
    void protectedRoute_deactivatedUserJwt_returns401JsonWithoutPii() throws Exception {
        String email = "deactivated@example.com";
        String token = jwtUtil.generateAccessToken(email, "CUSTOMER");
        when(customUserDetailsService.loadUserByUsername(email))
                .thenThrow(new UsernameNotFoundException("User not found"));

        String body = mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertFalse(body.contains(email), "401 response must not leak user email");
        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Expired, malformed, and deactivated-user JWTs still pass anonymously on public catalog route (200 OK)")
    void publicRoute_invalidOrDeactivatedJwts_passAnonymouslyWith200() throws Exception {
        when(productService.getProducts(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(Page.empty());

        mockMvc.perform(get("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwtFor("alice@example.com")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer malformed.token"))
                .andExpect(status().isOk());

        String deletedToken = jwtUtil.generateAccessToken("deleted@example.com", "CUSTOMER");
        when(customUserDetailsService.loadUserByUsername("deleted@example.com"))
                .thenThrow(new UsernameNotFoundException("User not found"));

        mockMvc.perform(get("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + deletedToken))
                .andExpect(status().isOk());
    }
}
