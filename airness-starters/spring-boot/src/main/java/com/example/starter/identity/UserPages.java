package com.example.starter.identity;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The page that lists the accounts of the application. Nothing here decides who may read it: the
 * application layer it reads is an administrator's, so a reader who is not one is refused by the same rule
 * whether the navigation offered them a way here or not. Accounts are changed at the identity provider,
 * which the next sign-in of each brings here.
 */
@Controller
@RequestMapping(UserPages.USERS)
public final class UserPages {

    static final String USERS = "/users";

    private static final String LIST = "identity/users";

    private final Roster roster;

    /**
     * Shows the accounts through the given reads.
     *
     * @param roster every account, as the page reads it
     */
    public UserPages(Roster roster) {
        this.roster = roster;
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
}
