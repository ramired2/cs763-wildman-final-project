/* 
Architectural Header

Language stack: Java/Spring Boot
AI contribution: 100%
Human verification trails:
- I did not have time to write my own unit tests, but existing tests pass.
- Manual API testing using Postman, see conceptual journal
*/

package edu.bu.met.wildmancs763.discussions.domain;

import jakarta.persistence.Column;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "discussion_users")
public class DiscussionUser {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, unique = true, length = 30)
    private String username;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @ElementCollection
    @CollectionTable(name = "user_project_assignments", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "project_id", nullable = false, length = 100)
    private Set<String> projectIds = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "user_course_assignments", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "course_id", nullable = false, length = 100)
    private Set<String> courseIds = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "user_lab_assignments", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "lab_id", nullable = false, length = 100)
    private Set<String> labIds = new HashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Column(nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected DiscussionUser() {
    }

    public DiscussionUser(String username, String passwordHash, UserRole role) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public DiscussionUser(
            String username, String passwordHash, UserRole role,
            Set<String> projectIds, Set<String> courseIds, Set<String> labIds) {
        this(username, passwordHash, role);
        this.projectIds = new HashSet<>(projectIds);
        this.courseIds = new HashSet<>(courseIds);
        this.labIds = new HashSet<>(labIds);
    }

    @PrePersist
    void onCreate() {
        createdAt = OffsetDateTime.now(ZoneOffset.UTC);
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Set<String> getProjectIds() {
        return projectIds;
    }

    public Set<String> getCourseIds() {
        return courseIds;
    }

    public Set<String> getLabIds() {
        return labIds;
    }

    public UserRole getRole() {
        return role;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
