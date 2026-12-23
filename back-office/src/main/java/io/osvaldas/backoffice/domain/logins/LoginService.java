package io.osvaldas.backoffice.domain.logins;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpHeaders.LOCATION;
import static org.springframework.http.HttpHeaders.encodeBasicAuth;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import io.osvaldas.backoffice.domain.logins.KeycloakClient.Login;
import io.osvaldas.backoffice.infra.configuration.KeycloakProperties;
import io.osvaldas.backoffice.repositories.entities.Client;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginService {

    private static final int MAX_OPERATIONS = 4;

    private static final String SERVICE_ACCOUNT = "back-office";

    private static final List<String> CHOOSE_PASSWORD = List.of("UPDATE_PASSWORD");

    private final KeycloakClient keycloak;

    private final KeycloakProperties properties;

    private final Semaphore permits = new Semaphore(MAX_OPERATIONS);

    public void create(Client client) {
        callKeycloak(token -> {
            Optional<String> existing = findLogin(token, client.getId());
            existing.ifPresent(id -> updateDetails(token, id, LoginRequest.changedAndEnabled(client)));
            String id = existing.orElseGet(() -> createLogin(token, client));
            keycloak.addRoles(token, id, List.of(keycloak.getClientRole(token)));
            keycloak.sendActionsEmail(token, id, properties.getLoginPage(), CHOOSE_PASSWORD);
        });
    }

    public void update(Client client) {
        callKeycloak(token -> findLogin(token, client.getId())
            .ifPresent(id -> updateDetails(token, id, LoginRequest.changed(client))));
    }

    public void disable(String clientId) {
        callKeycloak(token -> findLogin(token, clientId)
            .ifPresent(id -> keycloak.updateLogin(token, id, LoginRequest.disabled())));
    }

    private Optional<String> findLogin(String token, String clientId) {
        return keycloak.findLogins(token, clientId).stream().findFirst().map(Login::id);
    }

    private String createLogin(String token, Client client) {
        try {
            ResponseEntity<Void> created = keycloak.createLogin(token, LoginRequest.newLogin(client, CHOOSE_PASSWORD));
            return Optional.ofNullable(StringUtils.getFilename(created.getHeaders().getFirst(LOCATION)))
                .orElseThrow(() -> new RestClientException("The answer has no address of the new login"));
        } catch (HttpClientErrorException.Conflict e) {
            return findLogin(token, client.getId()).orElseThrow(() -> e);
        } catch (HttpClientErrorException.BadRequest _) {
            throw new LoginDetailsRefusedException();
        }
    }

    private void updateDetails(String token, String id, LoginRequest details) {
        try {
            keycloak.updateLogin(token, id, details);
        } catch (HttpClientErrorException.BadRequest _) {
            throw new LoginDetailsRefusedException();
        }
    }

    private void callKeycloak(Consumer<String> calls) {
        if (!permits.tryAcquire()) {
            log.warn("Too many operations are waiting for Keycloak");
            throw new LoginServiceUnavailableException();
        }
        try {
            calls.accept("Bearer " + keycloak.getToken(
                "Basic " + encodeBasicAuth(SERVICE_ACCOUNT, properties.getClientSecret(), UTF_8),
                Map.of("grant_type", "client_credentials")).accessToken());
        } catch (HttpClientErrorException.Conflict _) {
            throw new EmailInUseException();
        } catch (RestClientException e) {
            log.error("Keycloak call failed with status {} ({})", status(e), rootType(e));
            throw new LoginServiceUnavailableException();
        } finally {
            permits.release();
        }
    }

    private static String status(RestClientException e) {
        return e instanceof RestClientResponseException answer
            ? String.valueOf(answer.getStatusCode().value())
            : "unknown";
    }

    private static String rootType(Throwable e) {
        return e.getCause() == null ? e.getClass().getSimpleName() : rootType(e.getCause());
    }

}
