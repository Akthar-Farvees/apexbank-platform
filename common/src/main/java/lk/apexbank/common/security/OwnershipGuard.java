package lk.apexbank.common.security;

import java.util.UUID;
import lk.apexbank.common.error.ForbiddenException;

/** Ensures the authenticated user owns the resource being accessed. */
public class OwnershipGuard {

    private final CurrentUser currentUser;

    public OwnershipGuard(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    public void requireOwner(UUID ownerId) {
        if (!currentUser.userId().equals(ownerId)) {
            throw new ForbiddenException("You do not have access to this resource");
        }
    }
}
