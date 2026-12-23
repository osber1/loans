package io.osvaldas.backoffice.infra.rest.me;

import static io.osvaldas.api.util.ExceptionMessages.IDEMPOTENCY_KEY_INVALID;

import java.util.Collection;

import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.osvaldas.api.clients.ClientResponse;
import io.osvaldas.api.exceptions.BadRequestException;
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

@SuppressWarnings("RequestMappingAnnotation")
@RestController
@AllArgsConstructor
@RequestMapping("api/v1/me")
public class MeController {

    private static final String KEY_HEADER = "Idempotency-Key";

    private static final int MAX_KEY_LENGTH = 64;

    private final ClientService clientService;

    private final LoanService loanService;

    private final PostponeService postponeService;

    private final LoanTaker loanTaker;

    private final ClientMapper clientMapper;

    private final LoanMapper loanMapper;

    private final LoanPostponesMapper postponeMapper;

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
    public ResponseEntity<LoanResponse> takeLoan(@LoggedInClientId String clientId,
                                                 @Valid @RequestBody LoanRequest request,
                                                 @RequestHeader(name = KEY_HEADER, required = false) @Nullable String key) {
        requireValidKey(key);
        return loanTaker.takeLoan(clientId, request, key);
    }

    @PostMapping("loans/{loanId}/extensions")
    public LoanPostponeResponse postponeLoan(@LoggedInClientId String clientId,
                                             @PathVariable long loanId,
                                             @RequestHeader(name = KEY_HEADER, required = false) @Nullable String key) {
        requireValidKey(key);
        long ownLoanId = loanService.getLoan(loanId, clientId).getId();
        return postponeMapper.map(postponeService.postponeLoan(ownLoanId, key));
    }

    // A constraint annotation on the header would change how errors in the request body are reported
    private static void requireValidKey(@Nullable String key) {
        if (key != null && (key.isBlank() || key.length() > MAX_KEY_LENGTH)) {
            throw new BadRequestException(IDEMPOTENCY_KEY_INVALID);
        }
    }

}
