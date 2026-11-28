package edu.bu.met.wildmancs763.discussions.service;

import edu.bu.met.wildmancs763.discussions.domain.DiscussionComment;
import edu.bu.met.wildmancs763.discussions.domain.DiscussionPost;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionCommentRepository;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionPostRepository;
import edu.bu.met.wildmancs763.discussions.security.FieldEncryptionService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DiscussionContentEncryptionMigration implements ApplicationRunner {

    private final DiscussionPostRepository postRepository;
    private final DiscussionCommentRepository commentRepository;
    private final FieldEncryptionService encryptionService;

    public DiscussionContentEncryptionMigration(
            DiscussionPostRepository postRepository,
            DiscussionCommentRepository commentRepository,
            FieldEncryptionService encryptionService) {
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.encryptionService = encryptionService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (DiscussionPost post : postRepository.findAll()) {
            post.setBody(decryptLegacyContent(post.getBody()));
            post.setModerationNote(encryptOrVerifyNote(post.getModerationNote()));
        }
        for (DiscussionComment comment : commentRepository.findAll()) {
            comment.setMessage(decryptLegacyContent(comment.getMessage()));
            comment.setModerationNote(encryptOrVerifyNote(comment.getModerationNote()));
        }
        postRepository.flush();
        commentRepository.flush();
    }

    private String decryptLegacyContent(String value) {
        if (encryptionService.isEncrypted(value)) {
            return encryptionService.decrypt(value);
        }
        if (value != null && value.startsWith("enc:")) {
            throw new IllegalStateException("Unsupported encrypted discussion content version.");
        }
        return value;
    }

    private String encryptOrVerifyNote(String value) {
        if (value == null) {
            return null;
        }
        if (encryptionService.isEncrypted(value)) {
            encryptionService.decrypt(value);
            return value;
        }
        if (value.startsWith("enc:")) {
            throw new IllegalStateException("Unsupported encrypted moderation note version.");
        }
        return encryptionService.encrypt(value);
    }
}
