package ar.edu.debates.debate.feature.account.controller;

import ar.edu.debates.common.api.AccountStatusChanged;
import ar.edu.debates.debate.feature.account.service.DebateAccountStatusService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AccountStatusController {
    private final DebateAccountStatusService accountStatusService;

    public AccountStatusController(DebateAccountStatusService accountStatusService) {
        this.accountStatusService = accountStatusService;
    }

    @PostMapping("/internal/accounts/{sub}/status-changed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void statusChanged(@PathVariable String sub, @Valid @RequestBody AccountStatusChanged request) {
        accountStatusService.accountStatusChanged(sub, request.status(), request.occurredAt());
    }
}
