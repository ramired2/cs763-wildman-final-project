package edu.bu.met.wildmancs763.discussions.api;

import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.AuthResponse;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.UserLoginRequest;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.UserResponse;
import edu.bu.met.wildmancs763.discussions.domain.DiscussionUser;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionUserRepository;
import edu.bu.met.wildmancs763.discussions.security.JwtTokenService;
import edu.bu.met.wildmancs763.discussions.service.UserAccountService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final Logger logger = LoggerFactory.getLogger(AuthController.class);

    private final AuthenticationManager authenticationManager;
    private final UserAccountService userAccountService;
    private final DiscussionUserRepository userRepository;
    private final JwtTokenService jwtTokenService;

    public AuthController(
            AuthenticationManager authenticationManager,
            UserAccountService userAccountService,
            DiscussionUserRepository userRepository,
            JwtTokenService jwtTokenService) {
        this.authenticationManager = authenticationManager;
        this.userAccountService = userAccountService;
        this.userRepository = userRepository;
        this.jwtTokenService = jwtTokenService;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody UserLoginRequest request) {
        String auditUsername = request.username().replaceAll("[^A-Za-z0-9._-]", "_");
        try {
            if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
                throw new BadCredentialsException("Invalid username or password.");
            }
            Authentication authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(
                            request.username().trim(), request.password()));
            DiscussionUser user = userRepository.findByUsername(authentication.getName())
                    .orElseThrow(() -> new BadCredentialsException("Invalid username or password."));
            JwtTokenService.IssuedToken token = jwtTokenService.issue(user);
            UserResponse userResponse = userAccountService.getUser(authentication.getName());
            logger.info("api_audit time={} username={} method=POST path=/api/v1/auth/login status=200",
                    OffsetDateTime.now(ZoneOffset.UTC), user.getUsername());
            return new AuthResponse(token.value(), "Bearer", token.expiresAt(), userResponse);
        } catch (AuthenticationException exception) {
            logger.warn("api_audit time={} username={} method=POST path=/api/v1/auth/login status=401",
                    OffsetDateTime.now(ZoneOffset.UTC), auditUsername);
            throw new BadCredentialsException("Invalid username or password.");
        }
    }

    @GetMapping("/me")
    public UserResponse currentUser(Authentication authentication) {
        return userAccountService.getUser(authentication.getName());
    }
}
