package org.sample;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The pages the application renders.
 */
@Controller
public final class Pages {

    /**
     * Renders the home page.
     *
     * @return the view
     */
    @GetMapping("/")
    public String home() {
        return "home";
    }

    /**
     * Renders one page about the application.
     *
     * @param page  the number of the page
     * @param model what the view reads
     * @return the view
     */
    @GetMapping("/about")
    public String about(@RequestParam(name = "page", defaultValue = "1") String page, Model model) {
        model.addAttribute("page", Integer.parseInt(page));
        return "about";
    }

    /**
     * Renders a page the home page may not link to.
     *
     * @return the view
     */
    @GetMapping("/hidden")
    public String hidden() {
        return "hidden";
    }

    /**
     * Renders the account of the signed-in visitor.
     *
     * @return the view
     */
    @GetMapping("/account")
    public String account() {
        return "account";
    }

    /**
     * Renders the sign-in page.
     *
     * @return the view
     */
    @GetMapping("/login")
    public String login() {
        return "login";
    }

    /**
     * Renders the row the home page asks for through htmx.
     *
     * @return the view
     */
    @GetMapping("/fragment/row")
    public String row() {
        return "row";
    }
}
