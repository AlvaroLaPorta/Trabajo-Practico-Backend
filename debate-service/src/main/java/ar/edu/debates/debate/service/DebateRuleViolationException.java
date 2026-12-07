package ar.edu.debates.debate.service;

import ar.edu.debates.debate.shared.exception.DebateDomainException;

public class DebateRuleViolationException extends DebateDomainException {
    public DebateRuleViolationException(String message) {
        super(message);
    }
}
