package io.osvaldas.backoffice.domain.logins;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE;

import java.util.List;
import java.util.Map;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import com.fasterxml.jackson.annotation.JsonProperty;

@FeignClient(name = "keycloak", url = "${keycloak.url:}")
public interface KeycloakClient {

    @PostMapping(value = "realms/loans/protocol/openid-connect/token", consumes = APPLICATION_FORM_URLENCODED_VALUE)
    Token getToken(@RequestHeader(AUTHORIZATION) String credentials, @RequestBody Map<String, ?> form);

    @GetMapping("admin/realms/loans/users?exact=true")
    List<Login> findLogins(@RequestHeader(AUTHORIZATION) String token, @RequestParam String username);

    @PostMapping("admin/realms/loans/users")
    ResponseEntity<Void> createLogin(@RequestHeader(AUTHORIZATION) String token, @RequestBody LoginRequest login);

    @PutMapping("admin/realms/loans/users/{id}")
    void updateLogin(@RequestHeader(AUTHORIZATION) String token, @PathVariable String id, @RequestBody LoginRequest login);

    @GetMapping("admin/realms/loans/roles/client")
    Role getClientRole(@RequestHeader(AUTHORIZATION) String token);

    @PostMapping("admin/realms/loans/users/{id}/role-mappings/realm")
    void addRoles(@RequestHeader(AUTHORIZATION) String token, @PathVariable String id, @RequestBody List<Role> roles);

    @PutMapping("admin/realms/loans/users/{id}/execute-actions-email?client_id=loans-web&lifespan=86400")
    void sendActionsEmail(@RequestHeader(AUTHORIZATION) String token,
                          @PathVariable String id,
                          @RequestParam("redirect_uri") String redirectUri,
                          @RequestBody List<String> actions);

    record Token(@JsonProperty("access_token") String accessToken) {

        /** Feign logs what it reads and writes at debug level. */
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
