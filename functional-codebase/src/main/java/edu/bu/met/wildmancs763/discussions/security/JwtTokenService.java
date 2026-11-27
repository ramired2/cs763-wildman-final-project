package edu.bu.met.wildmancs763.discussions.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Service
public class JwtTokenService {

    private final JwtEncoder encoder;
    private final String issuer;
    private final String audience;
    private final long lifetimeSeconds;

    public JwtTokenService(
            JwtEncoder encoder,
            @Value("${app.security.jwt.issuer}") String issuer,
            @Value("${app.security.jwt.audience}") String audience,
            @Value("${app.security.jwt.lifetime-seconds:900}") long lifetimeSeconds) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.audience = audience;
        if (lifetimeSeconds < 60 || lifetimeSeconds > 3600) {
            throw new IllegalStateException("JWT lifetime must be between 60 and 3600 seconds.");
        }
        this.lifetimeSeconds = lifetimeSeconds;
    }

    public String issue(String subject, Collection<String> roles) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(subject)
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(lifetimeSeconds))
                .claim("roles", List.copyOf(roles))
                .build();
        return encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }
}
