package com.vermenia.dimensionalvault.storage;

import java.util.Objects;
import java.util.UUID;

public record VaultAccess(UUID ownerId, AccessMode mode) {
    public static VaultAccess unowned() {
        return new VaultAccess(null, AccessMode.PRIVATE);
    }

    public VaultAccess claim(UUID playerId) {
        return ownerId == null ? new VaultAccess(Objects.requireNonNull(playerId), mode) : this;
    }

    public boolean canAccess(UUID playerId) {
        return ownerId == null || mode == AccessMode.PUBLIC || ownerId.equals(playerId);
    }

    public boolean canManage(UUID playerId) {
        return ownerId != null && ownerId.equals(playerId);
    }

    public VaultAccess withMode(AccessMode newMode) {
        return new VaultAccess(ownerId, Objects.requireNonNull(newMode));
    }

    public VaultAccess transferTo(UUID newOwnerId) {
        return new VaultAccess(Objects.requireNonNull(newOwnerId), AccessMode.PRIVATE);
    }

    public enum AccessMode {
        PRIVATE(0),
        PUBLIC(1);

        private final int id;

        AccessMode(int id) {
            this.id = id;
        }

        public int id() {
            return id;
        }

        public AccessMode toggled() {
            return this == PRIVATE ? PUBLIC : PRIVATE;
        }

        public static AccessMode fromId(int id) {
            return id == PUBLIC.id ? PUBLIC : PRIVATE;
        }
    }
}
