package io.osvaldas.backoffice.domain.logins;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE;

import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

import com.fasterxml.jackson.annotation.JsonProperty;

public interface KeycloakClient {

    @PostExchange(url = "/realms/loans/protocol/openid-connect/token", contentType = APPLICATION_FORM_URLENCODED_VALUE)
    Token getToken(@RequestHeader(AUTHORIZATION) String credentials, @RequestParam Map<String, ?> form);

    @GetExchange("/admin/realms/loans/users?exact=true&username={username}")
    List<Login> findLogins(@RequestHeader(AUTHORIZATION) String token, @PathVariable String username);

    @PostExchange("/admin/realms/loans/users")
    ResponseEntity<Void> createLogin(@RequestHeader(AUTHORIZATION) String token, @RequestBody LoginRequest login);

    @PutExchange("/admin/realms/loans/users/{id}")
    void updateLogin(@RequestHeader(AUTHORIZATION) String token, @PathVariable String id, @RequestBody LoginRequest login);

    @GetExchange("/admin/realms/loans/roles/client")
    Role getClientRole(@RequestHeader(AUTHORIZATION) String token);

    @PostExchange("/admin/realms/loans/users/{id}/role-mappings/realm")
    void addRoles(@RequestHeader(AUTHORIZATION) String token, @PathVariable String id, @RequestBody List<Role> roles);

    @PutExchange("/admin/realms/loans/users/{id}/execute-actions-email?client_id=loans-web&lifespan=86400&redirect_uri={redirectUri}")
    void sendActionsEmail(@RequestHeader(AUTHORIZATION) String token,
                          @PathVariable String id,
                          @PathVariable String redirectUri,
                          @RequestBody List<String> actions);

    record Token(@JsonProperty("access_token") String accessToken) {

        @Override
        public String toString() {
            return "Token[]";
        }
    }

    record Login(String id) {

    }

    record Role(String id, String name) {

    }

}
