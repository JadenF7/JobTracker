package com.jobtracker.site;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Puts the operator's contact address on every page, for the footer's feedback link and the policies. */
@ControllerAdvice
class SiteAdvice {

    private final String contactEmail;

    SiteAdvice(@Value("${jobtracker.contact-email:}") String contactEmail) {
        this.contactEmail = contactEmail.strip().isEmpty() ? null : contactEmail.strip();
    }

    @ModelAttribute("contactEmail")
    String contactEmail() {
        return contactEmail;
    }
}
