# Feature Specification: Foundation, Authentication & Role-Based Access Control (Backend)

**Feature Branch**: `001-auth-rbac`

**Created**: 2026-12-07

**Status**: Approved

**Input**: Phase 1 foundation, user registration, authentication, rotating session refresh, sign-out, authenticated profile retrieval, role-based access control (`CUSTOMER` vs `ADMIN`), and administrative account deactivation for the e-commerce backend domain.

## Clarifications

### Session 2026-12-07

- Q: Should password complexity rules, email normalization, and sign-in validation be enforced consistently across backend and storefront? → A: Enforce full parity across backend and storefront: passwords must be `6–72` characters containing at least 1 uppercase letter, 1 digit, and 1 special character; email addresses are trimmed and lowercased during both registration and sign-in; and the storefront sign-in form validates email and password locally with localized feedback before submission.
- Q: Should personal shopping workflows (cart, personal orders, saved addresses) be restricted strictly to `CUSTOMER`, or also accessible to `ADMIN`? → A: Restrict personal shopping workflows (cart, personal orders, and saved addresses) strictly to `CUSTOMER` on both backend and storefront, while keeping administrative management workflows (administrative routes, order status updates, transaction/payment inspection, category/inventory/user management) strictly `ADMIN`-only.
- Q: Should administrators be blocked from deactivating themselves or the last active administrator, and can deactivated emails be reused? → A: Block both administrator self-deactivation and deactivation of the last remaining active administrator with a conflict error; keep deactivated account emails permanently reserved (non-reusable) with no schema changes. Future extensibility note: if KVKK/GDPR right-to-be-forgotten is needed in the future, this can be extended via email anonymization or a partial unique index (`WHERE deleted = false`).
- Q: How should the storefront handle session verification failures caused by transient connectivity or server errors versus confirmed authentication failures? → A: Force sign-out only on confirmed authentication failure (failed session refresh or deactivated/unauthenticated user); on transient network or `5xx` server errors during current-user verification, preserve the local session and display a localized retryable error state.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - New Customer Account Registration (Priority: P1)

A prospective shopper creates a new storefront account by providing their display name, email address, and password. The system validates all required inputs, enforces email uniqueness, stores the password irreversibly protected, and assigns the standard `CUSTOMER` role by default so the shopper can subsequently sign in and use customer features.

**Why this priority**: Account creation is the entry point for all authenticated shopping flows (cart, saved addresses, orders, and payments) and establishes user identity in the domain.

**Independent Test**: Can be fully tested by submitting valid registration details, verifying that a new active `CUSTOMER` account is created and can immediately authenticate, and confirming that duplicate or malformed registrations are rejected with clear conflict or validation errors.

**Acceptance Scenarios**:

1. **Given** no existing account uses `shopper@example.com`, **When** a caller submits a valid name, email address, and compliant password to register, **Then** the system creates a new active account with role `CUSTOMER`, stores the password in irreversibly hashed form, and confirms registration succeeded.
2. **Given** an account already exists with `shopper@example.com`, **When** a caller attempts to register again with the same email address, **Then** the system rejects the request with a conflict error and does not modify the existing account.
3. **Given** a caller submits a missing name, malformed email address, or non-compliant password, **When** registration is requested, **Then** the system rejects the request with a validation error detailing the invalid fields without creating an account.

---

### User Story 2 - User Sign-In & Session Establishment (Priority: P1)

An active registered user (either `CUSTOMER` or `ADMIN`) authenticates using their email address and password. Upon verification, the system establishes a new session by issuing a short-lived stateless access credential alongside a long-lived, server-tracked refresh session delivered through a secure, script-inaccessible cookie, and returns the user's core identity summary.

**Why this priority**: Without secure sign-in and session establishment, neither customers nor administrators can access protected storefront or operational capabilities.

**Independent Test**: Can be fully tested by authenticating with valid credentials for both a `CUSTOMER` and an `ADMIN` account, verifying that an access credential, user identity summary (identifier, email, display name, role), and refresh session cookie are issued, and confirming invalid or deactivated credentials are uniformly rejected.

**Acceptance Scenarios**:

1. **Given** an active registered user with matching email and password, **When** the user signs in, **Then** the system returns the user's identifier, email, display name, assigned role, and a newly issued short-lived access credential, and sets a secure, script-inaccessible refresh session cookie backed by a hashed persisted refresh record.
2. **Given** an unknown email address or an incorrect password, **When** a caller attempts to sign in, **Then** the system rejects the attempt with a uniform unauthorized error that does not reveal whether the email address exists.
3. **Given** a user account that has been soft-deactivated, **When** that user attempts to sign in with previously valid credentials, **Then** the system rejects the attempt with the same uniform unauthorized error and issues no credentials.

---

### User Story 3 - Seamless Session Refresh & Explicit Sign-Out (Priority: P1)

When an authenticated user's short-lived access credential expires, the system renews their session transparently using the valid refresh session cookie while rotating the refresh credential so each refresh credential is single-use. When the user explicitly signs out, the system revokes the active refresh session and clears the session cookie.

**Why this priority**: Short-lived access credentials protect against prolonged exposure, while rotating refresh sessions and reliable sign-out keep user sessions uninterrupted yet revocable.

**Independent Test**: Can be fully tested by exchanging an active refresh session cookie for a new access credential and rotated refresh cookie, confirming that reusing the previous refresh credential fails as unauthorized, and verifying that sign-out revokes the active refresh session and clears the cookie.

**Acceptance Scenarios**:

1. **Given** an authenticated user with a valid, non-revoked, unexpired refresh session cookie for an active account, **When** a session refresh is requested, **Then** the system revokes the presented refresh session, issues a newly generated access credential and rotated refresh session cookie, and persists only the one-way hash of the new refresh credential.
2. **Given** a refresh session cookie that is missing, unknown, already revoked, or expired, **When** a session refresh is requested, **Then** the system rejects the request as unauthorized (marking an expired record as revoked) and issues no new credentials.
3. **Given** a user presenting a valid refresh session cookie, **When** sign-out is requested, **Then** the system revokes that refresh session record, clears the refresh cookie immediately, and confirms sign-out succeeded.
4. **Given** a caller with no refresh session cookie or an already-revoked cookie, **When** sign-out is requested, **Then** the system still clears the refresh cookie and completes idempotently without error.

---

### User Story 4 - Current User Identity & Profile Retrieval (Priority: P2)

An authenticated user queries their own current account identity so connected clients can verify session validity and display accurate user details and role-specific capabilities.

**Why this priority**: Clients require an authoritative server check to restore user identity on reload and stay synchronized with backend role or account-status changes.

**Independent Test**: Can be fully tested by requesting the current profile with a valid access credential (receiving identifier, email, display name, and role) and verifying rejection when credentials are missing, expired, invalid, or belong to a deactivated account.

**Acceptance Scenarios**:

1. **Given** an active user presenting a valid access credential, **When** the user requests their current profile, **Then** the system returns the user's identifier, email address, display name, and role without exposing password hashes or internal credentials.
2. **Given** a caller presenting no access credential, a malformed credential, or an expired access credential, **When** the current profile is requested, **Then** the system rejects the request as unauthorized.
3. **Given** a previously active user whose account was soft-deactivated after an access credential was issued, **When** the user requests their current profile with that credential, **Then** the system rejects the request and does not return deactivated account data.

---

### User Story 5 - Role-Based Access Control & Privilege Enforcement (Priority: P1)

The platform enforces a clear three-tier authorization boundary across all domain capabilities: public browsing for guests, personal account and shopping capabilities for authenticated `CUSTOMER` users, and store management and operational capabilities exclusively for `ADMIN` users.

**Why this priority**: Role-based access control is a foundational security invariant that prevents unauthorized access to administrative controls and protects customer data isolation across every subsequent e-commerce feature.

**Independent Test**: Can be fully tested by invoking representative public, customer-scoped, and administrator-only operations as a guest, as a `CUSTOMER`, and as an `ADMIN`, verifying that unauthenticated access returns unauthorized, insufficient role privileges return forbidden, and authorized roles succeed.

**Acceptance Scenarios**:

1. **Given** an unauthenticated guest, **When** the guest accesses public catalog browsing (categories, products, and inventory availability) or public authentication actions (register, sign-in, refresh, sign-out), **Then** the system permits the request.
2. **Given** an unauthenticated guest, **When** the guest attempts to access any protected operation (profile, cart, addresses, orders, transactions, or administration), **Then** the system rejects the request as unauthorized.
3. **Given** an authenticated `CUSTOMER`, **When** the customer attempts to access an administrator-only operation (such as administrative dashboard, user deactivation, order status updates, category/product/inventory mutations, or transaction inspection), **Then** the system rejects the request as forbidden with a standardized access-denied error.
4. **Given** an authenticated `ADMIN`, **When** the administrator accesses administrator-only operations (including the administrative dashboard, order status updates, transaction inspection, catalog/inventory mutations, and user deactivation), **Then** the system permits the request.
5. **Given** an authenticated `ADMIN`, **When** the administrator attempts to access personal customer shopping operations (cart, personal orders, or saved addresses), **Then** the system rejects the request as forbidden with a standardized access-denied error.

---

### User Story 6 - Administrative User Account Deactivation (Priority: P3)

An Administrator deactivates a user account to remove platform access while retaining historical commerce records (such as past orders and addresses). Deactivating the account immediately revokes all active refresh sessions associated with that user.

**Why this priority**: Soft-deactivation enables operational moderation and account offboarding without corrupting historical order and transaction audit trails.

**Independent Test**: Can be fully tested by having an `ADMIN` deactivate an active `CUSTOMER` account, confirming that the account can no longer sign in or refresh existing sessions, and verifying that non-admin users receive a forbidden error if they attempt the action.

**Acceptance Scenarios**:

1. **Given** an authenticated `ADMIN` and an existing active target user with one or more active refresh sessions, **When** the administrator deactivates the target user, **Then** the system marks the user account as soft-deactivated, revokes all active refresh sessions for that user, and confirms completion.
2. **Given** an authenticated `ADMIN` targeting a user identifier that does not exist or is already deactivated, **When** deactivation is requested, **Then** the system rejects the request with a not-found error.
3. **Given** an authenticated `ADMIN` attempting to deactivate their own account or the last remaining active `ADMIN` account, **When** deactivation is requested, **Then** the system rejects the request with a conflict error and leaves the account active.
4. **Given** an authenticated `CUSTOMER`, **When** the customer attempts to deactivate any user account, **Then** the system rejects the request as forbidden.

---

### Edge Cases

- What happens when a caller submits a protected request with an expired or structurally corrupted access credential? The system MUST reject the request as unauthorized (never as an unhandled internal server error) so clients can reliably trigger automatic session refresh.
- What happens when an unauthenticated caller accesses a protected resource without any access credential? The system MUST reject the request as unauthorized rather than forbidden so callers distinguish missing authentication from insufficient role privileges.
- What happens when a user attempts to register or sign in using an email address that differs only in letter casing or leading/trailing whitespace from an existing account? Both registration and sign-in trim whitespace and lowercase the email address before validation, lookup, and persistence so casing or whitespace variants resolve to the same canonical email.
- What happens when a user attempts to register using an email address that previously belonged to a soft-deactivated account? The email address remains permanently reserved (non-reusable) and the registration is rejected with a standardized conflict error.
- What happens when a user's account is soft-deactivated while they still hold an unexpired short-lived access credential or refresh cookie? Identity verification rejects deactivated accounts immediately, and all refresh sessions for that user are revoked upon deactivation.
- What happens when an already-revoked refresh credential is presented again (potential replay)? The system rejects the refresh attempt as unauthorized without issuing new credentials.
- What happens when an Administrator attempts to deactivate their own account or the last remaining active Administrator account? The system rejects the request with a standardized conflict error so the platform can never lock itself out of administrative control.
- What happens when an unexpected internal failure occurs during an authentication or authorization flow? The system returns a generic standardized server error without exposing passwords, credential values, email addresses, or internal stack traces.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: WHEN a guest submits a registration request with a unique normalized email address, non-blank display name, and compliant password, THE SYSTEM SHALL create an active user account assigned the `CUSTOMER` role and persist the trimmed, lowercased email and an irreversible salted adaptive hash of the password.
- **FR-002**: WHEN a guest submits a registration request with a missing display name, invalid email format (after trimming and lowercasing), or a password violating length or character constraints (`6–72` characters, at least 1 uppercase letter, 1 digit, and 1 special character), THE SYSTEM SHALL reject the request with a standardized validation error.
- **FR-003**: IF a registration request uses a normalized email address that already exists in the system (whether active or soft-deactivated), THEN THE SYSTEM SHALL reject the request with a standardized conflict error without revealing account details.
- **FR-004**: WHEN a caller submits a sign-in request, THE SYSTEM SHALL trim and lowercase the email address before validation and lookup, and SHALL reject missing or malformed email or blank password with a standardized validation error.
- **FR-005**: WHEN a caller submits a sign-in request with an email and password matching an active (non-deactivated) user account, THE SYSTEM SHALL issue a short-lived stateless access credential asserting the user's identity and role, persist a one-way cryptographic hash of a newly generated high-entropy refresh credential, attach the raw refresh credential in a script-inaccessible same-site session cookie scoped to authentication operations, and return the user's identifier, email, display name, role, and access credential.
- **FR-006**: IF a sign-in request references an unknown email address, an incorrect password, or a soft-deactivated user account, THEN THE SYSTEM SHALL reject the request with a uniform unauthorized error that does not distinguish among those failure reasons.
- **FR-007**: WHEN a caller submits a session refresh request carrying a valid, non-revoked, unexpired refresh session cookie belonging to an active user account, THE SYSTEM SHALL mark the presented refresh session as revoked, create and persist a new hashed refresh session, set a rotated refresh session cookie, and return a newly issued short-lived access credential.
- **FR-008**: IF a session refresh request is missing the refresh cookie or presents a refresh credential that is unknown, already revoked, or belongs to a deactivated account, THEN THE SYSTEM SHALL reject the request with a standardized unauthorized error without issuing new credentials.
- **FR-009**: IF a session refresh request presents a non-revoked refresh credential whose expiration time has passed, THEN THE SYSTEM SHALL mark that refresh session as revoked and reject the request with a standardized unauthorized error.
- **FR-010**: WHEN a caller submits a sign-out request carrying an active refresh session cookie, THE SYSTEM SHALL revoke the matching persisted refresh session, expire the refresh session cookie immediately, and return a confirmation response.
- **FR-011**: IF a caller submits a sign-out request with no refresh session cookie or with an unknown or already-revoked cookie, THEN THE SYSTEM SHALL still expire the refresh session cookie and complete idempotently without error.
- **FR-012**: WHEN an authenticated active user requests their current profile, THE SYSTEM SHALL return their identifier, email address, display name, and assigned role without returning password hashes or session secrets.
- **FR-013**: WHILE processing any protected request carrying an access credential, THE SYSTEM SHALL verify credential integrity, expiration, and that the referenced user account remains active before granting access.
- **FR-014**: IF a protected request is received with no access credential, a malformed credential, an invalid signature, an expired access credential, or a credential referencing a deactivated user, THEN THE SYSTEM SHALL reject the request with a standardized unauthorized error (never an unhandled server error or a forbidden error).
- **FR-015**: WHILE processing requests to public catalog read operations (categories, products, inventory availability) or public authentication lifecycle operations (register, sign-in, refresh, sign-out), THE SYSTEM SHALL permit access without requiring prior authentication.
- **FR-016**: IF an authenticated user attempts an operation restricted to the `ADMIN` role while holding only the `CUSTOMER` role, THEN THE SYSTEM SHALL reject the request with a standardized forbidden error.
- **FR-017**: WHILE enforcing role-based access control across domain workflows, THE SYSTEM SHALL restrict personal shopping workflows (cart, personal orders, and personal saved addresses) strictly to the `CUSTOMER` role (rejecting `ADMIN` accounts with a standardized forbidden error), while keeping administrative management workflows (administrative endpoints, order status updates, transaction/payment inspection, catalog/inventory mutations, and user deactivation) strictly `ADMIN`-only.
- **FR-018**: WHEN an authenticated `ADMIN` requests access to administrative capabilities (including the administrative dashboard), THE SYSTEM SHALL authorize and fulfill the request.
- **FR-019**: WHEN an authenticated `ADMIN` requests deactivation of an existing active user account that is neither the acting administrator's own account nor the last remaining active `ADMIN`, THE SYSTEM SHALL atomically mark that user account as soft-deactivated and revoke all active refresh sessions belonging to that user while keeping the account's email address permanently reserved.
- **FR-020**: IF an authenticated `ADMIN` requests deactivation of a non-existent or already-deactivated user account, THEN THE SYSTEM SHALL reject the request with a standardized not-found error; IF an authenticated `ADMIN` attempts to deactivate their own account or the last remaining active `ADMIN` account, THEN THE SYSTEM SHALL reject the request with a standardized conflict error.
- **FR-021**: WHILE serving authenticated cross-origin requests from authorized storefront origins, THE SYSTEM SHALL enforce explicit origin, method, header, and credential-sharing rules so browser clients can transmit access credentials and session cookies safely.
- **FR-022**: WHEN any expected or unexpected error occurs during authentication, authorization, or validation, THE SYSTEM SHALL return a uniform error envelope containing status code, sanitized message, and timestamp, and SHALL NEVER include passwords, password hashes, access credentials, refresh credentials, email addresses, or internal stack details in logs or external error payloads.

### Key Entities

- **User Account**: Represents a registered platform participant with a unique identifier, unique email address, irreversibly hashed password, display name, assigned role (`CUSTOMER` or `ADMIN`), and soft-deactivation flag.
- **User Role**: Bounded set of privilege levels governing access across the platform—`CUSTOMER` (default role for self-registered shoppers) and `ADMIN` (privileged store operator).
- **Refresh Session**: Server-tracked, revocable long-lived session record storing a one-way cryptographic hash of the refresh credential, the owning user reference, creation timestamp, expiration timestamp, and revocation flag.
- **Access Credential**: Short-lived, stateless, cryptographically signed bearer assertion identifying the authenticated user and role for request authorization.
- **Error Envelope**: Standardized error representation returned on all failure paths, containing a numeric status indicator, a user-safe message, and a timestamp.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of valid registration, sign-in, session refresh, sign-out, and profile retrieval requests complete with expected outcomes and zero exposure of raw passwords, hashes, or refresh credentials in responses or logs.
- **SC-002**: 100% of unauthenticated, expired-credential, or malformed-credential requests to protected operations are consistently rejected as unauthorized rather than forbidden or server error, enabling uninterrupted silent session refresh.
- **SC-003**: 100% of single-use refresh credential rotation checks prevent reuse of a previously rotated, expired, or explicitly signed-out refresh credential.
- **SC-004**: 100% of privilege-escalation attempts by guests or `CUSTOMER` accounts against `ADMIN`-only operations are blocked with a consistent unauthorized or forbidden response.
- **SC-005**: Deactivating a user account revokes 100% of that user's active refresh sessions within the same atomic operation so subsequent sign-in and refresh attempts fail immediately.
- **SC-006**: 100% of invalid-credential sign-in attempts (wrong password, unknown email, or deactivated account) produce indistinguishable error responses, preventing account-existence enumeration.

## Assumptions

- Self-registration always assigns the `CUSTOMER` role; `ADMIN` accounts are provisioned out-of-band through controlled operational seeding or administrative processes rather than public registration.
- Default credential lifetimes are 15 minutes for short-lived access credentials and 30 days for refresh sessions, configurable per deployment environment.
- Explicit sign-out revokes only the refresh session associated with the current device/browser cookie rather than terminating sessions on all other devices; account deactivation revokes all active refresh sessions across all devices.
- Production deployments require encrypted transport for the refresh session cookie, while local development environments may allow unencrypted transport via configuration.
- User deactivation uses soft-deletion to preserve referential integrity and historical auditability for orders, transactions, and saved addresses, and deactivated account emails remain permanently reserved without schema changes.
- **Future Compliance Extensibility (KVKK/GDPR)**: If KVKK/GDPR right-to-be-forgotten erasure is required in the future, permanently reserved deactivated emails can be extended via email anonymization on erasure or by scoping uniqueness through a partial unique index (`WHERE deleted = false`).
- Password reset, email verification, multi-factor authentication, and social/OAuth sign-in are out of scope for Phase 1 (`001-auth-rbac`).
