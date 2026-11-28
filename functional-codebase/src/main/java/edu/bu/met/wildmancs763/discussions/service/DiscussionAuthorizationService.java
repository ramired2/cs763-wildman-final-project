package edu.bu.met.wildmancs763.discussions.service;

import edu.bu.met.wildmancs763.discussions.domain.DiscussionUser;
import edu.bu.met.wildmancs763.discussions.domain.UserRole;
import edu.bu.met.wildmancs763.discussions.repository.DiscussionUserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DiscussionAuthorizationService {

    private final DiscussionUserRepository userRepository;

    public DiscussionAuthorizationService(DiscussionUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public DiscussionUser requireActor(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new AccessDeniedException("User is no longer authorized."));
    }

    public void requireFacultyOrAdmin(DiscussionUser actor) {
        if (!isModerator(actor)) {
            throw new AccessDeniedException("Faculty or administrator access is required.");
        }
    }

    public boolean isModerator(DiscussionUser actor) {
        return actor.getRole() == UserRole.FACULTY
                || actor.getRole() == UserRole.FACULTY_INSTRUCTOR
                || actor.getRole() == UserRole.ADMIN;
    }

    public boolean mayReadHiddenContent(DiscussionUser actor, String authorSub) {
        return isModerator(actor) || actor.getUsername().equals(authorSub);
    }

    public void requireAdministrator(String username) {
        if (requireActor(username).getRole() != UserRole.ADMIN) {
            throw new AccessDeniedException("Administrator access is required.");
        }
    }
}
