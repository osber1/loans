package io.osvaldas.backoffice.infra.rest.me;

import java.util.Collection;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.osvaldas.api.clients.ClientResponse;
import io.osvaldas.api.loans.LoanRequest;
import io.osvaldas.api.loans.LoanResponse;
import io.osvaldas.api.postpones.LoanPostponeResponse;
import io.osvaldas.backoffice.domain.clients.ClientService;
import io.osvaldas.backoffice.domain.loans.LoanService;
import io.osvaldas.backoffice.domain.postpones.PostponeService;
import io.osvaldas.backoffice.infra.rest.loans.LoanTaker;
import io.osvaldas.backoffice.repositories.mapper.ClientMapper;
import io.osvaldas.backoffice.repositories.mapper.LoanMapper;
import io.osvaldas.backoffice.repositories.mapper.LoanPostponesMapper;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;

// Error Prone doesn't recognize @LoggedInClientId as an annotated parameter
@SuppressWarnings("RequestMappingAnnotation")
@RestController
@AllArgsConstructor
@RequestMapping("api/v1/me")
public class MeController {

    private final ClientService clientService;

    private final LoanService loanService;

    private final PostponeService postponeService;

    private final LoanTaker loanTaker;

    private final ClientMapper clientMapper;

    private final LoanMapper loanMapper;

    private final LoanPostponesMapper postponeMapper;

    /** Spring calls this before every address of this controller, and before it validates the request. */
    @ModelAttribute
    public void requireActiveClient(@LoggedInClientId String clientId) {
        clientService.requireActiveClient(clientId);
    }

    @GetMapping
    public ClientResponse getMe(@LoggedInClientId String clientId) {
        return clientMapper.map(clientService.getClient(clientId));
    }

    @GetMapping("loans")
    public Collection<LoanResponse> getLoans(@LoggedInClientId String clientId) {
        return loanMapper.map(loanService.getLoans(clientId));
    }

    @GetMapping("loans/{loanId}")
    public LoanResponse getLoan(@LoggedInClientId String clientId, @PathVariable long loanId) {
        return loanMapper.map(loanService.getLoan(loanId, clientId));
    }

    @PostMapping("loans")
    public ResponseEntity<LoanResponse> takeLoan(@LoggedInClientId String clientId, @Valid @RequestBody LoanRequest request) {
        return loanTaker.takeLoan(clientId, request);
    }

    @PostMapping("loans/{loanId}/extensions")
    public LoanPostponeResponse postponeLoan(@LoggedInClientId String clientId, @PathVariable long loanId) {
        long ownLoanId = loanService.getLoan(loanId, clientId).getId();
        return postponeMapper.map(postponeService.postponeLoan(ownLoanId));
    }

}
