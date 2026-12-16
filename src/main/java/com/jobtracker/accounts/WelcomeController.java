package com.jobtracker.accounts;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class WelcomeController {

    private final AccessProperties access;

    WelcomeController(AccessProperties access) {
        this.access = access;
    }

    @GetMapping("/welcome")
    String welcome(Model model) {
        model.addAttribute("inviteOnly", access.inviteOnly());
        return "welcome";
    }
}
