package edu.bu.met.wildmancs763.discussions;

import edu.bu.met.wildmancs763.discussions.domain.DiscussionComment;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionCommentRepository;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionPostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.List;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:discussions-test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.bootstrap-admin.username=admin",
        "app.bootstrap-admin.password=Bootstrap-admin-password-123",
        "app.rate-limit.requests-per-minute=500"
})
@AutoConfigureMockMvc
@Transactional
class DiscussionApiFunctionalTests {

    private static final String ISSUER = "https://discussions.test";
    private static final String AUDIENCE = "discussions-api";
    private static final KeyPair TEST_KEY_PAIR = createKeyPair();
    private static final String TEST_FIELD_KEY = createFieldKey();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private DiscussionCommentRepository commentRepository;

    @Autowired
    private DiscussionPostRepository postRepository;

    private String adminToken;
    private String userToken;

    @DynamicPropertySource
    static void securityProperties(DynamicPropertyRegistry registry) {
        registry.add("app.jwt.issuer", () -> ISSUER);
        registry.add("app.jwt.audience", () -> AUDIENCE);
        registry.add("app.jwt.private-key", () -> pem("PRIVATE KEY", TEST_KEY_PAIR.getPrivate().getEncoded()));
        registry.add("app.jwt.public-key", () -> pem("PUBLIC KEY", TEST_KEY_PAIR.getPublic().getEncoded()));
        registry.add("app.crypto.field-key", () -> TEST_FIELD_KEY);
    }

    @BeforeEach
    void provisionAndLoginResearcher() throws Exception {
        adminToken = login("admin", "Bootstrap-admin-password-123");
        provisionUser("researcher", "Researcher-password-123", "STUDENT");
        userToken = login("researcher", "Researcher-password-123");
    }

    @Test
    void jwtRequiresSignatureAndRequiredClaimsAndProtectsAllNonLoginRoutes() throws Exception {
        String token = login("researcher", "Researcher-password-123");
        var claims = jwtDecoder.decode(token);
        org.junit.jupiter.api.Assertions.assertEquals(ISSUER, claims.getIssuer().toString());
        org.junit.jupiter.api.Assertions.assertTrue(claims.getAudience().contains(AUDIENCE));
        org.junit.jupiter.api.Assertions.assertNotNull(claims.getExpiresAt());

        String tamperedToken = token.substring(0, token.length() - 2) + "aa";
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + tamperedToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/discussions/posts"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token.replaceFirst(
                                "^[^.]+", "eyJhbGciOiJub25lIn0")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token.replaceFirst(
                                "^[^.]+", "eyJhbGciOiJIUzI1NiJ9")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        Instant now = Instant.now();
        String withoutExpiry = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .subject("researcher")
                        .audience(List.of(AUDIENCE))
                        .issuedAt(now)
                        .build()))
                .getTokenValue();
        org.junit.jupiter.api.Assertions.assertThrows(
                JwtException.class, () -> jwtDecoder.decode(withoutExpiry));
    }

    @Test
    void searchesAreScopedAndPostInputIsSanitizedAndValidated() throws Exception {
        String response = mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Project notes", "<script>alert(1)</script><b>Dataset review</b>",
                                "PROJECT_UPDATE_BLOG", "project-42")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").value(containsString("<b>Dataset review</b>")))
                .andExpect(jsonPath("$.body").value(org.hamcrest.Matchers.not(containsString("<script>"))))
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID postId = extractId(response);
        String storedPostBody = postRepository.findById(postId).orElseThrow().getBody();
        org.junit.jupiter.api.Assertions.assertFalse(storedPostBody.startsWith("enc:v1:"));
        org.junit.jupiter.api.Assertions.assertTrue(storedPostBody.contains("Dataset review"));

        mockMvc.perform(withBearer(get("/api/v1/discussions/posts")
                        .param("keyword", "Dataset")
                        .param("projectId", "project-42"), userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(withBearer(get("/api/v1/discussions/scopes/projects/project-42/timeline"), userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}", postId), userToken))
                .andExpect(status().isOk());

        mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Invalid ID", "Body", "PROJECT_UPDATE_BLOG", "project/other")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJsonWithTwoScopes()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("Exactly one")));
    }

    @Test
    void authenticatedUsersCanReadAndCreateButOnlyAuthorsOrAdminsCanEdit()
            throws Exception {
        UUID postId = createPostAndGetId();
        provisionUser("otherstudent", "Other-student-password-123", "STUDENT");
        String otherToken = login("otherstudent", "Other-student-password-123");

        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}", postId), otherToken))
                .andExpect(status().isOk());
        mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Other project", "Body", "PROJECT_UPDATE_BLOG", "project-other")))
                .andExpect(status().isCreated());

        String otherCommentResponse = mockMvc.perform(withBearer(
                        post("/api/v1/discussions/posts/{postId}/comments", postId), otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Any authenticated user may comment\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID otherCommentId = extractId(otherCommentResponse);
        mockMvc.perform(withBearer(put(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", postId, otherCommentId),
                        userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Not the comment author\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(delete(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", postId, otherCommentId),
                        userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(put(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", postId, otherCommentId),
                        otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Comment author edit\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(withBearer(put("/api/v1/discussions/posts/{postId}", postId), otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Not the author", "Denied", "PROJECT_UPDATE_BLOG", "project-42")))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(put("/api/v1/discussions/posts/{postId}", postId), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Owner edit", "Allowed", "PROJECT_UPDATE_BLOG", "project-42")))
                .andExpect(status().isOk());
        mockMvc.perform(withBearer(put("/api/v1/discussions/posts/{postId}", postId), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Admin edit", "Allowed admin edit",
                                "PROJECT_UPDATE_BLOG", "project-42")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Admin edit"));
        mockMvc.perform(withBearer(delete("/api/v1/discussions/posts/{postId}", postId), otherToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(delete("/api/v1/discussions/posts/{postId}/comments/{commentId}",
                        postId, otherCommentId), adminToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(withBearer(delete("/api/v1/discussions/posts/{postId}", postId), adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void ordinaryPostAndCommentContentRemainsPlaintextAndSafeInResponses() throws Exception {
        UUID postId = createPostAndGetId();
        String created = mockMvc.perform(withBearer(
                        post("/api/v1/discussions/posts/{postId}/comments", postId), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"<script>run()</script><b>Confidential feedback</b>\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value(containsString("<b>Confidential feedback</b>")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(containsString("<script>"))))
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID commentId = extractId(created);

        DiscussionComment stored = commentRepository.findById(commentId).orElseThrow();
        org.junit.jupiter.api.Assertions.assertFalse(stored.getMessage().startsWith("enc:v1:"));
        org.junit.jupiter.api.Assertions.assertTrue(stored.getMessage().contains("Confidential feedback"));

        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}/comments", postId), userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].message").value(containsString("Confidential feedback")));
        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", postId, commentId), userToken))
                .andExpect(status().isOk());
    }

    @Test
    void facultyModeratesWithPrivateNotesAndAuthenticatedUsersCanExport() throws Exception {
        UUID postId = createPostAndGetId();
        String commentResponse = mockMvc.perform(withBearer(
                        post("/api/v1/discussions/posts/{postId}/comments", postId), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Initial response\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID commentId = extractId(commentResponse);

        provisionUser("faculty", "Faculty-account-password-123", "FACULTY_INSTRUCTOR");
        String facultyToken = login("faculty", "Faculty-account-password-123");
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}/comments", postId)
                        .param("format", "text"), userToken))
                .andExpect(status().isOk());
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}/comments", postId)
                        .param("format", "text"), facultyToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(header().string("Content-Disposition", containsString("attachment")));
        mockMvc.perform(withBearer(patch(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}/moderation", postId, commentId),
                        userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"reported","moderationNote":"Student cannot moderate"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(patch(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}/moderation", postId, commentId),
                        facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"reported\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(withBearer(patch(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}/moderation", postId, commentId),
                        facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"reported","moderationNote":"Flagged for review"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("reported"))
                .andExpect(jsonPath("$.moderationNote").value("Flagged for review"))
                .andExpect(jsonPath("$.moderatedBySub").value("faculty"));
        org.junit.jupiter.api.Assertions.assertTrue(commentRepository.findById(commentId)
                .orElseThrow().getModerationNote().startsWith("enc:v1:"));
        org.junit.jupiter.api.Assertions.assertFalse(commentRepository.findById(commentId)
                .orElseThrow().getModerationNote().contains("Flagged for review"));
        mockMvc.perform(withBearer(put(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", postId, commentId), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Admin may edit another author's comment\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", postId, commentId), userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationNote").doesNotExist())
                .andExpect(jsonPath("$.moderatedBySub").doesNotExist());
    }

    @Test
    void hiddenPostsAndCommentsAreLimitedToTheirAuthorsAndModeratorsEverywhere() throws Exception {
        UUID hiddenPostId = createPostAndGetId("Hidden post phrase", "Unique hidden search content");
        UUID activePostId = createPostAndGetId("Active parent post", "Active parent content");
        String commentJson = mockMvc.perform(withBearer(
                        post("/api/v1/discussions/posts/{postId}/comments", activePostId), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hidden comment phrase\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID hiddenCommentId = extractId(commentJson);

        provisionUser("otherstudent", "Other-student-password-123", "STUDENT");
        String otherToken = login("otherstudent", "Other-student-password-123");
        provisionUser("faculty", "Faculty-account-password-123", "FACULTY_INSTRUCTOR");
        String facultyToken = login("faculty", "Faculty-account-password-123");

        mockMvc.perform(withBearer(patch(
                        "/api/v1/discussions/posts/{postId}/moderation", hiddenPostId), facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"hidden_by_moderator","moderationNote":"Private post conduct note"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationNote").value("Private post conduct note"));
        org.junit.jupiter.api.Assertions.assertTrue(postRepository.findById(hiddenPostId)
                .orElseThrow().getModerationNote().startsWith("enc:v1:"));
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}", hiddenPostId), otherToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts")
                        .param("keyword", "Unique hidden search content"), otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/scopes/projects/project-42/timeline")
                        .param("keyword", "Unique hidden search content"), otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}/comments", hiddenPostId)
                        .param("format", "text"), otherToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}", hiddenPostId), userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationNote").doesNotExist());
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}", hiddenPostId), facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationNote").value("Private post conduct note"));

        mockMvc.perform(withBearer(patch(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}/moderation",
                        activePostId, hiddenCommentId), facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"hidden_by_moderator","moderationNote":"Private comment conduct note"}
                                """))
                .andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertTrue(commentRepository.findById(hiddenCommentId)
                .orElseThrow().getModerationNote().startsWith("enc:v1:"));
        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}",
                        activePostId, hiddenCommentId), otherToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}/comments", activePostId)
                        .param("keyword", "Hidden comment phrase"), otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(withBearer(get("/api/v1/discussions/posts/{postId}/comments", activePostId)
                        .param("format", "text"), otherToken))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Hidden comment phrase"))));
        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}",
                        activePostId, hiddenCommentId), userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationNote").doesNotExist());
        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}",
                        activePostId, hiddenCommentId), facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationNote").value("Private comment conduct note"));
    }

    @Test
    void accountProvisioningEnforcesPasswordPolicyAndRoleBoundaries() throws Exception {
        mockMvc.perform(withBearer(post("/api/v1/admin/users"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"baduser","password":"short","role":"ADMIN"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(post("/api/v1/admin/users"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"baduser","password":"weak-password-123","role":"STUDENT"}
                                """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(withBearer(post("/api/v1/admin/users"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username":"faculty2",
                                  "password":"Faculty-account-password-456",
                                  "role":"FACULTY_INSTRUCTOR"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("FACULTY_INSTRUCTOR"));
        mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Student announcement", "Denied", "ACADEMIC_ANNOUNCEMENT",
                                "project-42")))
                .andExpect(status().isForbidden());
        String facultyToken = login("faculty2", "Faculty-account-password-456");
        mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson("Faculty announcement", "Allowed", "ACADEMIC_ANNOUNCEMENT",
                                "project-42")))
                .andExpect(status().isCreated());
        mockMvc.perform(withBearer(get("/actuator/health"), userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(get("/actuator/health"), adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void validatesCommentInputAndPreventsCrossPostResourceAccess() throws Exception {
        UUID firstPostId = createPostAndGetId();
        UUID secondPostId = createPostAndGetId();
        String commentResponse = mockMvc.perform(withBearer(
                        post("/api/v1/discussions/posts/{postId}/comments", firstPostId), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Initial response\"}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID commentId = extractId(commentResponse);

        mockMvc.perform(withBearer(get(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", secondPostId, commentId),
                        userToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(withBearer(put(
                        "/api/v1/discussions/posts/{postId}/comments/{commentId}", firstPostId, commentId), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"<script></script>\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsOversizedRequestBodiesBeforeControllerProcessing() throws Exception {
        mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("x".repeat(262145)))
                .andExpect(status().isPayloadTooLarge());
    }

    private UUID createPostAndGetId() throws Exception {
        return createPostAndGetId("Research update", "Shared project progress");
    }

    private UUID createPostAndGetId(String title, String body) throws Exception {
        String response = mockMvc.perform(withBearer(post("/api/v1/discussions/posts"), userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postJson(title, body, "PROJECT_UPDATE_BLOG", "project-42")))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return extractId(response);
    }

    private void provisionUser(
            String username,
            String password,
            String role) throws Exception {
        mockMvc.perform(withBearer(post("/api/v1/admin/users"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username":"%s",
                                  "password":"%s",
                                  "role":"%s"
                                }
                                """.formatted(username, password, role)))
                .andExpect(status().isCreated());
    }

    private String login(String username, String password) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        Matcher matcher = Pattern.compile("\"accessToken\"\\s*:\\s*\"([^\"]+)\"").matcher(response);
        if (!matcher.find()) {
            throw new IllegalStateException("Login response did not contain an access token.");
        }
        return matcher.group(1);
    }

    private MockHttpServletRequestBuilder withBearer(
            MockHttpServletRequestBuilder request,
            String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private UUID extractId(String response) {
        Matcher matcher = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(response);
        if (!matcher.find()) {
            throw new IllegalStateException("Response did not contain a resource ID.");
        }
        return UUID.fromString(matcher.group(1));
    }

    private String postJson(String title, String body, String category, String projectId) {
        return """
                {
                  "title": "%s",
                  "body": "%s",
                  "category": "%s",
                  "tags": ["research", "weekly"],
                  "projectId": "%s"
                }
                """.formatted(title, body, category, projectId);
    }

    private String postJsonWithTwoScopes() {
        return """
                {
                  "title": "Announcement",
                  "body": "Body",
                  "category": "ACADEMIC_ANNOUNCEMENT",
                  "projectId": "project-42",
                  "labId": "lab-1"
                }
                """;
    }

    private static KeyPair createKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (java.security.GeneralSecurityException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static String pem(String type, byte[] encodedKey) {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encodedKey);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----";
    }

    private static String createFieldKey() {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }
}
