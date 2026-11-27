package edu.bu.met.wildmancs763.discussions;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.TEXT_PLAIN;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:discussions-test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.bootstrap-admin.username=admin",
        "app.bootstrap-admin.password=Bootstrap-admin-password-123",
        "app.security.rate-limit=1000"
})
@AutoConfigureMockMvc
@Transactional
class DiscussionApiFunctionalTests {

    private static final KeyPair RSA_KEYS = generateRsaKeyPair();
    private static final String ENCRYPTION_KEY = generateEncryptionKey();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    private String adminToken;
    private String userToken;

    @DynamicPropertySource
    static void cryptoProperties(DynamicPropertyRegistry registry) {
        registry.add("app.security.jwt.private-key",
                () -> Base64.getEncoder().encodeToString(RSA_KEYS.getPrivate().getEncoded()));
        registry.add("app.security.jwt.public-key",
                () -> Base64.getEncoder().encodeToString(RSA_KEYS.getPublic().getEncoded()));
        registry.add("app.encryption.key", () -> ENCRYPTION_KEY);
    }

    @BeforeEach
    void provisionResearcher() throws Exception {
        adminToken = login("admin", "Bootstrap-admin-password-123");
        provision("researcher", "Researcher-password-123", "STUDENT",
                "[\"project-42\"]", "[\"course-9\"]", "[\"lab-1\"]");
        userToken = login("researcher", "Researcher-password-123");
    }

    @Test
    void requiresAuthenticationAndRejectsInvalidJwtAlgorithmsAndClaims() throws Exception {
        mockMvc.perform(get("/api/v1/discussions/posts"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(APPLICATION_JSON)
                        .content("{\"username\":\"newuser\",\"password\":\"Strong-password-123\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health").header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("researcher"));

        String wrongAudience = signToken("research-discussion-board", "other-api", true);
        String wrongIssuer = signToken("wrong-issuer", "research-discussion-board-api", true);
        String missingExpiration = signToken(
                "research-discussion-board", "research-discussion-board-api", false);
        String expired = expiredToken();
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(wrongAudience)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(wrongIssuer)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(missingExpiration)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(expired)))
                .andExpect(status().isUnauthorized());

        String unsigned = base64Url("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "."
                + base64Url("{\"sub\":\"admin\"}") + ".";
        String hmac = hmacToken();
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(unsigned)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer(hmac)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health").header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk());
    }

    @Test
    void enforcesScopeMembershipAndAuthorOnlyMutations() throws Exception {
        String post = createPost(userToken, "Research update", "Shared project progress", "project-42");
        String postId = objectMapper.readTree(post).get("id").asText();

        provision("bob", "Bob-account-password-123", "STUDENT",
                "[\"project-99\"]", "[\"course-99\"]", "[]");
        String bobToken = login("bob", "Bob-account-password-123");

        mockMvc.perform(get("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(bobToken)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/discussions/posts")
                        .header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(put("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content(postJson("Admin edit", "not permitted", "project-42")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorHandle").value("researcher"));

        provision("faculty", "Faculty-account-password-123", "FACULTY",
                "[\"project-42\"]", "[\"course-9\"]", "[]");
        String facultyToken = login("faculty", "Faculty-account-password-123");
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId + "/comments")
                        .param("format", "text")
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId + "/comments")
                        .param("format", "text")
                        .header("Authorization", bearer(facultyToken)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(TEXT_PLAIN));
    }

    @Test
    void preservesSearchTimelineAndNestedCommentLifecycle() throws Exception {
        String post = createPost(userToken, "Dataset review", "Dataset review is Friday", "project-42");
        String postId = objectMapper.readTree(post).get("id").asText();
        String rootResponse = mockMvc.perform(post("/api/v1/discussions/posts/" + postId + "/comments")
                        .header("Authorization", bearer(userToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"message\":\"Root comment\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String rootId = objectMapper.readTree(rootResponse).get("id").asText();

        provision("bob", "Bob-account-password-123", "STUDENT",
                "[\"project-42\"]", "[\"course-9\"]", "[]");
        String bobToken = login("bob", "Bob-account-password-123");
        String replyResponse = mockMvc.perform(post("/api/v1/discussions/posts/" + postId + "/comments")
                        .header("Authorization", bearer(bobToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"message\":\"Nested dataset response\","
                                + "\"parentCommentId\":\"" + rootId + "\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String replyId = objectMapper.readTree(replyResponse).get("id").asText();

        mockMvc.perform(get("/api/v1/discussions/posts")
                        .param("keyword", "dataset")
                        .param("projectId", "project-42")
                        .param("authorHandle", "researcher")
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/v1/discussions/scopes/projects/project-42/timeline")
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId + "/comments")
                        .param("authorHandle", "bob")
                        .param("keyword", "dataset")
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].parentCommentId").value(rootId));

        mockMvc.perform(put("/api/v1/discussions/posts/" + postId + "/comments/" + replyId)
                        .header("Authorization", bearer(userToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"message\":\"unauthorized edit\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/discussions/posts/" + postId + "/comments/" + replyId)
                        .header("Authorization", bearer(bobToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"message\":\"Edited nested response\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Edited nested response"));
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId + "/comments/" + replyId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parentCommentId").value(rootId));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/discussions/posts/" + postId + "/comments/" + replyId)
                        .header("Authorization", bearer(bobToken)))
                .andExpect(status().isNoContent());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isNotFound());
    }

    @Test
    void validatesWritesSanitizesRichTextAndEncryptsPersistedContent() throws Exception {
        mockMvc.perform(post("/api/v1/discussions/posts")
                        .header("Authorization", bearer(userToken))
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "<script>bad</script>",
                                  "body": "safe body",
                                  "category": "PROJECT_UPDATE_BLOG",
                                  "projectId": "project-42"
                                }
                                """))
                .andExpect(status().isBadRequest());

        String response = createPost(userToken, "Safe title",
                "Before<script>alert(1)</script><b>safe format</b>", "project-42");
        JsonNode node = objectMapper.readTree(response);
        String postId = node.get("id").asText();
        String cleanBody = node.get("body").asText();
        assertFalse(cleanBody.toLowerCase().contains("<script"));
        assertTrue(cleanBody.contains("<b>safe format</b>"));

        entityManager.flush();
        String storedBody = jdbcTemplate.queryForObject(
                "select body from discussion_posts where id = ?",
                String.class, java.util.UUID.fromString(postId));
        assertTrue(storedBody.startsWith("enc:v1:"));
        assertFalse(storedBody.contains("safe format"));
        assertNotEquals(cleanBody, storedBody);

        mockMvc.perform(post("/api/v1/discussions/posts/" + postId + "/comments")
                        .header("Authorization", bearer(userToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"message\":\"<script>bad()</script>\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"username":"weakpass","password":"short","role":"STUDENT"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("16 to 72")));
    }

    @Test
    void allowsModerationWithoutGrantingContentMutationAndValidatesAssignedRows() throws Exception {
        String post = createPost(userToken, "Moderation target", "Content", "project-42");
        String postId = objectMapper.readTree(post).get("id").asText();
        mockMvc.perform(patch("/api/v1/discussions/posts/" + postId + "/moderation")
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"status\":\"hidden_by_moderator\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("hidden_by_moderator"));
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/discussions/posts/" + postId + "/moderation")
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content("{\"status\":\"active\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/discussions/posts/" + postId)
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/discussions/scopes/projects/project-99/timeline")
                        .header("Authorization", bearer(userToken)))
                .andExpect(status().isForbidden());
    }

    private String createPost(String token, String title, String body, String projectId) throws Exception {
        return mockMvc.perform(post("/api/v1/discussions/posts")
                        .header("Authorization", bearer(token))
                        .contentType(APPLICATION_JSON)
                        .content(postJson(title, body, projectId)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String postJson(String title, String body, String projectId) {
        return """
                {
                  "title": "%s",
                  "body": "%s",
                  "category": "PROJECT_UPDATE_BLOG",
                  "projectId": "%s"
                }
                """.formatted(title, body, projectId);
    }

    private void provision(
            String username, String password, String role,
            String projectIds, String courseIds, String labIds) throws Exception {
        mockMvc.perform(post("/api/v1/admin/users")
                        .header("Authorization", bearer(adminToken))
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s",
                                  "role": "%s",
                                  "projectIds": %s,
                                  "courseIds": %s,
                                  "labIds": %s
                                }
                                """.formatted(username, password, role, projectIds, courseIds, labIds)))
                .andExpect(status().isCreated());
    }

    private String login(String username, String password) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(response).get("accessToken").asText();
    }

    private String signToken(String issuer, String audience, boolean includeExpiration) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("researcher")
                .audience(List.of(audience))
                .issuedAt(now)
                .claim("roles", List.of("ADMIN"));
        if (includeExpiration) {
            claims.expiresAt(now.plusSeconds(60));
        }
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims.build())).getTokenValue();
    }

    private String expiredToken() {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("research-discussion-board")
                .subject("researcher")
                .audience(List.of("research-discussion-board-api"))
                .issuedAt(now.minusSeconds(180))
                .expiresAt(now.minusSeconds(120))
                .claim("roles", List.of("STUDENT"))
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    private String hmacToken() throws Exception {
        String header = base64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
        String payload = base64Url("{\"sub\":\"admin\"}");
        String content = header + "." + payload;
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec("test-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return content + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
    }

    private static String base64Url(String value) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static String generateEncryptionKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
