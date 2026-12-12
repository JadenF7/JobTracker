package com.jobtracker.accounts;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
class AccountMissingAdvice {

    @ExceptionHandler(AccountMissingException.class)
    String signInAgain() {
        return "redirect:/oauth2/authorization/google";
    }
}
