package com.agency.mtacontrol.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Separate vault for user profiles (stored in users.enc).
 * Per specification: user profiles stored in separate vault file.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserVault {

    private String version = "1.0";
    private Instant createdAt;
    private Instant lastModifiedAt;
    private List<UserEntry> users = new ArrayList<>();

    public UserVault() {
        this.createdAt = Instant.now();
        this.lastModifiedAt = Instant.now();
    }

    /**
     * User entry with hashed password.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class UserEntry {
        private User user;
        private byte[] passwordHash;  // PBKDF2 hash
        private byte[] passwordSalt;

        public User getUser() {
            return user;
        }

        public void setUser(User user) {
            this.user = user;
        }

        public byte[] getPasswordHash() {
            return passwordHash;
        }

        public void setPasswordHash(byte[] passwordHash) {
            this.passwordHash = passwordHash;
        }

        public byte[] getPasswordSalt() {
            return passwordSalt;
        }

        public void setPasswordSalt(byte[] passwordSalt) {
            this.passwordSalt = passwordSalt;
        }
    }

    // Getters and setters

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getLastModifiedAt() {
        return lastModifiedAt;
    }

    public void setLastModifiedAt(Instant lastModifiedAt) {
        this.lastModifiedAt = lastModifiedAt;
    }

    public List<UserEntry> getUsers() {
        return users;
    }

    public void setUsers(List<UserEntry> users) {
        this.users = users;
    }

    public void markModified() {
        this.lastModifiedAt = Instant.now();
    }

    // Helper methods

    public void addUser(UserEntry entry) {
        users.add(entry);
        markModified();
    }

    public Optional<UserEntry> findByUsername(String username) {
        return users.stream()
                .filter(e -> e.getUser().getUsername().equals(username))
                .findFirst();
    }

    public Optional<UserEntry> findById(String id) {
        return users.stream()
                .filter(e -> e.getUser().getId().equals(id))
                .findFirst();
    }

    public boolean removeUser(String userId) {
        boolean removed = users.removeIf(e -> e.getUser().getId().equals(userId));
        if (removed) {
            markModified();
        }
        return removed;
    }

    @JsonIgnore
    public List<User> getAllUsers() {
        return users.stream()
                .map(UserEntry::getUser)
                .toList();
    }
}
