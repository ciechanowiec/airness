package com.example.starter.identity;

import com.example.starter.web.PageModel;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The page somebody signs in from. It asks for nothing: it sends the reader on to the identity provider,
 * which proves who they are, so nothing here ever sees a password.
 */
@Controller
@RequestMapping(LoginPages.LOGIN)
public final class LoginPages {

    /**
     * Where somebody signs in from, which the filter chain leaves open and sends a reader who has not signed
     * in to.
     */
    static final String LOGIN = "/login";

    /**
     * Where a refused sign-in is sent.
     */
    static final String REFUSED = LOGIN + "?failed=true";

    /**
     * Where a reader whose session ended is sent.
     */
    static final String ENDED = LOGIN + "?ended=true";

    /**
     * Where the sign-in page sends the reader on to the identity provider.
     */
    static final String PROVIDER = "/oauth2/authorization/" + Registrations.ID;

    private static final String PAGE = "identity/login";

    private static final String FAILED = "failed";

    private static final String SESSION_ENDED = "ended";

    /**
     * Answers the page somebody signs in from.
     *
     * @param failed whether the last sign-in was refused, which the chain says by sending the reader back
     *               here with the parameter set
     * @param ended  whether the reader's session ended, at its limit or because the provider refused it
     * @param model  what the template is given
     * @return the name of the view that renders the page, or a redirect home for a reader signed in already
     */
    @GetMapping
    public String page(
        @RequestParam(name = FAILED, defaultValue = "false") boolean failed,
        @RequestParam(name = SESSION_ENDED, defaultValue = "false") boolean ended,
        Model model
    ) {
        model.addAttribute(FAILED, failed);
        model.addAttribute(SESSION_ENDED, ended);
        model.addAttribute("provider", PROVIDER);
        // A reader signed in already is sent home rather than offered a second sign-in, which would replace
        // the session they hold with a new one.
        return Reader.email().isPresent() ? "redirect:" + PageModel.HOME : PAGE;
    }
}
