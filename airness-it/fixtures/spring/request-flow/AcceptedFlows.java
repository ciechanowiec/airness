package org.sample;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.ModelAndView;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;
import org.xml.sax.SAXException;

/**
 * The safe counterpart of every flow the other fixture plants, with the ordinary code beside them that reads alike.
 */
@Controller
public final class AcceptedFlows {

    private static final Logger LOG = LoggerFactory.getLogger(AcceptedFlows.class);
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,3}(,[0-9]{3})*");

    private final RestClient client;
    private final Path directory;
    private final StorageTest files;

    AcceptedFlows(RestClient client, Path directory, StorageTest files) {
        this.client = client;
        this.directory = directory;
        this.files = files;
    }

    @GetMapping("/accepted/command")
    void command() throws IOException {
        new ProcessBuilder("git", "--version").start();
        new ProcessBuilder(List.of("keytool", "-list")).start();
        new ProcessBuilder("keytool", "-keystore", Files.createTempDirectory("x").resolve("y").toString()).start();
    }

    @GetMapping("/accepted/{id}")
    String path(@PathVariable("id") UUID id) throws IOException {
        return Files.readString(this.directory.resolve(id.toString()));
    }

    @GetMapping("/accepted/{id}/page")
    ModelAndView page(@PathVariable("id") UUID id) {
        return new ModelAndView("redirect:/items/%s".formatted(id.toString()));
    }

    @GetMapping("/accepted/number")
    Path number(@RequestParam(name = "page", required = true) int page) {
        return this.directory.resolve("page-" + page);
    }

    @GetMapping("/accepted/stored")
    Path stored(@RequestParam(name = "id", required = true) String id) {
        return this.directory.resolve(this.files.stored(id));
    }

    @GetMapping("/accepted/client")
    String client(@RequestParam(name = "value", required = true) String value) {
        return this.client.get().uri("https://api.example/items/{id}", value).retrieve().body(String.class);
    }

    @GetMapping("/accepted/built")
    String built(@RequestParam(name = "value", required = true) String value) {
        return this.client.get().uri(uri -> uri.path("/items").queryParam("q", value).build()).retrieve()
            .body(String.class);
    }

    @GetMapping("/accepted/view")
    ModelAndView view(@RequestParam(name = "whole", required = true) boolean whole) {
        return new ModelAndView(whole ? "tasks" : "task");
    }

    @RequestMapping(path = "/error", method = {RequestMethod.GET, RequestMethod.POST})
    ModelAndView failure() {
        return new ModelAndView("failure");
    }

    void redirect(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.sendRedirect(request.getContextPath() + "/tasks");
    }

    void logged(HttpServletRequest request) {
        LOG.warn("Refused {}", request.getRequestURI());
    }

    void rendered(HttpServletRequest request, HttpServletResponse response, ITemplateEngine engine)
        throws IOException {
        Context context = new Context(Locale.ROOT, Map.of("name", request.getParameter("name")));
        response.getWriter().write(engine.process("tasks", context));
    }

    BigDecimal amount(String typed) {
        return AMOUNT.matcher(typed).matches() ? new BigDecimal(typed.replace(",", "")) : BigDecimal.ZERO;
    }

    InputStream resource() throws IOException {
        return AcceptedFlows.class.getResource("/tasks.txt").openStream();
    }

    boolean named(HttpServletRequest request) {
        return "de".equalsIgnoreCase(request.getHeader("Accept-Language").toLowerCase(Locale.ROOT));
    }

    Object parse(InputStream content) throws IOException, ParserConfigurationException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(content);
    }

    byte[] digest(byte[] content) throws NoSuchAlgorithmException {
        return MessageDigest.getInstance("SHA-256").digest(content);
    }
}
