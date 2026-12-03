package com.example.starter.demo;

import com.example.starter.identity.Role;
import java.util.List;

/**
 * One person of the demonstration data and the tasks they keep.
 *
 * @param fullName the name the pages show
 * @param mailbox  the part of the address before the at sign, which {@link #DOMAIN} completes
 * @param role     what the person may do, as the realm of the local identity provider grants it
 * @param tasks    the tasks the person keeps
 */
record DemoPerson(String fullName, String mailbox, Role role, List<DemoTask> tasks) {

    /**
     * The domain of every address of the demonstration, which no mail is ever delivered to.
     */
    static final String DOMAIN = "example.test";

    DemoPerson {
        tasks = List.copyOf(tasks);
    }

    /**
     * Answers the address the person signs in with, which the realm of the local identity provider gives
     * them too.
     *
     * @return the address
     */
    String email() {
        return this.mailbox + "@" + DOMAIN;
    }

    /**
     * Answers the word the pictures the demonstration ships for the person are named by.
     *
     * @return the mailbox with its dots as hyphens, such as {@code maja-kowalska}
     */
    String slug() {
        return this.mailbox.replace('.', '-');
    }
}
