package io.osvaldas.api.email;

public record EmailMessage(String clientId, String fullName, String email, String activationToken) {

    /** The other fields are personal data or a secret, which must not end up in the logs. */
    @Override
    public String toString() {
        return "EmailMessage[clientId=%s]".formatted(clientId);
    }
}
