package com.jobtracker.accounts;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Controller
class AccountController {

    private static final DateTimeFormatter DAY =
            DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault());

    private final UserService users;
    private final AccessProperties access;
    private final LogoutHandler signOut = new SecurityContextLogoutHandler();

    AccountController(UserService users, AccessProperties access) {
        this.users = users;
        this.access = access;
    }

    @GetMapping("/account")
    String account(SignedInUser user, Model model) {
        AppUser account = users.find(user.id());
        model.addAttribute("account", account);
        model.addAttribute("memberSince", DAY.format(account.getCreatedAt()));
        return "account";
    }

    @GetMapping("/account/delete")
    String confirmDelete(SignedInUser user, Model model) {
        model.addAttribute("account", users.find(user.id()));
        return "delete-account";
    }

    @PostMapping("/account/delete")
    String delete(@RequestParam(defaultValue = "") String confirmEmail, SignedInUser user,
                  Authentication authentication, HttpServletRequest request, HttpServletResponse response,
                  Model model, RedirectAttributes redirect) {
        AppUser account = users.find(user.id());
        if (!account.getEmail().equalsIgnoreCase(confirmEmail.strip())) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            model.addAttribute("account", account);
            model.addAttribute("emailMismatch", true);
            return "delete-account";
        }
        users.delete(user.id());
        signOut.logout(request, response, authentication);
        redirect.addFlashAttribute("accountDeleted", true);
        return access.inviteOnly() ? "redirect:/welcome" : "redirect:/";
    }
}
