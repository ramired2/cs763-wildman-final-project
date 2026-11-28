/* 
Architectural Header

Language stack: Java/Spring Boot
AI contribution: 100%
Human verification trails:
- I did not have time to write my own unit tests, but existing tests pass.
- Manual API testing using Postman, see conceptual journal
*/

package edu.bu.met.wildmancs763.discussions.service;

import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.CommentRequest;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.CommentResponse;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.CommentUpdateRequest;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.PostRequest;
import edu.bu.met.wildmancs763.discussions.api.DiscussionDtos.PostResponse;
import edu.bu.met.wildmancs763.discussions.api.InvalidRequestException;
import edu.bu.met.wildmancs763.discussions.api.ResourceNotFoundException;
import edu.bu.met.wildmancs763.discussions.domain.DiscussionComment;
import edu.bu.met.wildmancs763.discussions.domain.DiscussionPost;
import edu.bu.met.wildmancs763.discussions.domain.DiscussionUser;
import edu.bu.met.wildmancs763.discussions.domain.ModerationStatus;
import edu.bu.met.wildmancs763.discussions.domain.PostCategory;
import edu.bu.met.wildmancs763.discussions.domain.ScopeType;
import edu.bu.met.wildmancs763.discussions.domain.UserRole;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionCommentRepository;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionPostRepository;
import edu.bu.met.wildmancs763.discussions.security.FieldEncryptionService;
import edu.bu.met.wildmancs763.discussions.security.InputSanitizer;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;

@Service
@Transactional
public class DiscussionService {

    private final DiscussionPostRepository postRepository;
    private final DiscussionCommentRepository commentRepository;
    private final DiscussionAuthorizationService authorizationService;
    private final FieldEncryptionService encryptionService;
    private final InputSanitizer inputSanitizer;

    public DiscussionService(
            DiscussionPostRepository postRepository,
            DiscussionCommentRepository commentRepository,
            DiscussionAuthorizationService authorizationService,
            FieldEncryptionService encryptionService,
            InputSanitizer inputSanitizer) {
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.authorizationService = authorizationService;
        this.encryptionService = encryptionService;
        this.inputSanitizer = inputSanitizer;
    }

    public PostResponse createPost(PostRequest request, String authorHandle) {
        DiscussionPost post = new DiscussionPost();
        applyPostRequest(post, request);
        DiscussionUser actor = authorizationService.requireActor(authorHandle);
        requireAnnouncementPrivilege(post, actor);
        post.setAuthorHandle(authorHandle);
        return toPostResponse(postRepository.save(post), actor);
    }

    @Transactional(readOnly = true)
    public List<PostResponse> listPosts(
            String keyword,
            String projectId,
            String courseId,
            String labId,
            PostCategory category,
            String authorHandle,
            OffsetDateTime from,
            OffsetDateTime to,
            String actorName) {
        validateRange(from, to);
        validateSearchFilters(keyword, projectId, courseId, labId, authorHandle);
        DiscussionUser actor = authorizationService.requireActor(actorName);
        return postRepository.findAll().stream()
                .filter(post -> canReadPost(post, actor))
                .filter(matchesKeyword(keyword))
                .filter(post -> matchesScope(post, ScopeType.PROJECT, projectId))
                .filter(post -> matchesScope(post, ScopeType.COURSE, courseId))
                .filter(post -> matchesScope(post, ScopeType.LAB, labId))
                .filter(post -> category == null || post.getCategory() == category)
                .filter(post -> matchesAuthor(post.getAuthorHandle(), authorHandle))
                .filter(post -> withinRange(post.getCreatedAt(), from, to))
                .sorted(Comparator.comparing(DiscussionPost::getCreatedAt).reversed())
                .map(post -> toPostResponse(post, actor))
                .toList();
    }

    @Transactional(readOnly = true)
    public PostResponse getPost(UUID postId, String actorName) {
        DiscussionUser actor = authorizationService.requireActor(actorName);
        return toPostResponse(requireReadablePost(postId, actor), actor);
    }

    public PostResponse updatePost(UUID postId, PostRequest request, String authorHandle) {
        DiscussionPost post = requirePost(postId);
        DiscussionUser actor = authorizationService.requireActor(authorHandle);
        ensureCanManage(post.getAuthorHandle(), actor);
        applyPostRequest(post, request);
        requireAnnouncementPrivilege(post, actor);
        return toPostResponse(postRepository.saveAndFlush(post), actor);
    }

    public void deletePost(UUID postId, String authorHandle) {
        DiscussionPost post = requirePost(postId);
        ensureCanManage(post.getAuthorHandle(), authorizationService.requireActor(authorHandle));
        postRepository.delete(post);
    }

    @Transactional(readOnly = true)
    public List<PostResponse> scopeTimeline(
            String scopeTypeValue,
            String scopeId,
            String keyword,
            PostCategory category,
            OffsetDateTime from,
            OffsetDateTime to,
            String actorName) {
        ScopeType scopeType = ScopeType.fromPath(scopeTypeValue);
        validateScopeId(scopeId);
        validateRange(from, to);
        validateSearchFilters(keyword, null, null, null, null);
        DiscussionUser actor = authorizationService.requireActor(actorName);
        return postRepository.findAll().stream()
                .filter(post -> canReadPost(post, actor))
                .filter(post -> post.getScopeType() == scopeType
                        && post.getScopeId().equalsIgnoreCase(scopeId))
                .filter(matchesKeyword(keyword))
                .filter(post -> category == null || post.getCategory() == category)
                .filter(post -> withinRange(post.getCreatedAt(), from, to))
                .sorted(Comparator.comparing(DiscussionPost::getCreatedAt))
                .map(post -> toPostResponse(post, actor))
                .toList();
    }

    public CommentResponse createComment(UUID postId, CommentRequest request, String authorHandle) {
        DiscussionUser actor = authorizationService.requireActor(authorHandle);
        DiscussionPost post = requireReadablePost(postId, actor);
        DiscussionComment parent = null;
        if (request.parentCommentId() != null) {
            parent = requireComment(postId, request.parentCommentId());
            if (!canReadComment(parent, actor)) {
                throw new ResourceNotFoundException("Parent comment not found.");
            }
        }

        DiscussionComment comment = new DiscussionComment();
        comment.setPost(post);
        comment.setParentComment(parent);
        comment.setMessage(sanitizeComment(request.message()));
        comment.setAuthorHandle(authorHandle);
        return toCommentResponse(commentRepository.save(comment), actor);
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> listComments(
            UUID postId,
            String keyword,
            String authorHandle,
            OffsetDateTime from,
            OffsetDateTime to,
            String actorName) {
        DiscussionUser actor = authorizationService.requireActor(actorName);
        requireReadablePost(postId, actor);
        validateRange(from, to);
        validateSearchFilters(keyword, null, null, null, authorHandle);
        return commentRepository.findByPost_IdOrderByCreatedAtAscIdAsc(postId).stream()
                .filter(comment -> canReadComment(comment, actor))
                .filter(matchesCommentKeyword(keyword))
                .filter(comment -> matchesAuthor(comment.getAuthorHandle(), authorHandle))
                .filter(comment -> withinRange(comment.getCreatedAt(), from, to))
                .map(comment -> toCommentResponse(comment, actor))
                .toList();
    }

    @Transactional(readOnly = true)
    public CommentResponse getComment(UUID postId, UUID commentId, String actorName) {
        DiscussionUser actor = authorizationService.requireActor(actorName);
        requireReadablePost(postId, actor);
        DiscussionComment comment = requireComment(postId, commentId);
        if (!canReadComment(comment, actor)) {
            throw new ResourceNotFoundException("Comment not found.");
        }
        return toCommentResponse(comment, actor);
    }

    public CommentResponse updateComment(
            UUID postId,
            UUID commentId,
            CommentUpdateRequest request,
            String authorHandle) {
        DiscussionUser actor = authorizationService.requireActor(authorHandle);
        requireReadablePost(postId, actor);
        DiscussionComment comment = requireComment(postId, commentId);
        if (!canReadComment(comment, actor)) {
            throw new ResourceNotFoundException("Comment not found.");
        }
        ensureCanManage(comment.getAuthorHandle(), actor);
        comment.setMessage(sanitizeComment(request.message()));
        return toCommentResponse(commentRepository.saveAndFlush(comment), actor);
    }

    public void deleteComment(UUID postId, UUID commentId, String authorHandle) {
        DiscussionUser actor = authorizationService.requireActor(authorHandle);
        requireReadablePost(postId, actor);
        DiscussionComment comment = requireComment(postId, commentId);
        ensureCanManage(comment.getAuthorHandle(), actor);
        commentRepository.delete(comment);
    }

    public PostResponse moderatePost(
            UUID postId, ModerationStatus status, String moderationNote, String actorName) {
        DiscussionPost post = requirePost(postId);
        DiscussionUser actor = authorizationService.requireActor(actorName);
        authorizationService.requireFacultyOrAdmin(actor);
        post.setModerationStatus(status);
        post.setModerationNote(encryptModerationNote(status, moderationNote));
        post.setModeratedBySub(actor.getUsername());
        return toPostResponse(postRepository.saveAndFlush(post), actor);
    }

    public CommentResponse moderateComment(
            UUID postId,
            UUID commentId,
            ModerationStatus status,
            String moderationNote,
            String actorName) {
        requirePost(postId);
        DiscussionUser actor = authorizationService.requireActor(actorName);
        authorizationService.requireFacultyOrAdmin(actor);
        DiscussionComment comment = requireComment(postId, commentId);
        comment.setModerationStatus(status);
        comment.setModerationNote(encryptModerationNote(status, moderationNote));
        comment.setModeratedBySub(actor.getUsername());
        return toCommentResponse(commentRepository.saveAndFlush(comment), actor);
    }

    private void applyPostRequest(DiscussionPost post, PostRequest request) {
        ScopeType scopeType;
        String scopeId = null;
        int scopeCount = 0;
        scopeType = null;
        if (StringUtils.hasText(request.projectId())) {
            scopeCount++;
            scopeType = ScopeType.PROJECT;
            scopeId = request.projectId();
        }
        if (StringUtils.hasText(request.courseId())) {
            scopeCount++;
            scopeType = ScopeType.COURSE;
            scopeId = request.courseId();
        }
        if (StringUtils.hasText(request.labId())) {
            scopeCount++;
            scopeType = ScopeType.LAB;
            scopeId = request.labId();
        }
        if (scopeCount != 1) {
            throw new InvalidRequestException("Exactly one of projectId, courseId, or labId is required.");
        }
        validateScopeId(scopeId);

        List<String> tags = request.tags() == null ? List.of() : request.tags();
        LinkedHashSet<String> normalizedTags = new LinkedHashSet<>();
        for (String tag : tags) {
            if (!StringUtils.hasText(tag) || tag.trim().length() > 50) {
                throw new InvalidRequestException("Tags must contain 1 to 50 non-blank characters.");
            }
            String safeTag = inputSanitizer.sanitizePlainText(tag.trim()).trim();
            if (safeTag.isEmpty()) {
                throw new InvalidRequestException("Tags must contain 1 to 50 non-blank characters.");
            }
            normalizedTags.add(safeTag);
        }

        String title = inputSanitizer.sanitizePlainText(request.title().trim()).trim();
        String body = inputSanitizer.sanitizeRichText(request.body().trim());
        if (title.isEmpty() || body.isBlank()) {
            throw new InvalidRequestException("Title and body must contain visible text.");
        }
        post.setTitle(title);
        post.setBody(body);
        post.setCategory(request.category());
        post.setTags(new ArrayList<>(normalizedTags));
        post.setScopeType(scopeType);
        post.setScopeId(scopeId.trim());
    }

    private DiscussionPost requirePost(UUID postId) {
        return postRepository.findById(postId)
                .orElseThrow(() -> new ResourceNotFoundException("Post not found."));
    }

    private DiscussionPost requireReadablePost(UUID postId, DiscussionUser actor) {
        DiscussionPost post = requirePost(postId);
        if (!canReadPost(post, actor)) {
            throw new ResourceNotFoundException("Post not found.");
        }
        return post;
    }

    private String sanitizeComment(String message) {
        String sanitized = inputSanitizer.sanitizeRichText(message.trim());
        if (sanitized.isBlank()) {
            throw new InvalidRequestException("Comment message must contain visible text.");
        }
        return sanitized;
    }

    private DiscussionComment requireComment(UUID postId, UUID commentId) {
        DiscussionComment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment not found."));
        if (!comment.getPost().getId().equals(postId)) {
            throw new ResourceNotFoundException("Comment not found.");
        }
        return comment;
    }

    private Predicate<DiscussionPost> matchesKeyword(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return post -> true;
        }
        String normalized = keyword.trim().toLowerCase(Locale.ROOT);
        return post -> contains(post.getTitle(), normalized)
                || contains(post.getBody(), normalized)
                || post.getTags().stream().anyMatch(tag -> contains(tag, normalized));
    }

    private Predicate<DiscussionComment> matchesCommentKeyword(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return comment -> true;
        }
        String normalized = keyword.trim().toLowerCase(Locale.ROOT);
        return comment -> contains(comment.getMessage(), normalized);
    }

    private boolean matchesScope(DiscussionPost post, ScopeType type, String scopeId) {
        return !StringUtils.hasText(scopeId)
                || (post.getScopeType() == type && post.getScopeId().equalsIgnoreCase(scopeId.trim()));
    }

    private boolean matchesAuthor(String actual, String requested) {
        return !StringUtils.hasText(requested) || actual.equalsIgnoreCase(requested.trim());
    }

    private void ensureCanManage(String contentAuthor, DiscussionUser actor) {
        if (!actor.getUsername().equalsIgnoreCase(contentAuthor)
                && actor.getRole() != UserRole.ADMIN) {
            throw new AccessDeniedException("Only the author or an administrator can edit or delete this content.");
        }
    }

    private void requireAnnouncementPrivilege(DiscussionPost post, DiscussionUser actor) {
        if (post.getCategory() == PostCategory.ACADEMIC_ANNOUNCEMENT) {
            authorizationService.requireFacultyOrAdmin(actor);
        }
    }

    private boolean canReadPost(DiscussionPost post, DiscussionUser actor) {
        return post.getModerationStatus() != ModerationStatus.HIDDEN_BY_MODERATOR
                || authorizationService.mayReadHiddenContent(actor, post.getAuthorHandle());
    }

    private boolean canReadComment(DiscussionComment comment, DiscussionUser actor) {
        if (!canReadPost(comment.getPost(), actor)) {
            return false;
        }
        DiscussionComment current = comment;
        while (current != null) {
            if (current.getModerationStatus() == ModerationStatus.HIDDEN_BY_MODERATOR
                    && !authorizationService.mayReadHiddenContent(actor, current.getAuthorHandle())) {
                return false;
            }
            current = current.getParentComment();
        }
        return true;
    }

    private String encryptModerationNote(ModerationStatus status, String note) {
        if (status == ModerationStatus.ACTIVE) {
            return null;
        }
        if (!StringUtils.hasText(note)) {
            throw new InvalidRequestException("A moderation note is required for reported or hidden content.");
        }
        String sanitized = inputSanitizer.sanitizePlainText(note.trim());
        if (sanitized.isBlank()) {
            throw new InvalidRequestException("A moderation note is required for reported or hidden content.");
        }
        return encryptionService.encrypt(sanitized);
    }

    private boolean withinRange(OffsetDateTime value, OffsetDateTime from, OffsetDateTime to) {
        return (from == null || !value.isBefore(from)) && (to == null || !value.isAfter(to));
    }

    private boolean contains(String value, String normalizedKeyword) {
        return value.toLowerCase(Locale.ROOT).contains(normalizedKeyword);
    }

    private void validateRange(OffsetDateTime from, OffsetDateTime to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidRequestException("'from' must be earlier than or equal to 'to'.");
        }
    }

    private void validateScopeId(String scopeId) {
        if (!StringUtils.hasText(scopeId)
                || !scopeId.trim().matches("^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$")) {
            throw new InvalidRequestException("Scope IDs must contain 1 to 100 non-blank characters.");
        }
    }

    private void validateSearchFilters(
            String keyword,
            String projectId,
            String courseId,
            String labId,
            String authorHandle) {
        validateOptionalText(keyword, 200, "keyword");
        validateOptionalText(authorHandle, 30, "authorHandle");
        if (StringUtils.hasText(authorHandle)
                && !authorHandle.trim().matches("^[A-Za-z0-9._-]{3,30}$")) {
            throw new InvalidRequestException("authorHandle has an invalid format.");
        }
        for (String id : List.of(
                projectId == null ? "" : projectId,
                courseId == null ? "" : courseId,
                labId == null ? "" : labId)) {
            if (StringUtils.hasText(id)) {
                validateScopeId(id);
            }
        }
    }

    private void validateOptionalText(String value, int maxLength, String name) {
        if (value != null && (value.length() > maxLength || value.chars().anyMatch(Character::isISOControl))) {
            throw new InvalidRequestException(name + " is invalid or too long.");
        }
    }

    private PostResponse toPostResponse(DiscussionPost post, DiscussionUser actor) {
        String projectId = post.getScopeType() == ScopeType.PROJECT ? post.getScopeId() : null;
        String courseId = post.getScopeType() == ScopeType.COURSE ? post.getScopeId() : null;
        String labId = post.getScopeType() == ScopeType.LAB ? post.getScopeId() : null;
        boolean canReadModerationDetails = authorizationService.isModerator(actor);
        return new PostResponse(
                post.getId(),
                post.getTitle(),
                post.getBody(),
                post.getCategory(),
                List.copyOf(post.getTags()),
                post.getScopeType().pathValue(),
                post.getScopeId(),
                projectId,
                courseId,
                labId,
                post.getAuthorHandle(),
                post.getModerationStatus(),
                post.getCreatedAt(),
                post.getUpdatedAt(),
                canReadModerationDetails && encryptionService.isEncrypted(post.getModerationNote())
                        ? encryptionService.decrypt(post.getModerationNote())
                        : null,
                canReadModerationDetails ? post.getModeratedBySub() : null);
    }

    private CommentResponse toCommentResponse(DiscussionComment comment, DiscussionUser actor) {
        boolean canReadModerationDetails = authorizationService.isModerator(actor);
        return new CommentResponse(
                comment.getId(),
                comment.getPost().getId(),
                comment.getParentComment() == null ? null : comment.getParentComment().getId(),
                comment.getMessage(),
                comment.getAuthorHandle(),
                comment.getModerationStatus(),
                comment.getCreatedAt(),
                comment.getUpdatedAt(),
                canReadModerationDetails && encryptionService.isEncrypted(comment.getModerationNote())
                        ? encryptionService.decrypt(comment.getModerationNote())
                        : null,
                canReadModerationDetails ? comment.getModeratedBySub() : null);
    }
}
