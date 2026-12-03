package com.example.starter.identity;

import java.util.Optional;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The page a reader sees their own account on and changes their portrait from. It carries no reference:
 * what it shows belongs to whoever asked for it, so there is no value a caller could send that would name
 * somebody else. The name, the address and the password are the identity provider's, so nothing here
 * changes them.
 */
@Controller
@RequestMapping(AccountPages.ACCOUNT)
public final class AccountPages {

    static final String ACCOUNT = "/account";

    private static final String PAGE = "identity/account";

    /**
     * Answers why a picture the reader chose for their portrait was not taken, as the address says.
     *
     * @param refused the name of the refusal the address carries, which is empty where it carries none
     * @return that refusal, and nothing where the address carries none the application says
     */
    @ModelAttribute("portraitRefusal")
    public Optional<PortraitRefusal> portraitRefusal(
        @RequestParam(name = PortraitRefusal.PARAMETER, defaultValue = "") String refused
    ) {
        return PortraitRefusal.named(refused);
    }

    /**
     * Answers the page of the reader's own account.
     *
     * @return the name of the view that renders the page
     */
    @GetMapping
    public String page() {
        return PAGE;
    }
}
