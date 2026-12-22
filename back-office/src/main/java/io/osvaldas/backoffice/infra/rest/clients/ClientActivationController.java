package io.osvaldas.backoffice.infra.rest.clients;

import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.ACTIVATED_PAGE;
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.CONFIRMATION_PAGE;
import static org.springframework.http.MediaType.TEXT_HTML_VALUE;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.osvaldas.backoffice.domain.clients.ClientService;
import lombok.AllArgsConstructor;

@RestController
@AllArgsConstructor
@RequestMapping("api/v1")
public class ClientActivationController {

    private final ClientService service;

    @GetMapping(value = "clients/{id}/activation", produces = TEXT_HTML_VALUE)
    public String confirmActivation(@PathVariable String id, @RequestParam String token) {
        service.checkActivationLink(id, token);
        return CONFIRMATION_PAGE;
    }

    @PostMapping(value = "clients/{id}/activation", produces = TEXT_HTML_VALUE)
    public String activateClient(@PathVariable String id, @RequestParam String token) {
        service.activateClient(id, token);
        return ACTIVATED_PAGE;
    }

}
