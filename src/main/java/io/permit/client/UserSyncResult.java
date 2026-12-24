package io.permit.client;

import io.permit.client.model.UserRead;

/** What {@link UsersService#sync} did. */
public final class UserSyncResult {
    private final UserRead user;
    private final boolean created;

    UserSyncResult(UserRead user, boolean created) {
        this.user = user;
        this.created = created;
    }

    /**
     * Returns the user after the change.
     *
     * @return the user
     */
    public UserRead user() {
        return user;
    }

    /**
     * Returns whether the user is new, and not one that existed already.
     *
     * <p>The client sends the request again after a lost reply, a server error or a conflict. If an
     * earlier request created the user, this is false although the call created it. So do not rely
     * on it for a step that must not be missed, such as a welcome message.
     *
     * @return true if the API created the user, and false if it updated the user
     */
    public boolean created() {
        return created;
    }

    @Override
    public String toString() {
        return "UserSyncResult[user=" + user + ", created=" + created + "]";
    }
}
