/* 
Architectural Header

Language stack: Java/Spring Boot
AI contribution: 100%
Human verification trails:
- I did not have time to write my own unit tests, but existing tests pass.
- Manual API testing using Postman, see conceptual journal
*/

package edu.bu.met.wildmancs763.discussions.api;

import edu.bu.met.wildmancs763.discussions.domain.ModerationStatus;
import edu.bu.met.wildmancs763.discussions.domain.PostCategory;
import edu.bu.met.wildmancs763.discussions.domain.UserRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class DiscussionDtos {

    private DiscussionDtos() {
    }

    public record PostRequest(
            @NotBlank @Size(max = 200) @Pattern(regexp = "^[^<>]*$") String title,
            @NotBlank @Size(max = 100000) String body,
            @NotNull PostCategory category,
            @Size(max = 20) List<@NotBlank @Size(max = 50) @Pattern(regexp = "^[^<>]*$") String> tags,
            @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String projectId,
            @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String courseId,
            @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String labId) {
    }

    public record PostResponse(
            UUID id,
            String title,
            String body,
            PostCategory category,
            List<String> tags,
            String scopeType,
            String scopeId,
            String projectId,
            String courseId,
            String labId,
            String authorHandle,
            ModerationStatus moderationStatus,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
    }

    public record CommentRequest(
            @NotBlank @Size(max = 10000) String message,
            UUID parentCommentId) {
    }

    public record CommentUpdateRequest(
            @NotBlank @Size(max = 10000) String message) {
    }

    public record CommentResponse(
            UUID id,
            UUID postId,
            UUID parentCommentId,
            String message,
            String authorHandle,
            ModerationStatus moderationStatus,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
    }

    public record ModerationRequest(@NotNull ModerationStatus status) {
    }

    public record UserRegistrationRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9._-]{3,30}$") String username,
            @NotBlank @Pattern(
                    regexp = "^(?=.*[A-Z])(?=.*[a-z])(?=.*\\d)(?=.*[^A-Za-z0-9])[^\\r\\n]{16,72}$",
                    message = "must be 16 to 72 characters and contain uppercase, lowercase, numeric, and special characters")
            String password,
            @Size(max = 100) Set<@NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String> projectIds,
            @Size(max = 100) Set<@NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String> courseIds,
            @Size(max = 100) Set<@NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String> labIds) {
    }

    public record UserLoginRequest(
            @NotBlank @Size(max = 30) String username,
            @NotBlank @Size(max = 72) String password) {
    }

    public record UserProvisionRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9._-]{3,30}$") String username,
            @NotBlank @Pattern(
                    regexp = "^(?=.*[A-Z])(?=.*[a-z])(?=.*\\d)(?=.*[^A-Za-z0-9])[^\\r\\n]{16,72}$",
                    message = "must be 16 to 72 characters and contain uppercase, lowercase, numeric, and special characters")
            String password,
            @NotNull UserRole role,
            @Size(max = 100) Set<@NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String> projectIds,
            @Size(max = 100) Set<@NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String> courseIds,
            @Size(max = 100) Set<@NotBlank @Pattern(regexp = "^[A-Za-z0-9._:-]{1,100}$") String> labIds) {
    }

    public record UserResponse(UUID id, String username, UserRole role, OffsetDateTime createdAt) {
    }

    public record AuthResponse(String accessToken, String tokenType, UserResponse user) {
    }

    public record ApiError(String error) {
    }
}
