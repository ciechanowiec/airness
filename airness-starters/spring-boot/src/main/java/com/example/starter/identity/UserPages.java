package com.example.starter.identity;

import com.example.starter.web.Notice;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The page that lists the accounts of the application, and sends the administrator reading it a test email.
 * Nothing here decides who may do either: the application layers it calls are an administrator's, so a reader
 * who is not one is refused by the same rule whether the navigation offered them a way here or not. Accounts
 * are changed at the identity provider, which the next sign-in of each brings here.
 */
@Controller
@RequestMapping(UserPages.USERS)
public final class UserPages {

    static final String USERS = "/users";

    private static final String LIST = "identity/users";

    private final Roster roster;

    private final MailCheck mailCheck;

    /**
     * Shows the accounts through the given reads, and sends test emails through the given sender.
     *
     * @param roster    every account, as the page reads it
     * @param mailCheck what sends an administrator a test email
     */
    public UserPages(Roster roster, MailCheck mailCheck) {
        this.roster = roster;
        this.mailCheck = mailCheck;
    }

    /**
     * Answers one page of every account.
     *
     * @param page  which page of the list to show, counted from one
     * @param model what the template is given
     * @return the name of the view that renders the accounts
     */
    @GetMapping
    public String list(@RequestParam(name = "page", defaultValue = "1") int page, Model model) {
        model.addAttribute("people", this.roster.people(page));
        return LIST;
    }

    /**
     * Sends the administrator a test email at their own address.
     *
     * @return the list of accounts, saying whether the letter was sent
     */
    @PostMapping("/test-email")
    public String testEmail() {
        Notice notice = this.mailCheck.send() ? Notice.TEST_EMAIL_SENT : Notice.TEST_EMAIL_FAILED;
        return notice.redirect(USERS);
    }
}
