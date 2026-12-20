package org.sample;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The state the application reports to machines.
 */
@RestController
public final class Status {

    /**
     * Answers with the state.
     *
     * @return the state
     */
    @GetMapping("/api/status")
    public String status() {
        return "{}";
    }
}
