/* 
Architectural Header

Language stack: Java/Spring Boot
AI contribution: 100%
Human verification trails:
- I did not have time to write my own unit tests, but existing tests pass.
- Manual API testing using Postman, see conceptual journal
*/

package edu.bu.met.wildmancs763.discussions.service;

import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.UserProvisionRequest;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.UserRegistrationRequest;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.UserResponse;
import edu.bu.met.wildmancs763.discussions.api.ResourceConflictException;
import edu.bu.met.wildmancs763.discussions.api.ResourceNotFoundException;
import edu.bu.met.wildmancs763.discussions.domain.DiscussionUser;
import edu.bu.met.wildmancs763.discussions.domain.UserRole;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionUserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@Transactional
public class UserAccountService {

    private static final Pattern STRONG_PASSWORD = Pattern.compile(
            "^(?=.*[A-Z])(?=.*[a-z])(?=.*\\d)(?=.*[^A-Za-z0-9])[^\\r\\n]{16,72}$");

    private final DiscussionUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserAccountService(
            DiscussionUserRepository userRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public UserResponse register(UserRegistrationRequest request) {
        Set<String> projectIds = normalizeScopes(request.projectIds());
        Set<String> courseIds = normalizeScopes(request.courseIds());
        Set<String> labIds = normalizeScopes(request.labIds());
        validateAssignments(UserRole.STUDENT, projectIds, courseIds);
        return createUser(request.username(), request.password(), UserRole.STUDENT,
                projectIds, courseIds, labIds);
    }

    public UserResponse provision(UserProvisionRequest request) {
        Set<String> projectIds = normalizeScopes(request.projectIds());
        Set<String> courseIds = normalizeScopes(request.courseIds());
        Set<String> labIds = normalizeScopes(request.labIds());
        validateAssignments(request.role(), projectIds, courseIds);
        return createUser(request.username(), request.password(), request.role(),
                projectIds, courseIds, labIds);
    }

    public UserResponse getUser(String username) {
        return userRepository.findByUsername(normalizeUsername(username))
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
    }

    public void createBootstrapAdmin(String username, String password) {
        String normalizedUsername = normalizeUsername(username);
        validatePasswordBytes(password);
        DiscussionUser existingUser = userRepository.findByUsername(normalizedUsername).orElse(null);
        if (existingUser != null) {
            if (existingUser.getRole() != UserRole.ADMIN) {
                throw new IllegalStateException(
                        "The configured bootstrap administrator username is already assigned to a non-admin user.");
            }
            return;
        }
        persistUser(normalizedUsername, password, UserRole.ADMIN, Set.of(), Set.of(), Set.of());
    }

    private UserResponse createUser(
            String username, String password, UserRole role,
            Set<String> projectIds, Set<String> courseIds, Set<String> labIds) {
        String normalizedUsername = normalizeUsername(username);
        validatePasswordBytes(password);
        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new ResourceConflictException("Username is already registered.");
        }
        return toResponse(persistUser(normalizedUsername, password, role,
                projectIds, courseIds, labIds));
    }

    private DiscussionUser persistUser(
            String username, String password, UserRole role,
            Set<String> projectIds, Set<String> courseIds, Set<String> labIds) {
        try {
            return userRepository.saveAndFlush(new DiscussionUser(
                    username, passwordEncoder.encode(password), role,
                    projectIds, courseIds, labIds));
        } catch (DataIntegrityViolationException exception) {
            throw new ResourceConflictException("Username is already registered.");
        }
    }

    private String normalizeUsername(String username) {
        if (!StringUtils.hasText(username)) {
            throw new IllegalArgumentException("Username must contain 3 to 30 letters, numbers, dots, underscores, or hyphens.");
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("^[a-z0-9._-]{3,30}$")) {
            throw new IllegalArgumentException("Username must contain 3 to 30 letters, numbers, dots, underscores, or hyphens.");
        }
        return normalized;
    }

    private void validatePasswordBytes(String password) {
        if (!STRONG_PASSWORD.matcher(password).matches()) {
            throw new IllegalArgumentException(
                    "Password must be 16 to 72 characters and contain uppercase, lowercase, numeric, and special characters.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must be no more than 72 UTF-8 bytes.");
        }
    }

    private Set<String> normalizeScopes(Set<String> scopeIds) {
        if (scopeIds == null) {
            return Set.of();
        }
        return scopeIds.stream().map(String::trim).map(value -> {
            if (!value.matches("^[A-Za-z0-9._:-]{1,100}$")) {
                throw new IllegalArgumentException("Scope IDs may contain only letters, numbers, dots, underscores, colons, and hyphens.");
            }
            return value.toLowerCase(Locale.ROOT);
        }).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private void validateAssignments(UserRole role, Set<String> projectIds, Set<String> courseIds) {
        if (role != UserRole.ADMIN && (projectIds.isEmpty() || courseIds.isEmpty())) {
            throw new IllegalArgumentException(
                    "Student and faculty accounts must be assigned to at least one project and one course.");
        }
    }

    private UserResponse toResponse(DiscussionUser user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getRole(), user.getCreatedAt());
    }
}
