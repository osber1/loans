package io.osvaldas.backoffice.domain.logins;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.osvaldas.backoffice.repositories.entities.Client;

/** Keycloak changes only the fields that are sent. */
@JsonInclude(NON_NULL)
public record LoginRequest(String username,
                           String email,
                           Boolean emailVerified,
                           Boolean enabled,
                           String firstName,
                           String lastName,
                           List<String> requiredActions) {

    static LoginRequest newLogin(Client client, List<String> requiredActions) {
        return new LoginRequest(
            client.getId(), client.getEmail(), true, true, client.getFirstName(), client.getLastName(), requiredActions);
    }

    static LoginRequest changed(Client client) {
        return new LoginRequest(null, client.getEmail(), null, null, client.getFirstName(), client.getLastName(), null);
    }

    static LoginRequest changedAndEnabled(Client client) {
        return new LoginRequest(null, client.getEmail(), null, true, client.getFirstName(), client.getLastName(), null);
    }

    static LoginRequest disabled() {
        return new LoginRequest(null, null, null, false, null, null, null);
    }

    /** The fields are personal data, which must not end up in the logs. */
    @Override
    public String toString() {
        return "LoginRequest[]";
    }
}
